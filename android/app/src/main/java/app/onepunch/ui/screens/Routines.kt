package app.onepunch.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.onepunch.domain.Routine
import app.onepunch.domain.Spec
import app.onepunch.domain.ago
import app.onepunch.domain.byName
import app.onepunch.domain.lastDone
import app.onepunch.domain.plural
import app.onepunch.domain.splits
import app.onepunch.domain.unusedExamples
import app.onepunch.ui.Action
import app.onepunch.ui.Actions
import app.onepunch.ui.Button
import app.onepunch.ui.Callout
import app.onepunch.ui.Confirm
import app.onepunch.ui.EDGE
import app.onepunch.ui.Empty
import app.onepunch.ui.Expandable
import app.onepunch.ui.Glyph
import app.onepunch.ui.Header
import app.onepunch.ui.Hint
import app.onepunch.ui.Icon
import app.onepunch.ui.IconButton
import app.onepunch.ui.Kind
import app.onepunch.ui.ListPage
import app.onepunch.ui.ListRow
import app.onepunch.ui.LocalApp
import app.onepunch.ui.Menu
import app.onepunch.ui.Page
import app.onepunch.ui.PlanList
import app.onepunch.ui.Routes
import app.onepunch.ui.Section
import app.onepunch.ui.Type
import app.onepunch.ui.outdent

private fun size(routine: Routine) =
    "${plural(routine.exercises.size, "exercício", "exercícios")} · ${plural(routine.exercises.sumOf(Spec::sets), "série", "séries")}"

private fun about(routine: Routine, done: Map<String, Long>) =
    size(routine) + done[routine.id]?.let { " · feita ${ago(it)}" }.orEmpty()

@Composable
fun RoutineList() {
    val app = LocalApp.current
    val workspace = app.workspace
    val draft = app.state.draft
    var discarding by remember { mutableStateOf(false) }
    val done = remember(workspace) { lastDone(workspace.workouts) }
    val (archived, open) = remember(workspace) { workspace.routines.sortedWith(compareBy(byName, Routine::name)).partition(Routine::archived) }
    val unused = remember(workspace) { unusedExamples(workspace, app.gym.templates) }

    @Composable
    fun row(routine: Routine, last: Boolean) =
        ListRow(routine.name, detail = about(routine, done), last = last, onClick = { app.navigator.open(Routes.routine(routine.id)) })

    ListPage("Rotinas") {
        item { Header("Rotinas") { Button("Criar", icon = Glyph.PLUS, description = "Criar rotina") { app.edit(null) } } }
        if (draft != null) item(key = "draft") {
            Callout(Modifier.padding(bottom = 16.dp)) {
                Text("Rascunho aberto: ${draft.draft.name.ifBlank { "rotina sem nome" }}", style = Type.strong)
                Actions {
                    Button("Continuar editando") { app.navigator.open(Routes.EDITOR) }
                    Button("Descartar", kind = Kind.TEXT, description = "Descartar rascunho") { discarding = true }
                }
            }
        }
        if (unused.isNotEmpty()) item(key = "unused") {
            Callout(Modifier.padding(bottom = 16.dp)) {
                Text(plural(unused.size, "exemplo da versão anterior nunca foi usado.", "exemplos da versão anterior nunca foram usados."))
                Button("Arquivar exemplos", icon = Glyph.ARCHIVE) {
                    app.attempt("Exemplos arquivados. Eles continuam no fim desta lista.") { app.store.archiveExamples() }
                }
            }
        }
        if (open.isEmpty()) item { Empty("Nenhuma rotina ainda", "Uma rotina guarda os exercícios, as séries e o descanso de um dia de treino.") }
        // The examples below continue the list, so none of these closes it.
        items(open, key = Routine::id) { row(it, last = false) }
        item(key = "examples") {
            ListRow("Exemplos prontos", detail = "Divisões para copiar e editar", last = true, onClick = { app.navigator.open(Routes.EXAMPLES) }) {
                Icon(Glyph.FORWARD)
            }
        }
        if (archived.isNotEmpty()) item(key = "archived") {
            Expandable(plural(archived.size, "rotina arquivada", "rotinas arquivadas")) {
                archived.forEachIndexed { i, routine -> row(routine, i == archived.lastIndex) }
            }
        }
    }
    if (discarding && draft != null) DiscardDraft(draft.isNew, { discarding = false }) { app.attempt { app.store.discardDraft() } }
}

