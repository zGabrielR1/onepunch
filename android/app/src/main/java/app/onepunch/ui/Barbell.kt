package app.onepunch.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import app.onepunch.domain.PLATES
import app.onepunch.domain.Plate
import kotlinx.coroutines.delay

private val PLATE = PLATES.associateBy(Plate::kg)
private const val WIDTH = 360f
private const val HEIGHT = 104f
private const val MIDDLE = 52f
private const val COLLAR = 238f
private const val SLEEVE = 112f
private const val GAP = 1.5f
private val EASE = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)

/** A plate on its way in: 1 is still outside, 0 is in place. */
private class Loaded(val plate: Plate, val way: Animatable<Float, *>)

/**
 * The bar as it should look when it is loaded. The text beside it says the same,
 * so the drawing itself is silent for screen readers.
 */
@Composable
fun Barbell(perSide: List<Double>, modifier: Modifier = Modifier, sides: Int = 2, curved: Boolean = false) {
    val plates = perSide.mapIndexed { i, kg ->
        key(i, kg) {
            val way = remember { Animatable(1f) }
            LaunchedEffect(Unit) {
                delay(i * 35L)
                way.animateTo(0f, tween(190, easing = EASE))
            }
            Loaded(PLATE.getValue(kg), way)
        }
    }
    Canvas(modifier.widthIn(max = 460.dp).fillMaxWidth().aspectRatio(WIDTH / HEIGHT)) {
        withTransform({ scale(size.width / WIDTH, size.width / WIDTH, Offset.Zero) }) {
            drawPath(shaft(curved), Palette.steel, style = Stroke(5f, join = StrokeJoin.Round))
            end(plates)
            if (sides == 2) withTransform({ scale(-1f, 1f, Offset(WIDTH / 2, 0f)) }) { end(plates) }
            else drawCircle(Palette.muted, 8f, Offset(WIDTH - COLLAR, MIDDLE))
        }
    }
}

private fun shaft(curved: Boolean) = Path().apply {
    moveTo(WIDTH - COLLAR, MIDDLE)
    if (!curved) return@apply lineTo(COLLAR, MIDDLE)
    relativeLineTo(22f, 0f)
    relativeLineTo(14f, -6f)
    relativeLineTo(16f, 12f)
    relativeLineTo(14f, -6f)
    relativeLineTo(2 * COLLAR - WIDTH - 132f, 0f)
    relativeLineTo(14f, 6f)
    relativeLineTo(16f, -12f)
    relativeLineTo(14f, 6f)
    relativeLineTo(22f, 0f)
}

private fun DrawScope.end(plates: List<Loaded>) {
    fun block(color: Color, x: Float, width: Float, height: Float, round: Float, alpha: Float = 1f) =
        drawRoundRect(color, Offset(x, MIDDLE - height / 2), Size(width, height), CornerRadius(round), alpha = alpha)

    block(Palette.steel, COLLAR, SLEEVE, 9f, 1.5f)
    val length = plates.fold(0f) { sum, it -> sum + it.plate.width + GAP }
    // A very heavy bar gets thinner plates instead of running off the sleeve.
    val thin = if (length == 0f) 1f else minOf(1f, (SLEEVE - 10f) / length)
    var x = COLLAR + 6f
    for (loaded in plates) {
        val away = loaded.way.value as Float
        val (_, color, height, width) = loaded.plate
        block(Color(color), x + 34f * away, width * thin, height.toFloat(), 2.5f, alpha = 1f - away)
        x += (width + GAP) * thin
    }
    block(Palette.muted, COLLAR, 5f, 22f, 1.5f)
}
