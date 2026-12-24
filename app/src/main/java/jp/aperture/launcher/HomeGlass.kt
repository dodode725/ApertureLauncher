package jp.aperture.launcher

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import jp.aperture.launcher.glass.BackdropSource
import jp.aperture.launcher.glass.EffectQuality
import jp.aperture.launcher.glass.GlassConfig
import jp.aperture.launcher.glass.GlassRenderer
import jp.aperture.launcher.glass.GlassScene
import jp.aperture.launcher.glass.GlassShape
import jp.aperture.launcher.glass.Parameter
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class ReadingTone(val light: Boolean = false, val shade: Float = 0f) {
    val ink: Color get() = if (light) Color(0xff171c20) else Color(0xfff2f5f0)
}
internal data class WallpaperTone(
    val right: Boolean = false, val left: ReadingTone = ReadingTone(),
    val center: ReadingTone = ReadingTone(), val rightPatch: ReadingTone = ReadingTone(),
    val rows: ReadingTone = ReadingTone(),
) {
    val light get() = (if (right) rightPatch else left).light
}

internal fun wallpaperTone(wallpaper: HomeWallpaper, viewport: IntSize): WallpaperTone {
    val image = wallpaper.visibleImage ?: return WallpaperTone()
    if (viewport.width <= 0 || viewport.height <= 0) return WallpaperTone()
    val placement = wallpaper.placement
    val (x, y) = placement.offset(image, viewport.width, viewport.height)
    val scale = placement.fit(image, viewport.width, viewport.height)
    val left = (viewport.width - image.width * scale) / 2 + x
    val top = (viewport.height - image.height * scale) / 2 + y
    fun patch(columns: List<Float>, rows: List<Float>): Pair<ReadingTone, Float> {
        val samples = columns.flatMap { px -> rows.map { py ->
            val ix = ((px * viewport.width - left) / scale).toInt().coerceIn(0, image.width - 1)
            val iy = ((py * viewport.height - top) / scale).toInt().coerceIn(0, image.height - 1)
            android.graphics.Color.luminance(image.getPixel(ix, iy))
        } }
        val mean = samples.average().toFloat()
        val spread = samples.map { (it - mean) * (it - mean) }.average().toFloat()
        val useDark = mean > .29f
        val conflicting = samples.count { if (useDark) it < .23f else it > .28f }.toFloat() / samples.size
        return ReadingTone(useDark, if (conflicting > 0f) (.25f + conflicting * .64f).coerceAtMost(.60f) else 0f) to spread
    }
    val topBands = listOf(.09f, .17f, .25f, .33f, .41f)
    val (l, lNoise) = patch(listOf(.10f, .22f, .36f, .48f), topBands)
    val (r, rNoise) = patch(listOf(.52f, .64f, .78f, .90f), topBands)
    val (c) = patch(listOf(.28f, .39f, .50f, .61f, .72f), topBands)
    val (rows) = patch(listOf(.11f, .29f, .52f, .71f, .89f), listOf(.27f, .39f, .51f, .63f, .75f, .87f))
    return WallpaperTone(rNoise + .012f < lNoise, l, c, r, rows)
}

internal data class Lens(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val center get() = Offset((left + right) / 2, (top + bottom) / 2)
    fun toward(dest: Lens, amount: Float): Lens {
        fun mix(a: Float, b: Float) = a + (b - a) * amount
        return Lens(mix(left, dest.left), mix(top, dest.top), mix(right, dest.right), mix(bottom, dest.bottom))
    }
    companion object {
        fun around(at: Offset, width: Float, height: Float) =
            Lens(at.x - width / 2, at.y - height / 2, at.x + width / 2, at.y + height / 2)
        fun from(rect: Rect) = Lens(rect.left, rect.top, rect.right, rect.bottom)
    }
}

internal fun lensFor(motion: Motion, l: Layout): Lens {
    val point = motion.point
    val openness = (abs(motion.from.y - point.y) / l.dp(135f)).coerceIn(0f, 1f)
    val width = minOf(l.contentWidth * .85f, l.dp(39f + 26f * openness + 52f * openness * openness * openness))
    val height = l.dp(44f + openness * 11f)
    val halfW = width / 2
    val halfH = height / 2
    val offsetY = if (point.y < l.safe.top + l.dp(65f)) l.dp(36f) else -l.dp(34f)
    val cx = point.x.coerceIn(l.safe.left + halfW, maxOf(l.safe.left + halfW, l.safe.right - halfW))
    val cy = (point.y + offsetY).coerceIn(l.safe.top + halfH, maxOf(l.safe.top + halfH, l.floor - halfH))
    return Lens.around(Offset(cx, cy), width, height)
}

