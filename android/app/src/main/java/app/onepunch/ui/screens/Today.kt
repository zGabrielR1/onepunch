package app.onepunch.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.onepunch.domain.Day
import app.onepunch.domain.Routine
import app.onepunch.domain.ago
import app.onepunch.domain.lastDone
import app.onepunch.domain.longDay
import app.onepunch.domain.nextRoutine
import app.onepunch.domain.plural
import app.onepunch.domain.splits
import app.onepunch.domain.startOfDay
import app.onepunch.domain.weekSummary
import app.onepunch.ui.Actions
import app.onepunch.ui.Barbell
import app.onepunch.ui.Button
import app.onepunch.ui.Glyph
import app.onepunch.ui.Header
import app.onepunch.ui.Hint
import app.onepunch.ui.Kind
import app.onepunch.ui.ListRow
import app.onepunch.ui.LocalApp
import app.onepunch.ui.LocalWide
import app.onepunch.ui.MainLift
import app.onepunch.ui.Page
import app.onepunch.ui.Palette
import app.onepunch.ui.PlanList
import app.onepunch.ui.Routes
import app.onepunch.ui.Section
import app.onepunch.ui.TEXT_EDGE
import app.onepunch.ui.Type
import app.onepunch.ui.digits
import app.onepunch.ui.limited
import app.onepunch.ui.outdent
import app.onepunch.ui.today
import app.onepunch.ui.topLine

internal val DAY_LETTERS = listOf("S", "T", "Q", "Q", "S", "S", "D")

private fun lastTime(done: Long?) = if (done == null) "Ainda não foi feito" else "Feito ${ago(done)}"

@Composable
private fun SettingsButton() {
    // On a tablet it is always at the side.
    if (LocalWide.current) return
    val navigator = LocalApp.current.navigator
    Button("Ajustes", Modifier.outdent(end = TEXT_EDGE), kind = Kind.TEXT, icon = Glyph.SETTINGS) { navigator.open(Routes.SETTINGS) }
}

