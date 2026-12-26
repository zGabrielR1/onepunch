package app.onepunch.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.onepunch.domain.Day
import app.onepunch.domain.DoneSet
import app.onepunch.domain.Month
import app.onepunch.domain.Workout
import app.onepunch.domain.dayLabel
import app.onepunch.domain.duration
import app.onepunch.domain.hourLabel
import app.onepunch.domain.kilos
import app.onepunch.domain.longDay
import app.onepunch.domain.monthGrid
import app.onepunch.domain.monthLabel
import app.onepunch.domain.plural
import app.onepunch.domain.search
import app.onepunch.domain.startOfDay
import app.onepunch.domain.summary
import app.onepunch.domain.workoutRecords
import app.onepunch.ui.Actions
import app.onepunch.ui.Button
import app.onepunch.ui.DoneSets
import app.onepunch.ui.EDGE
import app.onepunch.ui.Empty
import app.onepunch.ui.Facts
import app.onepunch.ui.Glyph
import app.onepunch.ui.Header
import app.onepunch.ui.Hint
import app.onepunch.ui.IconButton
import app.onepunch.ui.ListPage
import app.onepunch.ui.ListRow
import app.onepunch.ui.LocalApp
import app.onepunch.ui.Page
import app.onepunch.ui.Palette
import app.onepunch.ui.RADIUS
import app.onepunch.ui.RecordNote
import app.onepunch.ui.Routes
import app.onepunch.ui.SearchField
import app.onepunch.ui.Type
import app.onepunch.ui.limited
import app.onepunch.ui.outdent
import java.time.LocalDate

@Composable
fun HistoryList() {
    val app = LocalApp.current
    val workouts = app.workspace.workouts
    if (workouts.isEmpty()) return Page("Histórico") {
        Header("Histórico")
        Empty("Nenhum treino concluído ainda", "Quando você salvar o primeiro, ele aparece aqui com cada série, carga e repetição.")
    }
    val catalog = app.catalog
    var query by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableLongStateOf(workouts.first().endedAt) }
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    val month = remember(workouts, time) { monthGrid(workouts, time) }
    val shown = remember(workouts, catalog, query, month, picked) {
        if (query.isNotBlank()) workouts.search(catalog, query)
        else workouts.filter { it.endedAt in month && (picked == null || startOfDay(it.endedAt) == picked) }
    }
    ListPage("Histórico") {
        item(key = "top") {
            Header("Histórico", plural(workouts.size, "treino", "treinos"))
            SearchField("Buscar treino, exercício ou nota", query, Modifier.padding(bottom = 14.dp)) { query = it }
        }
        if (query.isBlank()) item(key = "month") {
            Calendar(month, picked, onPick = { picked = if (picked == it) null else it }) {
                time = startOfDay(it)
                picked = null
            }
        }
        itemsIndexed(shown, key = { _, workout -> workout.id }) { i, workout ->
            ListRow(workout.title, detail = about(workout), last = i == shown.lastIndex, onClick = { app.navigator.open(Routes.workout(workout.id)) })
        }
        if (shown.isEmpty()) item { Hint(if (query.isBlank()) "Nenhum treino neste mês." else "Nenhum treino com essa busca.") }
    }
}

private fun about(workout: Workout): String {
    val (sets, volume, time) = workout.summary()
    val kg = if (volume > 0) " · ${kilos(volume)}" else ""
    return "${dayLabel(workout.endedAt)} · ${duration(time)} · ${plural(sets, "série", "séries")}$kg"
}

@Composable
private fun Calendar(month: Month, picked: Long?, onPick: (Long) -> Unit, onMonth: (LocalDate) -> Unit) =
    Column(Modifier.padding(top = 4.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                monthLabel(startOfDay(month.first)),
                Modifier.weight(1f).semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
                style = Type.h2,
            )
            IconButton(Glyph.BACK, "Mês anterior") { onMonth(month.first.minusMonths(1)) }
            IconButton(Glyph.FORWARD, "Próximo mês", Modifier.outdent(end = EDGE), enabled = startOfDay(month.next) <= System.currentTimeMillis()) { onMonth(month.next) }
        }
        Row(Modifier.padding(vertical = 2.dp)) {
            for (letter in DAY_LETTERS) Box(Modifier.weight(1f).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                Text(letter, style = Type.body.limited(1.3f), color = Palette.muted)
            }
        }
        for (week in month.weeks) Row {
            for (day in week) Box(Modifier.weight(1f)) { if (day.inMonth) MonthDay(day, day.time == picked) { onPick(day.time) } }
        }
    }

/** The whole cell answers to a tap, not only the circle in it. */
@Composable
private fun MonthDay(day: Day, on: Boolean, onPick: () -> Unit) {
    val said = "${longDay(day.time)}: " + day.workouts.joinToString { it.title }
    val pick = if (day.workouts.isEmpty()) Modifier else
        Modifier.clip(RoundedCornerShape(RADIUS)).toggleable(on, role = Role.Button) { onPick() }.clearAndSetSemantics { contentDescription = said }
    Box(pick.fillMaxWidth().padding(2.dp), contentAlignment = Alignment.Center) { DayCircle(day, on = on) }
}

/** The user's own words, with a line beside them. */
private fun Modifier.quoted() = drawBehind { drawRect(Palette.steel, size = Size(3.dp.toPx(), size.height)) }.padding(start = 14.dp)

@Composable
fun WorkoutDetail(id: String) {
    val app = LocalApp.current
    val workouts = app.workspace.workouts
    val workout = workouts.find { it.id == id } ?: return Page("Treino não encontrado") {
        Header("Treino não encontrado", back = true)
    }
    val (sets, volume, time) = workout.summary()
    val records = remember(workouts, workout) { workoutRecords(workouts, workout) }
    val exercises = workout.sets.groupBy(DoneSet::exerciseId)
    Page(workout.title) {
        Header(workout.title, "${longDay(workout.endedAt)}, das ${hourLabel(workout.startedAt)} às ${hourLabel(workout.endedAt)}", back = true)
        Facts(*facts(time, sets, volume))
        if (workout.note.isNotEmpty()) Text(workout.note, Modifier.padding(bottom = 20.dp).quoted())
        exercises.entries.forEachIndexed { i, (exerciseId, own) ->
            val exercise = app.catalog[exerciseId]
            ListRow(
                exercise.name,
                last = i == exercises.size - 1,
                onClick = { app.navigator.open(Routes.exercise(exerciseId)) },
                more = {
                    DoneSets(own, exercise.load)
                    records[exerciseId]?.let { RecordNote(it.kind.label) }
                },
            )
        }
        if (app.active == null) Actions(Modifier.padding(top = 20.dp)) {
            Button("Repetir este treino", icon = Glyph.REPEAT) { app.begin { app.store.repeat(workout) } }
        }
    }
}
