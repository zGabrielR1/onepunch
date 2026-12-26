package app.onepunch.rest

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Intent
import android.os.Vibrator
import app.onepunch.MainActivity
import app.onepunch.PhoneTest
import app.onepunch.builtIn
import app.onepunch.data.Saved
import app.onepunch.domain.Active
import app.onepunch.domain.Catalog
import app.onepunch.domain.Workspace
import app.onepunch.domain.runRest
import app.onepunch.done
import app.onepunch.legs
import app.onepunch.open
import app.onepunch.session
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The end of a rest is noticed with the app open, in the background and closed. */
class RestAlertTest : PhoneTest() {
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notices = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val vibrator = shadowOf(app.getSystemService(Vibrator::class.java))
    private val now = System.currentTimeMillis()
    private val alarm: Long? get() = alarms.scheduledAlarms.singleOrNull()?.triggerAtMs
    private val countdown: Notification? get() = notices.getNotification(RestAlert.COUNTDOWN)
    private val finished: Notification? get() = notices.getNotification(RestAlert.FINISHED)
    private val Notification.title get() = extras.getString(Notification.EXTRA_TITLE)
    private val Notification.text get() = extras.getString(Notification.EXTRA_TEXT)

    private fun resting(until: Long): Active = session(
        done("s1", "squat", "80", "5", at = now),
        open("s2", "squat", "82,5", "5"),
        open("s3", "leg-press", "120", "8"),
    ).copy(startedAt = now - 600_000, restUntil = until, restTotal = 120)

    /** What the alarm sends when the time comes. */
    private lateinit var over: Intent

    @Before
    fun scheduleOnce() {
        notices.setNotificationsEnabled(true)
        rest()
        @Suppress("DEPRECATION") // The simulator offers no other way to see it.
        over = shadowOf(alarms.scheduledAlarms.single().operation).savedIntent
    }

    private fun rest(until: Long = now + 120_000) {
        stored(Saved(Workspace(listOf(legs)), resting(until)))
        idle()
    }
    private fun idle() = wait { store.settle() }
    /** Android creates the receiver that the manifest names for an intent. */
    private fun deliver(intent: Intent) {
        val receiver = app.packageManager.getReceiverInfo(intent.component!!, 0)
        (Class.forName(receiver.name).getDeclaredConstructor().newInstance() as BroadcastReceiver).onReceive(app, intent)
        idle()
    }
    private fun timeIsUp() = deliver(over)
    private fun press(notice: Notification, label: String) =
        deliver(shadowOf(notice.actions.single { it.title == label }.actionIntent).savedIntent)

    @Test
    fun `there is one alarm and it follows the rest`() {
        rest()
        assertEquals(now + 120_000, alarm)
        store.adjustRest(15)
        idle()
        assertEquals(now + 135_000, alarm)
        store.edit { it.runRest(60, now) }
        idle()
        assertEquals(now + 60_000, alarm)
        store.stopRest()
        idle()
        assertNull(alarm)
        rest()
        wait { store.discard() }
        idle()
        assertNull("a discarded workout does not ring", alarm)
    }

    @Test
    fun `in the background a clock counts down and has buttons`() {
        rest()
        openApp()
        assertNull("the clock is already on screen", countdown)
        leaveApp()
        idle()
        val notice = countdown!!
        assertEquals("Descanso" to "Pernas", notice.title to notice.text)
        assertEquals(now + 120_000, notice.`when`)
        assertTrue(notice.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))

        press(notice, "+15 s")
        assertEquals(now + 135_000, active!!.restUntil)
        assertEquals(now + 135_000, alarm)
        assertEquals(now + 135_000, countdown!!.`when`)
        press(countdown!!, "Pular")
        assertNull(active!!.restUntil)
        assertNull(alarm)
        assertNull(countdown)
        assertTrue("the buttons change the stored workout", JSONObject(file("session.json").readText()).isNull("restUntil"))
    }

    @Test
    fun `the end of a rest says what comes next, and leads there`() {
        rest(until = now)
        timeIsUp()
        val notice = finished!!
        assertEquals("Descanso terminado" to "Agachamento livre: 82,5\u00a0kg × 5", notice.title to notice.text)
        val intent = shadowOf(notice.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component!!.className)
        assertTrue(intent.getBooleanExtra(MainActivity.TO_WORKOUT, false))
        openApp()
        idle()
        assertNull("opening the app clears it", finished)
    }

    @Test
    fun `with the app open it only rings`() {
        rest(until = now)
        openApp()
        timeIsUp()
        assertNull(finished)
        assertTrue(vibrator.isVibrating)
    }

    @Test
    fun `an alarm that is early or very late says nothing`() {
        rest(until = now + 30_000)
        timeIsUp()
        assertNull(finished)
        rest(until = now - RestAlert.STALE - 1_000)
        timeIsUp()
        assertNull(finished)
    }

    @Test
    fun `sound and vibration follow the settings`() {
        fun channel(sound: Boolean, vibrate: Boolean): android.app.NotificationChannel {
            stored(Saved(Workspace(listOf(legs)), resting(now), settings = store.state.value.settings.copy(sound = sound, vibrate = vibrate)))
            timeIsUp()
            val id = finished!!.channelId
            assertEquals("only one is listed in the system settings", 1, notices.notificationChannels.count { "over" in (it as android.app.NotificationChannel).id })
            return app.getSystemService(NotificationManager::class.java).getNotificationChannel(id)
        }
        val both = channel(sound = true, vibrate = true)
        assertTrue(both.sound.toString().endsWith("/raw/rest_over") && both.shouldVibrate())
        val quiet = channel(sound = false, vibrate = false)
        assertTrue(quiet.sound == null && !quiet.shouldVibrate())
        assertNotEquals(both.id, quiet.id)
    }

    @Test
    fun `without permission nothing is shown and nothing breaks`() {
        notices.setNotificationsEnabled(false)
        rest(until = now)
        assertFalse(app.rest.allowed())
        timeIsUp()
        assertNull(finished)
    }

    @Test
    fun `the next set is named the way it will be done`() {
        val catalog = Catalog(builtIn, emptyList())
        val active = resting(now)
        assertEquals("Agachamento livre: 82,5\u00a0kg × 5", upNextText(active, catalog))
        assertEquals("Agachamento livre: 5 repetições", upNextText(active.copy(sets = listOf(open("a", "squat", "", "5"))), catalog))
        assertEquals("Todas as séries foram concluídas.", upNextText(active.copy(sets = listOf(done("a", "squat", "80", "5"))), catalog))
    }

    @Test
    fun `the buttons cannot be changed by other apps`() {
        rest()
        openApp()
        leaveApp()
        idle()
        for (action in countdown!!.actions) assertTrue(shadowOf(action.actionIntent).flags and PendingIntent.FLAG_IMMUTABLE != 0)
    }
}
