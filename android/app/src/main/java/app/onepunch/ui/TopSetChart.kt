package app.onepunch.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.onepunch.domain.Exercise
import app.onepunch.domain.Series
import app.onepunch.domain.SeriesPoint
import app.onepunch.domain.dayLabel
import app.onepunch.domain.formatNumber
import app.onepunch.domain.isAssisted
import app.onepunch.domain.setText
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

private val STEPS = listOf(0.5, 1.0, 2.0, 2.5, 5.0, 10.0, 20.0, 25.0, 50.0, 100.0, 200.0, 500.0)

/** Round values that cover everything, about four of them. */
internal fun ticks(lowest: Double, highest: Double): List<Double> {
    var (low, high) = lowest to highest
    val span = if (high > low) high - low else max(1.0, high * 0.1)
    val step = STEPS.find { span / it <= 3.5 } ?: 1000.0
    // The same value every time: a flat line in the middle.
    if (low == high) {
        low = max(0.0, low - step)
        high += step
    }
    return generateSequence(floor(low / step) * step) { it + step }.takeWhile { it < high + step }.toList()
}

/** One line: the top set of each session. The sessions listed below it hold every value. */
@Composable
fun TopSetChart(series: Series, exercise: Exercise, modifier: Modifier = Modifier) {
    val points = series.points
    var at by remember(points) { mutableStateOf<Int?>(null) }
    fun label(point: SeriesPoint) = "${setText(point.set, exercise.load)}, ${dayLabel(point.workout.endedAt)}"
    val name = when {
        !series.inKg -> "Mais repetições em cada treino"
        isAssisted(exercise.id) -> "Menor ajuda em cada treino"
        else -> "Série mais pesada de cada treino"
    }
    val marks = remember(points) { ticks(points.minOf(SeriesPoint::value), points.maxOf(SeriesPoint::value)) }
    val shown = at ?: points.lastIndex
    val measurer = rememberTextMeasurer()
    val axis = Type.small.digits.copy(color = Palette.muted, fontSize = 14.sp).limited(1.3f)

    Column(modifier.padding(top = 32.dp)) {
        Text(name, color = Palette.muted)
        Text(label(points[shown]), style = Type.h2.digits)
        // Where a session sits across the width, from 0 to 1.
        val first = points.first().workout.endedAt
        val span = (points.last().workout.endedAt - first).coerceAtLeast(1)
        fun along(point: SeriesPoint) = (point.workout.endedAt - first) / span.toFloat()
        Canvas(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .height(202.dp)
                .semantics {
                    contentDescription = name
                    stateDescription = label(points[shown])
                    progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..points.lastIndex.toFloat(), points.size - 2)
                    setProgress { target ->
                        at = target.roundToInt().coerceIn(points.indices)
                        true
                    }
                }
                .pointerInput(points) {
                    val (left, right) = 44.dp.toPx() to size.width - 14.dp.toPx()
                    fun pick(x: Float) {
                        at = points.indices.minBy { abs(left + along(points[it]) * (right - left) - x) }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        pick(down.position.x)
                        // Sideways it follows the finger; up and down the page scrolls.
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                            change.consume()
                            pick(change.position.x)
                        }
                        if (drag != null) horizontalDrag(drag.id) {
                            it.consume()
                            pick(it.position.x)
                        }
                    }
                },
        ) {
            val (left, right) = 44.dp.toPx() to size.width - 14.dp.toPx()
            val (top, bottom) = 14.dp.toPx() to 176.dp.toPx()
            fun x(point: SeriesPoint) = left + along(point) * (right - left)
            fun y(value: Double) = top + (1 - (value - marks.first()) / (marks.last() - marks.first())).toFloat() * (bottom - top)

            for (mark in marks) {
                drawLine(Palette.line, Offset(left, y(mark)), Offset(right, y(mark)), 1.dp.toPx())
                val text = measurer.measure(formatNumber(mark), axis)
                drawText(text, topLeft = Offset(left - 8.dp.toPx() - text.size.width, y(mark) - text.size.height / 2f))
            }
            val from = measurer.measure(dayLabel(points.first().workout.endedAt), axis)
            val to = measurer.measure(dayLabel(points.last().workout.endedAt), axis)
            drawText(from, topLeft = Offset(left, size.height - from.size.height))
            drawText(to, topLeft = Offset(right - to.size.width, size.height - to.size.height))

            if (at != null) drawLine(Palette.steel, Offset(x(points[shown]), top), Offset(x(points[shown]), bottom), 1.dp.toPx())
            val line = Path().apply {
                points.forEachIndexed { i, point -> if (i == 0) moveTo(x(point), y(point.value)) else lineTo(x(point), y(point.value)) }
            }
            drawPath(line, Palette.chalk, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            fun dot(i: Int, radius: Float) {
                val center = Offset(x(points[i]), y(points[i].value))
                drawCircle(Palette.ground, radius + 1.dp.toPx(), center)
                drawCircle(Palette.chalk, radius - 1.dp.toPx(), center)
            }
            if (points.size <= 30) points.indices.forEach { dot(it, 4.dp.toPx()) }
            dot(shown, 5.5.dp.toPx())
        }
    }
}
