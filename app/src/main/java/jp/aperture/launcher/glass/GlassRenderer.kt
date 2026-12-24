package jp.aperture.launcher.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import jp.aperture.launcher.glass.Parameter.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Mutable only on the UI thread. The matrix is shared by backdrop drawing and optical sampling. */
class BackdropSource {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private var bitmap: Bitmap? = null
    private var imageShader: BitmapShader? = null
    var shader: Shader? = null
        private set
    var revision = 0
        private set

    fun update(
        image: Bitmap, width: Int, height: Int, panX: Float, panY: Float,
        zoom: Float = 1f, overlay: Shader? = null,
    ) {
        if (bitmap !== image) {
            bitmap = image
            imageShader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                if (Build.VERSION.SDK_INT >= 33) setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            }
        }
        val scale = maxOf(width.toFloat() / image.width, height.toFloat() / image.height) * zoom
        matrix.setScale(scale, scale)
        matrix.postTranslate((width - image.width * scale) / 2 + panX, (height - image.height * scale) / 2 + panY)
        val base = checkNotNull(imageShader)
        base.setLocalMatrix(matrix)
        shader = if (overlay == null) base else ComposeShader(base, overlay, PorterDuff.Mode.SRC_OVER)
        paint.shader = shader
        revision++
    }

    fun draw(canvas: Canvas, width: Int, height: Int) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}

class GlassScene(val lens: RectF) {
    var secondary: RectF? = null
    var shape = GlassShape.CAPSULE
    var rotation = 0f
    var touchX = 0f
    var touchY = 0f
    var touchInfluence = 0f
    var thicknessMultiplier = 1f
}

class GlassRenderer(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val shader = if (Build.VERSION.SDK_INT >= 33) {
        runCatching { AgslRenderer(context, density) }
            .onFailure { Log.w("ApertureGlass", "AGSL unavailable", it) }.getOrNull()
    } else null
    private val blur = if (Build.VERSION.SDK_INT >= 31) BackdropBlur() else null
    private val path = Path()
    private val auxiliary = Path()
    private val rotationMatrix = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun backend(hardware: Boolean, quality: EffectQuality) = when {
        !hardware -> "簡易描画"
        quality == EffectQuality.COMPATIBILITY -> "Compatibility"
        shader != null -> "AGSL"
        blur != null -> "RenderEffect"
        else -> "簡易描画"
    }

    fun draw(
        canvas: Canvas,
        source: BackdropSource,
        width: Int,
        height: Int,
        scene: GlassScene,
        config: GlassConfig,
        comparison: Comparison,
        debug: DebugLayer,
    ) {
        source.draw(canvas, width, height)
        drawSurface(canvas, source, width, height, scene, config, comparison, debug)
    }

    fun drawSurface(
        canvas: Canvas, source: BackdropSource?, width: Int, height: Int,
        scene: GlassScene, config: GlassConfig,
        comparison: Comparison = Comparison.FULL, debug: DebugLayer = DebugLayer.OFF,
    ) {
        if (comparison == Comparison.BACKGROUND) return
        if (source != null && Build.VERSION.SDK_INT >= 33 && shader != null &&
            canvas.isHardwareAccelerated && config.quality != EffectQuality.COMPATIBILITY
        ) {
            shader.draw(canvas, source, width, height, scene, config, comparison, debug)
            return
        }
        drawFallback(canvas, source, width, height, scene, config, comparison)
    }

    private fun drawFallback(
        canvas: Canvas, source: BackdropSource?, width: Int, height: Int,
        scene: GlassScene, config: GlassConfig, comparison: Comparison,
    ) {
        if (comparison == Comparison.REFRACTION) return
        val b = scene.lens
        val maxRadius = min(b.width(), b.height()) / 2f
        val radius = when (scene.shape) {
            GlassShape.CAPSULE, GlassShape.CIRCLE -> maxRadius
            else -> (config[Parameter.CORNER] * density).coerceAtMost(maxRadius)
        }
        path.rewind()
        if (scene.shape == GlassShape.ASYMMETRIC) {
            val narrow = radius * .22f
            path.addRoundRect(b, floatArrayOf(radius, radius, narrow, narrow, radius, radius, narrow, narrow), Path.Direction.CW)
        } else {
            path.addRoundRect(b, radius, radius, Path.Direction.CW)
        }
        rotationMatrix.setRotate(scene.rotation, b.centerX(), b.centerY())
        path.transform(rotationMatrix)
        scene.secondary?.let {
            auxiliary.rewind()
            auxiliary.addRoundRect(it, min(it.width(), it.height()) / 2f, min(it.width(), it.height()) / 2f, Path.Direction.CW)
            path.op(auxiliary, Path.Op.UNION)
        }
        if (source != null && (comparison == Comparison.FULL || comparison == Comparison.BLUR) &&
            config.quality != EffectQuality.COMPATIBILITY && canvas.isHardwareAccelerated &&
            Build.VERSION.SDK_INT >= 31 && config[Parameter.BLUR] > 0f
        ) {
            val save = canvas.save()
            canvas.clipPath(path)
            blur?.draw(canvas, source, width, height, config[Parameter.BLUR] * density)
            canvas.restoreToCount(save)
        }
        if (comparison == Comparison.FULL || comparison == Comparison.TRANSLUCENT) {
            paint.color = config.tint
            paint.alpha = (255f * config[Parameter.TINT_ALPHA]).toInt()
            canvas.drawPath(path, paint)
        }
        if (comparison == Comparison.FULL || comparison == Comparison.GLOSS) {
            paint.alpha = 255
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density
            val direction = config[Parameter.DIRECTION] * (PI / 180.0)
            val lightX = b.centerX() + cos(direction).toFloat() * b.width() / 2
            val lightY = b.centerY() + sin(direction).toFloat() * b.height() / 2
            val x = lightX + (scene.touchX - lightX) * scene.touchInfluence * .6f
            val y = lightY + (scene.touchY - lightY) * scene.touchInfluence * .6f
            val alpha = ((config[Parameter.RIM] + config[Parameter.SPECULAR]) * 115).toInt().coerceIn(0, 230)
            paint.shader = LinearGradient(x, y, 2 * b.centerX() - x + .01f, 2 * b.centerY() - y,
                Color.argb(alpha, 219, 240, 255), Color.argb(alpha / 8, 219, 240, 255), Shader.TileMode.CLAMP)
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            paint.shader = null
        }
    }
}

