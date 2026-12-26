package app.onepunch.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.onepunch.domain.DEFAULT_REST
import app.onepunch.domain.DoneSet
import app.onepunch.domain.Spec
import app.onepunch.domain.Workout
import app.onepunch.domain.addExercise
import app.onepunch.domain.ago
import app.onepunch.domain.bestSets
import app.onepunch.domain.dayLabel
import app.onepunch.domain.exerciseSeries
import app.onepunch.domain.exerciseSessions
import app.onepunch.domain.isAssisted
import app.onepunch.domain.plural
import app.onepunch.domain.setText
import app.onepunch.domain.setsText
import app.onepunch.domain.spec
import app.onepunch.domain.topSet
import app.onepunch.ui.Action
import app.onepunch.ui.Actions
import app.onepunch.ui.Button
import app.onepunch.ui.EDGE
import app.onepunch.ui.ExerciseFilters
import app.onepunch.ui.ExerciseForm
import app.onepunch.ui.Filter
import app.onepunch.ui.Glyph
import app.onepunch.ui.Header
import app.onepunch.ui.Hint
import app.onepunch.ui.IconButton
import app.onepunch.ui.ListPage
import app.onepunch.ui.ListRow
import app.onepunch.ui.LocalApp
import app.onepunch.ui.Menu
import app.onepunch.ui.Page
import app.onepunch.ui.Palette
import app.onepunch.ui.Routes
import app.onepunch.ui.Section
import app.onepunch.ui.TopSetChart
import app.onepunch.ui.Type
import app.onepunch.ui.about
import app.onepunch.ui.bleed
import app.onepunch.ui.digits
import app.onepunch.ui.outdent
import app.onepunch.ui.search
import app.onepunch.ui.topLine

private class Latest(val set: DoneSet, val time: Long)

/** The top set of each exercise the last time it was done. Workouts are stored newest first. */
private fun latest(workouts: List<Workout>): Map<String, Latest> = buildMap {
    for (workout in workouts) for ((exerciseId, sets) in workout.sets.groupBy(DoneSet::exerciseId))
        if (exerciseId !in this) put(exerciseId, Latest(topSet(sets.filterNot(DoneSet::warmup).ifEmpty { sets })!!, workout.endedAt))
}

@Composable
fun ExerciseList() {
    val app = LocalApp.current
    val all = app.catalog.list
    val workouts = app.workspace.workouts
    var filter by rememberSaveable(stateSaver = Filter.Saver) { mutableStateOf(Filter()) }
    var creating by remember { mutableStateOf(false) }
    val found = remember(all, filter) { all.search(filter) }
    val latest = remember(workouts) { latest(workouts) }
    ListPage("Exercícios") {
        item(key = "top") {
            Header("Exercícios", if (found.size == all.size) null else plural(found.size, "resultado", "resultados")) {
                Button("Criar", icon = Glyph.PLUS, description = "Criar exercício") { creating = true }
            }
            ExerciseFilters(filter) { filter = it }
        }
        itemsIndexed(found, key = { _, exercise -> exercise.id }) { i, exercise ->
            ListRow(exercise.name, detail = exercise.about, last = i == found.lastIndex, onClick = { app.navigator.open(Routes.exercise(exercise.id)) }) {
                latest[exercise.id]?.let {
                    Column(Modifier.widthIn(max = 150.dp), horizontalAlignment = Alignment.End) {
                        Text(setText(it.set, exercise.load), style = Type.body.digits, color = Palette.muted, textAlign = TextAlign.End)
                        Text(ago(it.time), style = Type.small, color = Palette.muted)
                    }
                }
            }
        }
        if (found.isEmpty()) item {
            Hint("Nenhum exercício com esses filtros.")
            Actions(Modifier.padding(top = 16.dp)) { Button("Limpar filtros") { filter = Filter() } }
        }
    }
    if (creating) ExerciseForm(null, filter, { creating = false }) { app.navigator.open(Routes.exercise(it.id)) }
}

private const val SHOWN = 20

