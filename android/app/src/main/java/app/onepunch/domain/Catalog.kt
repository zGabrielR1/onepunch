package app.onepunch.domain

import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import org.json.JSONArray

val GROUPS = listOf("Peito", "Costas", "Pernas", "Ombros", "Braços", "Core")
val EQUIPMENT = listOf("Barra", "Halteres", "Máquina", "Polia", "Peso corporal")
val TARGETS = listOf(
    "Peito", "Costas", "Trapézio", "Lombar", "Ombros", "Bíceps", "Tríceps", "Antebraços",
    "Quadríceps", "Posteriores", "Glúteos", "Adutores", "Panturrilhas", "Abdômen",
)

/** What the number of a load means. [step] is the smallest change that usually exists. */
enum class Load(val key: String, val step: Double, val hint: String) {
    BARBELL("barbell", 2.5, "Registre a carga total, com a barra."),
    EZ("ez", 2.5, "Registre a carga total, com a barra W."),
    SMITH("smith", 2.5, "Registre a carga total, com a barra do Smith."),
    LANDMINE("landmine", 2.5, "Registre a carga total, com a barra."),
    DUMBBELLS("dumbbells", 2.0, "Registre a soma dos dois halteres."),
    DUMBBELL("dumbbell", 1.0, "Registre o peso do halter."),
    CABLE("cable", 2.5, "Registre o peso marcado no aparelho."),
    MACHINE("machine", 5.0, "Registre o peso marcado no aparelho."),
    BODYWEIGHT("bodyweight", 2.5, "Registre só a carga extra. Sem carga, use 0."),
    ASSISTED("assisted", 5.0, "Registre os kg de assistência. Essas séries não entram no volume nem nos recordes."),
    ;

    companion object {
        private val byKey = entries.associateBy(Load::key)

        fun of(key: String): Load = requireNotNull(byKey[key]) { "load $key" }

        fun ofEquipment(equipment: String): Load = when (equipment) {
            "Barra" -> BARBELL
            "Halteres" -> DUMBBELLS
            "Polia" -> CABLE
            "Peso corporal" -> BODYWEIGHT
            else -> MACHINE
        }
    }
}

data class Exercise(
    val id: String,
    val name: String,
    val muscle: String = "",
    val equipment: String = "",
    val target: String? = null,
    val secondary: List<String> = emptyList(),
    val load: Load = Load.MACHINE,
    val perSide: Boolean = false,
    val description: String = "",
    val custom: Boolean = false,
    val archived: Boolean = false,
    val unknown: Boolean = false,
) {
    val loadHint get() = load.hint + if (perSide) " Conte as repetições de um lado." else ""
    val loadUnit get() = if (load == Load.ASSISTED) "kg de assistência" else "kg"
}

// These two record help from the machine. The IDs are stable, so volume and
// records can leave them out without looking anything up.
private val ASSISTED = setOf("assisted-pull-up", "assisted-chin-up")
fun isAssisted(exerciseId: String) = exerciseId in ASSISTED

val PT_BR: Locale = Locale.forLanguageTag("pt-BR")
val alphabetical: Comparator<String> = Collator.getInstance(PT_BR).let { collator -> Comparator(collator::compare) }

private val DIGITS = Regex("[0-9]+|[^0-9]+")

/** Alphabetical, with numbers in their own order: “Treino 2” before “Treino 10”. */
val byName: Comparator<String> = Comparator { a, b ->
    val (left, right) = listOf(a, b).map { name -> DIGITS.findAll(name).map(MatchResult::value).toList() }
    left.zip(right).firstNotNullOfOrNull { (x, y) ->
        val both = x[0] in '0'..'9' && y[0] in '0'..'9'
        (if (both) x.toBigInteger().compareTo(y.toBigInteger()) else alphabetical.compare(x, y)).takeIf { it != 0 }
    } ?: left.size.compareTo(right.size)
}

/** Built-in exercises plus the user's own, in one lookup. */
class Catalog(builtIn: List<Exercise>, own: List<OwnExercise> = emptyList()) {
    private val index = (builtIn + own.map(::describe)).associateBy(Exercise::id)

    /** What a picker offers: archived exercises stay readable but hidden. */
    val list: List<Exercise> = index.values.filterNot(Exercise::archived).sortedWith(compareBy(alphabetical, Exercise::name))

    operator fun contains(id: String) = id in index
    operator fun get(id: String): Exercise = index[id] ?: Exercise(id, "Exercício desconhecido", unknown = true)

    private fun describe(own: OwnExercise) = Exercise(
        id = own.id,
        name = own.name,
        muscle = own.muscle,
        equipment = own.equipment,
        target = if (own.muscle == "Core") "Abdômen" else null,
        load = Load.ofEquipment(own.equipment),
        description = own.description,
        custom = true,
        archived = own.archived,
    )
}

fun readCatalog(text: String): List<Exercise> = JSONArray(text).objects().map {
    Exercise(
        id = it.getString("id"),
        name = it.getString("name"),
        muscle = it.getString("muscle"),
        equipment = it.getString("equipment"),
        target = it.getString("target"),
        secondary = it.getJSONArray("secondary").let { names -> List(names.length(), names::getString) },
        load = Load.of(it.getString("load")),
        perSide = it.optBoolean("perSide"),
        description = it.getString("description"),
    )
}

private val MARKS = Regex("\\p{M}+")
fun plain(text: String): String = MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

private val SPACES = Regex("\\s+")
internal fun searchTerms(query: String) = plain(query).split(SPACES).filter(String::isNotEmpty)

fun List<Exercise>.search(query: String = "", group: String? = null, equipment: String? = null): List<Exercise> {
    val terms = searchTerms(query)
    return filter { exercise ->
        val text = plain(listOfNotNull(exercise.name, exercise.muscle, exercise.target, exercise.equipment).joinToString(" "))
        (group == null || exercise.muscle == group) &&
            (equipment == null || exercise.equipment == equipment) &&
            terms.all(text::contains)
    }
}
