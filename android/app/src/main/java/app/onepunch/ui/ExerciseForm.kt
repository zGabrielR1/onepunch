package app.onepunch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.onepunch.domain.EQUIPMENT
import app.onepunch.domain.Exercise
import app.onepunch.domain.GROUPS
import app.onepunch.domain.MAX_NAME
import app.onepunch.domain.OwnExercise
import app.onepunch.domain.Refusal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Creates one of the user's own exercises, starting from what they searched for, or changes [exercise]. */
@Composable
fun ExerciseForm(exercise: Exercise?, start: Filter = Filter(), onClose: () -> Unit, onSaved: (OwnExercise) -> Unit = {}) {
    val store = LocalApp.current.store
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(exercise?.name ?: start.query.trim()) }
    var muscle by remember { mutableStateOf(exercise?.muscle ?: start.group) }
    var equipment by remember { mutableStateOf(exercise?.equipment ?: start.equipment) }
    var description by remember { mutableStateOf(exercise?.description.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    // Stays true once it worked, or a double tap would make the exercise twice.
    var saving by remember { mutableStateOf(false) }
    Sheet(
        title = if (exercise == null) "Criar exercício" else "Editar exercício",
        onClose = onClose,
        footer = { sheet ->
            Button("Salvar exercício", Modifier.weight(1f), kind = Kind.PRIMARY) {
                if (saving) return@Button
                saving = true
                scope.launch(Dispatchers.Main.immediate) {
                    try {
                        val saved = store.saveExercise(exercise?.id, name, muscle.orEmpty(), equipment.orEmpty(), description)
                        sheet.close { onSaved(saved) }
                    } catch (error: Refusal) {
                        problem = error.message
                        saving = false
                    }
                }
            }
        },
    ) {
        TextField("Nome", name, problem = problem, max = MAX_NAME) {
            name = it
            problem = null
        }
        Select("Grupo muscular", muscle, GROUPS) { muscle = it }
        Select("Equipamento", equipment, EQUIPMENT, hint = "Define como a carga é registrada e se a barra aparece com as anilhas.") { equipment = it }
        TextField("Como fazer (opcional)", description, max = 500, lines = 3) { description = it }
    }
}
