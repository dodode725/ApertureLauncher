package jp.aperture.launcher.glass

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class TestBackdrop(val label: String) {
    GRID("格子"), TEXT("細い文字"), GRADIENT("グラデーション"), CONTRAST("高コントラスト"), PHOTO("写真")
}

enum class GestureTool(val label: String) {
    LENS("レンズ"), BACKGROUND("背景"), LIGHT("光源"), PANEL("パネル"), RAIL("A–Z")
}

class GlassPlaygroundView(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val renderer = GlassRenderer(context)
    private val source = BackdropSource()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lens = RectF()
    private val neighbor = RectF()
    private val scene = GlassScene(lens)
    private val typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var settings = LabSettings()
    private var shape = GlassShape.CAPSULE
    private var comparison = Comparison.FULL
    private var debug = DebugLayer.OFF
    private var testImage = TestBackdrop.GRID
    private var photo: Bitmap? = null
    private var image: Bitmap? = null
    private var combine = false
    private var gesture = GestureTool.LENS
    private var xFraction = .47f
    private var yFraction = .52f
    private var panX = 0f
    private var panY = 0f
    private var zoom = 1f
    private var rotation = 0f
    private var dx = 0f
    private var dy = 0f
    private var lastEvent = 0L
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var longPressed = false
    private var touchX = 0f
    private var touchY = 0f
    private var touchInfluence = 0f
    private var stretch = 0f
    private var progress = 0f
    private var panel = 0f
    private var panelAtDown = 0f
    private var letter = 12
    private var initialPinch = 0f
    private var initialAngle = 0f
    private var initialZoom = 1f
    private var initialRotation = 0f
    private var lastBackend = ""
    private var resetToken = 0
    private var onBackend: (String) -> Unit = {}
    private var onCombine: (Boolean) -> Unit = {}
    private val settle = TimeAnimator()
    private val longPress = Runnable {
        longPressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onCombine(!combine)
    }

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "ガラスのプレビュー。レンズをドラッグ、2 本の指で拡大・回転、長押しで融合を切り替え"
    }

    fun update(
        settings: LabSettings, shape: GlassShape, comparison: Comparison, debug: DebugLayer,
        backdrop: TestBackdrop, photo: Bitmap?, combine: Boolean, gesture: GestureTool, resetToken: Int,
        onBackend: (String) -> Unit, onCombine: (Boolean) -> Unit,
    ) {
        val sourceChanged = backdrop != testImage || photo !== this.photo
        val changed = this.settings != settings || this.shape != shape || this.comparison != comparison ||
            this.debug != debug || this.combine != combine || this.gesture != gesture || sourceChanged
        this.settings = settings
        this.shape = shape
        this.comparison = comparison
        this.debug = debug
        this.testImage = backdrop
        this.photo = photo
        this.combine = combine
        this.gesture = gesture
        this.onBackend = onBackend
        this.onCombine = onCombine
        if (sourceChanged) {
            image = null
            panX = 0f
            panY = 0f
            updateBackdrop()
        }
        if (this.resetToken != resetToken) {
            this.resetToken = resetToken
            xFraction = .47f
            yFraction = .52f
            zoom = 1f
            rotation = 0f
            panel = 0f
            letter = 12
            touchInfluence = 0f
            panX = 0f
            panY = 0f
            updateBackdrop()
            invalidate()
        }
        if (settings.reducedMotion && settle.isRunning) finishMotion()
        if (changed) invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateBackdrop()
    }

    private fun updateBackdrop() {
        if (width <= 0 || height <= 0) return
        val next = image ?: (photo?.takeIf { testImage == TestBackdrop.PHOTO } ?: builtIn(testImage)).also { image = it }
        source.update(next, width, height, panX, panY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val backend = renderer.backend(canvas.isHardwareAccelerated, settings.config.quality)
        if (lastBackend != backend) {
            lastBackend = backend
            post { onBackend(backend) }
        }
        val size = min(width.toFloat(), height.toFloat())
        val pressed = 1 + (settings.config[Parameter.PRESS] - 1) * progress
        val isRail = gesture == GestureTool.RAIL
        val isPanel = gesture == GestureTool.PANEL
        val isCircle = shape == GlassShape.CIRCLE && !isPanel
        val lensWidth = when {
            isRail -> size * .23f
            isPanel -> width * (.49f + .29f * panel)
            isCircle -> size * .44f
            else -> size * .69f
        } * zoom * (pressed + stretch)
        val lensHeight = when {
            isRail -> size * .23f
            isPanel -> size * (.23f + .48f * panel)
            isCircle -> size * .44f
            shape == GlassShape.ROUNDED || shape == GlassShape.ASYMMETRIC -> size * .47f
            else -> size * .34f
        } * zoom * (pressed - stretch * .22f)
        val centerX = if (isRail) width - size * .28f else width * xFraction
        val centerY = if (isRail) railY(letter) else height * yFraction
        lens.set(centerX - lensWidth / 2, centerY - lensHeight / 2, centerX + lensWidth / 2, centerY + lensHeight / 2)
        val secondary = when {
            isRail -> {
                neighbor.set(width - 32 * dp, 10 * dp, width - 8 * dp, height - 10 * dp)
                neighbor
            }
            combine -> {
                val radius = size * .15f
                neighbor.set(width * .76f - radius, height * .65f - radius, width * .76f + radius, height * .65f + radius)
                neighbor
            }
            else -> null
        }
        val form = when {
            isRail -> GlassShape.CIRCLE
            isPanel -> GlassShape.ROUNDED
            else -> shape
        }
        scene.secondary = secondary
        scene.shape = form
        scene.rotation = if (isRail || isPanel) 0f else rotation
        scene.touchX = touchX
        scene.touchY = touchY
        scene.touchInfluence = touchInfluence
        scene.thicknessMultiplier = if (isPanel) 1f + panel * .35f else 1f + progress * .1f
        renderer.draw(canvas, source, width, height, scene, settings.config, comparison, debug)
        if (comparison != Comparison.BACKGROUND && debug == DebugLayer.OFF && (isRail || isPanel)) {
            paint.color = Color.WHITE
            paint.typeface = typeface
            paint.textAlign = Paint.Align.CENTER
            paint.setShadowLayer(3 * dp, 0f, dp, Color.BLACK)
            paint.textSize = 22 * dp
            val title = if (isRail) ('A' + letter).toString() else if (panel > .5f) "クイック操作" else "上にスワイプ"
            canvas.drawText(title, centerX, centerY - (paint.ascent() + paint.descent()) / 2f, paint)
            if (isPanel && panel > .55f) {
                paint.textSize = 12 * dp
                canvas.drawText("通知   ·   アプリ情報", centerX, centerY + 32 * dp, paint)
            }
            if (isRail) {
                paint.textSize = min(9 * dp, (height - 20 * dp) / 30f)
                for (i in 0..25) canvas.drawText(('A' + i).toString(), width - 20 * dp,
                    railY(i) - (paint.ascent() + paint.descent()) / 2f, paint)
            }
            paint.clearShadowLayer()
            paint.textAlign = Paint.Align.LEFT
        }
    }

    private fun railY(index: Int): Float = 13 * dp + (height - 26 * dp) * (index + .5f) / 26f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                settle.cancel()
                parent.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                dx = downX
                dy = downY
                lastEvent = event.eventTime
                moved = false
                longPressed = false
                initialPinch = 0f
                panelAtDown = panel
                progress = 1f
                touchInfluence = 1f
                updateLight(event.x, event.y)
                if (gesture == GestureTool.RAIL) chooseLetter(event.y)
                if (gesture == GestureTool.LENS) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(longPress)
                moved = true
                startPinch(event)
            }
            MotionEvent.ACTION_MOVE -> {
                val nextX = event.x
                val nextY = event.y
                if (!moved && hypot(nextX - downX, nextY - downY) > touchSlop) {
                    moved = true
                    removeCallbacks(longPress)
                }
                when (gesture) {
                    GestureTool.LENS -> {
                        if (event.pointerCount >= 2 && initialPinch > 1f) {
                            val x = event.getX(1) - nextX
                            val y = event.getY(1) - nextY
                            zoom = (initialZoom * hypot(x, y) / initialPinch).coerceIn(.48f, 1.6f)
                            rotation = initialRotation + (atan2(y, x) - initialAngle) * (180f / PI.toFloat())
                        } else if (moved) {
                            xFraction = (xFraction + (nextX - dx) / width).coerceIn(.08f, .92f)
                            yFraction = (yFraction + (nextY - dy) / height).coerceIn(.1f, .9f)
                            val velocity = hypot(nextX - dx, nextY - dy) / (event.eventTime - lastEvent).coerceAtLeast(1)
                            if (!settings.reducedMotion) stretch = (velocity / (3 * dp)).coerceAtMost(.32f) *
                                settings.config[Parameter.STRETCH]
                        }
                    }
                    GestureTool.BACKGROUND -> if (moved) {
                        panX = (panX + nextX - dx).coerceIn(-width * .4f, width * .4f)
                        panY = (panY + nextY - dy).coerceIn(-height * .4f, height * .4f)
                        updateBackdrop()
                    }
                    GestureTool.PANEL -> panel = (panelAtDown + (downY - nextY) / (height * .42f)).coerceIn(0f, 1f)
                    GestureTool.RAIL -> chooseLetter(nextY)
                    GestureTool.LIGHT -> Unit
                }
                updateLight(nextX, nextY)
                dx = nextX
                dy = nextY
                lastEvent = event.eventTime
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val remaining = if (event.actionIndex == 0) 1 else 0
                dx = event.getX(remaining)
                dy = event.getY(remaining)
                initialPinch = 0f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                parent.requestDisallowInterceptTouchEvent(false)
                val canceled = event.actionMasked == MotionEvent.ACTION_CANCEL
                if (!canceled && !moved && !longPressed) performClick()
                release(if (canceled) panelAtDown else if (panel > .5f) 1f else 0f)
            }
        }
        invalidate()
        return true
    }

    private fun startPinch(event: MotionEvent) {
        val x = event.getX(1) - event.x
        val y = event.getY(1) - event.y
        initialPinch = hypot(x, y)
        initialAngle = atan2(y, x)
        initialZoom = zoom
        initialRotation = rotation
    }

    private fun updateLight(x: Float, y: Float) {
        touchX = x
        touchY = y
    }

    private fun chooseLetter(y: Float) {
        val previous = letter
        letter = (((y - 13 * dp) / (height - 26 * dp)) * 26).toInt().coerceIn(0, 25)
        if (letter != previous) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (gesture == GestureTool.PANEL) panel = if (panel > .5f) 0f else 1f
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
        return true
    }

    private fun release(panelTarget: Float) {
        val target = if (gesture == GestureTool.PANEL) panelTarget else panel
        if (settings.reducedMotion || !ValueAnimator.areAnimatorsEnabled()) {
            panel = target
            finishMotion()
            return
        }
        val startPress = progress
        val startStretch = stretch
        val panelFrom = panel
        val config = settings.config
        val damping = config[Parameter.DAMPING].coerceAtMost(.995f)
        val natural = sqrt(config[Parameter.STIFFNESS])
        val frequency = natural * sqrt(1f - damping * damping)
        settle.setTimeListener { _, milliseconds, _ ->
            val t = milliseconds / 1000f
            val decay = exp(-damping * natural * t)
            val fraction = decay * (kotlin.math.cos(frequency * t) + damping * natural / frequency * sin(frequency * t))
            progress = startPress * fraction
            stretch = startStretch * fraction
            panel = (target + (panelFrom - target) * fraction).coerceIn(0f, 1f)
            if (gesture != GestureTool.LIGHT) touchInfluence = fraction.coerceIn(0f, 1f)
            if (decay < .008f || milliseconds > 1500) {
                panel = target
                finishMotion()
            }
            invalidate()
        }
        settle.start()
    }

    private fun finishMotion() {
        settle.cancel()
        progress = 0f
        stretch = 0f
        if (gesture != GestureTool.LIGHT) touchInfluence = 0f
        invalidate()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        settle.cancel()
        super.onDetachedFromWindow()
    }

    private fun builtIn(kind: TestBackdrop): Bitmap {
        val image = Bitmap.createBitmap(900, 720, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        ink.shader = LinearGradient(0f, 0f, 900f, 540f,
            intArrayOf(0xff112539.toInt(), 0xff365f73.toInt(), 0xff6360a0.toInt(), 0xffd08781.toInt()),
            floatArrayOf(0f, .43f, .72f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPaint(ink)
        ink.shader = null
        when (kind) {
            TestBackdrop.CONTRAST -> {
                for (row in 0..11) for (column in 0..14) {
                    ink.color = if ((row + column) % 2 == 0) 0xff181d24.toInt() else 0xffe4ebee.toInt()
                    canvas.drawRect(column * 60f, row * 60f, (column + 1) * 60f, (row + 1) * 60f, ink)
                }
                ink.color = 0xffe99a74.toInt()
                ink.strokeWidth = 4f
                canvas.drawLine(0f, 540f, 900f, 170f, ink)
            }
            TestBackdrop.TEXT -> {
                ink.color = 0xffeff7fd.toInt()
                ink.typeface = Typeface.MONOSPACE
                ink.textSize = 18f
                for (y in 18..720 step 31) {
                    canvas.drawText("Aperture / refraction 0123456789 · Wavelength 450–650 nm · Aperture", 8f, y.toFloat(), ink)
                }
            }
            TestBackdrop.GRADIENT -> Unit
            else -> {
                for (i in 0..900 step 22) {
                    ink.color = if ((i / 22) % 5 == 0) 0xafeaf5ff.toInt() else 0x48eaf5ff
                    ink.strokeWidth = if ((i / 22) % 5 == 0) 2f else 1f
                    canvas.drawLine(i.toFloat(), 0f, i.toFloat(), 720f, ink)
                    canvas.drawLine(0f, i.toFloat(), 900f, i.toFloat(), ink)
                }
                ink.strokeWidth = 3f
                ink.color = 0xaafed9b8.toInt()
                canvas.drawLine(0f, 640f, 900f, 130f, ink)
                ink.color = 0xa8bdefff.toInt()
                canvas.drawLine(0f, 130f, 900f, 655f, ink)
            }
        }
        return image
    }
}


