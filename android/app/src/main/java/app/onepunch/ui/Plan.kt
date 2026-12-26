package app.onepunch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.onepunch.domain.DoneSet
import app.onepunch.domain.Load
import app.onepunch.domain.Spec
import app.onepunch.domain.Workout
import app.onepunch.domain.barFor
import app.onepunch.domain.lastSession
import app.onepunch.domain.loadText
import app.onepunch.domain.platesText
import app.onepunch.domain.scheme
import app.onepunch.domain.setText
import app.onepunch.domain.setsText
import app.onepunch.domain.topSet

private fun lastTop(workouts: List<Workout>, exerciseId: String): DoneSet? =
    lastSession(workouts, exerciseId)?.let { topSet(it.sets.ifEmpty { it.all }) }

/** What a routine asks for and, when there is history, the load used last. */
@Composable
fun PlanList(exercises: List<Spec>, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val workouts = app.workspace.workouts
    val tops = remember(workouts, exercises) { exercises.associate { it.exerciseId to lastTop(workouts, it.exerciseId) } }
    Column(modifier.padding(top = 20.dp, bottom = 8.dp)) {
        for (spec in exercises) {
            val exercise = app.catalog[spec.exerciseId]
            val load = tops[spec.exerciseId]?.let { loadText(it.weight, exercise.load) }.orEmpty()
            @Composable
            fun about(modifier: Modifier) = Column(modifier) {
                Text(exercise.name)
                if (spec.note.isNotEmpty()) Text(spec.note, style = Type.small, color = Palette.muted)
            }
            val line = Modifier.fillMaxWidth().topLine().padding(vertical = 9.dp).semantics(mergeDescendants = true) {}
            // With large text the numbers go below the name.
            if (LocalDensity.current.fontScale > 1.4f) Column(line) {
                about(Modifier)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(spec.scheme(), style = Type.body.digits, color = Palette.muted)
                    Text(load, style = Type.strong.digits)
                }
            } else Row(line, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                about(Modifier.weight(1f).alignByBaseline())
                Text(spec.scheme(), Modifier.alignByBaseline(), style = Type.body.digits, color = Palette.muted)
                if (tops.values.any { it != null })
                    Text(load, Modifier.alignByBaseline().widthIn(min = 72.dp, max = 120.dp), style = Type.strong.digits, textAlign = TextAlign.End)
            }
        }
    }
}

/** What was done of an exercise. Warm-ups stand apart because they do not count. */
@Composable
fun DoneSets(sets: List<DoneSet>, load: Load) {
    val (warmups, working) = sets.partition(DoneSet::warmup)
    if (working.isNotEmpty()) Text(setsText(working, load), style = Type.body.digits)
    if (warmups.isNotEmpty()) Text("Aquecimento: ${setsText(warmups, load)}", style = Type.small.digits, color = Palette.muted)
}

/** The first bar of a routine, loaded as it was last time. Empty if it never was. */
@Composable
fun MainLift(exercises: List<Spec>, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val gear = app.settings.gear
    val exercise = exercises.map { app.catalog[it.exerciseId] }.find { barFor(it, 0.0, gear) != null } ?: return
    val workouts = app.workspace.workouts
    val top = remember(workouts, exercise.id) { lastTop(workouts, exercise.id) }
    val bar = top?.let { barFor(exercise, it.weight, gear) }
    Column(modifier.padding(top = 18.dp)) {
        Barbell(bar?.perSide.orEmpty(), sides = if (exercise.load == Load.LANDMINE) 1 else 2, curved = exercise.load == Load.EZ)
        Column(Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) {}) {
            Text(exercise.name, style = Type.strong)
            Hint(if (top == null) "Ainda sem registro" else "${setText(top, exercise.load)} na última vez")
            if (bar != null) Hint(platesText(bar))
        }
    }
}