@Composable
internal fun DiscardDraft(isNew: Boolean, onClose: () -> Unit, onConfirm: () -> Unit) = Confirm(
    title = "Descartar o rascunho?",
    text = if (isNew) "A rotina nova não será criada." else "A rotina continua como estava antes de você editar.",
    action = "Descartar rascunho",
    onClose = onClose,
    cancel = "Continuar editando",
    onConfirm = onConfirm,
)

@Composable
fun RoutineDetail(id: String) {
    val app = LocalApp.current
    val routine = app.workspace.routines.find { it.id == id } ?: return Page("Rotina não encontrada") {
        Header("Rotina não encontrada", back = true)
    }
    var menu by remember { mutableStateOf(false) }
    val done = remember(app.workspace) { lastDone(app.workspace.workouts) }
    fun archive(archived: Boolean) = app.attempt(if (archived) "${routine.name} foi para as arquivadas." else "${routine.name} voltou para as suas rotinas.") {
        app.store.archiveRoutine(routine.id, archived)
        if (archived) app.navigator.reset(Routes.ROUTINES)
    }
    Page(routine.name) {
        Header(routine.name, about(routine, done), back = true) {
            IconButton(Glyph.MORE, "Opções de ${routine.name}", Modifier.outdent(end = EDGE)) { menu = true }
        }
        if (routine.note.isNotEmpty()) Text(routine.note)
        Actions(Modifier.padding(top = 16.dp)) {
            when {
                routine.archived -> Button("Restaurar rotina", kind = Kind.PRIMARY, icon = Glyph.RESTORE) { archive(false) }
                app.active != null -> Button("Continuar treino em andamento") { app.navigator.reset(Routes.WORKOUT) }
                else -> Button("Começar treino", kind = Kind.PRIMARY, icon = Glyph.PLAY) { app.begin { app.store.start(routine) } }
            }
            Button("Editar", icon = Glyph.EDIT) { app.edit(routine) }
        }
        PlanList(routine.exercises)
    }
    if (menu) Menu(routine.name, { menu = false }, listOf(
        Action(Glyph.COPY, "Duplicar", "Abre uma cópia para editar") { app.edit(routine, copy = true) },
        if (routine.archived) Action(Glyph.RESTORE, "Restaurar") { archive(false) }
        else Action(Glyph.ARCHIVE, "Arquivar", "Sai da lista; os treinos feitos continuam no histórico") { archive(true) },
    ))
}

@Composable
fun Templates() {
    val app = LocalApp.current
    fun add(routines: List<Routine>) =
        app.attempt(if (routines.size == 1) "${routines[0].name} foi adicionada às suas rotinas." else "${routines.size} rotinas adicionadas.") {
            app.store.addTemplates(routines)
            app.navigator.reset(Routes.ROUTINES)
        }
    Page("Exemplos prontos") {
        Header("Exemplos prontos", back = true)
        Text("Pontos de partida para editar, não uma prescrição. Copiar um exemplo cria rotinas suas; o original continua aqui.")
        for (split in splits(app.gym.templates)) {
            val count = split.routines.size
            Section(split.name, action = if (split.loose) null else ({
                Button("Usar as $count", description = "Usar as $count rotinas de ${split.name}") { add(split.routines) }
            })) {
                Hint(split.note, Modifier.padding(bottom = 4.dp))
                for (routine in split.routines) Expandable(routine.name, routine.note) {
                    PlanList(routine.exercises)
                    Button("Usar só ${routine.name}", Modifier.padding(top = 8.dp), icon = Glyph.PLUS) { add(listOf(routine)) }
                }
            }
        }
    }
}
