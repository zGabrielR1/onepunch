package app.onepunch.data

import app.onepunch.domain.Active
import app.onepunch.domain.BackupFile
import app.onepunch.domain.Draft
import app.onepunch.domain.EQUIPMENT
import app.onepunch.domain.GROUPS
import app.onepunch.domain.MAX_NAME
import app.onepunch.domain.OwnExercise
import app.onepunch.domain.Refusal
import app.onepunch.domain.RestorePlan
import app.onepunch.domain.Routine
import app.onepunch.domain.Spec
import app.onepunch.domain.Template
import app.onepunch.domain.Workout
import app.onepunch.domain.Workspace
import app.onepunch.domain.adjustRest
import app.onepunch.domain.asNew
import app.onepunch.domain.editExercise
import app.onepunch.domain.finishWorkout
import app.onepunch.domain.mergeWorkspaces
import app.onepunch.domain.newDraft
import app.onepunch.domain.newId
import app.onepunch.domain.newRoutine
import app.onepunch.domain.plan
import app.onepunch.domain.planRestore
import app.onepunch.domain.readBackup
import app.onepunch.domain.repeatWorkout
import app.onepunch.domain.saveDraft
import app.onepunch.domain.sessionChanges
import app.onepunch.domain.startWorkout
import app.onepunch.domain.stopRest
import app.onepunch.domain.tidy
import app.onepunch.domain.unusedExamples
import app.onepunch.domain.updateRoutine
import app.onepunch.domain.writeBackup
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AppState(
    val saved: Saved = Saved(),
    /** Parts that could not be read. The app asks before going on without them. */
    val unreadable: Set<String> = emptySet(),
    /** The newest changes are on screen but not on disk. */
    val unsaved: Boolean = false,
    val syncing: Boolean = false,
    val syncError: String? = null,
    val hasSafetyCopy: Boolean = false,
    val hasSetAside: Boolean = false,
) {
    val workspace: Workspace get() = saved.workspace
    val active: Active? get() = saved.active
    val draft: Draft? get() = saved.draft
    val settings: Settings get() = saved.settings
}

private const val UNREADABLE = "Uma parte dos seus dados não pôde ser lida. Resolva isso antes de continuar."
private const val NOT_SAVED = "Não foi possível salvar neste aparelho. Libere espaço e tente de novo; nada foi perdido na tela."

/**
 * All app state and the only place that changes it. Everything here runs on the
 * thread of [scope]; only the disk and the network use [io].
 *
 * keep(): what is being typed. The screen always wins; a failed write is reported.
 * commit(): results the user relies on. They only happen if they were stored.
 */
