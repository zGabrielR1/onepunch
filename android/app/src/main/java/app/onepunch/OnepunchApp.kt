package app.onepunch

import android.app.Activity
import android.app.Application
import android.os.Bundle
import app.onepunch.data.Storage
import app.onepunch.data.Store
import app.onepunch.domain.Exercise
import app.onepunch.domain.Template
import app.onepunch.domain.readCatalog
import app.onepunch.domain.readTemplates
import app.onepunch.rest.RestAlert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The user's data and what comes with the app. */
class Gym(val store: Store, val exercises: List<Exercise>, val templates: List<Template>, val licenses: String)

/** Owns the data, so it outlives screens and also serves the rest alert when none is open. */
class OnepunchApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val rest by lazy { RestAlert(this) }

    /** Whether the user is looking at the app. A finished rest then only needs a sound. */
    val visible = MutableStateFlow(false)
    lateinit var gym: Deferred<Gym>
        private set

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                visible.value = true
            }
            override fun onActivityStopped(activity: Activity) {
                visible.value = activity.isChangingConfigurations
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        gym = scope.async { open() }
    }

    private suspend fun open(): Gym {
        fun asset(name: String) = assets.open(name).bufferedReader().use { it.readText() }
        // Version 1 kept everything here. It is only read, see Storage.
        val version1 = getSharedPreferences("onepunch", MODE_PRIVATE)
        val (exercises, templates) = withContext(Dispatchers.IO) {
            readCatalog(asset("catalog.json")) to readTemplates(asset("routines.json"))
        }
        val store = Store.open(
            storage = Storage(filesDir) { version1.getString(it, null) },
            templates = templates,
            builtInIds = exercises.map(Exercise::id).toSet(),
            scope = scope,
            io = Dispatchers.IO,
        )
        scope.launch {
            combine(store.state.map { it.active?.restUntil }.distinctUntilChanged(), visible) { until, visible -> until to visible }
                .collect { (until, visible) ->
                    rest.setAlarm(until)
                    if (visible) rest.clear() else rest.showCountdown(store.state.value)
                }
        }
        return Gym(store, exercises, templates, withContext(Dispatchers.IO) { asset("licenses.txt") })
    }
}
