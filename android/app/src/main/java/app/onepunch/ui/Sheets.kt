package app.onepunch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What the inside of a sheet can do: slide away first, then act. */
fun interface SheetScope {
    fun close(then: () -> Unit)
}

/**
 * [tall] fills the screen, for lists that scroll by themselves. Otherwise the
 * sheet is as high as its content and scrolls when it has to.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(
    title: String,
    onClose: () -> Unit,
    tall: Boolean = false,
    footer: (@Composable FlowRowScope.(SheetScope) -> Unit)? = null,
    content: @Composable ColumnScope.(SheetScope) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutines = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val scope = SheetScope { then ->
        // A second tap while it slides away does nothing.
        if (!closing) {
            closing = true
            coroutines.launch { state.hide() }.invokeOnCompletion {
                onClose()
                then()
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = state,
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
        containerColor = Palette.raised,
        contentColor = Palette.chalk,
        scrimColor = Color.Black.copy(alpha = 0.62f),
        dragHandle = null,
    ) {
        CompositionLocalProvider(LocalInSheet provides true, LocalGutter provides 20.dp) {
            Column((if (tall) Modifier.fillMaxHeight(0.92f) else Modifier).imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, top = 10.dp, end = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.h2)
                    IconButton(Glyph.CLOSE, "Fechar") { scope.close {} }
                }
                Column(
                    Modifier
                        .weight(1f, fill = tall)
                        .then(if (tall) Modifier else Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp))
                        .padding(horizontal = 20.dp),
                ) { content(scope) }
                if (footer != null) Actions(Modifier.topLine().padding(horizontal = 20.dp, vertical = 12.dp)) { footer(scope) }
            }
        }
    }
}

class Action(val glyph: Glyph, val label: String, val detail: String? = null, val onSelect: () -> Unit)

/** A list of actions. Each one closes the menu before it runs. */
@Composable
fun Menu(title: String, onClose: () -> Unit, actions: List<Action>) = Sheet(title, onClose) { sheet ->
    actions.forEachIndexed { i, action ->
        Row(
            (if (i > 0) Modifier.topLine() else Modifier)
                .bleed()
                .clickable(role = Role.Button) { sheet.close(action.onSelect) }
                .heightIn(min = 60.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(action.glyph)
            Column(Modifier.weight(1f)) {
                Text(action.label, style = Type.strong)
                if (action.detail != null) Text(action.detail, style = Type.small, color = Palette.muted)
            }
        }
    }
}

@Composable
fun Confirm(title: String, text: String, action: String, onClose: () -> Unit, cancel: String = "Voltar", onConfirm: () -> Unit) = Sheet(
    title = title,
    onClose = onClose,
    footer = { sheet ->
        Button(cancel, Modifier.weight(1f)) { sheet.close {} }
        Button(action, Modifier.weight(1f), kind = Kind.PRIMARY) { sheet.close(onConfirm) }
    },
) { Text(text) }
