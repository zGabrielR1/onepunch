package app.onepunch.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.onepunch.Gym
import app.onepunch.OnepunchApp
import app.onepunch.R
import app.onepunch.domain.Active
import app.onepunch.domain.OpenSet
import app.onepunch.domain.clock
import app.onepunch.ui.screens.ExerciseDetail
import app.onepunch.ui.screens.ExerciseList
import app.onepunch.ui.screens.Finish
import app.onepunch.ui.screens.HistoryList
import app.onepunch.ui.screens.Recovery
import app.onepunch.ui.screens.RoutineDetail
import app.onepunch.ui.screens.RoutineEditor
import app.onepunch.ui.screens.RoutineList
import app.onepunch.ui.screens.SettingsScreen
import app.onepunch.ui.screens.Summary
import app.onepunch.ui.screens.Templates
import app.onepunch.ui.screens.Today
import app.onepunch.ui.screens.WorkoutDetail
import app.onepunch.ui.screens.WorkoutScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

@Composable
fun Root(app: OnepunchApp, toWorkout: MutableStateFlow<Boolean>) = Look {
    val gym by produceState<Gym?>(null) { value = app.gym.await() }
    Box(Modifier.fillMaxSize().background(Palette.ground)) {
        gym?.let { Opened(it, toWorkout) }
    }
}

@Composable
private fun Opened(gym: Gym, toWorkout: MutableStateFlow<Boolean>) {
    val navigator = rememberNavigator()
    val scope = rememberCoroutineScope()
    val app = remember(gym) { AppModel(gym, navigator, scope) }
    LaunchedEffect(app) { withContext(Dispatchers.Main.immediate) { app.follow() } }
    LaunchedEffect(app) { gym.store.syncIfAutomatic() }

    val asked by toWorkout.collectAsState()
    LaunchedEffect(asked) {
        if (!asked) return@LaunchedEffect
        if (app.active != null && navigator.route != Routes.WORKOUT) navigator.reset(Routes.WORKOUT)
        toWorkout.value = false
    }
    CompositionLocalProvider(LocalApp provides app) {
        if (app.state.unreadable.isNotEmpty()) Recovery() else Shell(Modifier.ignoringDoubleTaps(app::scene))
    }
}

private class Tab(val route: String, val glyph: Glyph, val label: String)

private val TABS = listOf(
    Tab(Routes.TODAY, Glyph.TODAY, "Hoje"),
    Tab(Routes.ROUTINES, Glyph.ROUTINES, "Rotinas"),
    Tab(Routes.HISTORY, Glyph.HISTORY, "Histórico"),
    Tab(Routes.EXERCISES, Glyph.EXERCISES, "Exercícios"),
)
private val SETTINGS = Tab(Routes.SETTINGS, Glyph.SETTINGS, "Ajustes")
private val WIDE = 840.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Shell(modifier: Modifier) = BoxWithConstraints(modifier.fillMaxSize()) {
    val app = LocalApp.current
    val route = app.navigator.route
    val wide = maxWidth >= WIDE
    val section = "/" + route.drop(1).substringBefore('/')
    // Focused work gets the whole screen; Back leads out of it.
    val focused = section == Routes.WORKOUT || route == Routes.EDITOR
    BackHandler(app.navigator.canGoBack) { app.navigator.back() }

    CompositionLocalProvider(LocalWide provides wide, LocalGutter provides if (wide) 48.dp else if (maxWidth < 360.dp) 16.dp else 20.dp) {
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            if (wide) Rail(section)
            Column(Modifier.weight(1f).imePadding()) {
                if (app.state.unsaved) Unsaved() else Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                Screens(Modifier.weight(1f).fillMaxWidth())
                NoticeBar()
                val active = app.active
                val tabs = !wide && !focused
                when {
                    // The keyboard needs the room.
                    WindowInsets.isImeVisible -> Unit
                    active != null && route == Routes.WORKOUT -> RestBar(active)
                    active != null && section != Routes.WORKOUT -> WorkoutBar(active, last = !tabs)
                    !tabs -> Spacer(Modifier.navigationBarsPadding())
                }
                if (tabs && !WindowInsets.isImeVisible) Tabs(section)
            }
        }
    }
}

@Composable
private fun Screens(modifier: Modifier) {
    val navigator = LocalApp.current.navigator
    val holder = rememberSaveableStateHolder()
    val places = navigator.stack.mapIndexed { i, route -> "$i $route" }
    // Scroll positions live as long as their place in the stack.
    var known by remember { mutableStateOf(places) }
    LaunchedEffect(places) {
        (known - places.toSet()).forEach(holder::removeState)
        known = places
    }
    AnimatedContent(
        targetState = places.last(),
        modifier = modifier,
        transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(70)) },
        label = "screen",
    ) { place ->
        holder.SaveableStateProvider(place) { Screen(place.substringAfter(' ')) }
    }
}

@Composable
private fun Screen(route: String) {
    val id = route.substringAfterLast('/')
    when {
        route == Routes.TODAY -> Today()
        route == Routes.WORKOUT -> WorkoutScreen()
        route == Routes.FINISH -> Finish()
        route.startsWith(Routes.summary("")) -> Summary(id)
        route == Routes.ROUTINES -> RoutineList()
        route == Routes.EXAMPLES -> Templates()
        route == Routes.EDITOR -> RoutineEditor()
        route.startsWith(Routes.routine("")) -> RoutineDetail(id)
        route == Routes.HISTORY -> HistoryList()
        route.startsWith(Routes.workout("")) -> WorkoutDetail(id)
        route == Routes.EXERCISES -> ExerciseList()
        route.startsWith(Routes.exercise("")) -> ExerciseDetail(id)
        route == Routes.SETTINGS -> SettingsScreen()
    }
}

