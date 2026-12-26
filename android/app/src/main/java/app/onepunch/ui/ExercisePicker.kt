package app.onepunch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.onepunch.domain.EQUIPMENT
import app.onepunch.domain.Exercise
import app.onepunch.domain.GROUPS
import app.onepunch.domain.plural
import app.onepunch.domain.search

data class Filter(val query: String = "", val group: String? = null, val equipment: String? = null) {
    companion object {
        val Saver = listSaver<Filter, String?>(
            save = { listOf(it.query, it.group, it.equipment) },
            restore = { (query, group, equipment) -> Filter(query.orEmpty(), group, equipment) },
        )
    }
}

fun List<Exercise>.search(filter: Filter) = search(filter.query, filter.group, filter.equipment)
val Exercise.about get() = "${target ?: muscle} · $equipment"

@Composable
fun ExerciseFilters(filter: Filter, modifier: Modifier = Modifier, onChange: (Filter) -> Unit) =
    Column(modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SearchField("Buscar exercício", filter.query) { onChange(filter.copy(query = it)) }
        Grid(2, 145.dp, gap = 10.dp) { i ->
            if (i == 0) Select("Grupo muscular", filter.group, GROUPS, empty = "Grupo", clearable = true, showLabel = false) {
                onChange(filter.copy(group = it))
            } else Select("Equipamento", filter.equipment, EQUIPMENT, empty = "Equipamento", clearable = true, showLabel = false) {
                onChange(filter.copy(equipment = it))
            }
        }
    }

/** [near] is an exercise to replace: the list opens on its muscle group. */
@Composable
fun ExercisePicker(
    title: String,
    exclude: List<String>,
    onClose: () -> Unit,
    near: Exercise? = null,
    multiple: Boolean = false,
    onPick: (List<String>) -> Unit,
) {
    val catalog = LocalApp.current.catalog
    var filter by remember { mutableStateOf(Filter(group = near?.muscle?.ifEmpty { null })) }
    var chosen by remember { mutableStateOf(emptyList<String>()) }
    var creating by remember { mutableStateOf(false) }
    val list = remember(catalog, filter, exclude) {
        // For a swap, exercises for the same muscle come first.
        catalog.list.search(filter).filter { it.id !in exclude }.sortedBy { near?.target != null && it.target != near.target }
    }
    Sheet(
        title = title,
        onClose = onClose,
        tall = true,
        footer = if (!multiple) null else ({ sheet ->
            Button(
                if (chosen.isEmpty()) "Escolha os exercícios" else "Adicionar ${plural(chosen.size, "exercício", "exercícios")}",
                Modifier.weight(1f),
                kind = Kind.PRIMARY,
                enabled = chosen.isNotEmpty(),
            ) { sheet.close { onPick(chosen) } }
        }),
    ) { sheet ->
        fun pick(id: String) {
            if (multiple) chosen = if (id in chosen) chosen - id else chosen + id else sheet.close { onPick(listOf(id)) }
        }
        ExerciseFilters(filter) { filter = it }
        LazyColumn(Modifier.weight(1f)) {
            items(list, key = Exercise::id) { exercise ->
                val on = exercise.id in chosen
                ListRow(
                    exercise.name,
                    detail = exercise.about,
                    modifier = if (!multiple) Modifier else Modifier.semantics {
                        role = Role.Checkbox
                        toggleableState = ToggleableState(on)
                    },
                    onClick = { pick(exercise.id) },
                    end = if (multiple) ({ CheckBox(on) }) else null,
                )
            }
            item {
                if (list.isEmpty()) Hint("Nenhum exercício com esses filtros.", Modifier.padding(vertical = 12.dp))
                Button("Criar exercício", Modifier.padding(top = 16.dp, bottom = 20.dp), icon = Glyph.PLUS) { creating = true }
            }
        }
        if (creating) ExerciseForm(null, filter, { creating = false }) { pick(it.id) }
    }
}
