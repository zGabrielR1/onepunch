package app.onepunch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/** The same addresses as the web client. */
object Routes {
    const val TODAY = "/"
    const val WORKOUT = "/treino"
    const val FINISH = "/treino/finalizar"
    const val ROUTINES = "/rotinas"
    const val EXAMPLES = "/rotinas/exemplos"
    const val EDITOR = "/rotinas/editar"
    const val HISTORY = "/historico"
    const val EXERCISES = "/exercicios"
    const val SETTINGS = "/ajustes"

    fun summary(workoutId: String) = "$WORKOUT/resumo/$workoutId"
    fun routine(id: String) = "$ROUTINES/$id"
    fun workout(id: String) = "$HISTORY/$id"
    fun exercise(id: String) = "$EXERCISES/$id"
}

/**
 * Where the user is and how they got there. Today is always at the bottom: Back
 * ends there and only then leaves the app, never in the middle of a workout.
 */
@Stable
class Navigator(stack: List<String> = listOf(Routes.TODAY)) {
    var stack by mutableStateOf(stack)
        private set
    val route: String get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun open(route: String) {
        if (route != this.route) stack = stack + route
    }
    fun back() {
        if (canGoBack) stack = stack.dropLast(1)
    }
    /** Starts over from Today, with these places on top of it. */
    fun reset(vararg routes: String) {
        stack = listOf(Routes.TODAY) + routes.filter { it != Routes.TODAY }
    }
}

@Composable
fun rememberNavigator(): Navigator =
    rememberSaveable(saver = listSaver(save = { it.stack }, restore = ::Navigator)) { Navigator() }
