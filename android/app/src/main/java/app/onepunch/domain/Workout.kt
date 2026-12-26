package app.onepunch.domain

// The workout in progress. Every function returns a new session and leaves the
// one it was given alone.

const val DEFAULT_REST = 90
const val MAX_SETS = 20

private fun openSet(exerciseId: String, weight: String, reps: String, warmup: Boolean) =
    OpenSet(newId(), exerciseId, weight, reps, warmup = warmup)

/** Sets for a planned exercise, filled from the last time it was done. */
fun plannedSets(spec: Spec, workouts: List<Workout>): List<OpenSet> {
    val last = lastSession(workouts, spec.exerciseId)
    val working = last?.sets.orEmpty()
    val warmups = last?.all.orEmpty().filter(DoneSet::warmup)
    return warmups.map { openSet(spec.exerciseId, inputText(it.weight), "${it.reps}", warmup = true) } +
        List(spec.sets) { i ->
            val set = working.getOrNull(i) ?: working.lastOrNull()
            openSet(spec.exerciseId, set?.let { inputText(it.weight) }.orEmpty(), "${set?.reps ?: spec.reps}", warmup = false)
        }
}

fun startWorkout(routine: Routine?, workouts: List<Workout>, now: Long): Active {
    val exercises = routine?.exercises.orEmpty()
    return Active(
        id = newId(),
        routineId = routine?.id,
        title = routine?.name ?: "Treino livre",
        startedAt = now,
        exercises = exercises,
        sets = exercises.flatMap { plannedSets(it, workouts) },
    )
}

/** Same exercises, loads and reps as a finished workout, all pending again. */
fun repeatWorkout(workout: Workout, now: Long): Active {
    if (workout.sets.isEmpty()) throw Refusal("Este treino não tem séries para repetir.")
    val exercises = workout.sets.groupBy(DoneSet::exerciseId).map { (exerciseId, sets) ->
        val working = sets.filterNot(DoneSet::warmup)
        // History does not store rest times, so a repeated workout starts at the default.
        Spec(exerciseId, working.size.coerceIn(1, MAX_SETS), (working.firstOrNull() ?: sets.first()).reps, restSeconds = DEFAULT_REST)
    }
    val sets = workout.sets.map { openSet(it.exerciseId, inputText(it.weight), "${it.reps}", it.warmup) }
    return Active(newId(), workout.routineId, workout.title, now, exercises = exercises, sets = sets.inOrderOf(exercises))
}

private fun List<OpenSet>.inOrderOf(exercises: List<Spec>): List<OpenSet> {
    val order = exercises.withIndex().associate { (i, spec) -> spec.exerciseId to i }
    return sortedBy { order[it.exerciseId] ?: Int.MAX_VALUE }
}

fun Active.spec(exerciseId: String): Spec? = exercises.find { it.exerciseId == exerciseId }
fun Active.setsOf(exerciseId: String): List<OpenSet> = sets.filter { it.exerciseId == exerciseId }

/** The exercise on screen: the chosen one, or the first with something left to do. */
val Active.focused: String?
    get() = focus?.takeIf { spec(it) != null }
        ?: (exercises.find { nextPending(it.exerciseId) != null } ?: exercises.firstOrNull())?.exerciseId

fun Active.nextPending(exerciseId: String): OpenSet? = sets.find { it.exerciseId == exerciseId && !it.done }

/** The next exercise with pending sets, looking forward first and then from the top. */
fun Active.nextExercise(exerciseId: String): String? {
    val at = exercises.indexOfFirst { it.exerciseId == exerciseId }
    return (exercises.drop(at + 1) + exercises.take(at.coerceAtLeast(0))).find { nextPending(it.exerciseId) != null }?.exerciseId
}

/** The set that comes next in the order the screen offers them. */
fun Active.upNext(): OpenSet? =
    focused?.let { nextPending(it) ?: nextExercise(it)?.let(::nextPending) }

// ---- Sets

fun Active.editSet(setId: String, weight: String? = null, reps: String? = null): Active {
    val at = sets.indexOfFirst { it.id == setId }
    if (at < 0) return this
    val before = sets[at]
    return copy(
        sets = sets.mapIndexed { i, set ->
            when {
                // Changing a completed set makes it pending: it has to be confirmed again.
                i == at -> before.copy(weight = weight ?: before.weight, reps = reps ?: before.reps, done = false, doneAt = null)
                // Straight sets move together. A pyramid has different loads, so it does not.
                weight != null && !before.done && i > at && !set.done && set.exerciseId == before.exerciseId &&
                    set.warmup == before.warmup && set.weight == before.weight -> set.copy(weight = weight)
                else -> set
            }
        },
    )
}

