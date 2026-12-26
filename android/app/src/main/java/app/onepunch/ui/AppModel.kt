package app.onepunch.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.onepunch.Gym
import app.onepunch.data.AppState
import app.onepunch.data.Settings
import app.onepunch.data.Store
import app.onepunch.domain.Active
import app.onepunch.domain.Catalog
import app.onepunch.domain.Refusal
import app.onepunch.domain.Routine
import app.onepunch.domain.Workspace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** A message at the bottom of the screen. [undo] takes the change back. */
data class Notice(val text: String, val undo: (() -> Unit)? = null)

/** What every screen shares. Reading one part only follows changes to that part. */
@Stable
class AppModel(val gym: Gym, val navigator: Navigator, private val scope: CoroutineScope) {
    val store: Store get() = gym.store
    var state: AppState by mutableStateOf(store.state.value)
        private set
    val workspace: Workspace by derivedStateOf { state.workspace }
    val active: Active? by derivedStateOf { state.active }
    val settings: Settings by derivedStateOf { state.settings }
    private val own by derivedStateOf { workspace.exercises }
    val catalog: Catalog by derivedStateOf { Catalog(gym.exercises, own) }

    var notice: Notice? by mutableStateOf(null)
        private set
    private var busy = false

    /** Goes up with every tap on a control that then does something else, like the button for the next set. */
    var turns = 0

    /** Differs once other controls may be where the finger just was. */
    fun scene(): Any = listOf(navigator.route, notice, active?.restUntil == null, turns)

    /** Runs on the main thread without a detour, so a field never sees an older text than was typed. */
    suspend fun follow() {
        store.state.collect { state = it }
    }

    fun notify(text: String, undo: (() -> Unit)? = null) {
        notice = Notice(text, undo)
    }
    fun dismiss(shown: Notice) {
        if (notice === shown) notice = null
    }

    /** Runs a change and tells the user when it was refused. */
    fun save(change: suspend () -> Unit) {
        scope.launch(Dispatchers.Main.immediate) {
            try {
                change()
            } catch (error: Refusal) {
                notify(error.message.orEmpty())
            }
        }
    }

    /** The same, for what must not happen twice: until it is through, a second tap does nothing. */
    fun attempt(done: String? = null, change: suspend () -> Unit) {
        if (busy) return
        busy = true
        save {
            try {
                change()
                if (done != null) notify(done)
            } finally {
                busy = false
            }
        }
    }

    /** Starts a workout and shows it. */
    fun begin(start: suspend () -> Unit) = attempt {
        start()
        navigator.reset(Routes.WORKOUT)
    }

    /** Opens the editor, or explains that another draft is already open. */
    fun edit(routine: Routine?, copy: Boolean = false) = attempt {
        if (!store.openDraft(routine, copy) && (copy || state.draft?.draft?.id != routine?.id))
            notify("Você tem um rascunho aberto. Salve ou descarte antes de editar outra rotina.")
        navigator.open(Routes.EDITOR)
    }

    fun sync() {
        scope.launch(Dispatchers.Main.immediate) {
            try {
                store.sync()
                notify("Tudo sincronizado.")
            } catch (_: Refusal) {
                // The settings screen keeps showing what went wrong.
            }
        }
    }
}

val LocalApp = staticCompositionLocalOf<AppModel> { error("Only inside the app") }
