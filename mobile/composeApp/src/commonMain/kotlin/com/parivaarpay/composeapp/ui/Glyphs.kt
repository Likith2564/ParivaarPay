package com.parivaarpay.composeapp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import com.parivaarpay.composeapp.theme.TextSecondary

// Bespoke glyphs not present in material-icons-core. Drawn on a 24x24 grid so
// they stay crisp at every density and match our 2dp rounded stroke language.

private fun DrawScope.glyph(tint: Color, block: DrawScope.(Float) -> Unit) {
    val s = size.minDimension / 24f
    translate(left = (size.width - 24f * s) / 2f, top = (size.height - 24f * s) / 2f) {
        block(s)
    }
}

private fun DrawScope.stroke(tint: Color, width: Float) =
    Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.line(tint: Color, s: Float, x1: Float, y1: Float, x2: Float, y2: Float, w: Float = 1.9f) {
    drawLine(tint, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), strokeWidth = w * s, cap = StrokeCap.Round)
}

private fun DrawScope.roundRect(
    tint: Color,
    s: Float,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    r: Float,
    filled: Boolean,
    strokeWidth: Float = 1.8f,
) {
    val topLeft = Offset(x * s, y * s)
    val size = Size(w * s, h * s)
    val radius = CornerRadius(r * s, r * s)
    if (filled) {
        drawRoundRect(color = tint, topLeft = topLeft, size = size, cornerRadius = radius)
    } else {
        drawRoundRect(
            color = tint,
            topLeft = topLeft,
            size = size,
            cornerRadius = radius,
            style = Stroke(width = strokeWidth * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun QrGlyph(tint: Color = TextSecondary, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        glyph(tint) { s ->
            roundRect(tint, s, 3f, 3f, 7f, 7f, 1.4f, filled = false)
            roundRect(tint, s, 5.3f, 5.3f, 2.4f, 2.4f, 0.5f, filled = true)
            roundRect(tint, s, 14f, 3f, 7f, 7f, 1.4f, filled = false)
            roundRect(tint, s, 16.3f, 5.3f, 2.4f, 2.4f, 0.5f, filled = true)
            roundRect(tint, s, 3f, 14f, 7f, 7f, 1.4f, filled = false)
            roundRect(tint, s, 5.3f, 16.3f, 2.4f, 2.4f, 0.5f, filled = true)
            roundRect(tint, s, 14f, 14f, 3f, 3f, 0.6f, filled = true)
            roundRect(tint, s, 18.4f, 14f, 2.6f, 2.6f, 0.5f, filled = true)
            roundRect(tint, s, 14f, 18.4f, 2.6f, 2.6f, 0.5f, filled = true)
            roundRect(tint, s, 18.4f, 18.4f, 2.6f, 2.6f, 0.5f, filled = true)
        }
    }
}

@Composable
fun StorefrontGlyph(tint: Color = TextSecondary, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        glyph(tint) { s ->
            val p = Path().apply {
                moveTo(4f * s, 10f * s)
                lineTo(5.5f * s, 5f * s)
                lineTo(18.5f * s, 5f * s)
                lineTo(20f * s, 10f * s)
                close()
            }
            drawPath(p, tint, style = stroke(tint, 1.8f * s))
            line(tint, s, 6f, 10f, 6f, 19f)
            line(tint, s, 18f, 10f, 18f, 19f)
            line(tint, s, 6f, 19f, 18f, 19f)
            line(tint, s, 10f, 19f, 10f, 14f)
            line(tint, s, 10f, 14f, 14f, 14f)
            line(tint, s, 14f, 14f, 14f, 19f)
        }
    }
}

@Composable
fun SpeakerGlyph(tint: Color = TextSecondary, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        glyph(tint) { s ->
            val p = Path().apply {
                moveTo(4f * s, 9f * s)
                lineTo(8f * s, 9f * s)
                lineTo(12.5f * s, 5f * s)
                lineTo(12.5f * s, 19f * s)
                lineTo(8f * s, 15f * s)
                lineTo(4f * s, 15f * s)
                close()
            }
            drawPath(p, tint, style = stroke(tint, 1.8f * s))
            drawArc(
                color = tint,
                startAngle = -48f,
                sweepAngle = 96f,
                useCenter = false,
                topLeft = Offset(8.5f * s, 8.4f * s),
                size = Size(7.2f * s, 7.2f * s),
                style = stroke(tint, 1.8f * s),
            )
            drawArc(
                color = tint,
                startAngle = -46f,
                sweepAngle = 92f,
                useCenter = false,
                topLeft = Offset(8.2f * s, 5.4f * s),
                size = Size(13.2f * s, 13.2f * s),
                style = stroke(tint, 1.8f * s),
            )
        }
    }
}

@Composable
fun ShieldGlyph(
    tint: Color = TextSecondary,
    filled: Boolean = false,
    check: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        glyph(tint) { s ->
            val p = Path().apply {
                moveTo(12f * s, 3f * s)
                lineTo(19f * s, 6f * s)
                lineTo(19f * s, 11.5f * s)
                cubicTo(19f * s, 16.2f * s, 16f * s, 19.5f * s, 12f * s, 21f * s)
                cubicTo(8f * s, 19.5f * s, 5f * s, 16.2f * s, 5f * s, 11.5f * s)
                lineTo(5f * s, 6f * s)
                close()
            }
            if (filled) drawPath(p, tint)
            drawPath(p, tint, style = stroke(tint, 1.9f * s))
            if (check) {
                val c = if (filled) Color.White else tint
                line(c, s, 8.8f, 11.8f, 11f, 14.2f, w = 2.1f)
                line(c, s, 11f, 14.2f, 15.4f, 9.4f, w = 2.1f)
            }
        }
    }
}

