package app.onepunch.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.onepunch.OnepunchApp
import app.onepunch.domain.Active
import app.onepunch.domain.DEFAULT_REST
import app.onepunch.domain.DoneSet
import app.onepunch.domain.Field
import app.onepunch.domain.Load
import app.onepunch.domain.MAX_NOTE
import app.onepunch.domain.OpenSet
import app.onepunch.domain.Refusal
import app.onepunch.domain.Spec
import app.onepunch.domain.addExercise
import app.onepunch.domain.addSet
import app.onepunch.domain.barFor
import app.onepunch.domain.bestRecord
import app.onepunch.domain.editSet
import app.onepunch.domain.exerciseSessions
import app.onepunch.domain.focused
import app.onepunch.domain.handsText
import app.onepunch.domain.isAssisted
import app.onepunch.domain.keep
import app.onepunch.domain.moveExercise
import app.onepunch.domain.nextExercise
import app.onepunch.domain.nextPending
import app.onepunch.domain.parseReps
import app.onepunch.domain.parseWeight
import app.onepunch.domain.platesText
import app.onepunch.domain.removeExercise
import app.onepunch.domain.removeSet
import app.onepunch.domain.replaceExercise
import app.onepunch.domain.restChoices
import app.onepunch.domain.restLabel
import app.onepunch.domain.runRest
import app.onepunch.domain.scheme
import app.onepunch.domain.setProblem
import app.onepunch.domain.setText
import app.onepunch.domain.setWarmup
import app.onepunch.domain.setsOf
import app.onepunch.domain.spec
import app.onepunch.domain.stepReps
import app.onepunch.domain.stepWeight
import app.onepunch.domain.toggleSet
import app.onepunch.ui.Action
import app.onepunch.ui.Barbell
import app.onepunch.ui.Button
import app.onepunch.ui.CheckBox
import app.onepunch.ui.Choice
import app.onepunch.ui.Confirm
import app.onepunch.ui.EDGE
import app.onepunch.ui.Empty
import app.onepunch.ui.ExercisePicker
import app.onepunch.ui.Glyph
import app.onepunch.ui.Grid
import app.onepunch.ui.Header
import app.onepunch.ui.Hint
import app.onepunch.ui.Icon
import app.onepunch.ui.IconButton
import app.onepunch.ui.Kind
import app.onepunch.ui.ListRow
import app.onepunch.ui.LocalApp
import app.onepunch.ui.LocalWide
import app.onepunch.ui.Menu
import app.onepunch.ui.Page
import app.onepunch.ui.Palette
import app.onepunch.ui.Problem
import app.onepunch.ui.RADIUS
import app.onepunch.ui.RecordNote
import app.onepunch.ui.Routes
import app.onepunch.ui.Sheet
import app.onepunch.ui.Stepper
import app.onepunch.ui.TEXT_EDGE
import app.onepunch.ui.TextField
import app.onepunch.ui.Type
import app.onepunch.ui.bleed
import app.onepunch.ui.bottomLine
import app.onepunch.ui.digits
import app.onepunch.ui.elapsed
import app.onepunch.ui.outdent
import app.onepunch.ui.outline
import app.onepunch.ui.topLine

private enum class Open { LIST, ADD, REPLACE, EXERCISE, REMOVE, REST, NOTE, WORKOUT, DISCARD, ALERTS }

