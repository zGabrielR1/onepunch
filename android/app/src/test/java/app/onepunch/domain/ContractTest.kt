package app.onepunch.domain

import app.onepunch.builtIn
import app.onepunch.contract
import app.onepunch.templates
import app.onepunch.values
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The rules in contract/cases.json, which the web client and the server follow too. */
@RunWith(RobolectricTestRunner::class)
class ContractTest {
    private val cases = contract("cases.json")
    private val wording = cases.getJSONObject("wording")

    private fun JSONObject.each(name: String, check: (JSONObject) -> Unit) {
        val list = getJSONArray(name).objects()
        assertTrue(name, list.isNotEmpty())
        list.forEach(check)
    }
    private fun JSONObject.textOrNull(name: String): String? = if (isNull(name)) null else getString(name)
    private fun JSONObject.numberOrNull(name: String): Double? = if (isNull(name)) null else getDouble(name)
    private fun JSONArray.numbers() = List(length(), ::getDouble)
    private fun JSONObject.warmup() = optString("kind") == "warmup"
    private fun spaced(text: String?) = text?.replace('\u00a0', ' ')

    @Test
    fun `typed numbers`() {
        cases.each("weights") { assertEquals(it.toString(), it.numberOrNull("value"), parseWeight(it.getString("text"))) }
        cases.each("reps") { assertEquals(it.toString(), it.numberOrNull("value")?.toInt(), parseReps(it.getString("text"))) }
        cases.each("format") {
            val value = it.getDouble("value")
            assertEquals(it.getString("text"), formatNumber(value))
            assertEquals(it.getString("input"), inputText(value))
            assertEquals(value, parseWeight(inputText(value))!!, 0.0)
        }
        cases.each("validSets") {
            assertEquals(it.toString(), it.getBoolean("valid"), setProblem(it.getString("weight"), it.getString("reps")) == null)
        }
    }

    @Test
    fun volume() = cases.each("volume") { case ->
        val sets = case.getJSONArray("sets").objects().map {
            DoneSet("s", it.getString("exerciseId"), it.getDouble("weight"), it.getInt("reps"), it.warmup())
        }
        assertEquals(case.getString("name"), case.getDouble("volume"), volume(sets), 0.0)
    }

    @Test
    fun plates() = cases.each("plates") {
        val total = it.getDouble("total")
        val bar = loadBar(total, it.getDouble("bar"), it.getJSONArray("plates").numbers(), it.getInt("sides"))
        assertEquals("$total kg", it.getJSONArray("perSide").numbers(), bar.perSide)
        assertEquals("$total kg", it.getDouble("loaded"), bar.loaded, 0.0)
        assertEquals(total - bar.loaded, bar.missing, 0.0)
    }

    @Test
    fun records() = cases.each("records") {
        fun set(pair: JSONArray) = DoneSet("s", "squat", pair.getDouble(0), pair.getInt(1))
        val history = it.getJSONArray("history")
        val kind = recordKind(List(history.length()) { i -> set(history.getJSONArray(i)) }, set(it.getJSONArray("set")))
        assertEquals(it.toString(), it.textOrNull("record"), kind?.name?.lowercase())
    }

    @Test
    fun `sets filled from the last session`() = cases.each("prefill") { case ->
        val spec = readSpec(case.getJSONObject("spec"))
        val last = case.getJSONArray("last").objects().mapIndexed { i, set ->
            DoneSet("s$i", spec.exerciseId, set.getDouble("weight"), set.getInt("reps"), set.warmup())
        }
        val workouts = if (last.isEmpty()) emptyList() else listOf(Workout("w", null, "", 1, 2, 2, "", last))
        val planned = plannedSets(spec, workouts)
        val expected = case.getJSONArray("sets").objects().map { Triple(it.getString("weight"), it.getString("reps"), it.warmup()) }
        assertEquals(case.getString("name"), expected, planned.map { Triple(it.weight, it.reps, it.warmup) })
        assertTrue(planned.none(OpenSet::done) && planned.all { it.exerciseId == spec.exerciseId })
        assertEquals(planned.size, planned.map(OpenSet::id).toSet().size)
    }

    @Test
    fun `next routine`() = cases.each("nextRoutine") { case ->
        val routines = case.getJSONArray("routines").objects().map {
            Routine(it.getString("id"), "", updatedAt = it.getLong("updatedAt"), archived = it.optBoolean("archived"))
        }
        val workouts = case.getJSONArray("workouts").objects().mapIndexed { i, it ->
            Workout("w$i", it.textOrNull("routineId"), "", 1, it.getLong("endedAt"), 1, "", emptyList())
        }
        assertEquals(case.getString("name"), case.textOrNull("next"), nextRoutine(routines, workouts)?.id)
    }

