package app.onepunch.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.onepunch.domain.Exercise
import app.onepunch.domain.MAX_NAME
import app.onepunch.domain.MAX_NOTE
import app.onepunch.domain.Spec
import app.onepunch.domain.addExercises
import app.onepunch.domain.changed
import app.onepunch.domain.moveExercise
import app.onepunch.domain.outdated
import app.onepunch.domain.parseReps
import app.onepunch.domain.problem
import app.onepunch.domain.replaceExercise
import app.onepunch.domain.restChoices
import app.onepunch.domain.restLabel
import app.onepunch.domain.scheme
import app.onepunch.domain.valid
import app.onepunch.ui.Button
import app.onepunch.ui.CountField
import app.onepunch.ui.EDGE
import app.onepunch.ui.ExercisePicker
import app.onepunch.ui.Glyph
import app.onepunch.ui.Grid
import app.onepunch.ui.Header
import app.onepunch.ui.Hint
import app.onepunch.ui.IconButton
import app.onepunch.ui.Kind
import app.onepunch.ui.ListRow
import app.onepunch.ui.LocalApp
import app.onepunch.ui.Page
import app.onepunch.ui.Problem
import app.onepunch.ui.Routes
import app.onepunch.ui.Section
import app.onepunch.ui.Select
import app.onepunch.ui.TEXT_EDGE
import app.onepunch.ui.TextField
import app.onepunch.ui.outdent

/** Every change is kept as a draft at once, so leaving never loses work. */
@Composable
fun RoutineEditor() {
    val app = LocalApp.current
    val store = app.store
    val value = app.state.draft
    if (value == null) {
        LaunchedEffect(Unit) { if (app.navigator.route == Routes.EDITOR) app.navigator.back() }
        return
    }
    val draft = value.draft
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf<String?>(null) }
    var discarding by remember { mutableStateOf(false) }
    val problem = if (tried) draft.problem() else null
    val outdated = value.outdated(app.workspace)

    fun save(asCopy: Boolean) {
        tried = true
        if (draft.problem() != null) {
            open = draft.exercises.find { !it.valid }?.exerciseId
            return
        }
        app.attempt("Rotina salva.") {
            val routine = store.saveDraft(asCopy)
            app.navigator.reset(Routes.ROUTINES, Routes.routine(routine.id))
        }
    }
    fun leave() = app.attempt {
        store.discardDraft()
        app.navigator.back()
    }
    fun change(exerciseId: String, edit: (Spec) -> Spec) = store.editDraft { current ->
        current.copy(exercises = current.exercises.map { if (it.exerciseId == exerciseId) edit(it) else it })
    }

    Page(if (value.isNew) "Nova rotina" else "Editar rotina", footer = {
        if (outdated) Button("Salvar como nova rotina", Modifier.weight(1f), kind = Kind.PRIMARY, icon = Glyph.COPY) { save(asCopy = true) }
        else Button("Salvar rotina", Modifier.weight(1f), kind = Kind.PRIMARY, icon = Glyph.CHECK) { save(asCopy = false) }
    }) {
        Header(if (value.isNew) "Nova rotina" else "Editar rotina", back = true) {
            Button("Descartar", Modifier.outdent(end = TEXT_EDGE), kind = Kind.TEXT) { if (value.changed) discarding = true else leave() }
        }
        Hint("O rascunho fica salvo neste aparelho até você salvar ou descartar.")
        TextField("Nome", draft.name, problem = if (tried && draft.name.isBlank()) "Dê um nome à rotina." else null, max = MAX_NAME) { name ->
            store.editDraft { it.copy(name = name) }
        }
        TextField("Nota (opcional)", draft.note, max = MAX_NOTE, lines = 2) { note -> store.editDraft { it.copy(note = note) } }
        Section("Exercícios") {
            if (draft.exercises.isEmpty()) {
                if (problem == null) Hint("Adicione pelo menos um exercício.") else Problem("Adicione pelo menos um exercício.")
            }
            draft.exercises.forEachIndexed { i, spec ->
                key(spec.exerciseId) {
                    SpecRow(
                        spec = spec,
                        exercise = app.catalog[spec.exerciseId],
                        open = open == spec.exerciseId,
                        first = i == 0,
                        last = i == draft.exercises.lastIndex,
                        wrong = tried && !spec.valid,
                        onOpen = { open = if (open == spec.exerciseId) null else spec.exerciseId },
                        onChange = { change(spec.exerciseId, it) },
                        onMove = { step -> store.editDraft { it.moveExercise(i, i + step) } },
                        onReplace = { replacing = spec.exerciseId },
                        onRemove = {
                            store.editDraft { current -> current.copy(exercises = current.exercises.filter { it.exerciseId != spec.exerciseId }) }
                            app.notify("Exercício removido da rotina.") { store.editDraft { if (it.id == draft.id) draft else it } }
                        },
                    )
                }
            }
            Button("Adicionar exercícios", Modifier.padding(top = 16.dp), icon = Glyph.PLUS) { adding = true }
        }
        if (problem != null) Problem(problem, Modifier.padding(top = 20.dp), urgent = true)
        if (outdated) Problem("Esta rotina mudou depois que você abriu o rascunho. Salve como uma nova para manter as duas.", Modifier.padding(top = 20.dp))
    }

    val here = draft.exercises.map(Spec::exerciseId)
    if (adding) ExercisePicker("Adicionar à rotina", here, { adding = false }, multiple = true) { ids -> store.editDraft { it.addExercises(ids) } }
    replacing?.let { old ->
        ExercisePicker("Trocar exercício", here, { replacing = null }, near = app.catalog[old]) { (id) ->
            app.attempt {
                store.editDraft { it.replaceExercise(old, id) }
                open = id
            }
        }
    }
    if (discarding) DiscardDraft(value.isNew, { discarding = false }, ::leave)
}