@Composable
fun PeopleGlyph(tint: Color = TextSecondary, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        glyph(tint) { s ->
            drawCircle(tint, radius = 3f * s, center = Offset(9f * s, 8f * s), style = stroke(tint, 1.8f * s))
            val p = Path().apply {
                moveTo(3.5f * s, 19f * s)
                cubicTo(3.5f * s, 15.8f * s, 6f * s, 14f * s, 9f * s, 14f * s)
                cubicTo(12f * s, 14f * s, 14.5f * s, 15.8f * s, 14.5f * s, 19f * s)
            }
            drawPath(p, tint, style = stroke(tint, 1.8f * s))
            drawCircle(tint, radius = 2.3f * s, center = Offset(17.2f * s, 9.2f * s), style = stroke(tint, 1.8f * s))
            val p2 = Path().apply {
                moveTo(16f * s, 14.4f * s)
                cubicTo(18.6f * s, 14.1f * s, 20.5f * s, 15.8f * s, 20.5f * s, 19f * s)
            }
            drawPath(p2, tint, style = stroke(tint, 1.8f * s))
        }
    }
}

@Composable
fun RequestsGlyph(tint: Color = TextSecondary, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        glyph(tint) { s ->
            roundRect(tint, s, 5f, 3.5f, 14f, 17f, 2.6f, filled = false)
            line(tint, s, 8.6f, 8.4f, 15.4f, 8.4f, w = 1.7f)
            line(tint, s, 8.6f, 12f, 15.4f, 12f, w = 1.7f)
            line(tint, s, 8.6f, 15.6f, 12.8f, 15.6f, w = 1.7f)
        }
    }
}

@Composable
fun MicGlyph(tint: Color = TextSecondary, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        glyph(tint) { s ->
            roundRect(tint, s, 9f, 3f, 6f, 10f, 3f, filled = false)
            val p = Path().apply {
                moveTo(5.5f * s, 11f * s)
                cubicTo(5.5f * s, 15f * s, 8.4f * s, 18f * s, 12f * s, 18f * s)
                cubicTo(15.6f * s, 18f * s, 18.5f * s, 15f * s, 18.5f * s, 11f * s)
            }
            drawPath(p, tint, style = stroke(tint, 1.8f * s))
            line(tint, s, 12f, 18f, 12f, 21f)
            line(tint, s, 8.5f, 21f, 15.5f, 21f)
        }
    }
}

@Composable
fun BackspaceGlyph(tint: Color = TextSecondary, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        glyph(tint) { s ->
            val p = Path().apply {
                moveTo(9f * s, 5f * s)
                lineTo(20f * s, 5f * s)
                cubicTo(21.1f * s, 5f * s, 22f * s, 5.9f * s, 22f * s, 7f * s)
                lineTo(22f * s, 17f * s)
                cubicTo(22f * s, 18.1f * s, 21.1f * s, 19f * s, 20f * s, 19f * s)
                lineTo(9f * s, 19f * s)
                lineTo(3f * s, 12f * s)
                close()
            }
            drawPath(p, tint, style = stroke(tint, 1.8f * s))
            line(tint, s, 12f, 9f, 17f, 15f)
            line(tint, s, 17f, 9f, 12f, 15f)
        }
    }
}