fun Active.addSet(exerciseId: String, warmup: Boolean = false): Active {
    val spec = spec(exerciseId) ?: return this
    val last = sets.lastOrNull { it.exerciseId == exerciseId && it.warmup == warmup }
    val set = openSet(exerciseId, last?.weight.orEmpty(), last?.reps ?: "${spec.reps}", warmup)
    val firstWorking = sets.indexOfFirst { it.exerciseId == exerciseId && !it.warmup }
    val lastOwn = sets.indexOfLast { it.exerciseId == exerciseId }
    val at = if (warmup && firstWorking >= 0) firstWorking else if (lastOwn < 0) sets.size else lastOwn + 1
    return copy(sets = (sets.take(at) + set + sets.drop(at)).inOrderOf(exercises))
}

fun Active.removeSet(setId: String): Active = copy(sets = sets.filterNot { it.id == setId })

fun Active.setWarmup(setId: String, warmup: Boolean): Active =
    copy(sets = sets.map { if (it.id == setId) it.copy(warmup = warmup) else it })

fun Active.toggleSet(setId: String, now: Long): Active {
    val target = sets.find { it.id == setId } ?: return this
    if (!target.done && setProblem(target.weight, target.reps) != null) return this
    val changed = if (target.done) target.copy(done = false, doneAt = null) else target.copy(done = true, doneAt = now)
    val next = copy(sets = sets.map { if (it.id == setId) changed else it })
    // Warm-ups flow into the next set, and nothing is left to rest for at the end.
    if (target.done || target.warmup) return next
    if (next.sets.all(OpenSet::done)) return next.stopRest()
    return next.runRest(spec(target.exerciseId)?.restSeconds ?: DEFAULT_REST, now)
}

// ---- Rest. The deadline is stored, never a countdown, so it survives a restart.

fun Active.stopRest(): Active = copy(restUntil = null, restTotal = null)

fun Active.runRest(seconds: Int, now: Long): Active =
    if (seconds > 0) copy(restUntil = now + seconds * 1000L, restTotal = seconds) else stopRest()

fun Active.adjustRest(seconds: Int, now: Long): Active {
    val deadline = restUntil ?: return this
    // More time on a finished rest counts from the tap. Less time never revives it.
    val until = maxOf(deadline, now) + seconds * 1000L
    if (until <= now || (seconds < 0 && deadline <= now)) return stopRest()
    val left = ((until - now + 999) / 1000).toInt()
    return copy(restUntil = until, restTotal = maxOf(1, (restTotal ?: 0) + seconds, left))
}

// ---- Exercises

fun Active.addExercise(spec: Spec, workouts: List<Workout>): Active =
    if (spec(spec.exerciseId) != null) this
    else copy(exercises = exercises + spec, sets = sets + plannedSets(spec, workouts))

fun Active.removeExercise(exerciseId: String): Active = copy(
    exercises = exercises.filterNot { it.exerciseId == exerciseId },
    sets = sets.filterNot { it.exerciseId == exerciseId },
)

fun Active.moveExercise(exerciseId: String, direction: Int): Active {
    val from = exercises.indexOfFirst { it.exerciseId == exerciseId }
    val to = from + direction
    if (from < 0 || to !in exercises.indices) return this
    val moved = exercises.toMutableList().apply { add(to, removeAt(from)) }
    return copy(exercises = moved, sets = sets.inOrderOf(moved))
}

/** Swaps what is still pending. Sets already done stay under the original exercise. */
fun Active.replaceExercise(exerciseId: String, replacementId: String, workouts: List<Workout>): Active {
    val at = exercises.indexOfFirst { it.exerciseId == exerciseId }
    if (at < 0) throw Refusal("O exercício original não está mais neste treino.")
    if (spec(replacementId) != null) throw Refusal("O exercício escolhido já está neste treino.")
    val original = exercises[at]
    val (done, open) = setsOf(exerciseId).partition(OpenSet::done)
    val pending = open.count { !it.warmup }
    if (done.isNotEmpty() && pending == 0) throw Refusal("Este exercício não tem séries pendentes para trocar.")
    // The plan carries over; a note about the old exercise does not.
    val replacement = original.copy(exerciseId = replacementId, sets = if (pending > 0) pending else original.sets, note = "")
    val kept = if (done.isEmpty()) emptyList() else listOf(original.copy(sets = done.count { !it.warmup }.coerceAtLeast(1)))
    val changed = exercises.take(at) + kept + replacement + exercises.drop(at + 1)
    val left = sets.filter { it.exerciseId != exerciseId || it.done }
    return copy(focus = replacementId, exercises = changed, sets = (left + plannedSets(replacement, workouts)).inOrderOf(changed))
}

