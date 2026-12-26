package app.onepunch.domain

import app.onepunch.refused
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val known = setOf("squat", "bench-press")
    private val spec = Spec("squat", 3, 8)
    private val routine = Routine("r", "Pernas", updatedAt = 10, exercises = listOf(spec))
    private val set = DoneSet("s", "squat", 0.0, 10)
    private val workout = Workout("w", "r", "Treino", 1, 2, 2, "Nota", listOf(set))
    private val own = OwnExercise("custom-1", "Remada cavalinho", "Costas", "Barra", updatedAt = 5)
    private val active = Active("a", title = "", startedAt = 3, restUntil = 90_000, restTotal = 90, focus = "squat", exercises = listOf(spec), sets = listOf(OpenSet("p", "squat", "20,", "")))
    private val draft = Draft(routine, routine.copy(name = "", exercises = listOf(spec.copy(sets = 0))), isNew = false)
    private val everything = BackupFile(Workspace(listOf(routine), listOf(workout), listOf(own), 7), active, draft, 100)

    private fun write(backup: BackupFile = everything) = writeBackup(backup.workspace, backup.active, backup.draft, backup.exportedAt)
    private fun plan(local: Workspace = Workspace(), active: Active? = null, draft: Draft? = null, backup: BackupFile = everything, now: Long = 30) =
        planRestore(local, active, draft, backup, now)

    @Test
    fun `a backup brings back everything, half-typed numbers included`() {
        assertEquals(everything, readBackup(write(), known))
    }

    @Test
    fun `files from the first version still restore`() {
        val file = JSONObject(write()).put("version", 1)
        file.getJSONObject("workspace").put("version", 1).remove("exercises")
        file.getJSONObject("workspace").getJSONObject("active").run { remove("restTotal"); remove("focus") }
        file.getJSONObject("routineDraft").put("version", 1)
        val restored = readBackup(file.toString(), known)
        assertEquals(everything.workspace.copy(exercises = emptyList()), restored.workspace)
        assertEquals(active.copy(restTotal = null, focus = null) to draft, restored.active to restored.draft)
    }

    @Test
    fun `damaged or foreign files are refused as a whole`() {
        fun wrong(message: String, change: (file: JSONObject, content: JSONObject) -> Unit) {
            val file = JSONObject(write())
            change(file, file.getJSONObject("workspace"))
            refused(message) { readBackup(file.toString(), known) }
        }
        fun JSONObject.first(name: String) = getJSONArray(name).getJSONObject(0)
        wrong("não é um backup") { file, _ -> file.put("format", "other") }
        wrong("recuperação") { file, _ -> file.put("format", "onepunch.recovery") }
        wrong("mais nova") { file, _ -> file.put("version", 3) }
        wrong("incompleto") { file, _ -> file.remove("routineDraft") }
        wrong("incompleto") { _, content -> content.remove("active") }
        wrong("danificado") { _, content -> content.put("active", "broken") }
        wrong("danificado") { _, content -> content.first("routines").first("exercises").put("sets", 2.5) }
        wrong("danificado") { _, content -> content.first("workouts").first("sets").put("weight", -1) }
        wrong("danificado") { _, content -> content.first("workouts").first("sets").put("kind", "drop") }
        wrong("repetidos") { _, content -> content.getJSONArray("workouts").put(content.first("workouts")) }
        wrong("repetidos") { _, content -> content.first("routines").getJSONArray("exercises").put(spec.json()) }
        wrong("não conhece") { _, content -> content.first("workouts").first("sets").put("exerciseId", "unknown") }
        wrong("rotina inválida") { _, content -> content.first("routines").put("name", "") }
        wrong("concluído inválido") { _, content -> content.first("workouts").put("sets", JSONArray()) }
        wrong("em andamento do backup") { _, content -> content.getJSONObject("active").put("id", "w") }
        wrong("data") { file, _ -> file.put("exportedAt", 0) }
        for (text in listOf("{broken", "", "[]", write() + "}")) refused("não é um backup") { readBackup(text, known) }
        refused("8 MB") { readBackup(" ".repeat(MAX_BYTES + 1), known) }
    }

    @Test
    fun `restoring into an empty app brings everything, and twice changes nothing`() {
        val first = plan()
        assertEquals(active to draft, first.active to first.draft)
        assertEquals(Triple(1, 1, 1), Triple(first.workoutsAdded, first.routinesAdded, first.exercisesAdded))
        assertNull(first.workspace.lastSyncedAt)
        val second = plan(first.workspace, first.active, first.draft)
        assertEquals(Triple(0, 0, 0), Triple(second.workoutsAdded, second.routinesAdded, second.routinesCopied))
        assertEquals(first.workspace, second.workspace)
    }

    @Test
    fun `what is on this device wins over the file`() {
        val plan = plan(active = active.copy(id = "mine"), draft = draft.copy(isNew = true))
        assertNull(plan.active)
        assertNull(plan.draft)
        assertTrue(plan.activeKept && plan.draftKept)
    }

    @Test
    fun `a workout finished here is not reopened by an older file`() {
        assertNull(plan(Workspace(workouts = listOf(workout.copy(id = "a")))).active)
        refused("Finalize ou descarte") { plan(active = active.copy(id = "w")) }
    }

    @Test
    fun `different history under the same ID refuses the whole file`() {
        refused("conteúdo diferente") { plan(Workspace(workouts = listOf(workout.copy(sets = listOf(set.copy(weight = 10.0)))))) }
    }

    @Test
    fun `newer routines win and equal dates keep both, once`() {
        val local = Workspace(routines = listOf(routine))
        fun file(changed: Routine) = everything.copy(workspace = Workspace(routines = listOf(changed)))
        fun RestorePlan.names() = workspace.routines.map(Routine::name)
        val newer = plan(local, backup = file(routine.copy(name = "Nova", updatedAt = 20)))
        assertEquals(listOf("Nova") to 1, newer.names() to newer.routinesUpdated)
        val conflict = file(routine.copy(name = "Outra"))
        val both = plan(local, backup = conflict)
        assertEquals(listOf("Pernas", "Outra (backup)") to 1, both.names() to both.routinesCopied)
        val again = plan(both.workspace, backup = conflict, now = 40)
        assertEquals(2 to 0, again.workspace.routines.size to again.routinesCopied)
        assertEquals(listOf("Pernas"), plan(local, backup = file(routine.copy(name = "Velha", updatedAt = 5))).names())
    }

    @Test
    fun `unknown versions and malformed parts are never guessed`() {
        fun one() = JSONObject("""{"version":1,"routines":[],"workouts":[],"active":null,"lastSyncedAt":null}""")
        assertNull(readVersion1(one()).second)
        fun wrong(change: JSONObject.() -> Unit) = refused("não reconhecidos") { readVersion1(one().apply(change)) }
        wrong { remove("active") }
        wrong { put("version", 2) }
        wrong { put("version", "1") }
        wrong { put("active", JSONArray()) }
        wrong { put("active", "x") }
        wrong { put("routines", JSONObject()) }
        wrong { put("lastSyncedAt", "123") }
        wrong { put("lastSyncedAt", 1.5) }
        val stored = JSONObject(write()).getJSONObject("workspace").getJSONArray("workouts").getJSONObject(0)
        wrong { put("workouts", JSONArray().put(JSONObject(stored.toString()).put("endedAt", JSONObject.NULL))) }
        wrong { put("workouts", JSONArray().put(JSONObject(stored.toString()).apply { getJSONArray("sets").getJSONObject(0).put("done", false) })) }
        for (json in listOf(one(), one().put("version", 3))) refused("não reconhecidos") { readWorkspace(json) }
        for (text in listOf("{broken", "", "null", "[]", "{} {}")) refused("arquivo") { readJson(text) }
    }

    @Test
    fun `loads that mean the same are the same record`() {
        val json = JSONObject(write()).getJSONObject("workspace").getJSONArray("workouts").getJSONObject(0)
        val sets = json.put("routineId", "").getJSONArray("sets")
        sets.getJSONObject(0).put("weight", "20,50").put("reps", "010")
        sets.put(JSONObject(sets.getJSONObject(0).toString()).put("id", "z").put("weight", -0.0))
        val read = readWorkout(json)
        assertNull(read.routineId)
        assertEquals(listOf(20.5 to 10, 0.0 to 10), read.sets.map { it.weight to it.reps })
    }

    @Test
    fun `every load that can be typed can be read back`() {
        for (typed in listOf("0,0000001", "0.1234567", "1999,999")) {
            val saved = workout.copy(sets = listOf(set.copy(weight = parseWeight(typed)!!)))
            val text = Workspace(workouts = listOf(saved)).json().toString()
            assertEquals(listOf(saved), readWorkspace(readJson(text)).workouts)
        }
    }
}