    @Test
    fun `merging two copies`() = cases.each("merge") { case ->
        val name = case.getString("name")
        val local = readCollections(case.getJSONObject("local"))
        val remote = readCollections(case.getJSONObject("remote"))
        val merged = try {
            mergeWorkspaces(local, remote, 5000)
        } catch (_: HistoryConflict) {
            null
        }
        if (case.optBoolean("conflict")) {
            assertNull(name, merged)
        } else {
            fun names(key: String) = case.getJSONObject(key).let { all -> all.keys().asSequence().associateWith(all::getString) }
            assertEquals(name, names("routineNames"), merged!!.routines.associate { it.id to it.name })
            assertEquals(name, names("exerciseNames"), merged.exercises.associate { it.id to it.name })
            assertEquals(name, values(case.getJSONArray("workoutIds")), merged.workouts.map(Workout::id))
            assertEquals(5000L, merged.lastSyncedAt)
        }
    }

    @Test
    fun `data written by version 1 loads without losing anything`() {
        for (client in listOf("web", "android")) {
            val old = cases.getJSONObject("stateV1").getJSONObject(client)
            val (workspace, active) = readVersion1(old)
            val new = workspace.json()
            assertEquals(client, values(old.getJSONArray("routines")), values(new.getJSONArray("routines")))
            assertEquals(client, values(old.getJSONArray("workouts")), values(new.getJSONArray("workouts")))
            assertEquals(client, values(old.opt("lastSyncedAt")), values(new.opt("lastSyncedAt")))
            if (old.isNull("active")) assertNull(active) else assertEquals(client, values(old.getJSONObject("active")), values(active!!.json()))
        }
    }

    @Test
    fun `numbers read the same in both clients`() {
        fun load(case: JSONObject) = Load.of(case.getString("load"))
        wording.each("scheme") {
            assertEquals(it.getString("text"), spaced(Spec("x", it.getInt("sets"), it.getInt("reps"), it.optInt("repsMax").takeIf { max -> max > 0 }).scheme()))
        }
        wording.each("load") { assertEquals(it.getString("text"), spaced(loadText(it.getDouble("weight"), load(it)))) }
        wording.each("sets") { case ->
            val sets = case.getJSONArray("sets").let { all -> List(all.length(), all::getJSONArray) }.map { DoneSet("s", "x", it.getDouble(0), it.getInt(1)) }
            assertEquals(case.getString("text"), spaced(setsText(sets, load(case))))
            if (sets.size == 1) assertEquals(case.getString("text"), spaced(setText(sets.single(), load(case))))
        }
        wording.each("plates") {
            val bar = loadBar(it.getDouble("total"), it.getDouble("bar"), DEFAULT_PLATES, it.getInt("sides"))
            assertEquals(it.getString("text"), spaced(platesText(bar)))
        }
        wording.each("hands") { assertEquals(it.textOrNull("text"), spaced(handsText(it.getDouble("weight"), load(it)))) }
        wording.each("rest") { assertEquals(it.getString("text"), spaced(restLabel(it.getInt("seconds")))) }
        wording.each("duration") { assertEquals(it.getString("text"), spaced(duration(it.getLong("minutes") * 60_000))) }
        wording.each("clock") { assertEquals(it.getString("text"), clock(it.getLong("seconds"))) }
        wording.each("problem") {
            val problem = setProblem(it.getString("weight"), it.getString("reps"))
            assertEquals(it.toString(), it.textOrNull("field"), problem?.field?.name?.lowercase())
            assertEquals(it.optString("text"), problem?.text.orEmpty())
        }
    }

    @Test
    fun `both clients share the same plates and bars`() {
        val design = contract("design.json")
        val plates = design.getJSONArray("plates").objects().map {
            Plate(it.getDouble("kg"), 0xFF000000 or it.getString("color").removePrefix("#").toLong(16), it.getInt("height"), it.getInt("width"))
        }
        assertEquals(plates, PLATES)
        val defaults = design.getJSONObject("defaults")
        assertEquals(defaults.getJSONArray("plates").numbers(), DEFAULT_PLATES)
        val bars = defaults.getJSONObject("bars")
        assertEquals(Bars(bars.getDouble("barbell"), bars.getDouble("ez"), bars.getDouble("smith")), Bars())
    }

    @Test
    fun `the built-in catalogue is complete and consistent`() {
        assertEquals(100, builtIn.map(Exercise::id).toSet().size)
        assertEquals(100, builtIn.map(Exercise::name).toSet().size)
        for (exercise in builtIn) {
            assertTrue(exercise.id, exercise.muscle in GROUPS && exercise.equipment in EQUIPMENT && exercise.description.endsWith("."))
            assertTrue(exercise.id, (exercise.secondary + exercise.target).all { it in TARGETS })
            assertEquals(exercise.id, exercise.load == Load.ASSISTED, isAssisted(exercise.id))
        }
    }

    @Test
    fun `every template can be used as it is`() {
        val known = Catalog(builtIn)
        assertEquals(17, templates.map { it.routine.id }.toSet().size)
        for ((group, note, routine) in templates) {
            assertNull(routine.id, routine.problem())
            assertTrue(routine.id, group.isNotEmpty() && note.isNotEmpty())
            val ids = routine.exercises.map(Spec::exerciseId)
            assertTrue(routine.id, ids.all(known::contains) && ids.toSet().size == ids.size)
        }
        assertEquals(listOf(4, 3, 2, 5, 3), splits(templates).map { it.routines.size })
        assertEquals(listOf(false, false, false, false, true), splits(templates).map(Split::loose))
    }
}