fun Active.editExercise(exerciseId: String, change: (Spec) -> Spec): Active =
    copy(exercises = exercises.map { if (it.exerciseId == exerciseId) change(it).tidy() else it })

/** Fields without a value are left out instead of stored empty. */
fun Spec.tidy(): Spec = copy(repsMax = repsMax?.takeIf { it > reps }, note = if (note.isBlank()) "" else note)

// ---- Finishing

private fun OpenSet.finished(): DoneSet? {
    if (!done || setProblem(weight, reps) != null) return null
    return DoneSet(id, exerciseId, parseWeight(weight)!!, parseReps(reps)!!, warmup)
}

data class ReviewedExercise(val exerciseId: String, val sets: List<DoneSet>, val left: Int)
data class Review(val included: List<DoneSet>, val left: Int, val volume: Double, val exercises: List<ReviewedExercise>)

/** What would be saved right now, and what would be left out. */
fun Active.review(): Review {
    val ordered = sets.inOrderOf(exercises)
    val included = ordered.mapNotNull(OpenSet::finished)
    val order = (exercises.map(Spec::exerciseId) + ordered.map(OpenSet::exerciseId)).distinct()
    return Review(
        included = included,
        left = sets.size - included.size,
        volume = volume(included),
        exercises = order.map { exerciseId ->
            val own = included.filter { it.exerciseId == exerciseId }
            ReviewedExercise(exerciseId, own, setsOf(exerciseId).size - own.size)
        },
    )
}

private const val FORGOTTEN = 20 * 60_000L

/** When the last set was long ago the workout probably ended then, not now. */
fun Active.lastSetTime(now: Long): Long? =
    sets.filter(OpenSet::done).mapNotNull(OpenSet::doneAt).maxOrNull()?.takeIf { now - it > FORGOTTEN }

data class Finished(val workspace: Workspace, val workout: Workout)

fun finishWorkout(workspace: Workspace, active: Active, now: Long, endedAt: Long = now): Finished {
    if (workspace.workouts.any { it.id == active.id }) throw Refusal("Este treino já está no histórico. Nada foi alterado.")
    val included = active.review().included
    if (included.isEmpty()) throw Refusal("Conclua pelo menos uma série para salvar o treino.")
    val title = active.title.trim()
    if (title.isEmpty()) throw Refusal("Dê um nome ao treino antes de salvar.")
    val workout = Workout(
        id = active.id,
        routineId = active.routineId,
        title = title,
        startedAt = active.startedAt,
        endedAt = maxOf(endedAt, active.startedAt),
        updatedAt = now,
        note = active.note.trim(),
        sets = included,
    )
    return Finished(workspace.copy(workouts = (workspace.workouts + workout).sortedWith(byRecent)), workout)
}

/** True when this session was already saved and only its cleanup is missing. */
fun alreadyFinished(workspace: Workspace, active: Active): Boolean =
    workspace.workouts.find { it.id == active.id }?.sets == active.review().included

// ---- Bringing changes made during a workout back to its routine

fun Active.plan(): List<Spec> = exercises
    .map { spec -> spec.copy(sets = setsOf(spec.exerciseId).count { !it.warmup }.coerceAtMost(MAX_SETS)).tidy() }
    .filter { it.sets > 0 }

data class Resized(val exerciseId: String, val from: Int, val to: Int)
data class Changes(val added: List<String>, val removed: List<String>, val resized: List<Resized>, val reordered: Boolean)

/** What differs from the routine, or null. */
fun sessionChanges(routine: Routine, active: Active): Changes? {
    val before = routine.exercises.associateBy(Spec::exerciseId)
    val after = active.plan().associateBy(Spec::exerciseId)
    if (after.isEmpty()) return null
    val changes = Changes(
        added = after.keys.filter { it !in before },
        removed = before.keys.filter { it !in after },
        resized = after.values.mapNotNull { spec ->
            before[spec.exerciseId]?.takeIf { it.sets != spec.sets }?.let { Resized(spec.exerciseId, it.sets, spec.sets) }
        },
        reordered = before.keys.filter { it in after } != after.keys.filter { it in before },
    )
    return changes.takeIf { it.added.isNotEmpty() || it.removed.isNotEmpty() || it.resized.isNotEmpty() || it.reordered }
}
