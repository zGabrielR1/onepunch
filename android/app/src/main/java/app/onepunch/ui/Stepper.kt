package app.onepunch.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.delay

/** One figure that can be typed, or stepped with big buttons between sets. */
@Composable
fun Stepper(
    label: String,
    unit: String,
    value: String,
    less: String,
    more: String,
    focus: FocusRequester,
    decimal: Boolean,
    action: ImeAction,
    onAction: () -> Unit,
    onStep: (direction: Int) -> Unit,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().background(if (focused) Palette.current else Palette.ground)) {
            // As large as the space allows, whatever the font size of the phone is.
            val size = if (value.length > 5) min(54.dp, maxWidth * 0.3f) else min(76.dp, maxWidth * 0.42f)
            val style = Type.figure.copy(fontSize = with(LocalDensity.current) { size.toSp() }, textAlign = TextAlign.Center)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                NumberField(
                    value = value,
                    label = label,
                    style = style,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    decimal = decimal,
                    action = action,
                    onAction = onAction,
                    interactions = interactions,
                    frame = { field ->
                        Box(Modifier.heightIn(min = 88.dp).padding(start = 4.dp, top = 12.dp, end = 4.dp), contentAlignment = Alignment.Center) {
                            if (value.isEmpty()) Text("–", Modifier.fillMaxWidth().clearAndSetSemantics {}, style = style, color = Palette.steel)
                            field()
                        }
                    },
                    onChange = onChange,
                )
                Text(unit, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp).clearAndSetSemantics {}, color = Palette.muted, textAlign = TextAlign.Center)
            }
        }
        Row(Modifier.topLine()) {
            StepButton(Glyph.MINUS, less, Modifier.weight(1f).rightLine()) { onStep(-1) }
            StepButton(Glyph.PLUS, more, Modifier.weight(1f)) { onStep(1) }
        }
    }
}

/** One step per tap; holding keeps going. A scroll that starts here changes nothing. */
@Composable
private fun StepButton(glyph: Glyph, label: String, modifier: Modifier, onStep: () -> Unit) {
    val latest by rememberUpdatedState(onStep)
    val haptics = LocalHapticFeedback.current
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    var held by remember { mutableStateOf(false) }
    fun step() {
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        latest()
    }
    LaunchedEffect(pressed) {
        // Letting go also counts as a tap. That one arrives before this starts over.
        held = false
        if (!pressed) return@LaunchedEffect
        delay(450)
        held = true
        while (true) {
            step()
            delay(90)
        }
    }
    Box(
        Modifier
            .background(Palette.raised)
            .then(modifier)
            .clickable(interactions, LocalIndication.current, role = Role.Button) { if (!held) step() }
            .describe(label)
            .heightIn(min = 54.dp),
        contentAlignment = Alignment.Center,
    ) { Icon(glyph) }
}