/** The phone usually lies on a bench between sets, so the screen stays on. */
@Composable
private fun KeepAwake(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * For places that only exist during a workout. A screen that is fading out also
 * gets here, so this only acts while such a place is still the current one.
 */
@Composable
internal fun BackToToday() {
    val navigator = LocalApp.current.navigator
    LaunchedEffect(Unit) { if (navigator.route == Routes.WORKOUT || navigator.route == Routes.FINISH) navigator.reset() }
}

private fun Active.progress(exerciseId: String) = setsOf(exerciseId).let { it.count(OpenSet::done) to it.size }

@Composable
fun WorkoutScreen() {
    val app = LocalApp.current
    val store = app.store
    val active = app.active ?: return BackToToday()
    val workouts = app.workspace.workouts
    var open by remember { mutableStateOf<Open?>(null) }
    val close = { open = null }
    KeepAwake(app.settings.keepAwake)

    val exerciseId = active.focused
    val spec = exerciseId?.let(active::spec)
    val name = exerciseId?.let { app.catalog[it].name }.orEmpty()
    val done = active.sets.count(OpenSet::done)
    fun focus(id: String) = store.edit { it.copy(focus = id) }

    /** Applies a change that can be taken back while its notice is on screen. */
    fun change(message: String, edit: (Active) -> Active) {
        val before = store.state.value.active
        try {
            store.edit(edit)
        } catch (error: Refusal) {
            return app.notify(error.message.orEmpty())
        }
        val after = store.state.value.active
        app.notify(message) {
            if (before != null && store.state.value.active === after) store.edit { before }
            else app.notify("O treino já mudou depois disso. Nada foi desfeito.")
        }
    }

    Page(active.title) {
        Header(
            active.title,
            back = true,
            style = Type.h1.copy(fontSize = 24.sp),
            maxLines = 1,
            live = {
                val time = elapsed(active.startedAt)
                val all = active.sets.size
                Text(
                    keep("$time · $done de $all" + if (LocalWide.current) " séries" else ""),
                    Modifier.semantics { contentDescription = "$time, $done de $all séries" },
                    style = Type.body.digits, color = Palette.muted, maxLines = 1,
                )
            },
        ) {
            Button("Finalizar") { app.navigator.open(Routes.FINISH) }
            IconButton(Glyph.MORE, "Opções do treino", Modifier.outdent(end = EDGE)) { open = Open.WORKOUT }
        }
        if (spec == null) {
            Empty("Este treino ainda não tem exercícios", "Escolha o primeiro. Você pode adicionar outros a qualquer momento.") {
                Button("Adicionar exercício", Modifier.padding(top = 8.dp), kind = Kind.PRIMARY, icon = Glyph.PLUS) { open = Open.ADD }
            }
        } else {
            Strip(active, spec.exerciseId, ::focus) { open = Open.LIST }
            key(spec.exerciseId) {
                Current(
                    active, spec,
                    onOpen = { open = it },
                    onFocus = ::focus,
                    onRemoveSet = { set, label -> change("$label saiu do treino.") { it.removeSet(set.id) } },
                )
            }
        }
    }

    val here = active.exercises.map(Spec::exerciseId)
    when (open) {
        Open.LIST -> Sheet("Exercícios do treino", close, footer = { sheet ->
            Button("Adicionar exercício", Modifier.weight(1f), icon = Glyph.PLUS) { sheet.close { open = Open.ADD } }
        }) { sheet ->
            active.exercises.forEachIndexed { i, other ->
                val (finished, total) = active.progress(other.exerciseId)
                val now = other.exerciseId == exerciseId
                ListRow(
                    app.catalog[other.exerciseId].name,
                    detail = other.scheme(),
                    last = i == active.exercises.lastIndex,
                    modifier = Modifier.background(if (now) Palette.current else Palette.raised),
                    onClick = { sheet.close { focus(other.exerciseId) } },
                ) {
                    if (total > 0 && finished == total) Icon(Glyph.CHECK, Modifier.semantics { contentDescription = "concluído" }, size = 20.dp, tint = Palette.muted)
                    else Text("$finished/$total", style = Type.body.digits, color = Palette.muted)
                }
            }
        }
        Open.ADD -> ExercisePicker("Adicionar ao treino", here, close, multiple = true) { ids ->
            store.edit { session ->
                ids.fold(session) { all, id -> all.addExercise(Spec(id, restSeconds = DEFAULT_REST), workouts) }.copy(focus = ids.first())
            }
        }
        Open.REPLACE -> ExercisePicker("Trocar $name", here, close, near = exerciseId?.let { app.catalog[it] }) { (id) ->
            if (exerciseId != null) change("$name deu lugar a ${app.catalog[id].name}.") { it.replaceExercise(exerciseId, id, workouts) }
        }
        Open.EXERCISE -> if (spec != null) {
            val at = here.indexOf(spec.exerciseId)
            fun remove() = change("$name saiu do treino.") { it.removeExercise(spec.exerciseId) }
            Menu(name, close, listOfNotNull(
                Action(Glyph.REPLACE, "Trocar exercício", "O que já foi concluído continua no treino") { open = Open.REPLACE },
                Action(Glyph.NOTE, if (spec.note.isEmpty()) "Escrever nota" else "Editar nota", "Ajuste do banco, pegada, o que quiser lembrar") { open = Open.NOTE },
                Action(Glyph.TIMER, "Tempo de descanso", restLabel(spec.restSeconds)) { open = Open.REST },
                Action(Glyph.PLAY, "Iniciar descanso agora") { store.edit { it.runRest(spec.restSeconds, System.currentTimeMillis()) } }.takeIf { spec.restSeconds > 0 },
                Action(Glyph.UP, "Fazer antes") { store.edit { it.moveExercise(spec.exerciseId, -1) } }.takeIf { at > 0 },
                Action(Glyph.LOWER, "Fazer depois") { store.edit { it.moveExercise(spec.exerciseId, 1) } }.takeIf { at < here.lastIndex },
                Action(Glyph.HISTORY, "Ver histórico do exercício") { app.navigator.open(Routes.exercise(spec.exerciseId)) },
                Action(Glyph.REMOVE, "Remover do treino") { if (active.progress(spec.exerciseId).first > 0) open = Open.REMOVE else remove() },
            ))
        }
        Open.REMOVE -> Confirm("Remover $name?", "As séries que você já concluiu dele também saem deste treino.", "Remover exercício", close) {
            if (exerciseId != null) change("$name saiu do treino.") { it.removeExercise(exerciseId) }
        }
        Open.REST -> if (spec != null) Sheet("Tempo de descanso", close) { sheet ->
            Hint("Começa sozinho ao concluir uma série" + (if (active.routineId != null) " e fica salvo na rotina" else "") + ".")
            val choices = restChoices(spec.restSeconds)
            Grid(choices.size, 132.dp, Modifier.padding(top = 16.dp)) { i ->
                Choice(restLabel(choices[i]), choices[i] == spec.restSeconds) {
                    app.save { store.editPlan(spec.exerciseId) { it.copy(restSeconds = choices[i]) } }
                    sheet.close {}
                }
            }
        }
        Open.NOTE -> if (spec != null) {
            var note by remember { mutableStateOf(spec.note) }
            Sheet("Nota de $name", close, footer = { sheet ->
                Button("Salvar nota", Modifier.weight(1f), kind = Kind.PRIMARY) {
                    app.save { store.editPlan(spec.exerciseId) { it.copy(note = note.trim()) } }
                    sheet.close {}
                }
            }) {
                val hint = if (active.routineId != null) "Aparece sempre que este exercício vier nesta rotina." else "Vale para este treino."
                TextField("Nota", note, hint = hint, max = MAX_NOTE, lines = 3) { note = it }
            }
        }
        Open.WORKOUT -> Menu(active.title, close, listOf(
            Action(Glyph.PLUS, "Adicionar exercício") { open = Open.ADD },
            Action(Glyph.REMOVE, "Descartar treino") { open = Open.DISCARD },
        ))
        Open.DISCARD -> Confirm(
            "Descartar este treino?",
            when (done) {
                0 -> "Nenhuma série foi concluída ainda. Não dá para desfazer."
                1 -> "A série concluída não vai para o histórico. Não dá para desfazer."
                else -> "As $done séries concluídas não vão para o histórico. Não dá para desfazer."
            },
            "Descartar treino", close, cancel = "Continuar treinando",
        ) { app.attempt("Treino descartado.") { store.discard() } }
        Open.ALERTS -> AskForAlerts(close)
        null -> Unit
    }
}

/** Asked once, at the first rest, when it is clear what the notification is for. */
@Composable
private fun AskForAlerts(onClose: () -> Unit) {
    val store = LocalApp.current.store
    fun answered() {
        store.setSettings { it.copy(alertOffered = true) }
        onClose()
    }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { answered() }
    Sheet("Avisar quando o descanso acabar?", ::answered, footer = { sheet ->
        Button("Agora não", Modifier.weight(1f)) { sheet.close {} }
        Button("Permitir avisos", Modifier.weight(1f), kind = Kind.PRIMARY) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }) {
        Text("Com a tela apagada ou em outro app, uma notificação avisa que está na hora da próxima série. O app não envia mais nada além disso.")
    }
}

/** One segment per exercise: how far the workout has come, and a way to jump. */
@Composable
private fun Strip(active: Active, current: String, onPick: (String) -> Unit, onList: () -> Unit) {
    val catalog = LocalApp.current.catalog
    Row(Modifier.fillMaxWidth().offset(y = (-8).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (spec in active.exercises) {
            val (done, total) = active.progress(spec.exerciseId)
            val here = spec.exerciseId == current
            Box(
                Modifier
                    .weight(1f)
                    .selectable(here, role = Role.Tab) { onPick(spec.exerciseId) }
                    .semantics { contentDescription = "${catalog[spec.exerciseId].name}, $done de $total séries" }
                    .height(44.dp)
                    .drawBehind {
                        val high = (if (here) 12 else 6).dp.toPx()
                        val round = CornerRadius((if (here) 4 else 3).dp.toPx())
                        val start = Offset(0f, (size.height - high) / 2)
                        val whole = Size(size.width, high)
                        drawRoundRect(Palette.line, start, whole, round)
                        if (done > 0) drawRoundRect(Palette.chalk, start, whole.copy(width = size.width * done / total), round)
                        if (here) drawRoundRect(Palette.steel, start, whole, round, Stroke(2.dp.toPx()))
                    },
            )
        }
        IconButton(Glyph.LIST, "Ver todos os exercícios", Modifier.outdent(end = EDGE), onClick = onList)
    }
}

@Composable
private fun Current(
    active: Active,
    spec: Spec,
    onOpen: (Open) -> Unit,
    onFocus: (String) -> Unit,
    onRemoveSet: (OpenSet, label: String) -> Unit,
) {
    val app = LocalApp.current
    val store = app.store
    val exerciseId = spec.exerciseId
    val exercise = app.catalog[exerciseId]
    val workouts = app.workspace.workouts
    val sessions = remember(workouts, exerciseId) { exerciseSessions(workouts, exerciseId) }
    val earlier = remember(sessions) { sessions.flatMap { it.sets } }
    var picked by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var wanted by remember { mutableStateOf<Field?>(null) }
    val weightFocus = remember { FocusRequester() }
    val repsFocus = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val alerts = (LocalContext.current.applicationContext as OnepunchApp).rest

    val sets = active.setsOf(exerciseId)
    val pending = active.nextPending(exerciseId)
    val current = sets.find { it.id == picked } ?: pending
    val next = active.nextExercise(exerciseId)
    val last = sessions.firstOrNull()

    // Working sets are counted. Warm-ups only need a number when there are several.
    val labels = HashMap<String, String>()
    val before = HashMap<String, DoneSet?>()
    for (warmup in listOf(true, false)) {
        val own = sets.filter { it.warmup == warmup }
        own.forEachIndexed { i, set ->
            labels[set.id] = if (warmup && own.size == 1) "Aquecimento" else "${if (warmup) "Aquecimento" else "Série"} ${i + 1}"
            before[set.id] = last?.all?.filter { it.warmup == warmup }?.getOrNull(i)
        }
    }
    fun label(set: OpenSet) = labels.getValue(set.id)
    fun name(set: OpenSet) = label(set).lowercase()

    val counted = sets.filter { it.done && !it.warmup && setProblem(it.weight, it.reps) == null }
        .map { DoneSet(it.id, exerciseId, parseWeight(it.weight)!!, parseReps(it.reps)!!) }
    val record = if (isAssisted(exerciseId)) null else bestRecord(earlier, counted)

    // Reads the newest numbers: holding a button steps many times.
    fun edit(change: Active.(OpenSet) -> Active) {
        val id = current?.id ?: return
        picked = id
        problem = null
        store.edit { session -> session.sets.find { it.id == id }?.let { session.change(it) } ?: session }
    }
    fun complete(set: OpenSet) {
        val wrong = setProblem(set.weight, set.reps)
        if (wrong != null) {
            picked = set.id
            problem = wrong.text
            wanted = wrong.field
            return
        }
        focus.clearFocus()
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        store.edit { it.toggleSet(set.id, System.currentTimeMillis()) }
        picked = null
        problem = null
        val resting = store.state.value.active?.restUntil != null
        if (resting && !app.settings.alertOffered && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !alerts.allowed()) onOpen(Open.ALERTS)
    }
    LaunchedEffect(wanted) {
        when (wanted) {
            Field.WEIGHT -> weightFocus.requestFocus()
            Field.REPS -> repsFocus.requestFocus()
            null -> Unit
        }
        wanted = null
    }

    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(exercise.name, Modifier.semantics { heading() }, style = Type.exercise)
            val rest = if (spec.restSeconds > 0) "descanso ${restLabel(spec.restSeconds)}" else "sem descanso"
            Text("${spec.scheme()} · $rest", Modifier.padding(top = 4.dp), color = Palette.muted)
        }
        IconButton(Glyph.MORE, "Opções de ${exercise.name}", Modifier.outdent(end = EDGE).offset(y = (-8).dp)) { onOpen(Open.EXERCISE) }
    }
    if (spec.note.isNotEmpty()) Row(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(RADIUS))
            .background(Palette.raised)
            .clickable(role = Role.Button, onClickLabel = "editar nota") { onOpen(Open.NOTE) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Glyph.NOTE, Modifier.padding(top = 2.dp), size = 20.dp)
        Text(spec.note)
    }

    val weight = current?.let { parseWeight(it.weight) }
    val bar = barFor(exercise, weight ?: 0.0, app.settings.gear)
    val load = if (weight == null) null else if (bar != null) platesText(bar) else handsText(weight, exercise.load)
    if (current != null) {
        if (bar != null) Barbell(if (weight == null) emptyList() else bar.perSide, Modifier.padding(top = 14.dp), bar.sides, curved = exercise.load == Load.EZ)
        Hint(
            load ?: if (last == null) exercise.loadHint else "",
            Modifier.padding(top = 8.dp, bottom = 12.dp).heightIn(min = 23.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(RADIUS)).outline().halved()) {
            Stepper(
                label = "Carga em ${exercise.loadUnit}, ${name(current)}",
                unit = exercise.loadUnit,
                value = current.weight,
                less = "Diminuir carga",
                more = "Aumentar carga",
                focus = weightFocus,
                decimal = true,
                action = ImeAction.Next,
                onAction = { repsFocus.requestFocus() },
                onStep = { way -> edit { editSet(it.id, weight = stepWeight(it.weight, way * exercise.load.step)) } },
                modifier = Modifier.weight(1f),
            ) { text -> edit { editSet(it.id, weight = text) } }
            Stepper(
                label = "Repetições, ${name(current)}",
                unit = if (exercise.perSide) "repetições por lado" else "repetições",
                value = current.reps,
                less = "Diminuir repetições",
                more = "Aumentar repetições",
                focus = repsFocus,
                decimal = false,
                action = ImeAction.Done,
                onAction = { store.state.value.active?.sets?.find { it.id == current.id }?.let(::complete) },
                onStep = { way -> edit { editSet(it.id, reps = stepReps(it.reps, way)) } },
                modifier = Modifier.weight(1f),
            ) { text -> edit { editSet(it.id, reps = text) } }
        }
    } else if (sets.isNotEmpty()) Text("Todas as séries concluídas.", Modifier.padding(top = 18.dp), style = Type.strong)
    problem?.let { Problem(it, Modifier.padding(top = 12.dp), urgent = true) }

    val main = when {
        current != null && !current.done -> Action(Glyph.CHECK, "Concluir ${name(current)}") { complete(current) }
        pending != null -> Action(Glyph.FORWARD, "Ir para ${if (pending.warmup) "o" else "a"} ${name(pending)}") { picked = null }
        next != null -> Action(Glyph.FORWARD, "Ir para ${app.catalog[next].name}") { onFocus(next) }
        else -> Action(Glyph.CHECK, "Finalizar treino") { app.navigator.open(Routes.FINISH) }
    }
    Button(main.label, Modifier.padding(top = 14.dp).fillMaxWidth(), Kind.PRIMARY, main.glyph, large = true) {
        app.turns++
        main.onSelect()
    }

    Column(Modifier.padding(top = 22.dp).bottomLine()) {
        for (set in sets) SetRow(
            set = set,
            label = label(set),
            before = before[set.id]?.let { setText(it, exercise.load) }.orEmpty(),
            selected = set.id == current?.id,
            picked = set.id == picked,
            record = record?.takeIf { it.set.id == set.id }?.kind?.label,
            onPick = {
                picked = set.id
                problem = null
            },
            onToggle = {
                app.turns++
                if (set.done) store.edit { it.toggleSet(set.id, System.currentTimeMillis()) } else complete(set)
            },
            onWarmup = { store.edit { it.setWarmup(set.id, !set.warmup) } },
            onRemove = { onRemoveSet(set, label(set)) },
        )
    }
    Row(Modifier.padding(top = 6.dp, bottom = 10.dp).outdent(start = TEXT_EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button("Série", kind = Kind.TEXT, icon = Glyph.PLUS, description = "Adicionar série") { store.edit { it.addSet(exerciseId) } }
        Button("Aquecimento", kind = Kind.TEXT, icon = Glyph.PLUS, description = "Adicionar aquecimento") { store.edit { it.addSet(exerciseId, warmup = true) } }
    }
    if (last == null && load != null) Hint(exercise.loadHint)
}

