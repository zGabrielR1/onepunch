package app.onepunch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val FRAME = RoundedCornerShape(RADIUS)

/** Label above, help or a problem below. Screen readers get all of it from the field itself. */
@Composable
private fun Labelled(label: String, hint: String?, problem: String?, modifier: Modifier, field: @Composable () -> Unit) =
    Column(modifier.padding(top = 18.dp)) {
        Text(label, Modifier.padding(bottom = 6.dp).clearAndSetSemantics {}, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        field()
        when {
            problem != null -> Problem(problem, Modifier.padding(top = 6.dp), urgent = true)
            hint != null -> Hint(hint, Modifier.padding(top = 6.dp))
        }
    }

private fun Modifier.named(label: String, hint: String?, problem: String?) = semantics {
    contentDescription = if (hint == null) label else "$label. $hint"
    if (problem != null) error(problem)
}

@Composable
private fun Modifier.framed(focused: Boolean) =
    clip(FRAME).background(Palette.ground).outline(if (focused) Palette.chalk else Palette.steel, FRAME)

@Composable
fun TextField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    problem: String? = null,
    max: Int = Int.MAX_VALUE,
    lines: Int = 1,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    Labelled(label, hint, problem, modifier) {
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(max)) },
            modifier = Modifier.fillMaxWidth().named(label, hint, problem).framed(focused),
            textStyle = Type.body.copy(color = Palette.chalk),
            cursorBrush = SolidColor(Palette.chalk),
            singleLine = lines == 1,
            minLines = lines,
            maxLines = if (lines == 1) 1 else 8,
            interactionSource = interactions,
            keyboardOptions = KeyboardOptions(
                capitalization = if (keyboard == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
                keyboardType = keyboard,
                imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default,
            ),
            decorationBox = { Box(Modifier.heightIn(min = TAP).padding(horizontal = 12.dp, vertical = 11.dp)) { it() } },
        )
    }
}

/** Everything is selected on focus, so typing replaces the number that is there. */
@Composable
fun NumberField(
    value: String,
    label: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    decimal: Boolean = false,
    action: ImeAction = ImeAction.Done,
    onAction: (() -> Unit)? = null,
    interactions: MutableInteractionSource = remember { MutableInteractionSource() },
    frame: @Composable (field: @Composable () -> Unit) -> Unit,
    onChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val focused by interactions.collectIsFocusedAsState()
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    // The number can also change from outside, by a button or by the next set.
    val shown = if (field.text == value) field else TextFieldValue(value, TextRange(value.length)).also { field = it }
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        // After the tap that gave the focus has placed its own cursor.
        withFrameMillis {}
        field = field.copy(selection = TextRange(0, field.text.length))
    }
    BasicTextField(
        value = shown,
        onValueChange = {
            val changed = it.text != field.text
            field = it
            if (changed) onChange(it.text)
        },
        modifier = modifier.semantics { contentDescription = label },
        textStyle = style.copy(color = Palette.chalk),
        cursorBrush = SolidColor(Palette.chalk),
        singleLine = true,
        interactionSource = interactions,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = action),
        keyboardActions = KeyboardActions { if (onAction == null) focus.clearFocus() else onAction() },
        decorationBox = { frame(it) },
    )
}

/** A small number in a form. */
@Composable
fun CountField(label: String, value: String, modifier: Modifier = Modifier, decimal: Boolean = false, problem: String? = null, onChange: (String) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    Labelled(label, null, problem, modifier) {
        NumberField(
            value = value,
            label = label,
            style = Type.body.digits,
            modifier = Modifier.fillMaxWidth().semantics { if (problem != null) error(problem) }.framed(focused),
            decimal = decimal,
            interactions = interactions,
            frame = { Box(Modifier.heightIn(min = TAP).padding(horizontal = 12.dp, vertical = 11.dp)) { it() } },
            onChange = onChange,
        )
    }
}

/** One of many options. [text] of null is what shows while nothing is chosen. */
@Composable
fun <T> Select(
    label: String,
    value: T?,
    options: List<T>,
    modifier: Modifier = Modifier,
    empty: String = "Escolha",
    clearable: Boolean = false,
    showLabel: Boolean = true,
    hint: String? = null,
    text: (T) -> String = { it.toString() },
    onChange: (T?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val shown = value?.let(text)
    val field = @Composable {
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .framed(open)
                    .clickable(role = Role.DropdownList) { open = true }
                    .clearAndSetSemantics {
                        contentDescription = if (hint == null) label else "$label. $hint"
                        stateDescription = shown ?: empty
                    }
                    .heightIn(min = TAP)
                    .padding(start = 12.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(shown ?: empty, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Glyph.DOWN, size = 18.dp, tint = Palette.muted)
            }
            DropdownMenu(open, { open = false }, containerColor = Palette.current, shape = FRAME) {
                @Composable
                fun item(option: T?, name: String) = DropdownMenuItem(
                    text = { Text(name, style = if (option == value) Type.strong else Type.body) },
                    trailingIcon = if (option == value) ({ Icon(Glyph.CHECK, size = 20.dp) }) else null,
                    onClick = {
                        open = false
                        onChange(option)
                    },
                )
                if (clearable) item(null, empty)
                options.forEach { item(it, text(it)) }
            }
        }
    }
    if (showLabel) Labelled(label, hint, null, modifier) { field() } else Box(modifier) { field() }
}

@Composable
fun SearchField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val focus = LocalFocusManager.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label }.framed(focused),
        textStyle = Type.body.copy(color = Palette.chalk),
        cursorBrush = SolidColor(Palette.chalk),
        singleLine = true,
        interactionSource = interactions,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { focus.clearFocus() },
        decorationBox = { input ->
            Row(
                Modifier.heightIn(min = TAP).padding(start = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Icon(Glyph.SEARCH, size = 20.dp, tint = Palette.muted)
                Box(Modifier.weight(1f).padding(vertical = 11.dp)) {
                    if (value.isEmpty()) Text(label, Modifier.clearAndSetSemantics {}, color = Palette.steel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
                if (value.isNotEmpty()) IconButton(Glyph.CLOSE, "Limpar busca") { onChange("") }
            }
        },
    )
}
