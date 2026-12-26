package app.onepunch.domain

// The records of contract/README.md. All times are epoch milliseconds and all
// loads are kilograms.

/** What a routine plans for one exercise. A range such as 6–8 has a [repsMax]. */
data class Spec(
    val exerciseId: String,
    val sets: Int = 3,
    val reps: Int = 10,
    val repsMax: Int? = null,
    val restSeconds: Int = 90,
    val note: String = "",
)

data class Routine(
    val id: String,
    val name: String,
    val note: String = "",
    val updatedAt: Long,
    val archived: Boolean = false,
    val exercises: List<Spec> = emptyList(),
)

/** An exercise the user created. */
data class OwnExercise(
    val id: String,
    val name: String,
    val muscle: String,
    val equipment: String,
    val description: String = "",
    val updatedAt: Long,
    val archived: Boolean = false,
)

/** A completed set in history. */
data class DoneSet(
    val id: String,
    val exerciseId: String,
    val weight: Double,
    val reps: Int,
    val warmup: Boolean = false,
)

data class Workout(
    val id: String,
    val routineId: String?,
    val title: String,
    val startedAt: Long,
    val endedAt: Long,
    val updatedAt: Long,
    val note: String = "",
    val sets: List<DoneSet>,
)

data class Workspace(
    val routines: List<Routine> = emptyList(),
    val workouts: List<Workout> = emptyList(),
    val exercises: List<OwnExercise> = emptyList(),
    val lastSyncedAt: Long? = null,
)

/** A set of the workout in progress. Its numbers stay exactly as typed. */
data class OpenSet(
    val id: String,
    val exerciseId: String,
    val weight: String,
    val reps: String,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val warmup: Boolean = false,
)

/** The workout in progress. [restUntil] is a deadline, so it survives a restart. */
data class Active(
    val id: String,
    val routineId: String? = null,
    val title: String,
    val startedAt: Long,
    val note: String = "",
    val restUntil: Long? = null,
    val restTotal: Int? = null,
    val focus: String? = null,
    val exercises: List<Spec> = emptyList(),
    val sets: List<OpenSet> = emptyList(),
)

/** A routine being edited. It stays on this device until it is saved. */
data class Draft(val original: Routine, val draft: Routine, val isNew: Boolean)

/** Something the user can fix or should know, in their words. */
open class Refusal(message: String) : Exception(message)
