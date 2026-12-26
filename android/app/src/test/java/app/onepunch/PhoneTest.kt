package app.onepunch

import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import app.onepunch.data.Part
import app.onepunch.data.Saved
import app.onepunch.data.Storage
import app.onepunch.data.Store
import app.onepunch.domain.Active
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The real app on a simulated phone. Its disk code runs on real threads, so tests
 * wait for what they expect instead of assuming that it is already there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "pt-rBR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class PhoneTest {
    @get:Rule
    val phone = createEmptyComposeRule()
    val app = RuntimeEnvironment.getApplication() as OnepunchApp
    lateinit var store: Store
        private set
    val active: Active? get() = store.state.value.active
    private var activity: ActivityScenario<MainActivity>? = null

    @Before
    fun waitForStore() {
        // A new phone asks before an app may show notifications.
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        store = wait { app.gym.await().store }
    }

    /** Runs [action] on the main thread while the rest of the app keeps running. */
    fun <T> wait(action: suspend () -> T): T {
        val result = app.scope.async { action() }
        do {
            shadowOf(Looper.getMainLooper()).idle()
            if (!result.isCompleted) Thread.sleep(1)
        } while (!result.isCompleted)
        return runBlocking { result.await() }
    }

    /** Puts records on the phone before the app is opened. */
    fun stored(saved: Saved) {
        val storage = Storage(app.filesDir)
        for (part in Part.entries) storage.write(part, saved)
        wait { store.readAgain() }
    }
    fun file(name: String) = File(app.filesDir, name)

    fun openApp() {
        activity = ActivityScenario.launch(MainActivity::class.java)
        phone.waitForIdle()
    }
    /** Like Home, or another app in front. */
    fun leaveApp() {
        activity!!.moveToState(Lifecycle.State.CREATED)
    }
    fun returnToApp() {
        activity!!.moveToState(Lifecycle.State.RESUMED)
    }
    /** Android removed the app from memory. Only what is on disk comes back. */
    fun restartApp() {
        activity!!.close()
        wait {
            store.settle()
            store.readAgain()
        }
        openApp()
    }
    fun pressBack() {
        activity!!.onActivity { (it as ComponentActivity).onBackPressedDispatcher.onBackPressed() }
        phone.waitForIdle()
    }
    /** False when Back would leave the app. */
    val staysOnBack get() = activity().onBackPressedDispatcher.hasEnabledCallbacks()
    fun activity(): MainActivity {
        lateinit var found: MainActivity
        activity!!.onActivity { found = it }
        return found
    }

    @After
    fun closeApp() {
        activity?.close()
        activity = null
    }

    // ---- What a person does

    /** What is written there or read out by a screen reader. The app keeps “80 kg” on one line with a hard space. */
    private val SemanticsNode.words: List<String> get() = with(config) {
        getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            listOfNotNull(getOrNull(SemanticsProperties.EditableText)?.text) +
            getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.map { it.replace('\u00a0', ' ') }
    private fun saying(text: String) = SemanticsMatcher("“$text”") { node -> node.words.any { text in it } }
    private fun named(text: String) = SemanticsMatcher("“$text”") { node -> node.words.any { it == text || it.startsWith("$text.") || it.startsWith("$text,") } }
    private val clickable = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
    private fun screen() = phone.onAllNodes(SemanticsMatcher("anything") { it.words.isNotEmpty() }).fetchSemanticsNodes().joinToString(" | ") { it.words.joinToString(", ") }

    private fun expect(what: String, condition: () -> Boolean) = try {
        // Far more than it takes, for a computer that is busy with something else.
        phone.waitUntil(timeoutMillis = 30_000, condition = condition)
    } catch (_: ComposeTimeoutException) {
        throw AssertionError("$what. On screen: ${screen()}")
    }
    fun see(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        expect("${matcher.description} should be there") { phone.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        // What is behind an open sheet comes first in the list.
        return phone.onAllNodes(matcher).onLast()
    }
    /** Waits for [text], anywhere on the page. */
    fun see(text: String) = see(saying(text))
    fun sees(text: String) = phone.onAllNodes(saying(text)).fetchSemanticsNodes().isNotEmpty()
    fun gone(text: String) = expect("“$text” should go away") { !sees(text) }
    /** Waits for something that is not on the screen, such as a finished save. */
    fun until(what: String, condition: () -> Boolean) = expect(what) {
        phone.waitForIdle()
        condition()
    }

    private fun button(text: String) = see(named(text) and clickable)

    /** Taps the button or row with this name. */
    fun tap(text: String) = tap(button(text))
    fun tap(node: SemanticsNodeInteraction) {
        runCatching { node.performScrollTo() }
        // A person needs a moment for the next tap. The app ignores a quicker one where something new appeared.
        phone.mainClock.advanceTimeBy(400)
        node.performClick()
        phone.waitForIdle()
    }
    /** Two quick taps on the place where this button is, whatever is there by the second one. */
    fun tapTwice(text: String) = tapTwice(button(text))
    fun tapTwice(node: SemanticsNodeInteraction) {
        val place = node.fetchSemanticsNode().boundsInRoot.center
        phone.mainClock.advanceTimeBy(400)
        // Otherwise the clock runs on until every animation of the first tap is over.
        phone.mainClock.autoAdvance = false
        repeat(2) {
            phone.onRoot().performTouchInput { click(place) }
            phone.mainClock.advanceTimeBy(60)
        }
        phone.mainClock.autoAdvance = true
        phone.waitForIdle()
    }
    /** Presses a button twice before the app can do anything about the first time. */
    fun pressTwice(text: String) {
        val press = button(text).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        phone.runOnIdle { repeat(2) { press() } }
        phone.waitForIdle()
    }

    /** Finds a text field by its label, or by the start of it. */
    fun field(label: String) = see(saying(label) and hasSetTextAction())
    fun type(label: String, text: String) {
        field(label).performTextReplacement(text)
        phone.waitForIdle()
    }

    // ---- Pictures, for whoever wants to look

    private val pictures = System.getenv("ONEPUNCH_SCREENS")?.let(::File)

    fun picture(name: String) {
        val folder = pictures ?: return
        folder.mkdirs()
        phone.runOnIdle {
            val windows = WindowInspector.getGlobalWindowViews()
            val whole = Bitmap.createBitmap(windows.maxOf { it.width }, windows.maxOf { it.height }, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(whole)
            for (window in windows) {
                val at = IntArray(2).also(window::getLocationOnScreen)
                canvas.save()
                canvas.translate(at[0].toFloat(), at[1].toFloat())
                window.draw(canvas)
                canvas.restore()
            }
            File(folder, "$name.png").outputStream().use { whole.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
