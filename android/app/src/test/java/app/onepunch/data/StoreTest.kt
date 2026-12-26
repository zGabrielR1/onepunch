package app.onepunch.data

import app.onepunch.builtInIds
import app.onepunch.contract
import app.onepunch.domain.Active
import app.onepunch.domain.OpenSet
import app.onepunch.domain.Routine
import app.onepunch.domain.Spec
import app.onepunch.domain.Workout
import app.onepunch.domain.Workspace
import app.onepunch.domain.editSet
import app.onepunch.domain.json
import app.onepunch.domain.toggleSet
import app.onepunch.refused
import app.onepunch.templates
import app.onepunch.values
import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StoreTest {
    @get:Rule
    val folder = TemporaryFolder()
    private lateinit var files: File
    private val old = mutableMapOf<String, String>()
    private var clock = 1_800_000_000_000
    private val examples = templates.map { it.routine }
    private val version1: JSONObject get() = contract("cases.json").getJSONObject("stateV1").getJSONObject("web")

    @Before
    fun setUp() {
        files = folder.newFolder("files")
    }

    private fun storage() = Storage(files, old::get)
    private fun store(io: CoroutineDispatcher = Dispatchers.Unconfined, exchange: (String, Workspace) -> Workspace = { _, _ -> error("no network") }) = runBlocking {
        Store.open(storage(), templates, builtInIds, CoroutineScope(Dispatchers.Unconfined), io, { ++clock }, exchange)
    }
    private val Store.now get() = state.value
    private fun reopened(): AppState = store().now
    private fun stored(name: String) = File(files, name).takeIf(File::exists)?.readText()
    private fun everything() = files.walk().filter(File::isFile).associate { it.relativeTo(files).path to it.readText() }

    /** Makes every write of this part fail, like a full disk does. */
    private fun block(part: Part) = File(files, "${part.file}.new/blocked").mkdirs()
    private fun unblock(part: Part) = File(files, "${part.file}.new").deleteRecursively()

    private suspend fun Store.addExamples(count: Int): List<Routine> {
        addTemplates(examples.take(count))
        return now.workspace.routines
    }
    private suspend fun Store.startExample(): Routine = addExamples(1)[0].also { start(it) }
    private fun Store.completeAll() = edit { active ->
        active.sets.fold(active) { all, set -> all.editSet(set.id, weight = "50").toggleSet(set.id, ++clock) }
    }

    @Test
    fun `a new device starts empty and writes nothing by itself`() {
        assertEquals(AppState(), store().now)
        assertTrue(everything().isEmpty())
    }

    @Test
    fun `version 1 data moves over once and the original stays`() = runBlocking {
        old["workspace"] = version1.toString()
        old["server"] = "http://192.168.0.4:8097"
        old["routineDraft"] = JSONObject().put("version", 1).put("original", examples[0].json()).put("draft", examples[0].json()).put("isNew", false).toString()
        val before = old.toMap()
        val store = store()
        val state = store.now
        assertEquals(version1.getJSONArray("workouts").length(), state.workspace.workouts.size)
        assertEquals(listOf("22,5", "22,"), state.active!!.sets.map(OpenSet::weight))
        assertEquals(99_000L, state.active!!.restUntil)
        assertEquals(examples[0], state.draft!!.draft)
        assertEquals("http://192.168.0.4:8097", state.settings.server)
        store.discard()
        store.discardDraft()
        assertEquals("the old session must not come back", null to null, reopened().let { it.active to it.draft })
        assertEquals(before, old)
    }

    @Test
    fun `an interrupted move runs again`() {
        old["workspace"] = version1.toString()
        block(Part.WORKSPACE)
        val state = store().now
        assertTrue(state.unsaved && state.workspace.workouts.size == 1)
        assertNull(stored("workspace.json"))
        unblock(Part.WORKSPACE)
        assertEquals(state.copy(unsaved = false), reopened())
        assertTrue(stored("workspace.json") != null)
    }

    @Test
    fun `nothing counts as stored until version 1 has moved in`() = runBlocking {
        old["workspace"] = version1.toString()
        block(Part.WORKSPACE)
        val store = store()
        val id = store.now.active!!.sets[1].id
        store.edit { it.editSet(id, weight = "80") }
        assertTrue("the next start would bring the old session back", store.now.unsaved)
        refused("Não foi possível salvar") { store.discard() }
        assertEquals("80", store.now.active!!.sets[1].weight)
        unblock(Part.WORKSPACE)
        store.edit { it.editSet(id, weight = "82,5") }
        assertFalse(store.now.unsaved)
        assertEquals(store.now, reopened())
    }

    @Test
    fun `unreadable data is shown, exported and kept, never replaced`() = runBlocking {
        for (raw in listOf("{broken", "", """{"version":9}""", """{"version":2,"routines":[],"workouts":[]}}""")) {
            files.deleteRecursively()
            files.mkdirs()
            File(files, "workspace.json").writeText(raw)
            val store = store()
            assertEquals(setOf("workspace.json"), store.now.unreadable)
            assertEquals(raw, stored("workspace.json"))
            assertEquals(raw, JSONObject(store.exportOriginals()).getJSONObject("original").getString("workspace.json"))
            assertFalse(store.now.hasSetAside)
            store.setUnreadableAside()
            assertEquals(emptySet<String>() to true, store.now.let { it.unreadable to it.hasSetAside })
            assertEquals(store.now, reopened())
            assertEquals(listOf(raw), everything().filterKeys { it.startsWith("unreadable") }.values.toList())
            assertTrue(raw in (values(JSONObject(store.exportOriginals()).getJSONObject("original")) as Map<*, *>).values)
        }
    }

    @Test
    fun `unreadable data stays where it is when there is no room to set it aside`() = runBlocking {
        old["workspace"] = version1.toString()
        store()
        File(files, "workspace.json").writeText("{broken")
        val store = store()
        suspend fun full() {
            refused("guardar os dados originais") { store.setUnreadableAside() }
            assertEquals("{broken" to setOf("workspace.json"), stored("workspace.json") to store.now.unreadable)
        }
        // No room for the copy, then none for the empty workspace that takes its place.
        val aside = File(files, "unreadable").apply { writeText("") }
        full()
        aside.delete()
        block(Part.WORKSPACE)
        full()
        unblock(Part.WORKSPACE)
        store.setUnreadableAside()
        assertEquals(0 to 0, reopened().let { it.workspace.workouts.size to it.unreadable.size })
    }

    @Test
    fun `an unreadable version 1 waits for the user and stays where it was`() = runBlocking {
        old["workspace"] = version1.toString()
        old["routineDraft"] = "{broken"
        val store = store()
        assertEquals(setOf("routineDraft"), store.now.unreadable)
        assertTrue("nothing moves before the user decides", everything().isEmpty())
        store.setUnreadableAside()
        assertEquals(listOf(1, 0, null), store.now.let { listOf(it.workspace.workouts.size, it.unreadable.size, it.draft) })
        assertTrue("{broken" in everything().values)
        assertEquals("{broken", old["routineDraft"])
        assertEquals(store.now, reopened())
    }

    @Test
    fun `text that is not text is exported byte by byte`() {
        val bytes = byteArrayOf('{'.code.toByte(), 0xC3.toByte(), 0x28)
        File(files, "draft.json").writeBytes(bytes)
        val store = store()
        assertEquals(setOf("draft.json"), store.now.unreadable)
        val original = JSONObject(runBlocking { store.exportOriginals() }).getJSONObject("original").getString("draft.json (base64)")
        assertTrue(java.util.Base64.getDecoder().decode(original).contentEquals(bytes))
    }

    @Test
    fun `nothing is written while unreadable data waits, not even by a sync`() = runBlocking {
        File(files, "workspace.json").writeText("{broken")
        File(files, "settings.json").writeText("""{"autoSync":true}""")
        val before = everything()
        val store = store(exchange = { _, _ -> Workspace() })
        store.syncIfAutomatic()
        store.sync()
        store.setSettings { it.copy(sound = false) }
        refused("não pôde ser lida") { store.start(null) }
        assertEquals(before, everything())
    }

    @Test
    fun `setting the workspace aside does not bring version 1 back`() = runBlocking {
        old["workspace"] = version1.toString()
        store()
        File(files, "workspace.json").writeText("{broken")
        val store = store()
        store.setUnreadableAside()
        for (state in listOf(store.now, reopened())) assertEquals(0 to 0, state.workspace.workouts.size to state.unreadable.size)
    }

    @Test
    fun `one unreadable part does not hide the others`() = runBlocking {
        store().addExamples(2)
        File(files, "session.json").writeText("{broken")
        assertEquals(2 to setOf("session.json"), reopened().let { it.workspace.routines.size to it.unreadable })
    }

    @Test
    fun `typing is saved on every change and survives a restart`() = runBlocking {
        val store = store()
        val routine = store.startExample()
        val first = store.now.active!!.sets[0]
        for (weight in listOf("2", "22", "22,")) {
            store.edit { it.editSet(first.id, weight = weight) }
            assertEquals(weight, reopened().active!!.sets[0].weight)
        }
        store.edit { it.toggleSet(first.id, 5000) }
        assertEquals(store.now.active, reopened().active)
        assertTrue(reopened().active!!.restUntil!! > 5000)
        refused("em andamento") { store.start(routine) }
    }

    @Test
    fun `a full disk keeps the screen and warns, then catches up`() = runBlocking {
        val store = store()
        store.startExample()
        val id = store.now.active!!.sets[0].id
        block(Part.ACTIVE)
        store.edit { it.editSet(id, weight = "80") }
        assertEquals("80" to true, store.now.let { it.active!!.sets[0].weight to it.unsaved })
        unblock(Part.ACTIVE)
        store.setSettings { it.copy(sound = false) }
        assertFalse(store.now.unsaved)
        assertEquals("80" to false, reopened().let { it.active!!.sets[0].weight to it.settings.sound })
    }

    @Test
    fun `a workout that could not be stored is not finished`() = runBlocking {
        val store = store()
        store.startExample()
        store.completeAll()
        val before = store.now.active
        block(Part.WORKSPACE)
        refused("Não foi possível salvar") { store.finish() }
        assertEquals(before to emptyList<Workout>(), store.now.let { it.active to it.workspace.workouts })
        unblock(Part.WORKSPACE)
        assertEquals(before, reopened().active)
        val workout = store.finish()
        assertEquals(null to listOf(workout), reopened().let { it.active to it.workspace.workouts })
        assertFalse(store.now.unsaved)
    }

    @Test
    fun `when only the second step fails the first is taken back`() = runBlocking {
        val store = store()
        store.addExamples(1)
        val before = store.now
        store.openDraft()
        store.editDraft { it.copy(name = "Nova", exercises = listOf(Spec("squat"))) }
        val draft = store.now.draft
        // A folder in the way: the draft can neither be replaced nor removed.
        File(files, "draft.json").delete()
        File(files, "draft.json/in-the-way").mkdirs()
        refused("Não foi possível salvar") { store.saveDraft() }
        assertEquals(before.workspace to draft, store.now.let { it.workspace to it.draft })
        assertEquals(before.workspace, reopened().workspace)
    }

    @Test
    fun `closing between the two steps of finishing loses nothing and repeats nothing`() = runBlocking {
        val store = store()
        store.startExample()
        store.completeAll()
        val session = stored("session.json")!!
        store.finish()
        File(files, "session.json").writeText(session)
        assertEquals(null to 1, reopened().let { it.active to it.workspace.workouts.size })
        assertNull(stored("session.json"))
    }

    @Test
    fun `finishing can take the changes back to the routine`() = runBlocking {
        val store = store()
        val routine = store.startExample()
        val dropped = routine.exercises[0].exerciseId
        store.edit { it.copy(exercises = it.exercises.drop(1), sets = it.sets.filter { set -> set.exerciseId != dropped }) }
        store.completeAll()
        store.finish(updateRoutine = true)
        val updated = store.now.workspace.routines[0]
        assertEquals(routine.exercises.drop(1), updated.exercises)
        assertTrue(updated.updatedAt > routine.updatedAt)
        store.start(updated)
        store.completeAll()
        store.finish()
        assertEquals(updated, store.now.workspace.routines[0])
    }

    @Test
    fun `rest and notes changed during a workout also change its routine`() = runBlocking {
        val store = store()
        val (routine, other) = store.addExamples(2)
        store.start(routine)
        store.editPlan(routine.exercises[0].exerciseId) { it.copy(note = "Banco 4", restSeconds = 60) }
        val expected = listOf(routine.exercises[0].copy(note = "Banco 4", restSeconds = 60)) + routine.exercises.drop(1)
        val saved = reopened()
        assertEquals(expected, saved.active!!.exercises)
        assertEquals(listOf(expected, other.exercises), saved.workspace.routines.map(Routine::exercises))
    }

    @Test
    fun `drafts are saved, resumed and never overwritten by another`() = runBlocking {
        val store = store()
        val routine = store.addExamples(1)[0]
        assertTrue(store.openDraft(routine))
        store.editDraft { it.copy(name = "") }
        assertFalse(store.openDraft())
        assertEquals("", reopened().draft!!.draft.name)
        refused("nome") { store.saveDraft() }
        store.editDraft { it.copy(name = "Novo nome") }
        store.saveDraft()
        assertEquals(null to "Novo nome", reopened().let { it.draft to it.workspace.routines[0].name })
        store.openDraft(store.now.workspace.routines[0], copy = true)
        store.saveDraft()
        assertEquals(2, store.now.workspace.routines.size)
    }

    @Test
    fun `what is typed while a result is being stored is kept`() = runBlocking {
        val io = Waiting()
        val store = store(io)
        fun act(action: suspend () -> Unit) = CoroutineScope(Dispatchers.Unconfined).launch { action() }
        act { store.start(null) }
        io.run()
        act { store.addTemplates(examples.take(1)) }
        store.edit { it.copy(note = "Ombro") }
        store.edit { it.copy(note = "Ombro ok") }
        assertEquals("Ombro ok" to 0, store.now.let { it.active!!.note to it.workspace.routines.size })
        io.run()
        assertEquals("Ombro ok" to 1, store.now.let { it.active!!.note to it.workspace.routines.size })
        assertEquals("Ombro ok" to 1, reopened().let { it.active!!.note to it.workspace.routines.size })
    }

    /** Holds disk work until the test lets it go. */
    private class Waiting : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        private var open = true
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (open) block.run() else queue += block
        }
        fun run() {
            while (queue.isNotEmpty()) queue.removeAt(0).run()
            open = false
        }
    }

    @Test
    fun `sync sends only finished things and merges into what is here now`() = runBlocking {
        val remote = examples[1].copy(id = "remote", updatedAt = 5)
        var sent: Workspace? = null
        lateinit var store: Store
        store = store { address, workspace ->
            assertEquals("casa:8097", address)
            sent = workspace
            store.edit { it.copy(note = "Durante") }
            Workspace(routines = listOf(remote))
        }
        store.setSettings { it.copy(server = "casa:8097") }
        store.start(null)
        store.sync()
        assertEquals(Workspace(), sent)
        val state = store.now
        assertEquals(listOf(remote) to "Durante", state.workspace.routines to state.active!!.note)
        assertTrue(state.workspace.lastSyncedAt != null && !state.syncing && state.syncError == null)
    }

    @Test
    fun `restoring keeps a safety copy of what was here`() = runBlocking {
        val source = store()
        source.startExample()
        source.completeAll()
        source.finish()
        val file = source.exportBackup()
        files.deleteRecursively()
        val store = store()
        store.addTemplates(listOf(examples[1]))
        val (backup, plan) = store.previewRestore(file)
        assertEquals(1 to 1, plan.workoutsAdded to plan.routinesAdded)
        assertEquals("a preview changes nothing", 1, store.now.workspace.routines.size)
        store.restore(backup)
        assertEquals(2 to 1, store.now.workspace.let { it.routines.size to it.workouts.size })
        val safety = JSONObject(store.safetyCopy()!!).getJSONObject("workspace")
        assertEquals(1 to 0, safety.getJSONArray("routines").length() to safety.getJSONArray("workouts").length())
        assertTrue(reopened().hasSafetyCopy)
    }

    @Test
    fun `the user's own exercises can be created, edited and hidden`() = runBlocking {
        val store = store()
        refused("nome") { store.saveExercise(null, " ", "Core", "Polia", "") }
        refused("grupo") { store.saveExercise(null, "Remada", "", "Polia", "") }
        val made = store.saveExercise(null, " Remada cavalinho ", "Costas", "Barra", "")
        assertTrue(made.id.startsWith("custom-") && made.name == "Remada cavalinho")
        store.saveExercise(made.id, "Remada baixa cavalinho", "Costas", "Barra", "")
        store.archiveExercise(made.id)
        assertEquals(listOf("Remada baixa cavalinho" to true), reopened().workspace.exercises.map { it.name to it.archived })
    }

    @Test
    fun `examples left by the first version can be archived together`() = runBlocking {
        old["workspace"] = version1.put("routines", Workspace(routines = examples).json().getJSONArray("routines")).put("active", JSONObject.NULL).toString()
        val store = store()
        store.archiveExamples()
        // One of the seventeen was used in the stored workout.
        assertEquals(listOf("upper-a"), store.now.workspace.routines.filterNot(Routine::archived).map(Routine::id))
    }

    @Test
    fun `odd preferences fall back to their defaults`() {
        File(files, "settings.json").writeText("""{"bars":{"barbell":"20","ez":8},"plates":[20,3,10],"sound":"yes","autoSync":true}""")
        val settings = reopened().settings
        val default = Settings()
        assertEquals(default.gear.bars.copy(ez = 8.0) to listOf(20.0, 10.0), settings.gear.bars to settings.gear.plates)
        assertEquals(default.copy(gear = settings.gear, autoSync = true), settings)
        assertEquals(settings, readSettings(settings.json().toString()))
        for (damaged in listOf("{broken".toByteArray(), byteArrayOf(0xC3.toByte(), 0x28))) {
            File(files, "settings.json").writeBytes(damaged)
            assertEquals(default to emptySet<String>(), reopened().let { it.settings to it.unreadable })
        }
    }

    @Test
    fun `a session without its version is not guessed`() {
        File(files, "session.json").writeText("""{"active":null}""")
        assertEquals(null as Active? to setOf("session.json"), reopened().let { it.active to it.unreadable })
    }
}
