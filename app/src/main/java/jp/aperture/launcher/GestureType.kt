package jp.aperture.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Grotesk = FontFamily(Font(R.font.space_grotesk))
internal val FogSerif = FontFamily(Font(R.font.instrument_serif))
internal val Plex = FontFamily(Font(R.font.plex_mono))
internal enum class Symbol { SEARCH, CLOSE, SETTINGS, INDEX }

@Composable
internal fun Label(
    text: String, size: Int, color: Color, modifier: Modifier = Modifier,
    family: FontFamily = Grotesk, weight: FontWeight = FontWeight.Normal,
    tracking: Float = 0f, lines: Int = 1,
) {
    Text(
        text, modifier, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis,
        style = labelTextStyle(size, family, weight, tracking),
    )
}

internal fun labelTextStyle(size: Int, family: FontFamily = Grotesk, weight: FontWeight = FontWeight.Normal,
    tracking: Float = 0f) = TextStyle(fontFamily = family, fontSize = size.sp, fontWeight = weight,
    lineHeight = (size * 1.18f).sp, letterSpacing = tracking.sp)

@Composable
internal fun SymbolButton(symbol: Symbol, label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Glyph(symbol, color, 20) }
}

@Composable
internal fun Glyph(symbol: Symbol, color: Color, dp: Int = 22) {
    Canvas(Modifier.size(dp.dp)) {
        val unit = size.minDimension / 24f
        scale(unit, unit, Offset.Zero) {
            val stroke = 1.65f
            fun point(x: Int, y: Int) = Offset(x.toFloat(), y.toFloat())
            fun line(x: Int, y: Int, a: Int, b: Int) {
                drawLine(color, point(x, y), point(a, b), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            fun ring(radius: Float, x: Int = 12, y: Int = 12) {
                drawCircle(color, radius, point(x, y), style = Stroke(stroke))
            }
            when (symbol) {
                Symbol.SEARCH -> { ring(5.5f, 10, 10); line(14, 14, 20, 20) }
                Symbol.CLOSE -> { line(6, 6, 18, 18); line(18, 6, 6, 18) }
                Symbol.SETTINGS -> {
                    line(3, 7, 10, 7); ring(2f, 12, 7); line(14, 7, 21, 7)
                    line(3, 17, 15, 17); ring(2f, 17, 17); line(19, 17, 21, 17)
                }
                Symbol.INDEX -> { line(5, 6, 19, 6); line(5, 12, 15, 12); line(5, 18, 19, 18) }
            }
        }
    }
}