@Composable
internal fun OpticalField(
    modifier: Modifier, wallpaper: HomeWallpaper, viewport: IntSize, tone: WallpaperTone,
    custom: GlassConfig?, glass: HomeGlassPreferences, rail: Rect?,
    activeRail: () -> Boolean, hasAction: Boolean, action: () -> RowLens?, actionProgress: () -> Float,
    sheet: Lens?, sheetProgress: () -> Float,
    lens: () -> Lens?, touch: () -> Motion?, amount: () -> Float, veil: () -> Float, search: () -> Boolean, content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val renderer = remember(context, glass.theme) {
        if (glass.theme == GlassTheme.ORIGINAL) null else GlassRenderer(context)
    }
    val source = remember { BackdropSource() }
    val backgroundPaint = remember { Paint() }
    val scene = remember { GlassScene(RectF()) }
    val railScene = remember { GlassScene(RectF()) }
    val actionScene = remember { GlassScene(RectF()).apply { shape = GlassShape.ROUNDED } }
    val accent = remember { RectF() }
    val default = remember(tone.light) {
        GlassConfig(tint = if (tone.light) 0xff465154.toInt() else 0xff82b4c8.toInt(),
            quality = EffectQuality.PERFORMANCE)
            .with(Parameter.TINT_ALPHA, if (tone.light) .36f else .28f)
            .with(Parameter.STRENGTH, .98f).with(Parameter.DISPLACEMENT, 17f)
            .with(Parameter.BEZEL, 9f).with(Parameter.THICKNESS, 16f)
            .with(Parameter.BLUR, 0f).with(Parameter.DISPERSION, 0f)
            .with(Parameter.SHADOW_RADIUS, 4f).with(Parameter.SHADOW_OPACITY, .11f)
            .with(Parameter.SPECULAR, .38f).with(Parameter.MERGE, 19f)
    }
    val searchFinish = glass.finishes[GlassPart.SEARCH].takeIf { glass.theme == GlassTheme.CUSTOM } ?: custom
    val material = searchFinish ?: default
    val dock = remember(material, searchFinish) {
        if (searchFinish != null) material
        else material.copy(tint = 0xff142623.toInt()).with(Parameter.TINT_ALPHA, .62f)
            .with(Parameter.STRENGTH, .65f)
    }
    val translucent = remember(material) {
        material.copy(tint = 0xff2b4656.toInt()).with(Parameter.TINT_ALPHA, .79f)
    }
    val railFinish = glass.finishes[GlassPart.INDEX].takeIf { glass.theme == GlassTheme.CUSTOM } ?: custom
    val railMaterial = remember(default, railFinish) {
        railFinish ?: default.copy(tint = 0xff243b47.toInt()).with(Parameter.TINT_ALPHA, .62f)
            .with(Parameter.BEZEL, 10f).with(Parameter.BLUR, 0f)
    }
    val actionFinish = glass.finishes[GlassPart.ACTION].takeIf { glass.theme == GlassTheme.CUSTOM } ?: custom
    val actionMaterial = remember(default, actionFinish) {
        (actionFinish ?: default.copy(tint = 0xff112528.toInt()).with(Parameter.TINT_ALPHA, .76f))
            .with(Parameter.CORNER, 18f)
    }
    val readability = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x72101e20 } }
    val plain = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xe124333a.toInt() } }
    val photo = wallpaper.visibleImage
    Box(modifier) {
        Box(Modifier.matchParentSize().drawWithCache {
            val w = size.width.roundToInt().coerceAtLeast(1)
            val h = size.height.roundToInt().coerceAtLeast(1)
            val fullW = maxOf(w, viewport.width)
            val fullH = maxOf(h, viewport.height)
            val shade = LinearGradient(0f, 0f, 0f, fullH.toFloat(),
                if (photo == null) intArrayOf(0x92202b37.toInt(), 0xab141f2a.toInt(), 0xe00d151d.toInt())
                else intArrayOf(0x00050709, 0x00070809, 0x050c1316, 0x1b10191b),
                if (photo == null) null else floatArrayOf(0f, .41f, .72f, 1f), Shader.TileMode.CLAMP)
            if (photo == null) backgroundPaint.shader = shade else {
                val (x, y) = wallpaper.placement.offset(photo, fullW, fullH)
                source.update(photo, fullW, fullH, x, y, wallpaper.placement.zoom, shade)
            }
            onDrawBehind {
                drawIntoCanvas {
                    if (photo == null) it.nativeCanvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), backgroundPaint)
                    else source.draw(it.nativeCanvas, w, h)
                }
            }
        })
        Box(Modifier.matchParentSize().drawWithCache {
            val shade = Brush.verticalGradient(
                0f to if (rail == null) Color.Transparent else Color(0xb0091419),
                .31f to Color(0xff071011).copy(alpha = if (rail != null || tone.light) .59f else .31f),
                .57f to Color(0xff091419).copy(alpha = .70f),
                1f to Color(0xff0a1417).copy(alpha = .92f),
            )
            onDrawBehind {
                val active = veil()
                if (active > .01f) drawRect(shade, alpha = active)
            }
        })
        if (rail != null && rail.width > 0f && rail.height > 0f) Canvas(Modifier.matchParentSize()) {
            railScene.lens.set(rail.left, rail.top, rail.right, rail.bottom)
            drawIntoCanvas {
                if (renderer != null && glass.uses(GlassPart.INDEX, activeRail())) {
                    renderer.drawSurface(it.nativeCanvas, source.takeIf { photo != null }, size.width.roundToInt(),
                        size.height.roundToInt(), railScene, railMaterial)
                } else {
                    val radius = minOf(rail.width, rail.height) / 2
                    it.nativeCanvas.drawRoundRect(railScene.lens, radius, radius, plain)
                }
            }
        }
        Canvas(Modifier.matchParentSize()) {
            val value = lens() ?: return@Canvas
            val strength = amount()
            if (strength <= .005f) return@Canvas
            val center = value.center
            val b = Lens.around(center, (value.right - value.left) * strength, (value.bottom - value.top) * strength)
            scene.lens.set(b.left, b.top, b.right, b.bottom)
            val motion = touch()
            val isSearch = search()
            scene.touchX = motion?.point?.x ?: center.x
            scene.touchY = motion?.point?.y ?: center.y
            scene.touchInfluence = if (motion == null) .15f else .58f
            drawIntoCanvas {
                val canvas = it.nativeCanvas
                if (renderer != null && glass.uses(GlassPart.SEARCH)) {
                    val paint = if (photo == null) translucent else if (isSearch) dock else material
                    renderer.drawSurface(canvas, source.takeIf { photo != null }, size.width.roundToInt(),
                        size.height.roundToInt(), scene, paint)
                } else {
                    val radius = (b.bottom - b.top) / 2
                    canvas.drawRoundRect(scene.lens, radius, radius, plain)
                }
            }
        }
        content()
        if (hasAction || sheet != null) Canvas(Modifier.matchParentSize()) {
            val row = if (sheet == null) action() else null
            val progress = (if (sheet == null) actionProgress() else sheetProgress()).coerceIn(0f, 1f)
            if (progress < .015f) return@Canvas
            val b = if (sheet != null) {
                val startHeight = minOf(44.dp.toPx(), sheet.bottom - sheet.top)
                val origin = Lens.around(Offset(sheet.center.x, sheet.bottom - startHeight / 2f),
                    minOf(90.dp.toPx(), sheet.right - sheet.left), startHeight)
                origin.toward(sheet, progress)
            } else row?.outline(progress) ?: return@Canvas
            val radius = minOf(18.dp.toPx(), (b.bottom - b.top) * .48f)
            actionScene.lens.set(b.left, b.top, b.right, b.bottom)
            actionScene.touchX = row?.point?.x ?: b.center.x
            actionScene.touchY = row?.point?.y ?: b.bottom
            actionScene.touchInfluence = if (glass.movement) .78f * (1f - progress) else .28f * (1f - progress)
            actionScene.thicknessMultiplier = .62f + progress * .38f
            actionScene.secondary = if (row != null && glass.movement && progress in 0.13f..0.87f) {
                val x = if (row.direction > 0) b.right else b.left
                val y = row.point.y.coerceIn(b.top, b.bottom)
                val r = 11.dp.toPx() * (1f - abs(progress - .5f))
                accent.apply { set(x - r, y - r, x + r, y + r) }
            } else null
            drawIntoCanvas {
                val canvas = it.nativeCanvas
                if (renderer != null && glass.uses(GlassPart.ACTION)) {
                    renderer.drawSurface(canvas, source.takeIf { photo != null }, size.width.roundToInt(),
                        size.height.roundToInt(), actionScene, actionMaterial)
                    if (progress > .63f) {
                        readability.alpha = ((progress - .63f) / .37f * 181f).roundToInt()
                        canvas.drawRoundRect(actionScene.lens, radius, radius, readability)
                    }
                } else canvas.drawRoundRect(actionScene.lens, radius, radius, plain)
            }
        }
    }
}