@Composable
private fun SpecRow(
    spec: Spec,
    exercise: Exercise,
    open: Boolean,
    first: Boolean,
    last: Boolean,
    wrong: Boolean,
    onOpen: () -> Unit,
    onChange: ((Spec) -> Spec) -> Unit,
    onMove: (Int) -> Unit,
    onReplace: () -> Unit,
    onRemove: () -> Unit,
) = Column {
    val rest = if (spec.restSeconds > 0) "descanso ${restLabel(spec.restSeconds)}" else "sem descanso"
    ListRow(
        exercise.name,
        detail = "${spec.scheme()} · $rest",
        last = last && !open,
        modifier = Modifier.semantics { stateDescription = if (open) "aberto" else "fechado" },
        onClick = onOpen,
    ) {
        Row(Modifier.outdent(end = EDGE)) {
            IconButton(Glyph.UP, "Subir ${exercise.name}", enabled = !first) { onMove(-1) }
            IconButton(Glyph.LOWER, "Descer ${exercise.name}", enabled = !last) { onMove(1) }
        }
    }
    if (!open) return@Column
    fun text(count: Int?) = if (count == null || count == 0) "" else "$count"
    Grid(3, 88.dp, gap = 10.dp, rowGap = 0.dp) { i ->
        when (i) {
            0 -> CountField("Séries", text(spec.sets)) { typed -> onChange { it.copy(sets = parseReps(typed) ?: 0) } }
            1 -> CountField("Repetições", text(spec.reps)) { typed -> onChange { it.copy(reps = parseReps(typed) ?: 0) } }
            else -> CountField("Até", text(spec.repsMax)) { typed ->
                onChange { it.copy(repsMax = if (typed.isBlank()) null else parseReps(typed) ?: 0) }
            }
        }
    }
    Select("Descanso", spec.restSeconds, restChoices(spec.restSeconds), text = ::restLabel) { seconds -> onChange { it.copy(restSeconds = seconds ?: 0) } }
    TextField("Nota (opcional)", spec.note, max = MAX_NOTE) { note -> onChange { it.copy(note = note) } }
    if (wrong) Problem(
        "Use de 1 a 20 séries e de 1 a 1.000 repetições. O segundo número de repetições precisa ser maior que o primeiro.",
        Modifier.padding(top = 12.dp),
    )
    Row(Modifier.padding(top = 6.dp, bottom = 14.dp).outdent(start = TEXT_EDGE)) {
        Button("Trocar", kind = Kind.TEXT, icon = Glyph.REPLACE, description = "Trocar ${exercise.name}", onClick = onReplace)
        Button("Remover", kind = Kind.TEXT, icon = Glyph.REMOVE, description = "Remover ${exercise.name}", onClick = onRemove)
    }
}