@RequiresApi(33)
private class AgslRenderer(context: Context, private val dp: Float) {
    private val shader = RuntimeShader(context.assets.open("glass.agsl").bufferedReader().use { it.readText() })
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = this@AgslRenderer.shader }
    private val bounds = RectF()
    private val padded = RectF()

    fun draw(
        canvas: Canvas, source: BackdropSource, width: Int, height: Int,
        scene: GlassScene, config: GlassConfig, comparison: Comparison, debug: DebugLayer,
    ) {
        val backdrop = source.shader ?: return
        shader.setInputShader("backdrop", backdrop)
        val b = scene.lens
        val n = scene.secondary
        val quality = config.quality
        val angle = (scene.rotation * PI / 180).toFloat()
        val cosA = abs(cos(angle))
        val sinA = abs(sin(angle))
        val halfX = cosA * b.width() / 2 + sinA * b.height() / 2
        val halfY = sinA * b.width() / 2 + cosA * b.height() / 2
        bounds.set(b.centerX() - halfX, b.centerY() - halfY, b.centerX() + halfX, b.centerY() + halfY)
        n?.let(bounds::union)
        val shadow = config[SHADOW_RADIUS] * dp
        val padding = (if (comparison == Comparison.FULL) shadow * 1.4f else 0f) +
            config[SOFTNESS] * dp + (if (n != null) config[MERGE] * dp / 4 else 0f) + 2f
        padded.set(bounds)
        padded.inset(-padding, -padding)
        if (!padded.intersect(0f, 0f, width.toFloat(), height.toFloat())) return

        shader.setFloatUniform("body", b.centerX(), b.centerY(), b.width() / 2, b.height() / 2)
        if (n == null) shader.setFloatUniform("neighbor", 0f, 0f, 0f, 0f)
        else shader.setFloatUniform("neighbor", n.centerX(), n.centerY(), n.width() / 2, n.height() / 2)
        shader.setFloatUniform("shape", config[CORNER] * dp, config[SMOOTHING], angle, scene.shape.ordinal.toFloat())
        shader.setFloatUniform("bevel", min(config[BEZEL] * dp, min(b.width(), b.height()) * .47f),
            config[THICKNESS] * dp * scene.thicknessMultiplier, config[CURVE], config[SOFTNESS] * dp)
        shader.setFloatUniform("optics", config[STRENGTH], config[DISPLACEMENT] * dp, config[IOR],
            if (quality == EffectQuality.PERFORMANCE) 0f else config[DISPERSION])
        shader.setFloatUniform("lighting", config[FRESNEL], config[SPECULAR], config[SPECULAR_WIDTH], config[AMBIENT])
        shader.setFloatUniform("reflection", config[RIM],
            if (quality == EffectQuality.PERFORMANCE) 0f else config[INNER], shadow, config[SHADOW_OPACITY])
        shader.setFloatUniform("tone", config[SATURATION], config[BRIGHTNESS], config[CONTRAST], config[BLUR] * dp)
        shader.setColorUniform("tint", (config.tint and 0xffffff) or ((config[TINT_ALPHA] * 255).toInt() shl 24))
        val direction = config[DIRECTION] * (PI / 180)
        shader.setFloatUniform("ambientLight", cos(direction).toFloat(), sin(direction).toFloat())
        shader.setFloatUniform("touch", scene.touchX, scene.touchY, scene.touchInfluence)
        shader.setFloatUniform("sceneSize", width.toFloat(), height.toFloat())
        shader.setFloatUniform("merge", config[MERGE] * dp)
        shader.setIntUniform("comparison", comparison.ordinal)
        shader.setIntUniform("diagnostic", debug.ordinal)
        val maxTaps = if (quality == EffectQuality.HIGH && n != null) 5 else quality.maxTaps
        shader.setIntUniform("taps", min(maxTaps, config.sampling.taps))
        canvas.drawRect(padded, paint)
    }
}

@RequiresApi(31)
private class BackdropBlur {
    private val node = RenderNode("Glass Lab backdrop")
    private var lastSource = -1
    private var lastRadius = -1f

    fun draw(canvas: Canvas, source: BackdropSource, width: Int, height: Int, radius: Float) {
        if (lastSource != source.revision || !node.hasDisplayList()) {
            node.setPosition(0, 0, width, height)
            val recording = node.beginRecording(width, height)
            source.draw(recording, width, height)
            node.endRecording()
            lastSource = source.revision
        }
        if (lastRadius != radius) {
            node.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
            lastRadius = radius
        }
        canvas.drawRenderNode(node)
    }
}




