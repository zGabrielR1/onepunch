package app.onepunch.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.TextLayoutResult
import app.onepunch.PhoneTest
import app.onepunch.builtIn
import app.onepunch.data.Saved
import app.onepunch.domain.DoneSet
import app.onepunch.domain.Load
import app.onepunch.domain.Workout
import app.onepunch.domain.Workspace
import app.onepunch.domain.addDays
import app.onepunch.domain.startOfWeek
import app.onepunch.templates
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Fourteen weeks of invented training with the first split. */
private fun training(now: Long, weeks: Int = 14): Workspace {
    val catalog = builtIn.associateBy { it.id }
    val start = mapOf("bench-press" to 60.0, "squat" to 80.0, "romanian-deadlift" to 70.0, "barbell-curl" to 25.0)
    val routines = templates.take(4).map { it.routine.copy(id = "r-${it.routine.id}", updatedAt = 1) }
    var ids = 0
    val workouts = (0..weeks).flatMap { week ->
        listOf(0, 1, 3, 4).mapIndexedNotNull { i, day ->
            val from = addDays(startOfWeek(now), ((week - weeks) * 7 + day).toLong()) + 18 * 3_600_000
            if (from > now - 86_400_000) return@mapIndexedNotNull null
            val sets = routines[i].exercises.flatMap { spec ->
                val load = catalog.getValue(spec.exerciseId).load
                val step = when (load) {
                    Load.BODYWEIGHT -> 0.0
                    Load.DUMBBELLS -> 2.0
                    else -> 2.5
                }
                val first = start[spec.exerciseId] ?: if (load == Load.BODYWEIGHT) 0.0 else if (load == Load.DUMBBELLS) 14.0 else 40.0
                val weight = first + week / 2 * step
                val warmup = if (spec === routines[i].exercises[0]) listOf(DoneSet("s${ids++}", spec.exerciseId, 30.0, 8, true)) else emptyList()
                warmup + List(spec.sets) { DoneSet("s${ids++}", spec.exerciseId, weight, spec.reps + (week + it) % 3, false) }
            }
            val end = from + (52 + (week * 7 + i * 5) % 17) * 60_000L
            Workout("w${ids++}", routines[i].id, routines[i].name, from, end, end, if (week == weeks - 1 && i == 0) "Dormi mal, mas o supino subiu bem." else "", sets)
        }
    }
    return Workspace(routines, workouts.sortedByDescending { it.endedAt })
}

/** Walks through every screen and checks what must hold on all of them. */
class ScreensTest : PhoneTest() {
    private val now = System.currentTimeMillis()
    private val problems = mutableListOf<String>()

    /** Everything that can be tapped has a name and room for a thumb, and no text is cut off. */
    private fun check(name: String) {
        picture(name)
        val density = app.resources.displayMetrics.density
        for (node in phone.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes()) {
            val said = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            val (width, height) = node.size.width / density to node.size.height / density
            if (said.all(String::isBlank)) problems += "$name: a button without a name, $width × $height"
            if (height < 40 || width < 24) problems += "$name: $said is only $width × $height"
        }
        for (node in phone.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()) {
            val text = mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action!!(it) }.single()
            if (text.isCut) problems += "$name: “${text.layoutInput.text}” is cut off"
            if (text.breaksWord) problems += "$name: “${text.layoutInput.text}” breaks inside a word"
        }
    }
    private val TextLayoutResult.isCut get() = didOverflowHeight ||
        (0 until lineCount).any { isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > size.width + 1 }

    private val TextLayoutResult.breaksWord get() = (1 until lineCount).any { line ->
        val text = layoutInput.text
        getLineStart(line).let { it in 1 until text.length && text[it - 1].isLetter() && text[it].isLetter() }
    }

    private fun tour(size: String) {
        fun at(name: String) = check("$size-$name")
        openApp()
        see("Monte a sua semana")
        at("welcome")
        closeApp()

        val workspace = training(now)
        stored(Saved(workspace))
        openApp()
        see("Próximo treino")
        at("today")
        tap("Ajustes")
        see("Barras e anilhas")
        at("settings")
        pressBack()
        tap("Rotinas")
        see("Exemplos prontos")
        at("routines")
        tap("Exemplos prontos")
        see("Usar as 4")
        at("examples")
        pressBack()
        tap("Superior A")
        see("Começar treino")
        at("routine")
        tap("Editar")
        tap("Supino reto")
        see("Descanso")
        at("editor")
        tap("Descartar")
        tap("Histórico")
        see("Buscar treino")
        at("history")
        type("Buscar treino", "dormi mal")
        gone("Inferior B")
        at("history-search")
        tap(see(hasText("Superior A") and hasClickAction()))
        see("Repetir este treino")
        at("history-detail")
        tap("Exercícios")
        see("Buscar exercício")
        at("exercises")
        type("Buscar exercício", "supino reto")
        tap("Supino reto")
        see("Melhores séries")
        at("exercise")

        tap("Rotinas")
        tap("Superior A")
        tap("Começar treino")
        see("Concluir aquecimento")
        at("workout")
        tap("Concluir aquecimento")
        tap("Concluir série 1")
        see("Avisar quando")
        at("alerts")
        tap("Agora não")
        see("Descanso")
        at("rest")
        tap("Opções de Supino reto")
        see("Trocar exercício")
        at("menu")
        tap("Trocar exercício")
        see("Buscar exercício")
        at("picker")
        tap("Fechar")
        gone("Buscar exercício")
        pressBack()
        see("Continuar")
        at("today-workout")
        tap("Continuar")
        tap("Finalizar")
        see("O que vai para o histórico")
        at("finish")
        tap("Salvar treino")
        see("Treino salvo")
        at("summary")
        assertEquals("", problems.joinToString("\n"))
    }

    @Test
    fun `on a common phone`() = tour("phone")

    @Test
    @Config(qualifiers = "+h2600dp")
    fun `whole pages`() = tour("tall")

    @Test
    @Config(qualifiers = "+w320dp-h640dp")
    fun `on a small phone`() = tour("small")

    @Test
    fun `with very large text`() {
        RuntimeEnvironment.setFontScale(2f)
        tour("large")
    }

    @Test
    @Config(qualifiers = "+w1280dp-h800dp-land-mdpi")
    fun `on a tablet`() = tour("tablet")
}
