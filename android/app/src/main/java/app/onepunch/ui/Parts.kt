package app.onepunch.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max

val RADIUS = 8.dp
val TAP = 48.dp
/** The empty edge around the drawing of an [IconButton], and around a TEXT [Button]. */
val EDGE = 13.dp
val TEXT_EDGE = 10.dp
private val READABLE = 700.dp
private val LINE = 1.dp

/** Space at both sides of a page. */
val LocalGutter = staticCompositionLocalOf { 20.dp }

/** Tablets have the sections at the side instead of at the bottom. */
val LocalWide = staticCompositionLocalOf { false }

/** Quiet buttons need a lighter ground on a raised one. */
val LocalInSheet = staticCompositionLocalOf { false }

// ---- Modifiers

fun Modifier.topLine(color: Color = Palette.line) = drawBehind { drawRect(color, size = Size(size.width, LINE.toPx())) }
fun Modifier.bottomLine(color: Color = Palette.line) =
    drawBehind { drawRect(color, Offset(0f, size.height - LINE.toPx()), Size(size.width, LINE.toPx())) }
fun Modifier.rightLine(color: Color = Palette.line) =
    drawBehind { drawRect(color, Offset(size.width - LINE.toPx(), 0f), Size(LINE.toPx(), size.height)) }
fun Modifier.outline(color: Color = Palette.line, shape: Shape = RoundedCornerShape(RADIUS)) = border(LINE, color, shape)
fun Modifier.describe(text: String?) = if (text == null) this else semantics { contentDescription = text }

/** Lets a highlight reach past the text, while the text stays in line with the page. */
fun Modifier.bleed(by: Dp = 12.dp) = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val width = constraints.maxWidth + 2 * extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/** Moves the empty edge of a button into the margin, so its drawing lines up with the page. */
fun Modifier.outdent(start: Dp = 0.dp, end: Dp = 0.dp) = layout { measurable, constraints ->
    val before = start.roundToPx()
    val placeable = measurable.measure(constraints)
    layout((placeable.width - before - end.roundToPx()).coerceAtLeast(0), placeable.height) { placeable.place(-before, 0) }
}

/** For places that cannot grow: follows the user's font size only up to [max]. */
@Composable
fun TextStyle.limited(max: Float): TextStyle {
    val scale = LocalDensity.current.fontScale
    return if (scale <= max) this else copy(fontSize = fontSize * (max / scale))
}

// ---- Pages

@Composable
private fun Footer(content: @Composable FlowRowScope.() -> Unit) = Box(
    Modifier.fillMaxWidth().background(Palette.ground).topLine().padding(horizontal = LocalGutter.current, vertical = 12.dp),
) { Actions(Modifier.widthIn(max = READABLE), content) }

/** [footer] keeps the way out of a long page in reach. */
@Composable
fun Page(title: String, footer: (@Composable FlowRowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            val gutter = LocalGutter.current
            Column(Modifier.padding(start = gutter, end = gutter, bottom = 40.dp).widthIn(max = READABLE).fillMaxWidth(), content = content)
        }
        if (footer != null) Footer(footer)
    }

/** For lists that can be long. */
@Composable
fun ListPage(title: String, state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        val gutter = LocalGutter.current
        // The padding keeps the lines short, so the empty side of a tablet scrolls too.
        val end = max(gutter, maxWidth - READABLE - gutter)
        LazyColumn(state = state, contentPadding = PaddingValues(start = gutter, end = end, bottom = 40.dp), content = content)
    }

/**
 * The title, with buttons at its sides. When its longest word does not fit between
 * them, as with very large text, the title gets the whole width below them.
 */