@Composable
fun Today() {
    val app = LocalApp.current
    val workspace = app.workspace
    val inWorkout = app.active != null
    val open = workspace.routines.filterNot(Routine::archived)
    if (open.isEmpty() && workspace.workouts.isEmpty() && !inWorkout) return Welcome()

    val now = today()
    val next = remember(workspace) { nextRoutine(workspace.routines, workspace.workouts) }
    val done = remember(workspace) { lastDone(workspace.workouts) }
    val others = open.filter { it !== next }.sortedByDescending { done[it.id] ?: 0 }.take(4)
    Page("Hoje") {
        Header("Hoje", longDay(now)) { SettingsButton() }
        if (next == null) {
            Text("Você ainda não tem rotinas", Modifier.semantics { heading() }, style = Type.next)
            Text("Crie a sua ou comece por um exemplo pronto para editar.", Modifier.padding(top = 4.dp))
            Button("Montar rotinas", Modifier.padding(top = 18.dp).fillMaxWidth(), kind = Kind.PRIMARY, large = true) {
                app.navigator.reset(Routes.ROUTINES)
            }
        } else {
            Hint(if (inWorkout) "Depois deste treino" else "Próximo treino")
            Text(next.name, Modifier.padding(vertical = 2.dp).semantics { heading() }, style = Type.next)
            Text(lastTime(done[next.id]))
            MainLift(next.exercises)
            if (!inWorkout) Button("Começar treino", Modifier.padding(top = 18.dp).fillMaxWidth(), kind = Kind.PRIMARY, icon = Glyph.PLAY, large = true) {
                app.begin { app.store.start(next) }
            }
            PlanList(next.exercises)
        }
        Week(now)
        Section("Outro treino") {
            others.forEachIndexed { i, routine ->
                ListRow(routine.name, detail = lastTime(done[routine.id]), last = i == others.lastIndex, onClick = {
                    app.navigator.open(Routes.routine(routine.id))
                })
            }
            Actions(Modifier.padding(top = 16.dp)) {
                if (!inWorkout) Button("Treino livre") { app.begin { app.store.start(null) } }
                if (open.size > others.size + 1) Button("Ver as ${open.size} rotinas") { app.navigator.reset(Routes.ROUTINES) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Week(now: Long) {
    val app = LocalApp.current
    val workouts = app.workspace.workouts
    val catalog = app.catalog
    val week = remember(workouts, catalog, now) { weekSummary(workouts, catalog, now) }
    val title = if (week.workouts == 0) "Nenhum treino nesta semana ainda" else "${plural(week.workouts, "treino", "treinos")} nesta semana"
    Section(title) {
        Row(Modifier.fillMaxWidth()) {
            week.days.forEachIndexed { i, day ->
                val said = "${longDay(day.time)}: " + day.workouts.joinToString { it.title }.ifEmpty { "sem treino" }
                Column(
                    Modifier.weight(1f).padding(horizontal = 2.dp).clearAndSetSemantics { contentDescription = said },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(DAY_LETTERS[i], style = Type.body.limited(1.3f), color = Palette.muted)
                    DayCircle(day, today = day.time == startOfDay(now))
                }
            }
        }
        if (week.muscles.isEmpty()) return@Section
        Text("Séries por músculo", Modifier.padding(top = 22.dp, bottom = 8.dp).semantics { heading() }, style = Type.h3)
        for ((muscle, sets) in week.muscles) {
            val blocks: @Composable (Modifier) -> Unit = { modifier ->
                FlowRow(modifier, Arrangement.spacedBy(3.dp), Arrangement.spacedBy(3.dp)) {
                    repeat(sets) { Spacer(Modifier.size(8.dp, 14.dp).background(Palette.chalk, RoundedCornerShape(1.5.dp))) }
                }
            }
            // With large text the blocks go below the name.
            val below = LocalDensity.current.fontScale > 1.4f
            Column(Modifier.padding(vertical = 4.dp).semantics(mergeDescendants = true) {}) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(muscle, Modifier.weight(if (below) 1f else 0.42f))
                    if (!below) blocks(Modifier.weight(0.58f))
                    Text("$sets", Modifier.widthIn(min = 24.dp), style = Type.body.digits)
                }
                if (below) blocks(Modifier)
            }
        }
    }
}

/** A trained day is a plate seen from the front. */
@Composable
internal fun DayCircle(day: Day, today: Boolean = false, on: Boolean = false) {
    val trained = day.workouts.isNotEmpty()
    val ground = if (on) Palette.chalk else if (today) Palette.current else Palette.ground
    Box(
        Modifier
            .widthIn(max = 40.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(CircleShape)
            .background(ground)
            .then(if (trained) Modifier.border(4.dp, Palette.chalk, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val color = if (on) Palette.ink else if (trained || today) Palette.chalk else Palette.muted
        Text("${day.date.dayOfMonth}", style = (if (trained) Type.strong else Type.body).digits.limited(1.15f), color = color)
    }
}

/** First visit: nothing is created until the user picks something. */
@Composable
private fun Welcome() {
    val app = LocalApp.current
    Page("Monte a sua semana de treino") {
        Barbell(listOf(25.0, 20.0, 15.0, 10.0), Modifier.padding(top = 28.dp))
        Header("Monte a sua semana de treino") { SettingsButton() }
        Text("Escolha uma divisão para começar. São exemplos: troque exercícios, séries e descanso como preferir.", Modifier.padding(bottom = 20.dp))
        for (split in splits(app.gym.templates).filterNot { it.loose }) Row(
            Modifier.fillMaxWidth().topLine().padding(vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(split.name, Modifier.semantics { heading() }, style = Type.h2)
                Text(split.note)
                Hint(split.routines.joinToString(" · ", transform = Routine::name))
            }
            Button("Usar", description = "Usar ${split.name}") {
                app.attempt("${split.routines.size} rotinas adicionadas. Edite quando quiser em Rotinas.") { app.store.addTemplates(split.routines) }
            }
        }
        Section("Ou comece do seu jeito") {
            Actions {
                Button("Criar minha rotina", icon = Glyph.PLUS) { app.edit(null) }
                Button("Treino livre", icon = Glyph.PLAY) { app.begin { app.store.start(null) } }
                Button("Restaurar um backup", icon = Glyph.UPLOAD) { app.navigator.open(Routes.SETTINGS) }
            }
        }
    }
}
