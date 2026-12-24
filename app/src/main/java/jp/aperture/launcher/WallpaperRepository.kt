package jp.aperture.launcher

import android.app.WallpaperManager
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal data class WallpaperPlacement(
    val zoom: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
) {
    fun offset(image: Bitmap, width: Int, height: Int): Pair<Float, Float> {
        val scale = fit(image, width, height)
        return ((image.width * scale - width) / 2).coerceAtLeast(0f) * x to
            ((image.height * scale - height) / 2).coerceAtLeast(0f) * y
    }

    fun fit(image: Bitmap, width: Int, height: Int): Float =
        maxOf(width.toFloat() / image.width, height.toFloat() / image.height) * zoom
}

internal data class HomeWallpaper(
    val image: Bitmap? = null,
    val usePhoto: Boolean = false,
    val placement: WallpaperPlacement = WallpaperPlacement(),
) {
    val visibleImage: Bitmap? get() = image.takeIf { usePhoto }
}

internal class WallpaperRepository(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "home-wallpaper.jpg"))
    private val prefs = context.getSharedPreferences("aperture_wallpaper", Context.MODE_PRIVATE)

    suspend fun load(): HomeWallpaper = withContext(Dispatchers.IO) {
        disk.withLock {
            val image = try {
                readBitmap()
            } catch (_: IOException) {
                null
            }
            HomeWallpaper(
                image, image != null && prefs.getBoolean("use_photo", false),
                WallpaperPlacement(
                    prefs.getFloat("zoom", 1f).coerceIn(1f, 2f),
                    prefs.getFloat("x", 0f).coerceIn(-1f, 1f),
                    prefs.getFloat("y", 0f).coerceIn(-1f, 1f),
                ),
            )
        }
    }

    suspend fun import(uri: Uri): HomeWallpaper = withContext(Dispatchers.IO) {
        val image = loadBackdropPhoto(context.contentResolver, uri, 2400)
        disk.withLock {
            ensureActive()
            val stream = file.startWrite()
            try {
                if (!image.compress(Bitmap.CompressFormat.JPEG, 95, stream)) throw IOException("Cannot save wallpaper")
                file.finishWrite(stream)
            } catch (failure: Throwable) {
                file.failWrite(stream)
                throw failure
            }
            val next = HomeWallpaper(image, true)
            saveSelection(next)
            next
        }
    }

    fun saveSelection(wallpaper: HomeWallpaper) {
        prefs.edit().putBoolean("use_photo", wallpaper.usePhoto)
            .putFloat("zoom", wallpaper.placement.zoom)
            .putFloat("x", wallpaper.placement.x).putFloat("y", wallpaper.placement.y)
            .apply()
    }

    suspend fun setSystemWallpaper(wallpaper: HomeWallpaper, width: Int, height: Int) = withContext(Dispatchers.IO) {
        val image = checkNotNull(wallpaper.visibleImage)
        require(width > 0 && height > 0)
        val ratio = (2400f / maxOf(width, height)).coerceAtMost(1f)
        val outputWidth = (width * ratio).toInt().coerceAtLeast(1)
        val outputHeight = (height * ratio).toInt().coerceAtLeast(1)
        val (x, y) = wallpaper.placement.offset(image, outputWidth, outputHeight)
        val scale = wallpaper.placement.fit(image, outputWidth, outputHeight)
        val transform = Matrix().apply {
            setScale(scale, scale)
            postTranslate((outputWidth - image.width * scale) / 2 + x, (outputHeight - image.height * scale) / 2 + y)
        }
        val output = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        Canvas(output).drawBitmap(image, transform, Paint(Paint.FILTER_BITMAP_FLAG))
        val manager = WallpaperManager.getInstance(context)
        check(manager.isWallpaperSupported && manager.isSetWallpaperAllowed)
        manager.setBitmap(output, null, false, WallpaperManager.FLAG_SYSTEM)
    }

    private fun readBitmap() = file.openRead().use { BitmapFactory.decodeStream(it) }

    private companion object {
        val disk = Mutex()
    }
}

internal fun loadBackdropPhoto(resolver: ContentResolver, uri: Uri, cap: Int): Bitmap {
    val image = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val ratio = (cap.toFloat() / maxOf(info.size.width, info.size.height)).coerceAtMost(1f)
            decoder.setTargetSize((info.size.width * ratio).toInt().coerceAtLeast(1),
                (info.size.height * ratio).toInt().coerceAtLeast(1))
        }
    } else {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
        require(size.outWidth > 0 && size.outHeight > 0)
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (maxOf(size.outWidth, size.outHeight) / inSampleSize > cap) inSampleSize *= 2
        }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Cannot open photo")
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { ExifInterface(it) }?.getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrNull()
        val transform = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { transform.setRotate(90f); transform.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { transform.setRotate(-90f); transform.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(-90f)
        }
        if (transform.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
    }
    if (!image.hasAlpha()) return image
    return Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).also {
        Canvas(it).apply {
            drawColor(Color.rgb(23, 34, 47))
            drawBitmap(image, 0f, 0f, null)
        }
        it.setHasAlpha(false)
    }
}

