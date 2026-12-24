package jp.aperture.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs

internal enum class Edge { LEFT, RIGHT }
internal enum class Surface { HOME, INDEX, SEARCH }
internal enum class Route { CUE, SEARCH, INDEX }

internal enum class SwipeDirection {
    SEARCH, INDEX, SCROLL;

    companion object {
        fun of(delta: Offset, canScroll: Boolean): SwipeDirection {
            val horizontal = abs(delta.x)
            val vertical = abs(delta.y)
            return when {
                horizontal > vertical * 1.4f -> INDEX
                canScroll && horizontal < vertical * .55f -> SCROLL
                else -> SEARCH
            }
        }
    }
}

internal data class Layout(val width: Float, val height: Float, val safe: Rect, val touch: Rect, val scale: Float,
    val letters: List<Char>) {
    fun dp(value: Float) = value * scale
    val floor = safe.bottom
    val contentWidth = safe.width.coerceAtLeast(0f)
    val cx = safe.center.x
    val catalogTop = (safe.top + minOf(dp(88f), safe.height * .29f)).coerceAtMost(floor)
    private val railTop = (catalogTop + dp(3f)).coerceAtMost(floor)
    private val railBottom = (touch.bottom - dp(9f)).coerceAtLeast(railTop)
    private val railWidth = minOf(dp(46f), touch.width.coerceAtLeast(0f) * .26f)
    private val railPadding = minOf(dp(8f), (railBottom - railTop) * .12f)
    private val trackTop = railTop + railPadding
    private val span = (railBottom - railPadding - trackTop).coerceAtLeast(1f)
    val letterPitch = span / letters.size.coerceAtLeast(1)

    fun letterAt(y: Float) = letters.getOrNull(((y - trackTop) / span * letters.size).toInt()
        .coerceIn(0, (letters.size - 1).coerceAtLeast(0)))
    fun yFor(letter: Char) = trackTop + (letters.indexOf(letter).coerceAtLeast(0) + .5f) * letterPitch

    fun rail(edge: Edge): Rect {
        val margin = minOf(dp(6f), touch.width.coerceAtLeast(0f) * .04f)
        val left = if (edge == Edge.LEFT) touch.left + margin else touch.right - margin - railWidth
        return Rect(left, railTop, left + railWidth, railBottom)
    }
}

internal data class Motion(
    val from: Offset,
    val point: Offset,
    val route: Route,
    val direction: SwipeDirection,
    val edge: Edge? = null,
    val letter: Char = 'A',
    val wasArmed: Boolean = false,
    val railOffset: Float = 0f,
) {
    fun move(to: Offset, layout: Layout, fromRail: Boolean): Motion {
        val m = copy(point = to)
        val vertical = abs(from.y - to.y)
        val drift = to.x - from.x
        if (direction == SwipeDirection.SEARCH) {
            return if (vertical >= layout.dp(56f)) m.copy(route = Route.SEARCH, wasArmed = true)
            else m.copy(route = Route.CUE)
        }
        if (!fromRail && (to - from).getDistance() < layout.dp(12f)) {
            return m.copy(route = Route.CUE, edge = null)
        }
        if (edge == null) {
            if (abs(drift) < layout.dp(42f) || layout.letters.isEmpty()) return m
            val side = if (drift < 0) Edge.LEFT else Edge.RIGHT
            return m.copy(route = Route.INDEX, edge = side, railOffset = layout.yFor(letter) - to.y, wasArmed = true)
        }
        // Once the finger reaches the rail it tracks the printed letters directly.
        val rail = layout.rail(edge)
        val offset = if (to.x in rail.left..rail.right) 0f else railOffset
        return m.copy(letter = layout.letterAt(to.y + offset) ?: letter, railOffset = offset)
    }
}
