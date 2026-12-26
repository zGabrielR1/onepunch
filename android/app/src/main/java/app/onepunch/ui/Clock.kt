package app.onepunch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import app.onepunch.domain.clock
import app.onepunch.domain.startOfDay
import app.onepunch.rest.RestAlert
import kotlinx.coroutines.delay

/**
 * [read] again every [every] ms, but only a new value draws anything. Frames stop
 * while the app is not visible, so this sleeps with the screen.
 */
@Composable
private fun <T> ticking(key: Any?, every: Long, read: (Long) -> T): T {
    var value by remember(key) { mutableStateOf(read(System.currentTimeMillis())) }
    LaunchedEffect(key) {
        while (true) {
            withFrameMillis { value = read(System.currentTimeMillis()) }
            delay(every)
        }
    }
    return value
}

/** Time since a workout started: 12:05 */
@Composable
fun elapsed(since: Long): String = ticking(since, 500) { clock((it - since) / 1000) }

/** The start of today. It changes at midnight, with the app open or not. */
@Composable
fun today(): Long = ticking(Unit, 5_000, ::startOfDay)

/** Seconds of rest left. Zero for a while after it is over, then null: old news. */
@Composable
fun restLeft(until: Long?): Int? {
    if (until == null) return null
    return ticking(until, 200) { now ->
        if (now - until > RestAlert.STALE) null else ((until - now + 999) / 1000).coerceAtLeast(0).toInt()
    }
}