@Composable
fun Header(
    title: String,
    detail: String? = null,
    back: Boolean = false,
    style: TextStyle = Type.h1,
    maxLines: Int = Int.MAX_VALUE,
    live: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val navigator = LocalApp.current.navigator
    Layout(
        listOf(
            { Box { if (back) IconButton(Glyph.BACK, "Voltar", Modifier.outdent(start = EDGE), onClick = navigator::back) } },
            {
                Column {
                    Text(title, Modifier.semantics { heading() }, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
                    if (detail != null) Text(detail, Modifier.padding(top = 3.dp), color = Palette.muted)
                    live?.invoke()
                }
            },
            { Row(verticalAlignment = Alignment.CenterVertically, content = actions) },
        ),
        Modifier.fillMaxWidth().padding(top = if (LocalWide.current) 32.dp else 14.dp, bottom = 14.dp),
    ) { (starts, titles, ends), constraints ->
        val whole = constraints.maxWidth
        val free = Constraints(maxWidth = whole)
        val start = starts.single().measure(free)
        val end = ends.single().measure(free)
        val gap = 4.dp.roundToPx()
        val from = if (start.width > 0) start.width + gap else 0
        val room = whole - from - (if (end.width > 0) end.width + gap else 0)
        val words = titles.single()
        val below = room < whole && words.minIntrinsicWidth(Constraints.Infinity) > room
        val text = words.measure(Constraints(maxWidth = if (below) whole else room))
        val bar = maxOf(start.height, end.height)
        val height = if (below) bar + gap + text.height else maxOf(bar, text.height)
        layout(whole, height) {
            fun middle(of: Placeable) = ((if (below) bar else height) - of.height) / 2
            start.placeRelative(0, middle(start))
            text.placeRelative(if (below) 0 else from, if (below) bar + gap else middle(text))
            end.placeRelative(whole - end.width, middle(end))
        }
    }
}

@Composable
fun Section(title: String, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(top = 32.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.h2)
            action?.invoke()
        }
        content()
    }

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = Palette.muted)

@Composable
fun Empty(title: String, text: String, content: @Composable ColumnScope.() -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(vertical = 32.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    Text(title, Modifier.semantics { heading() }, style = Type.h2)
    Hint(text)
    content()
}

/** Never told by colour alone: an icon and words. */
@Composable
fun Problem(text: String, modifier: Modifier = Modifier, urgent: Boolean = false) = Row(
    modifier.semantics(mergeDescendants = true) { if (urgent) liveRegion = LiveRegionMode.Assertive },
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Icon(Glyph.ALERT, Modifier.padding(top = 2.dp), size = 20.dp)
    Text(text, style = Type.strong)
}

@Composable
fun RecordNote(text: String, modifier: Modifier = Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(Glyph.RECORD, Modifier.padding(top = 1.dp), size = 18.dp)
    Text(text, style = Type.smallStrong)
}

/** A box for something that waits on the user. */
@Composable
fun Callout(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(RADIUS))
        .background(Palette.raised)
        .outline()
        .padding(horizontal = 16.dp, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    content = content,
)

/** Label and figure pairs: how long, how many, how much. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Facts(vararg items: Pair<String, String>, lines: Boolean = true) = FlowRow(
    Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp).then(if (lines) Modifier.topLine().bottomLine() else Modifier).padding(vertical = 14.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    for ((label, value) in items) Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = Type.fact)
        Text(label, color = Palette.muted)
    }
}

// ---- Actions

enum class Kind { PRIMARY, QUIET, TEXT }

/** One PRIMARY per screen at most. */
@Composable
fun Button(
    text: String,
    modifier: Modifier = Modifier,
    kind: Kind = Kind.QUIET,
    icon: Glyph? = null,
    enabled: Boolean = true,
    large: Boolean = false,
    description: String? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(RADIUS)
    val ground = when {
        kind == Kind.PRIMARY -> Palette.chalk
        kind == Kind.TEXT -> Color.Transparent
        LocalInSheet.current -> Palette.current
        else -> Palette.raised
    }
    CompositionLocalProvider(LocalContentColor provides if (kind == Kind.PRIMARY) Palette.ink else LocalContentColor.current) {
        Row(
            modifier
                .alpha(if (enabled) 1f else 0.45f)
                .clip(shape)
                .background(ground)
                .then(if (kind == Kind.QUIET) Modifier.outline(shape = shape) else Modifier)
                .clickable(enabled, role = Role.Button, onClick = onClick)
                .describe(description)
                .heightIn(min = if (large) 58.dp else TAP)
                .padding(horizontal = if (kind == Kind.TEXT) TEXT_EDGE else 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, size = 20.dp)
            Text(text, style = if (large) Type.action else Type.button, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun IconButton(glyph: Glyph, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Box(
    modifier
        .alpha(if (enabled) 1f else 0.3f)
        .clip(RoundedCornerShape(RADIUS))
        .clickable(enabled, role = Role.Button, onClick = onClick)
        .describe(label)
        .size(TAP),
    contentAlignment = Alignment.Center,
) { Icon(glyph) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Actions(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) = FlowRow(
    modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
    content = content,
)

// ---- Lists

/** One line of a list. Lines sit between rows, so only the [last] one closes the list. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    last: Boolean = false,
    icon: Glyph? = null,
    detailStyle: TextStyle = Type.small,
    onClick: (() -> Unit)? = null,
    more: (@Composable ColumnScope.() -> Unit)? = null,
    end: (@Composable RowScope.() -> Unit)? = null,
) = Box(Modifier.topLine().then(if (last) Modifier.bottomLine() else Modifier)) {
    Row(
        Modifier
            .bleed()
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .then(modifier)
            .heightIn(min = 62.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (title.isNotEmpty()) Text(title, style = Type.strong)
            if (!detail.isNullOrEmpty()) Text(detail, style = detailStyle, color = Palette.muted)
            more?.invoke(this)
        }
        end?.invoke(this)
    }
}

/** A line that opens to show more below it. */
@Composable
fun Expandable(title: String, detail: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "arrow")
    Column(Modifier.bottomLine()) {
        Row(
            Modifier
                .bleed()
                .clickable(role = Role.Button) { open = !open }
                .semantics { stateDescription = if (open) "aberto" else "fechado" }
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.strong)
                if (!detail.isNullOrEmpty()) Text(detail, style = Type.small, color = Palette.muted)
            }
            Icon(Glyph.DOWN, Modifier.rotate(turn), tint = Palette.muted)
        }
        AnimatedVisibility(open) { Column(Modifier.padding(bottom = 18.dp), content = content) }
    }
}

/** As many equal columns as fit. [min] is for text of the normal size and grows with it. */
@Composable
fun Grid(count: Int, min: Dp, modifier: Modifier = Modifier, gap: Dp = 8.dp, rowGap: Dp = gap, cell: @Composable (Int) -> Unit) =
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = ((maxWidth + gap) / (min * LocalDensity.current.fontScale + gap)).toInt().coerceIn(1, count.coerceAtLeast(1))
        Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
            for (start in 0 until count step columns) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (i in start until start + columns) Box(Modifier.weight(1f)) { if (i < count) cell(i) }
            }
        }
    }

// ---- Choices

/** One of a few options, all in view. */
@Composable
fun Choice(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(RADIUS)
    CompositionLocalProvider(LocalContentColor provides if (on) Palette.ink else Palette.chalk) {
        Box(
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (on) Palette.chalk else Color.Transparent)
                .outline(if (on) Palette.chalk else Palette.line, shape)
                .toggleable(on, role = Role.RadioButton) { onClick() }
                .heightIn(min = TAP)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) { Text(text, style = Type.button, textAlign = TextAlign.Center) }
    }
}

