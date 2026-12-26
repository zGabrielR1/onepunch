package app.onepunch.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * A double tap must not press what the first tap brought up, such as the button for the
 * next set. A quick second tap in the same place is ignored once [scene] has changed.
 */
fun Modifier.ignoringDoubleTaps(scene: () -> Any?): Modifier = pointerInput(Unit) {
    var time = 0L
    var place = Offset.Zero
    var before: Any? = null
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial)
        val again = down.uptimeMillis - time < viewConfiguration.doubleTapTimeoutMillis &&
            (down.position - place).getDistance() < 24.dp.toPx()
        val ignored = again && scene() != before
        if (ignored) down.consume() else {
            place = down.position
            before = scene()
        }
        while (currentEvent.changes.any { it.pressed }) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (ignored) event.changes.forEach(PointerInputChange::consume)
        }
        if (!ignored) time = currentEvent.changes[0].uptimeMillis
    }
}