// ---- Around the screen

@Composable
private fun Unsaved() = Row(
    Modifier
        .fillMaxWidth()
        .background(Palette.chalk)
        .windowInsetsPadding(WindowInsets.statusBars)
        .padding(horizontal = LocalGutter.current, vertical = 14.dp)
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Icon(Glyph.ALERT, tint = Palette.ink)
    Text(
        "As últimas mudanças ainda não foram salvas neste aparelho. Libere espaço e continue; o app tenta de novo a cada mudança.",
        style = Type.strong,
        color = Palette.ink,
    )
}

@Composable
private fun Rail(section: String) {
    val navigator = LocalApp.current.navigator
    @Composable
    fun item(tab: Tab) {
        val here = tab.route == section
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(RADIUS))
                .background(if (here) Palette.current else Palette.ground)
                .selectable(here, role = Role.Tab) { navigator.reset(tab.route) }
                .heightIn(min = TAP)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val color = if (here) Palette.chalk else Palette.muted
            Icon(tab.glyph, size = 24.dp, tint = color)
            Text(tab.label, style = Type.strong, color = color)
        }
    }
    Column(
        Modifier
            .width(236.dp)
            .fillMaxHeight()
            .rightLine()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            .padding(horizontal = 12.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(stringResource(R.string.app_name), Modifier.padding(start = 12.dp, bottom = 16.dp), style = Type.brand)
        TABS.forEach { item(it) }
        Spacer(Modifier.weight(1f))
        item(SETTINGS)
    }
}

@Composable
private fun Tabs(section: String) {
    val navigator = LocalApp.current.navigator
    Row(Modifier.fillMaxWidth().background(Palette.ground).topLine().navigationBarsPadding().height(IntrinsicSize.Min)) {
        for (tab in TABS) {
            val here = tab.route == section
            val color = if (here) Palette.chalk else Palette.muted
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .selectable(here, role = Role.Tab) { navigator.reset(tab.route) }
                    .drawBehind { if (here) drawRect(Palette.chalk, size = Size(size.width, 3.dp.toPx())) }
                    .heightIn(min = 68.dp)
                    .padding(horizontal = 2.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Icon(tab.glyph, size = 24.dp, tint = color)
                Text(tab.label, style = Type.tab.limited(1.3f), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun NoticeBar() {
    val app = LocalApp.current
    val notice = app.notice ?: return
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(notice) {
        val time = if (notice.undo == null) 6000L else 8000L
        delay(accessibility?.calculateRecommendedTimeoutMillis(time, containsText = true, containsControls = true) ?: time)
        app.dismiss(notice)
    }
    Box(Modifier.fillMaxWidth().background(Palette.ground).padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
        val shape = RoundedCornerShape(RADIUS)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Palette.current)
                .outline(Palette.steel, shape)
                .padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(notice.text, Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
            notice.undo?.let { undo ->
                Button("Desfazer", kind = Kind.TEXT, onClick = {
                    app.dismiss(notice)
                    undo()
                })
            }
            IconButton(Glyph.CLOSE, "Fechar aviso") { app.dismiss(notice) }
        }
    }
}

@Composable
private fun RestBar(active: Active) {
    val store = LocalApp.current.store
    val left = restLeft(active.restUntil) ?: return Spacer(Modifier.navigationBarsPadding())
    val total = active.restTotal ?: 0
    CompositionLocalProvider(LocalContentColor provides Palette.ink) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Palette.chalk)
                .drawBehind { if (total > 0) drawRect(Palette.steel, size = Size(size.width * (left / total.toFloat()).coerceAtMost(1f), 5.dp.toPx())) }
                .navigationBarsPadding()
                .padding(start = LocalGutter.current, top = 12.dp, end = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(Modifier.weight(1f)) {
                val label = if (left > 0) "Descanso" else "Descanso terminado"
                Text(label, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.small)
                Text(clock(left.toLong()), style = Type.clock.limited(1.3f), maxLines = 1)
            }
            RestButton("−15", "Tirar 15 segundos", enabled = left > 0) { store.adjustRest(-15) }
            RestButton("+15", "Somar 15 segundos") { store.adjustRest(15) }
            RestButton(if (left > 0) "Pular" else "Fechar") { store.stopRest() }
        }
    }
}

@Composable
private fun RestButton(text: String, description: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(RADIUS)
    Box(
        Modifier
            .clip(shape)
            .outline(Palette.ink.copy(alpha = 0.4f), shape)
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .describe(description)
            .heightIn(min = TAP)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.button.limited(1.3f), color = Palette.ink.copy(alpha = if (enabled) 1f else 0.4f), maxLines = 1)
    }
}

/** The way back to a workout from anywhere in the app. */
@Composable
private fun WorkoutBar(active: Active, last: Boolean) {
    val navigator = LocalApp.current.navigator
    CompositionLocalProvider(LocalContentColor provides Palette.ink) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Palette.chalk)
                .clickable(role = Role.Button) { navigator.reset(Routes.WORKOUT) }
                .then(if (last) Modifier.navigationBarsPadding() else Modifier)
                .heightIn(min = 62.dp)
                .padding(start = LocalGutter.current, top = 8.dp, end = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(active.title, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val left = restLeft(active.restUntil) ?: 0
                val detail =
                    if (left > 0) "Descanso ${clock(left.toLong())}"
                    else "${elapsed(active.startedAt)} · ${active.sets.count(OpenSet::done)} de ${active.sets.size} séries"
                Text(detail, style = Type.small.digits, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("Continuar", style = Type.button)
            Icon(Glyph.FORWARD, size = 20.dp)
        }
    }
}
