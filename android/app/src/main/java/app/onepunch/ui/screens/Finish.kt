package app.onepunch.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.onepunch.domain.Catalog
import app.onepunch.domain.Changes
import app.onepunch.domain.Load
import app.onepunch.domain.MAX_NAME
import app.onepunch.domain.MAX_WORKOUT_NOTE
import app.onepunch.domain.RecordKind
import app.onepunch.domain.Workout
import app.onepunch.domain.barFor
import app.onepunch.domain.byRecent
import app.onepunch.domain.duration
import app.onepunch.domain.formatNumber
import app.onepunch.domain.hourLabel
import app.onepunch.domain.kilos
import app.onepunch.domain.lastSetTime
import app.onepunch.domain.plural
import app.onepunch.domain.review
import app.onepunch.domain.sessionChanges
import app.onepunch.domain.setText
import app.onepunch.domain.summary
import app.onepunch.domain.workoutRecords
import app.onepunch.ui.Actions
import app.onepunch.ui.Barbell
import app.onepunch.ui.Button
import app.onepunch.ui.Choice
import app.onepunch.ui.DoneSets
import app.onepunch.ui.Facts
import app.onepunch.ui.Glyph
import app.onepunch.ui.Grid
import app.onepunch.ui.Header
import app.onepunch.ui.Hint
import app.onepunch.ui.Kind
import app.onepunch.ui.ListRow
import app.onepunch.ui.LocalApp
import app.onepunch.ui.Page
import app.onepunch.ui.Problem
import app.onepunch.ui.Routes
import app.onepunch.ui.Section
import app.onepunch.ui.TextField
import app.onepunch.ui.Toggle
import app.onepunch.ui.Type
import app.onepunch.ui.digits

internal fun facts(time: Long, sets: Int, volume: Double) = arrayOf(
    "Duração" to duration(time),
    (if (sets == 1) "Série" else "Séries") to formatNumber(sets),
    "Volume" to kilos(volume),
)

@Composable
fun Finish() {
    val app = LocalApp.current
    val active = app.active ?: return BackToToday()
    val now by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    val last = active.lastSetTime(now)
    var atLast by rememberSaveable { mutableStateOf(last != null) }
    var withRoutine by rememberSaveable { mutableStateOf(false) }
    val review = remember(active) { active.review() }
    val routine = app.workspace.routines.find { it.id == active.routineId }
    val changes = routine?.let { sessionChanges(it, active) }
    val endedAt = last.takeIf { atLast }
    val untitled = active.title.isBlank()

    Page("Finalizar treino", footer = {
        Button("Voltar ao treino", Modifier.weight(1f)) { app.navigator.back() }
        Button("Salvar treino", Modifier.weight(1f), kind = Kind.PRIMARY, icon = Glyph.CHECK, enabled = review.included.isNotEmpty() && !untitled) {
            app.attempt {
                val workout = app.store.finish(endedAt, withRoutine && changes != null)
                app.navigator.reset(Routes.summary(workout.id))
            }
        }
    }) {
        Header("Finalizar treino", back = true)
        Facts(*facts((endedAt ?: now) - active.startedAt, review.included.count { !it.warmup }, review.volume))
        if (last != null) Grid(2, 150.dp) { i ->
            if (i == 0) Choice("Terminou às ${hourLabel(last)}, na última série", atLast) { atLast = true }
            else Choice("Terminou agora", !atLast) { atLast = false }
        }
        TextField("Nome do treino", active.title, problem = if (untitled) "Dê um nome ao treino." else null, max = MAX_NAME) { title ->
            app.store.edit { it.copy(title = title) }
        }
        TextField("Como foi? (opcional)", active.note, max = MAX_WORKOUT_NOTE, lines = 3) { note -> app.store.edit { it.copy(note = note) } }

        Section("O que vai para o histórico") {
            if (review.included.isEmpty()) Hint("Conclua pelo menos uma série para salvar.", Modifier.padding(bottom = 12.dp))
            else if (review.left > 0)
                Problem("${plural(review.left, "série sem concluir fica", "séries sem concluir ficam")} de fora.", Modifier.padding(bottom = 12.dp))
            review.exercises.forEachIndexed { i, (exerciseId, sets) ->
                val exercise = app.catalog[exerciseId]
                ListRow(
                    exercise.name,
                    detail = if (sets.isEmpty()) "Nenhuma série concluída" else null,
                    last = i == review.exercises.lastIndex,
                    more = { DoneSets(sets, exercise.load) },
                )
            }
        }
        if (changes != null) Toggle("Atualizar a rotina ${routine.name}", withRoutine, Modifier.padding(top = 20.dp), detail = changes.describe(app.catalog)) { withRoutine = it }
    }
}

private fun Changes.describe(catalog: Catalog): String {
    fun names(ids: List<String>) = ids.joinToString { catalog[it].name }
    return listOfNotNull(
        "Entra ${names(added)}".takeIf { added.isNotEmpty() },
        "Sai ${names(removed)}".takeIf { removed.isNotEmpty() },
        *resized.map { "${catalog[it.exerciseId].name}: de ${it.from} para ${it.to} séries" }.toTypedArray(),
        "Nova ordem".takeIf { reordered },
    ).joinToString(". ")
}

@Composable
fun Summary(id: String) {
    val app = LocalApp.current
    val workouts = app.workspace.workouts
    val workout = workouts.find { it.id == id } ?: return Page("Treino não encontrado") {
        Header("Treino não encontrado", back = true)
    }
    val (sets, volume, time) = workout.summary()
    val records = remember(workouts, workout) { workoutRecords(workouts, workout) }
    val before = remember(workouts, workout) {
        workouts.filter { it.routineId != null && it.routineId == workout.routineId && byRecent.compare(workout, it) < 0 }.minWithOrNull(byRecent)
    }
    val gear = app.settings.gear
    val best = records.entries.find { (exerciseId, _) -> barFor(app.catalog[exerciseId], 0.0, gear) != null }
    Page("Treino salvo") {
        Header("Treino salvo", workout.title)
        if (best != null) {
            val exercise = app.catalog[best.key]
            val bar = barFor(exercise, best.value.set.weight, gear)!!
            Barbell(bar.perSide, Modifier.padding(bottom = 12.dp), bar.sides, curved = exercise.load == Load.EZ)
        }
        Facts(*facts(time, sets, volume))
        if (before != null) LastTime(before)
        if (records.isNotEmpty()) Section(plural(records.size, "recorde", "recordes")) {
            records.entries.forEachIndexed { i, (exerciseId, record) ->
                val exercise = app.catalog[exerciseId]
                val why = if (record.kind == RecordKind.WEIGHT) "a maior carga até hoje" else "mais repetições com essa carga"
                ListRow(exercise.name, detail = "${setText(record.set, exercise.load)}, $why", detailStyle = Type.small.digits, icon = Glyph.RECORD, last = i == records.size - 1)
            }
        }
        Actions(Modifier.padding(top = 24.dp)) {
            Button("Voltar para Hoje", kind = Kind.PRIMARY) { app.navigator.reset() }
            Button("Ver o treino") { app.navigator.reset(Routes.HISTORY, Routes.workout(workout.id)) }
        }
    }
}

@Composable
private fun LastTime(workout: Workout) {
    val (sets, volume, time) = workout.summary()
    Hint("Na vez anterior: ${duration(time)}, ${plural(sets, "série", "séries")} e ${kilos(volume)}.")
}