@Composable
fun Toggle(label: String, on: Boolean, modifier: Modifier = Modifier, detail: String? = null, onChange: (Boolean) -> Unit) = Row(
    modifier
        .topLine()
        .bleed()
        .toggleable(on, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 60.dp)
        .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(20.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(label, style = Type.strong)
        if (detail != null) Text(detail, style = Type.small, color = Palette.muted)
    }
    val at by animateFloatAsState(if (on) 1f else 0f, label = "switch")
    Box(
        Modifier.size(52.dp, 30.dp).drawBehind {
            val edge = if (on) Palette.chalk else Palette.steel
            val round = CornerRadius(size.height / 2)
            if (on) drawRoundRect(edge, cornerRadius = round)
            else drawRoundRect(edge, Offset(1.dp.toPx(), 1.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()), round, Stroke(2.dp.toPx()))
            drawCircle(if (on) Palette.ink else Palette.steel, 9.dp.toPx(), Offset(15.dp.toPx() + at * 22.dp.toPx(), size.height / 2))
        },
    )
}

/** The mark itself. What it belongs to says whether it is on. */
@Composable
fun CheckBox(on: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .size(28.dp)
            .clip(shape)
            .background(if (on) Palette.chalk else Color.Transparent)
            .border(2.dp, if (on) Palette.chalk else Palette.steel, shape),
        contentAlignment = Alignment.Center,
    ) { if (on) Icon(Glyph.CHECK, size = 20.dp, tint = Palette.ink) }
}
