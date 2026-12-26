package app.onepunch.domain

class HistoryConflict(title: String) :
    Refusal("O treino “$title” já existe com conteúdo diferente. Nada foi alterado neste aparelho.")

/** The later edit wins and a tie keeps the local copy. */
private fun <T> mergeNewer(local: List<T>, remote: List<T>, id: (T) -> String, updatedAt: (T) -> Long): List<T> {
    val all = local.associateByTo(LinkedHashMap(), id)
    for (record in remote) {
        val own = all[id(record)]
        if (own == null || updatedAt(record) > updatedAt(own)) all[id(record)] = record
    }
    return all.values.toList()
}

private fun mergeExercises(local: Workspace, remote: Workspace) =
    mergeNewer(local.exercises, remote.exercises, OwnExercise::id, OwnExercise::updatedAt)

/** Finished workouts never change, so a different copy stops everything. */
fun mergeWorkouts(local: List<Workout>, remote: List<Workout>): List<Workout> {
    val all = local.associateByTo(LinkedHashMap(), Workout::id)
    for (workout in remote) {
        val own = all[workout.id]
        if (own == null) all[workout.id] = workout else if (own != workout) throw HistoryConflict(own.title)
    }
    return all.values.sortedWith(byRecent)
}

fun mergeWorkspaces(local: Workspace, remote: Workspace, now: Long): Workspace = Workspace(
    // First, because it is the one that can refuse.
    workouts = mergeWorkouts(local.workouts, remote.workouts),
    routines = mergeNewer(local.routines, remote.routines, Routine::id, Routine::updatedAt),
    exercises = mergeExercises(local, remote),
    lastSyncedAt = now,
)

private const val SUFFIX = " (backup)"

/** What restoring a backup would do. Nothing is written until the user accepts. */
data class RestorePlan(
    val workspace: Workspace,
    /** Set only when it came from the file. What is on this device always stays. */
    val active: Active?,
    val draft: Draft?,
    val workoutsAdded: Int,
    val exercisesAdded: Int,
    val routinesAdded: Int,
    val routinesUpdated: Int,
    val routinesCopied: Int,
    val activeKept: Boolean,
    val draftKept: Boolean,
)

fun planRestore(local: Workspace, localActive: Active?, localDraft: Draft?, backup: BackupFile, now: Long): RestorePlan {
    val incoming = backup.workspace
    if (localActive != null && incoming.workouts.any { it.id == localActive.id })
        throw Refusal("O arquivo tem uma versão concluída do treino em andamento. Finalize ou descarte o treino antes de restaurar.")
    val workouts = mergeWorkouts(local.workouts, incoming.workouts)
    val exercises = mergeExercises(local, incoming)
    val routines = local.routines.associateByTo(LinkedHashMap(), Routine::id)
    var (added, updated, copied) = Triple(0, 0, 0)
    for (routine in incoming.routines) {
        val own = routines[routine.id]
        if (own == null) {
            routines[routine.id] = routine
            added++
        } else if (routine.updatedAt > own.updatedAt) {
            routines[routine.id] = routine
            updated++
        } else if (routine.updatedAt == own.updatedAt && !sameRoutine(own, routine)) {
            // Neither is newer, so both stay. Restoring twice must not add it twice.
            val copy = routine.copy(name = routine.name.take(MAX_NAME - SUFFIX.length) + SUFFIX)
            if (routines.values.none { sameRoutine(it.copy(id = copy.id, updatedAt = copy.updatedAt), copy) }) {
                val new = copy.copy(id = newId(), updatedAt = maxOf(now, routine.updatedAt + 1))
                routines[new.id] = new
                copied++
            }
        }
    }
    val active = backup.active?.takeIf { active -> workouts.none { it.id == active.id } }
    return RestorePlan(
        workspace = Workspace(routines.values.toList(), workouts, exercises, lastSyncedAt = null),
        active = active.takeIf { localActive == null },
        draft = backup.draft.takeIf { localDraft == null },
        workoutsAdded = workouts.size - local.workouts.size,
        exercisesAdded = exercises.size - local.exercises.size,
        routinesAdded = added,
        routinesUpdated = updated,
        routinesCopied = copied,
        activeKept = localActive != null && active != null,
        draftKept = localDraft != null && backup.draft != null,
    )
}
