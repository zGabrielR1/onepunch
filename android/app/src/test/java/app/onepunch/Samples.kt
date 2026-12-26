package app.onepunch

import app.onepunch.domain.Active
import app.onepunch.domain.DoneSet
import app.onepunch.domain.Exercise
import app.onepunch.domain.OpenSet
import app.onepunch.domain.Refusal
import app.onepunch.domain.Routine
import app.onepunch.domain.Spec
import app.onepunch.domain.Template
import app.onepunch.domain.Workout
import app.onepunch.domain.readCatalog
import app.onepunch.domain.readTemplates
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assert.fail

// Invented records shared by the tests. Tests run in android/app.

fun shared(name: String) = File("../../shared/$name").readText()
fun contract(name: String) = JSONObject(File("../../contract/$name").readText())

val builtIn: List<Exercise> by lazy { readCatalog(shared("catalog.json")) }
val templates: List<Template> by lazy { readTemplates(shared("routines.json")) }
val builtInIds: Set<String> by lazy { builtIn.map(Exercise::id).toSet() }

fun open(id: String, exerciseId: String, weight: String, reps: String, warmup: Boolean = false) =
    OpenSet(id, exerciseId, weight, reps, warmup = warmup)

fun done(id: String, exerciseId: String, weight: String, reps: String, warmup: Boolean = false, at: Long? = null) =
    OpenSet(id, exerciseId, weight, reps, done = true, doneAt = at, warmup = warmup)

fun saved(id: String, exerciseId: String, weight: Number, reps: Int, warmup: Boolean = false) =
    DoneSet(id, exerciseId, weight.toDouble(), reps, warmup)

fun workout(id: String, endedAt: Long, vararg sets: DoneSet, title: String = "Anterior", startedAt: Long = 1, routineId: String? = null, note: String = "") =
    Workout(id, routineId, title, startedAt, endedAt, endedAt, note, sets.toList())

val legs = Routine(
    id = "r",
    name = "Pernas",
    updatedAt = 1,
    exercises = listOf(Spec("squat", 2, 5, restSeconds = 120), Spec("leg-press", 1, 8, restSeconds = 0)),
)

fun session(vararg sets: OpenSet) =
    Active("a", "r", "Pernas", startedAt = 1000, note = "Ombro ok", exercises = legs.exercises, sets = sets.toList())

/** JSON as plain values, because Android's own classes cannot be compared. */
fun values(json: Any?): Any? = when (json) {
    is JSONObject -> json.keys().asSequence().associateWith { values(json.opt(it)) }
    is JSONArray -> List(json.length()) { values(json.opt(it)) }
    is Number -> json.toDouble()
    JSONObject.NULL -> null
    else -> json
}

/** Runs [action], which must be refused, and checks what the user would read. */
fun refused(message: String, action: suspend () -> Unit) {
    try {
        runBlocking { action() }
    } catch (error: Refusal) {
        assertTrue("“${error.message}” should mention “$message”", message in error.message!!)
        return
    }
    fail("Should have been refused: $message")
}
