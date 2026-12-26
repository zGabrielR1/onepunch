package app.onepunch.rest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.onepunch.OnepunchApp
import kotlinx.coroutines.launch

/** The alarm at the end of a rest and the buttons of its notification. The app may not be running. */
class RestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as OnepunchApp
        val pending = goAsync()
        app.scope.launch {
            try {
                val store = app.gym.await().store
                when (intent.action) {
                    RestAlert.OVER -> app.rest.over(store.state.value, app.visible.value)
                    RestAlert.MORE -> store.adjustRest(15)
                    RestAlert.SKIP -> store.stopRest()
                }
                store.settle()
            } finally {
                pending?.finish()
            }
        }
    }
}