/** A line down the middle, over what is there. */
private fun Modifier.halved() = drawWithContent {
    drawContent()
    drawRect(Palette.line, Offset(size.width / 2, 0f), Size(1.dp.toPx(), size.height))
}

@Composable
private fun SetRow(
    set: OpenSet,
    label: String,
    before: String,
    selected: Boolean,
    picked: Boolean,
    record: String?,
    onPick: () -> Unit,
    onToggle: () -> Unit,
    onWarmup: () -> Unit,
    onRemove: () -> Unit,
) = Column(Modifier.topLine().bleed().background(if (selected) Palette.current else Palette.ground)) {
    Row(Modifier.height(IntrinsicSize.Min)) {
        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .selectable(selected, role = Role.Button, onClick = onPick)
                .clearAndSetSemantics {
                    contentDescription = "$label, ${set.weight.ifEmpty { "sem carga" }} kg por ${set.reps.ifEmpty { "sem" }} repetições" +
                        if (before.isEmpty()) "" else ". Na última vez, $before"
                }
                .heightIn(min = 54.dp)
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text((if (set.warmup) "A" else "") + label.filter(Char::isDigit), Modifier.widthIn(min = 26.dp), color = Palette.muted)
            Text(
                "${set.weight.ifEmpty { "–" }}\u00a0kg ×\u00a0${set.reps.ifEmpty { "–" }}",
                Modifier.weight(1f),
                style = Type.strong.digits,
                color = if (set.done || selected) Palette.chalk else Palette.muted,
                overflow = TextOverflow.Ellipsis,
            )
            Text(before, Modifier.widthIn(max = 150.dp), style = Type.small.digits, color = Palette.muted, textAlign = TextAlign.End)
        }
        Box(
            Modifier
                .fillMaxHeight()
                .toggleable(set.done, role = Role.Checkbox) { onToggle() }
                .semantics { contentDescription = "Concluir ${label.lowercase()}" }
                .width(64.dp)
                .padding(end = 12.dp),
            contentAlignment = Alignment.CenterEnd,
        ) { CheckBox(set.done) }
    }
    if (record != null) RecordNote(record, Modifier.padding(start = 43.dp, bottom = 12.dp))
    if (selected && picked) Row(Modifier.padding(start = 33.dp, bottom = 6.dp)) {
        Button(if (set.warmup) "Contar como série" else "Marcar como aquecimento", kind = Kind.TEXT, onClick = onWarmup)
        Button("Remover", kind = Kind.TEXT, onClick = onRemove)
    }
}