@Composable
fun ExerciseDetail(id: String) {
    val app = LocalApp.current
    val store = app.store
    if (id !in app.catalog) return Page("Exercício não encontrado") { Header("Exercício não encontrado", back = true) }
    val exercise = app.catalog[id]
    val workouts = app.workspace.workouts
    val sessions = remember(workouts, id) { exerciseSessions(workouts, id) }
    val best = remember(workouts, id) { bestSets(workouts, id) }
    val series = remember(workouts, id) { exerciseSeries(workouts, id) }
    var shown by rememberSaveable { mutableIntStateOf(SHOWN) }
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    fun add() = store.edit { it.addExercise(Spec(id, restSeconds = DEFAULT_REST), workouts).copy(focus = id) }

    Page(exercise.name) {
        Header(exercise.name, exercise.about, back = true) {
            if (exercise.custom) IconButton(Glyph.MORE, "Opções de ${exercise.name}", Modifier.outdent(end = EDGE)) { menu = true }
        }
        if (exercise.description.isNotEmpty()) Text(exercise.description, Modifier.padding(bottom = 6.dp))
        val others = exercise.secondary.joinToString(" e ").lowercase()
        Hint((if (others.isEmpty()) "" else "Também trabalha $others. ") + exercise.loadHint)
        Actions(Modifier.padding(top = 16.dp)) {
            val active = app.active
            when {
                active == null -> Button("Começar treino com ele", icon = Glyph.PLAY) {
                    app.begin {
                        store.start(null)
                        add()
                    }
                }
                active.spec(id) != null -> Button("Ir para ele no treino", icon = Glyph.FORWARD) {
                    add()
                    app.navigator.reset(Routes.WORKOUT)
                }
                else -> Button("Adicionar ao treino", icon = Glyph.PLUS) {
                    add()
                    app.navigator.reset(Routes.WORKOUT)
                }
            }
        }
        if (series.points.size > 1) TopSetChart(series, exercise)
        if (best.isNotEmpty()) Section("Melhores séries") {
            for ((set, workout) in best.take(8)) Row(
                Modifier
                    .topLine()
                    .bleed()
                    .clickable { app.navigator.open(Routes.workout(workout.id)) }
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(setText(set, exercise.load), Modifier.weight(1f), style = Type.strong.digits)
                Text(dayLabel(workout.endedAt), color = Palette.muted)
            }
        }
        if (sessions.isEmpty()) Hint("Você ainda não registrou este exercício.", Modifier.padding(top = 24.dp))
        else Section(plural(sessions.size, "sessão", "sessões")) {
            val list = sessions.take(shown)
            list.forEachIndexed { i, session ->
                ListRow(
                    title = "",
                    last = i == list.lastIndex,
                    onClick = { app.navigator.open(Routes.workout(session.workout.id)) },
                    more = {
                        Text(setsText(session.sets.ifEmpty { session.all }, exercise.load), style = Type.body.digits)
                        Text("${dayLabel(session.workout.endedAt)} · ${session.workout.title}", style = Type.small, color = Palette.muted)
                    },
                )
            }
            if (sessions.size > shown) Button("Mostrar mais", Modifier.padding(top = 16.dp)) { shown += 50 }
        }
        if (isAssisted(id) && sessions.isNotEmpty()) Hint("Quanto menor a ajuda, mais do seu peso você levanta.", Modifier.padding(top = 16.dp))
    }
    if (menu) Menu(exercise.name, { menu = false }, listOf(
        Action(Glyph.EDIT, "Editar") { editing = true },
        if (exercise.archived) Action(Glyph.RESTORE, "Restaurar") { app.attempt("Exercício restaurado.") { store.archiveExercise(id, false) } }
        else Action(Glyph.ARCHIVE, "Arquivar", "Sai das buscas; rotinas e histórico continuam iguais") {
            app.attempt("Exercício arquivado.") {
                store.archiveExercise(id)
                app.navigator.reset(Routes.EXERCISES)
            }
        },
    ))
    if (editing) ExerciseForm(exercise, onClose = { editing = false })
}