class Store private constructor(
    private val storage: Storage,
    opened: AppState,
    private val templates: List<Template>,
    private val builtInIds: Set<String>,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val now: () -> Long,
    private val exchange: (String, Workspace) -> Workspace,
) {
    private val current = MutableStateFlow(opened)
    val state: StateFlow<AppState> = current.asStateFlow()

    /** One write at a time, in order. */
    private val disk = Mutex()
    private val waiting = mutableSetOf<Part>()
    private var writer: Job? = null

    private fun keep(part: Part, change: (Saved) -> Saved) {
        if (current.value.unreadable.isNotEmpty()) return
        current.update { it.copy(saved = change(it.saved)) }
        waiting += part
        writeSoon()
    }
    private fun writeSoon() {
        if (waiting.isEmpty() || writer?.isActive == true) return
        writer = scope.launch { while (waiting.isNotEmpty() && writeWaiting()) Unit }
    }

    /** Returns when what was typed so far is on disk, or known not to be. */
    suspend fun settle() {
        writer?.join()
    }

    /** Writes the newest value of what changed. What fails waits for the next change. */
    private suspend fun writeWaiting(): Boolean = disk.withLock {
        val parts = waiting.sorted()
        waiting.clear()
        val saved = current.value.saved
        val written = withContext(io) { write(parts, saved) }
        if (!written) waiting += parts
        current.update { it.copy(unsaved = !written) }
        written
    }

    private fun write(parts: List<Part>, saved: Saved): Boolean = try {
        parts.forEach { storage.write(it, saved) }
        true
    } catch (_: IOException) {
        false
    }

    /** Runs to the end once it started, even if the screen that asked for it is gone. */
    private suspend fun commit(change: (Saved) -> Saved) = withContext(NonCancellable) {
        disk.withLock {
            if (current.value.unreadable.isNotEmpty()) throw Refusal(UNREADABLE)
            val before = current.value.saved
            val after = change(before)
            val parts = Part.entries.filter { before.part(it) !== after.part(it) }
            val written = withContext(io) {
                write(parts, after).also { done -> if (!done) parts.forEach { write(listOf(it), before) } }
            }
            if (!written) {
                current.update { it.copy(unsaved = true) }
                throw Refusal(NOT_SAVED)
            }
            // Only what this change touched: something else may have been typed meanwhile.
            waiting -= parts.toSet()
            current.update { state ->
                state.copy(saved = parts.fold(state.saved) { saved, part -> saved.with(part, after) }, unsaved = waiting.isNotEmpty())
            }
        }
        writeSoon()
    }

    private fun Saved.part(part: Part): Any? = when (part) {
        Part.WORKSPACE -> workspace
        Part.ACTIVE -> active
        Part.DRAFT -> draft
        Part.SETTINGS -> settings
    }
    private fun Saved.with(part: Part, from: Saved) = when (part) {
        Part.WORKSPACE -> copy(workspace = from.workspace)
        Part.ACTIVE -> copy(active = from.active)
        Part.DRAFT -> copy(draft = from.draft)
        Part.SETTINGS -> copy(settings = from.settings)
    }

    // ---- Workout in progress

    suspend fun start(routine: Routine?) = begin { startWorkout(routine, it.workspace.workouts, now()) }
    suspend fun repeat(workout: Workout) = begin { repeatWorkout(workout, now()) }

    private suspend fun begin(create: (Saved) -> Active) = commit {
        if (it.active != null) throw Refusal("Finalize ou descarte o treino em andamento antes de começar outro.")
        it.copy(active = create(it))
    }

    fun edit(change: (Active) -> Active) {
        val active = current.value.active ?: return
        val next = change(active)
        if (next != active) keep(Part.ACTIVE) { it.copy(active = next) }
    }
    fun adjustRest(seconds: Int) = edit { it.adjustRest(seconds, now()) }
    fun stopRest() = edit(Active::stopRest)

    /** Rest and notes belong to the plan, so the routine of this workout learns them too. */
    suspend fun editPlan(exerciseId: String, change: (Spec) -> Spec) {
        val routineId = current.value.active?.routineId
        edit { it.editExercise(exerciseId, change) }
        val routine = current.value.workspace.routines.find { it.id == routineId } ?: return
        if (routine.exercises.none { it.exerciseId == exerciseId }) return
        commit { saved ->
            saved.copy(
                workspace = saved.workspace.updateRoutine(routine.id, now()) { own ->
                    own.copy(exercises = own.exercises.map { if (it.exerciseId == exerciseId) change(it).tidy() else it })
                },
            )
        }
    }

    suspend fun discard() = commit { it.copy(active = null) }

    suspend fun finish(endedAt: Long? = null, updateRoutine: Boolean = false): Workout {
        lateinit var workout: Workout
        // History first: see Storage.open for what happens if the app closes in between.
        commit { saved ->
            val active = saved.active ?: throw Refusal("Não há treino em andamento.")
            val time = now()
            val finished = finishWorkout(saved.workspace, active, time, endedAt ?: time)
            workout = finished.workout
            val routine = finished.workspace.routines.find { it.id == active.routineId }
            val workspace =
                if (!updateRoutine || routine == null || sessionChanges(routine, active) == null) finished.workspace
                else finished.workspace.updateRoutine(routine.id, time) { it.copy(exercises = active.plan()) }
            saved.copy(workspace = workspace, active = null)
        }
        syncIfAutomatic()
        return workout
    }

    // ---- Routines

    /** Opens the editor. A draft that is already open is never replaced. */
    suspend fun openDraft(routine: Routine? = null, copy: Boolean = false): Boolean {
        if (current.value.draft != null) return false
        val draft = when {
            routine == null -> newDraft(newRoutine(now()), isNew = true)
            copy -> newDraft(routine.asNew(now()), isNew = true)
            else -> newDraft(routine, isNew = false)
        }
        commit { it.copy(draft = draft) }
        return true
    }
    fun editDraft(change: (Routine) -> Routine) {
        val draft = current.value.draft ?: return
        val next = change(draft.draft)
        if (next != draft.draft) keep(Part.DRAFT) { it.copy(draft = draft.copy(draft = next)) }
    }
    suspend fun discardDraft() = commit { it.copy(draft = null) }

    suspend fun saveDraft(asCopy: Boolean = false): Routine {
        lateinit var routine: Routine
        commit { saved ->
            val result = saveDraft(saved.workspace, saved.draft ?: throw Refusal("Não há rascunho aberto."), now(), asCopy)
            routine = result.routine
            saved.copy(workspace = result.workspace, draft = null)
        }
        return routine
    }

    suspend fun addTemplates(routines: List<Routine>) = commit { saved ->
        val added = routines.map { it.asNew(now()) }
        saved.copy(workspace = saved.workspace.copy(routines = saved.workspace.routines + added))
    }

    suspend fun archiveRoutine(id: String, archived: Boolean = true) = commit { saved ->
        saved.copy(workspace = saved.workspace.updateRoutine(id, now()) { it.copy(archived = archived) })
    }

    suspend fun archiveExamples() = commit { saved ->
        saved.copy(
            workspace = unusedExamples(saved.workspace, templates).fold(saved.workspace) { workspace, example ->
                workspace.updateRoutine(example.id, now()) { it.copy(archived = true) }
            },
        )
    }

    // ---- The user's own exercises

    /** Creates an exercise, or changes the one with this [id]. */
    suspend fun saveExercise(id: String?, name: String, muscle: String, equipment: String, description: String): OwnExercise {
        if (name.trim().length !in 1..MAX_NAME) throw Refusal("Dê um nome de até $MAX_NAME letras ao exercício.")
        if (muscle !in GROUPS || equipment !in EQUIPMENT) throw Refusal("Escolha o grupo muscular e o equipamento.")
        lateinit var exercise: OwnExercise
        commit { saved ->
            val all = saved.workspace.exercises
            val before = all.find { it.id == id }
            exercise = OwnExercise(
                id = before?.id ?: "custom-${newId()}",
                name = name.trim(),
                muscle = muscle,
                equipment = equipment,
                description = description.trim(),
                updatedAt = maxOf(now(), (before?.updatedAt ?: 0) + 1),
            )
            val changed = if (before == null) all + exercise else all.map { if (it.id == before.id) exercise else it }
            saved.copy(workspace = saved.workspace.copy(exercises = changed))
        }
        return exercise
    }

    suspend fun archiveExercise(id: String, archived: Boolean = true) = commit { saved ->
        val changed = saved.workspace.exercises.map {
            if (it.id == id) it.copy(archived = archived, updatedAt = maxOf(now(), it.updatedAt + 1)) else it
        }
        saved.copy(workspace = saved.workspace.copy(exercises = changed))
    }

    fun setSettings(change: (Settings) -> Settings) = keep(Part.SETTINGS) { it.copy(settings = change(it.settings)) }

    // ---- Sync

    suspend fun sync() {
        if (current.value.syncing || current.value.unreadable.isNotEmpty()) return
        current.update { it.copy(syncing = true, syncError = null) }
        try {
            val remote = withContext(io) { exchange(current.value.settings.server, current.value.workspace) }
            // Merged into what is here now, so edits made during the request survive.
            commit { it.copy(workspace = mergeWorkspaces(it.workspace, remote, now())) }
        } catch (error: Refusal) {
            current.update { it.copy(syncError = error.message) }
            throw error
        } finally {
            current.update { it.copy(syncing = false) }
        }
    }

    fun syncIfAutomatic() {
        if (!current.value.settings.autoSync) return
        scope.launch {
            try {
                sync()
            } catch (_: Refusal) {
                // Settings shows what went wrong.
            }
        }
    }

    // ---- Backup and recovery

    suspend fun exportBackup(): String = current.value.saved.let { withContext(io) { it.backup() } }
    private fun Saved.backup() = writeBackup(workspace, active, draft, now())

    /** Says what restoring this file would do. Nothing changes yet. */
    suspend fun previewRestore(text: String): Pair<BackupFile, RestorePlan> {
        val backup = withContext(io) { readBackup(text, builtInIds) }
        return backup to plan(backup, current.value.saved)
    }
    private fun plan(backup: BackupFile, saved: Saved) = planRestore(saved.workspace, saved.active, saved.draft, backup, now())

    suspend fun restore(backup: BackupFile) {
        val before = exportBackup()
        val kept = withContext(io) { runCatching { storage.writeSafetyCopy(before) }.isSuccess }
        if (!kept) throw Refusal("Não foi possível guardar uma cópia do estado atual. Nada foi restaurado.")
        current.update { it.copy(hasSafetyCopy = true) }
        commit { saved ->
            // Planned again: something may have arrived while the user was deciding.
            val plan = plan(backup, saved)
            saved.copy(workspace = plan.workspace, active = saved.active ?: plan.active, draft = saved.draft ?: plan.draft)
        }
    }

    suspend fun safetyCopy(): String? = withContext(io) { storage.safetyCopy() }
    suspend fun exportOriginals(): String = withContext(io) { storage.recoveryFile(now()) }

    /** Reads the files again, for when whatever was wrong with them is gone. */
    suspend fun readAgain() = disk.withLock { current.value = withContext(io) { read(storage) } }

    suspend fun setUnreadableAside() = disk.withLock {
        val names = current.value.unreadable
        val opened = withContext(io) {
            try {
                storage.setAside(names, now())
                read(storage)
            } catch (_: IOException) {
                throw Refusal("Não foi possível guardar os dados originais. Libere espaço e tente de novo.")
            }
        }
        current.value = opened
    }

    companion object {
        private fun read(storage: Storage): AppState {
            val (saved, unreadable, unsaved) = storage.open()
            return AppState(saved, unreadable, unsaved, hasSafetyCopy = storage.hasSafetyCopy(), hasSetAside = storage.hasSetAside())
        }

        suspend fun open(
            storage: Storage,
            templates: List<Template>,
            builtInIds: Set<String>,
            scope: CoroutineScope,
            io: CoroutineDispatcher,
            now: () -> Long = System::currentTimeMillis,
            exchange: (String, Workspace) -> Workspace = ::exchange,
        ): Store = Store(storage, withContext(io) { read(storage) }, templates, builtInIds, scope, io, now, exchange)
    }
}
