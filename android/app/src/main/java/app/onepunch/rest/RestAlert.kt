package app.onepunch.rest

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import app.onepunch.MainActivity
import app.onepunch.OnepunchApp
import app.onepunch.R
import app.onepunch.data.AppState
import app.onepunch.data.Settings
import app.onepunch.domain.Active
import app.onepunch.domain.Catalog
import app.onepunch.domain.formatNumber
import app.onepunch.domain.loadText
import app.onepunch.domain.parseWeight
import app.onepunch.domain.upNext

/**
 * Says that a rest is over, also with the phone in a pocket. The deadline belongs
 * to the workout; here one system alarm is kept in step with it.
 *
 * With the app open there is only a sound and a vibration, because the clock is on
 * screen. Otherwise the system plays both with a notification, so the user's
 * volume, silent mode and "do not disturb" count.
 */
class RestAlert(private val app: OnepunchApp) {
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notices = app.getSystemService(NotificationManager::class.java)
    private var ringtone: Ringtone? = null

    fun setAlarm(until: Long?) {
        val over = broadcast(OVER)
        when {
            until == null || until <= System.currentTimeMillis() -> alarms.cancel(over)
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms() ->
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, over)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, over)
        }
    }

    /** The alarm went off. A deadline that moved meanwhile has a newer alarm. */
    suspend fun over(state: AppState, visible: Boolean) {
        val active = state.active ?: return
        val until = active.restUntil ?: return
        val now = System.currentTimeMillis()
        if (until > now + 500 || now - until > STALE) return
        if (visible) return ring(state.settings)
        notices.cancel(COUNTDOWN)
        val catalog = Catalog(app.gym.await().exercises, state.workspace.exercises)
        val notice = Notification.Builder(app, overChannel(state.settings))
            .setContentTitle("Descanso terminado")
            .setContentText(upNextText(active, catalog))
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setTimeoutAfter(STALE)
            .common()
        notify(FINISHED, notice)
    }

    /** What the user feels and hears while the app is open. */
    fun ring(settings: Settings) {
        if (settings.sound) {
            ringtone?.stop()
            // Kept in a field, or it could be collected before it is heard.
            ringtone = RingtoneManager.getRingtone(app, sound)?.apply {
                audioAttributes = ATTRIBUTES
                play()
            }
        }
        if (settings.vibrate) {
            val vibrator =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) app.getSystemService(VibratorManager::class.java).defaultVibrator
                else @Suppress("DEPRECATION") app.getSystemService(Vibrator::class.java)
            @Suppress("DEPRECATION") // Its replacement needs a newer Android than this app does.
            vibrator.vibrate(VibrationEffect.createWaveform(PATTERN, -1), ATTRIBUTES)
        }
    }

    /** A clock in the notification shade while the user is somewhere else. */
    @SuppressLint("InlinedApi") // The category is a word. Older versions ignore one they do not know.
    fun showCountdown(state: AppState) {
        val until = state.active?.restUntil
        if (until == null || until <= System.currentTimeMillis()) return notices.cancel(COUNTDOWN)
        val channel = NotificationChannel(COUNTDOWN_CHANNEL, "Contagem do descanso", NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        notices.createNotificationChannel(channel)
        val notice = Notification.Builder(app, COUNTDOWN_CHANNEL)
            .setContentTitle("Descanso")
            .setContentText(state.active!!.title)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(until)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(until - System.currentTimeMillis())
            .addAction(action("+15 s", MORE))
            .addAction(action("Pular", SKIP))
            .common()
        notify(COUNTDOWN, notice)
    }

    fun clear() {
        notices.cancel(COUNTDOWN)
        notices.cancel(FINISHED)
    }

    /** False when the user turned notifications off, or never turned them on. */
    fun allowed(): Boolean = notices.areNotificationsEnabled()

    private fun notify(id: Int, notice: Notification) {
        if (allowed()) notices.notify(id, notice)
    }

    private fun Notification.Builder.common(): Notification {
        val open = Intent(app, MainActivity::class.java).putExtra(MainActivity.TO_WORKOUT, true)
        return setSmallIcon(R.drawable.ic_notice)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(true)
            .setContentIntent(PendingIntent.getActivity(app, 0, open, FLAGS))
            .build()
    }

    private fun action(label: String, action: String) =
        Notification.Action.Builder(Icon.createWithResource(app, R.drawable.ic_notice), label, broadcast(action)).build()

    private fun broadcast(action: String) =
        PendingIntent.getBroadcast(app, 0, Intent(app, RestReceiver::class.java).setAction(action), FLAGS)

    /**
     * Android fixes the sound of a channel when it is created. Each choice in the
     * app's settings is its own channel, and only the one in use stays listed.
     */
    private fun overChannel(settings: Settings): String {
        val id = OVER_CHANNEL + (if (settings.sound) "-sound" else "") + (if (settings.vibrate) "-vibrate" else "")
        notices.notificationChannels.filter { it.id.startsWith(OVER_CHANNEL) && it.id != id }.forEach { notices.deleteNotificationChannel(it.id) }
        val channel = NotificationChannel(id, "Fim do descanso", NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(sound.takeIf { settings.sound }, ATTRIBUTES.takeIf { settings.sound })
        channel.enableVibration(settings.vibrate)
        if (settings.vibrate) channel.vibrationPattern = PATTERN
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        notices.createNotificationChannel(channel)
        return id
    }

    /** By name, because numbers change between builds and a channel keeps this address. */
    private val sound: Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(app.packageName)
        .appendPath("raw")
        .appendPath(app.resources.getResourceEntryName(R.raw.rest_over))
        .build()

    companion object {
        const val OVER = "app.onepunch.REST_OVER"
        const val MORE = "app.onepunch.REST_MORE"
        const val SKIP = "app.onepunch.REST_SKIP"
        const val COUNTDOWN = 1
        const val FINISHED = 2
        private const val COUNTDOWN_CHANNEL = "rest-countdown"
        private const val OVER_CHANNEL = "rest-over"
        /** Past this, a finished rest is old news. The screen uses the same limit. */
        const val STALE = 10 * 60_000L
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        private val PATTERN = longArrayOf(0, 220, 120, 220)
        private val ATTRIBUTES = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }
}

/** Supino reto: 80 kg × 8 */
fun upNextText(active: Active, catalog: Catalog): String {
    val set = active.upNext() ?: return "Todas as séries foram concluídas."
    val exercise = catalog[set.exerciseId]
    val kg = parseWeight(set.weight)
    val load = if (kg == null) "" else "${loadText(kg, exercise.load)} × "
    return "${exercise.name}: $load${set.reps.toIntOrNull()?.let(::formatNumber) ?: "–"}" + if (kg == null) " repetições" else ""
}
