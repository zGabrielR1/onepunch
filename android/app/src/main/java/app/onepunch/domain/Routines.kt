package app.onepunch.domain

import org.json.JSONArray

const val MAX_NAME = 80
const val MAX_NOTE = 200
const val MAX_WORKOUT_NOTE = 2000
const val MAX_EXERCISES = 50

/** The rests a user can pick. One set elsewhere stays available. */
val RESTS = listOf(0, 30, 45, 60, 90, 120, 150, 180, 240, 300)
fun restChoices(current: Int): List<Int> = (RESTS + current).distinct().sorted()

val Spec.valid: Boolean
    get() = sets in 1..MAX_SETS && reps in 1..MAX_REPS && (repsMax == null || repsMax in reps + 1..MAX_REPS) &&
        restSeconds in 0..600 && note.length <= MAX_NOTE

/** Why a routine cannot be saved yet, in the user's words, or null. */
fun Routine.problem(): String? = when {
    name.isBlank() -> "Dê um nome à rotina."
    name.trim().length > MAX_NAME -> "O nome pode ter até $MAX_NAME letras."
    note.length > MAX_NOTE -> "A nota pode ter até $MAX_NOTE letras."
    exercises.isEmpty() -> "Adicione pelo menos um exercício."
    exercises.size > MAX_EXERCISES -> "Uma rotina pode ter até $MAX_EXERCISES exercícios."
    !exercises.all(Spec::valid) -> "Confira séries, repetições e descanso."
    else -> null
}

fun Routine.tidy(): Routine = copy(exercises = exercises.map(Spec::tidy))
fun sameRoutine(a: Routine, b: Routine): Boolean = a.tidy() == b.tidy()

fun newRoutine(now: Long) = Routine(newId(), name = "", updatedAt = now)

/** A template or another routine as a new one. The source never changes. */
fun Routine.asNew(now: Long): Routine = tidy().copy(id = newId(), updatedAt = now, archived = false)

fun Routine.addExercises(ids: List<String>): Routine {
    val taken = exercises.map(Spec::exerciseId).toSet()
    return copy(exercises = exercises + ids.filter { it !in taken }.map { Spec(it, restSeconds = DEFAULT_REST) })
}

fun Routine.moveExercise(from: Int, to: Int): Routine =
    if (from == to || from !in exercises.indices || to !in exercises.indices) this
    else copy(exercises = exercises.toMutableList().apply { add(to, removeAt(from)) })

fun Routine.replaceExercise(exerciseId: String, replacementId: String): Routine {
    if (exerciseId == replacementId) return this
    if (exercises.any { it.exerciseId == replacementId }) throw Refusal("O exercício escolhido já está nesta rotina.")
    // The plan carries over; a note about the old exercise does not.
    return copy(exercises = exercises.map { if (it.exerciseId == exerciseId) it.copy(exerciseId = replacementId, note = "") else it })
}

// ---- Drafts

fun newDraft(routine: Routine, isNew: Boolean) = Draft(routine, routine, isNew)

val Draft.changed: Boolean get() = !sameRoutine(original, draft)

/** True when the routine was changed elsewhere after the draft was opened. */
fun Draft.outdated(workspace: Workspace): Boolean {
    val current = workspace.routines.find { it.id == original.id }
    return if (isNew) current != null else current == null || !sameRoutine(current, original)
}

data class SavedRoutine(val workspace: Workspace, val routine: Routine)

fun saveDraft(workspace: Workspace, value: Draft, now: Long, asCopy: Boolean = false): SavedRoutine {
    value.draft.problem()?.let { throw Refusal(it) }
    if (!asCopy && value.outdated(workspace))
        throw Refusal("Esta rotina mudou depois que você abriu o rascunho. Salve como uma nova rotina para manter as duas.")
    val name = value.draft.name.trim()
    val routine = value.draft.tidy().copy(
        id = if (asCopy) newId() else value.draft.id,
        name = if (asCopy) "${name.take(MAX_NAME - 8)} (cópia)" else name,
        note = value.draft.note.trim(),
        archived = !asCopy && value.draft.archived,
        updatedAt = maxOf(now, value.original.updatedAt + 1),
    )
    val routines =
        if (asCopy || value.isNew) workspace.routines + routine
        else workspace.routines.map { if (it.id == routine.id) routine else it }
    return SavedRoutine(workspace.copy(routines = routines), routine)
}

fun Workspace.updateRoutine(id: String, now: Long, change: (Routine) -> Routine): Workspace = copy(
    routines = routines.map { if (it.id == id) change(it).copy(updatedAt = maxOf(now, it.updatedAt + 1)) else it },
)

// ---- Which one comes next

/** When each routine was last finished. */
fun lastDone(workouts: List<Workout>): Map<String, Long> = buildMap {
    for (workout in workouts) workout.routineId?.let { put(it, maxOf(workout.endedAt, get(it) ?: 0)) }
}

private const val IN_USE = 28 * DAY

fun nextRoutine(routines: List<Routine>, workouts: List<Workout>): Routine? {
    val open = routines.filterNot(Routine::archived)
    if (open.isEmpty() || workouts.isEmpty()) return open.firstOrNull()
    val done = lastDone(workouts)
    val since = workouts.maxOf(Workout::endedAt) - IN_USE
    val inUse = open.filter { (done[it.id] ?: it.updatedAt) >= since }
    return inUse.ifEmpty { open }.minBy { done[it.id] ?: 0 }
}

/** An example to copy. Several of the same [group] make up a week. */
data class Template(val group: String, val groupNote: String, val routine: Routine)
data class Split(val name: String, val note: String, val routines: List<Routine>) {
    /** Loose workouts, which do not make a week together. */
    val loose get() = name == "Avulsos"
}

fun readTemplates(text: String): List<Template> = JSONArray(text).objects().map {
    Template(it.getString("group"), it.getString("groupNote"), readRoutine(it))
}

fun splits(templates: List<Template>): List<Split> = templates.groupBy(Template::group).map { (name, own) ->
    Split(name, own.first().groupNote, own.map(Template::routine))
}

/** Examples the first version added on its own and that were never touched or used. */
fun unusedExamples(workspace: Workspace, templates: List<Template>): List<Routine> {
    val examples = templates.map { it.routine.id }.toSet()
    val done = lastDone(workspace.workouts)
    return workspace.routines.filter { !it.archived && it.updatedAt == 1L && it.id in examples && it.id !in done }
}
