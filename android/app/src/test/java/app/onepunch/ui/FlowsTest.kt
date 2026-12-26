package app.onepunch.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.onepunch.PhoneTest
import app.onepunch.data.Saved
import app.onepunch.domain.Routine
import app.onepunch.domain.Spec
import app.onepunch.domain.Workspace
import app.onepunch.domain.focused
import app.onepunch.domain.parseWeight
import app.onepunch.domain.setsOf
import app.onepunch.legs
import app.onepunch.saved
import app.onepunch.templates
import app.onepunch.workout
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** What people do with the app, by tapping and typing in the real screens. */
class FlowsTest : PhoneTest() {
    private val now = System.currentTimeMillis()
    private val workspace get() = store.state.value.workspace
    private val routine: Routine get() = workspace.routines.single()
    private val sets get() = active!!.sets.map { "${it.weight}×${it.reps}${if (it.done) " feita" else ""}${if (it.warmup) " aquecimento" else ""}" }

    /** A phone that already knows one routine, with one workout of it in the history. */
    private fun known() {
        val before = workout(
            "w1", now - 3 * 86_400_000,
            saved("1", "squat", 40, 5, warmup = true), saved("2", "squat", 80, 5), saved("3", "squat", 80, 4), saved("4", "leg-press", 120, 8),
            title = "Pernas", routineId = "r", startedAt = now - 3 * 86_400_000 - 3_000_000,
        )
        stored(Saved(Workspace(listOf(legs), listOf(before))))
        store.setSettings { it.copy(alertOffered = true) }
        openApp()
    }
    private fun training() {
        known()
        tap("Começar treino")
        see("Concluir aquecimento")
    }

    // ---- From nothing to the first workout

    @Test
    fun `a first workout, from an empty app to the history`() {
        openApp()
        see("Monte a sua semana de treino")
        assertEquals("nothing is created by opening the app", Workspace(), workspace)
        tap("Usar Superior e inferior")
        see("Próximo treino")
        assertEquals(templates.take(4).map { it.routine.name }, workspace.routines.map(Routine::name))
        tap("Começar treino")
        see("Supino reto")

        tap("Concluir série 1")
        see("Falta a carga. Sem peso, use 0.")
        field("Carga em kg, série 1").assertIsFocused()
        type("Carga em kg, série 1", "60")
        see("20 por lado")
        assertFalse("the message goes away once the number changes", sees("Falta a carga"))
        field("Carga em kg").performImeAction()
        field("Repetições, série 1").assertIsFocused()
        type("Repetições, série 1", "8")
        field("Repetições").performImeAction()
        see("Avisar quando o descanso acabar?")
        tap("Agora não")
        gone("Avisar quando")
        assertTrue(active!!.sets[0].done && active!!.restUntil != null)
        see("Descanso")
        see("Pular")

        see("Série 2, 60 kg por 6 repetições")
        tap("Finalizar")
        see("21 séries sem concluir ficam de fora.")
        type("Como foi", "Primeiro dia")
        tap("Salvar treino")
        see("Treino salvo")
        assertNull(active)
        assertEquals("Primeiro dia", workspace.workouts.single().note)
        tap("Ver o treino")
        see("60 kg × 8")
        see("Repetir este treino")
        pressBack()
        see("Buscar treino")
        assertFalse(sees("Avisar quando"))
    }

    @Test
    fun `zero is a weight`() {
        known()
        tap("Começar treino")
        tap("Concluir aquecimento")
        type("Carga em kg, série 1", "0")
        tap("Concluir série 1")
        assertEquals("0×5 feita", sets[1])
    }

    // ---- Nothing gets lost

    @Test
    fun `what was typed, done and resting survives a restart`() {
        training()
        tap("Concluir aquecimento")
        assertNull("a warm-up flows into the next set", active!!.restUntil)
        tap("Concluir série 1")
        val until = active!!.restUntil
        assertTrue(until != null)
        type("Carga em kg, série 2", "82,")
        restartApp()
        see("Continuar")
        assertEquals(until, active!!.restUntil)
        tap("Continuar")
        see("Descanso")
        assertEquals("82,", field("Carga em kg, série 2").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        assertEquals(listOf("40×5 feita aquecimento", "80×5 feita", "82,×4", "120×8"), sets)
    }

    @Test
    fun `fast typing arrives complete and in order`() {
        training()
        val note = "Joelho bem, subi 2,5 kg e mantive a profundidade em todas as séries"
        tap("Finalizar")
        val field = field("Como foi")
        phone.mainClock.autoAdvance = false
        for (letter in note) field.performTextInput("$letter")
        phone.mainClock.autoAdvance = true
        phone.waitForIdle()
        assertEquals(note, active!!.note)
        assertEquals(note, field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        restartApp()
        assertEquals(note, active!!.note)
    }

    @Test
    fun `Back leaves the screen, never the workout`() {
        training()
        tap("Finalizar")
        see("O que vai para o histórico")
        assertTrue(staysOnBack)
        pressBack()
        see("Concluir aquecimento")
        pressBack()
        see("Depois deste treino")
        assertTrue(active != null)
        tap("Exercícios")
        type("Buscar exercício", "agachamento livre")
        tap("Agachamento livre")
        see("Melhores séries")
        tap("Continuar")
        see("Concluir aquecimento")
        pressBack()
        see("Continuar")
        assertFalse("only Today leaves the app", staysOnBack)
    }

    @Test
    fun `unreadable data waits for the user`() {
        val broken = "{\"version\":2,\"workouts\":[{\"id\""
        stored(Saved(Workspace(listOf(legs))))
        file("workspace.json").writeText(broken)
        wait { store.readAgain() }
        openApp()
        see("Uma parte dos seus dados não pôde ser lida")
        see("as rotinas e o histórico")
        tap("Tentar de novo")
        assertEquals(broken, file("workspace.json").readText())
        tap("Continuar sem essa parte")
        see("O original fica guardado neste aparelho")
        tap("Continuar")
        see("Monte a sua semana de treino")
        assertEquals(broken, file("unreadable").listFiles()!!.single().readText())
        tap("Ajustes")
        see("Salvar os dados que não puderam ser lidos")
    }

    // ---- During a workout

    @Test
    fun `steps, and holding a button to go faster`() {
        training()
        tap("Aumentar carga")
        tap("Aumentar carga")
        tap("Diminuir repetições")
        assertEquals("45×4 aquecimento", sets[0])
        see("Aumentar carga").performTouchInput { down(center) }
        phone.mainClock.advanceTimeBy(1_000)
        see("Aumentar carga").performTouchInput { up() }
        phone.waitForIdle()
        val held = parseWeight(active!!.sets[0].weight)!!
        assertTrue("$held", held >= 45 + 5 * 2.5)
        phone.mainClock.advanceTimeBy(1_000)
        assertEquals("it stops when the finger leaves", held, parseWeight(active!!.sets[0].weight)!!, 0.0)
        tap("Aumentar carga")
        assertEquals("one tap is one step again", held + 2.5, parseWeight(active!!.sets[0].weight)!!, 0.0)
    }

    @Test
    fun `a double tap never completes a set nobody did`() {
        known()
        tapTwice("Começar treino")
        see("Concluir aquecimento")
        val done = { active!!.sets.count { it.done } }
        assertEquals(0, done())
        tap("Adicionar aquecimento")
        // The big button turns into the one for the next set.
        tapTwice(see(hasText("Concluir aquecimento 1")))
        assertEquals(1, done())
        // The one in the row turns into its opposite.
        tapTwice(see(hasContentDescription("Concluir aquecimento 2")))
        assertEquals(2, done())
        tapTwice("Aumentar carga")
        assertEquals("two quick steps are two steps", "85", active!!.sets[2].weight)
    }

    @Test
    fun `a removed set comes back, unless the workout went on`() {
        training()
        val before = sets
        tap("Série 2, 80 kg por 4 repetições")
        tap("Remover")
        see("Série 2 saiu do treino.")
        assertEquals(before - "80×4", sets)
        tap("Desfazer")
        assertEquals(before, sets)
        gone("Série 2 saiu do treino.")

        tap("Série 2, 80 kg por 4 repetições")
        tap("Remover")
        tap("Concluir aquecimento")
        tap("Desfazer")
        see("O treino já mudou depois disso. Nada foi desfeito.")
        assertEquals(listOf("40×5 feita aquecimento", "80×5", "120×8"), sets)
    }

    @Test
    fun `exercises are added, replaced, moved and removed`() {
        training()
        tap("Opções do treino")
        tap("Adicionar exercício")
        type("Buscar exercício", "cadeira")
        tap("Cadeira extensora")
        tap("Cadeira abdutora")
        tap("Adicionar 2 exercícios")
        see("Cadeira extensora")
        fun plan() = active!!.exercises.map(Spec::exerciseId)
        assertEquals(listOf("squat", "leg-press", "leg-extension", "hip-abduction"), plan())
        assertEquals("the first new one is on screen", "leg-extension", active!!.focused)

        tap("Opções de Cadeira extensora")
        tap("Fazer antes")
        assertEquals(listOf("squat", "leg-extension", "leg-press", "hip-abduction"), plan())
        tap("Opções de Cadeira extensora")
        tap("Trocar exercício")
        tap("Agachamento búlgaro")
        see("Cadeira extensora deu lugar a Agachamento búlgaro.")
        assertEquals(listOf("squat", "bulgarian-split-squat", "leg-press", "hip-abduction"), plan())
        tap("Opções de Agachamento búlgaro")
        tap("Remover do treino")
        see("Agachamento búlgaro saiu do treino.")
        assertEquals(listOf("squat", "leg-press", "hip-abduction"), plan())
        tap("Desfazer")
        assertEquals("bulgarian-split-squat", plan()[1])
    }

    @Test
    fun `rest and notes are kept in the routine too`() {
        training()
        tap("Opções de Agachamento livre")
        tap("Tempo de descanso")
        tap("3 min")
        see("descanso 3 min")
        tap("Opções de Agachamento livre")
        tap("Escrever nota")
        type("Nota", "Pés na largura dos ombros")
        tap("Salvar nota")
        gone("Nota de")
        until("the routine should have the note") { routine.exercises[0].note.isNotEmpty() }
        assertEquals(Spec("squat", 2, 5, restSeconds = 180, note = "Pés na largura dos ombros"), routine.exercises[0])
    }

    @Test
    fun `discarding asks first`() {
        training()
        tap("Concluir aquecimento")
        tap("Opções do treino")
        tap("Descartar treino")
        see("A série concluída não vai para o histórico.")
        tap("Continuar treinando")
        assertTrue(active != null)
        tap("Opções do treino")
        tap("Descartar treino")
        see("Continuar treinando")
        tap("Descartar treino")
        see("Treino descartado.")
        see("Próximo treino")
        assertNull(active)
        assertEquals(1, workspace.workouts.size)
    }

    @Test
    fun `finishing can teach the routine what changed`() {
        training()
        tap("Concluir aquecimento")
        tap("Concluir série 1")
        tap("Adicionar série")
        tap("Série 3, 80 kg por 4 repetições")
        type("Repetições, série 3", "6")
        tap("Concluir série 3")
        see("Recorde de repetições")
        tap("Concluir série 2")
        see("Opções de Leg press")
        tap("Concluir série 1")
        tap("Finalizar treino")
        see("Agachamento livre: de 2 para 3 séries")
        tap("Atualizar a rotina Pernas")
        tap("Salvar treino")
        see("1 recorde")
        assertEquals(3, routine.exercises[0].sets)
        assertEquals("80×6, 80×5", workspace.workouts[0].sets.filter { it.exerciseId == "squat" && !it.warmup }.sortedByDescending { it.reps }.take(2).joinToString { "${it.weight.toInt()}×${it.reps}" })
    }

    // ---- Routines and exercises

    @Test
    fun `a routine is made, kept as a draft and saved`() {
        openApp()
        tap("Criar minha rotina")
        see("Nova rotina")
        tap("Salvar rotina")
        see("Dê um nome à rotina.")
        type("Nome", "Braços")
        tap("Adicionar exercícios")
        type("Buscar exercício", "rosca")
        tap("Rosca direta")
        tap("Rosca martelo")
        tap("Adicionar 2 exercícios")
        gone("Buscar exercício")
        tap("Descer Rosca direta")
        restartApp()

        tap("Rotinas")
        see("Rascunho aberto: Braços")
        tap("Continuar editando")
        tap("Rosca direta")
        type("Séries", "")
        tap("Salvar rotina")
        see("Use de 1 a 20 séries")
        type("Séries", "4")
        type("Até", "12")
        tap("Salvar rotina")
        see("Rotina salva.")
        see("4 × 10–12")
        assertEquals("Braços" to listOf("hammer-curl", "barbell-curl"), routine.name to routine.exercises.map(Spec::exerciseId))
        assertNull(store.state.value.draft)
        pressBack()
        see("Exemplos prontos")
    }

    @Test
    fun `an own exercise is made during a workout and used in it`() {
        training()
        tap("Ver todos os exercícios")
        tap("Adicionar exercício")
        type("Buscar exercício", "Escalada na corda")
        see("Nenhum exercício com esses filtros.")
        tap("Criar exercício")
        tap("Salvar exercício")
        see("Escolha o grupo muscular e o equipamento.")
        tap("Grupo muscular")
        tap("Costas")
        tap("Equipamento")
        tap("Halteres")
        pressTwice("Salvar exercício")
        gone("Como fazer")
        tap("Adicionar 1 exercício")
        see("Concluir série 1")
        val own = workspace.exercises.single()
        assertEquals("Escalada na corda" to own.id, own.name to active!!.focused)
        assertEquals(3, active!!.setsOf(own.id).size)
    }

    @Test
    fun `history opens on the last month and filters by day`() {
        known()
        tap("Histórico")
        see("1 treino")
        see("3 séries")
        tap("Mês anterior")
        see("Nenhum treino neste mês.")
        tap("Próximo mês")
        val day = see(hasContentDescription(": Pernas", substring = true))
        tap(day)
        day.assertIsOn()
        see("3 séries")
        tap(day)
        day.assertIsOff()
        tap("Pernas")
        see("Aquecimento: 40 kg × 5")
        see("80 kg × 5, 4")
        tap("Repetir este treino")
        see("Concluir aquecimento")
        assertEquals(listOf("40×5 aquecimento", "80×5", "80×4", "120×8"), sets)
    }

    // ---- Settings and files

    @Test
    fun `the bar is drawn with the plates of this gym`() {
        training()
        type("Carga em kg", "70")
        see("25 por lado")
        pressBack()
        tap("Ajustes")
        tap("25 kg")
        type("Barra reta", "abc")
        see("Use um peso de 0 a 100.")
        type("Barra reta", "15")
        gone("Use um peso")
        restartApp()
        assertEquals(15.0, store.state.value.settings.gear.bars.barbell, 0.0)
        assertFalse(25.0 in store.state.value.settings.gear.plates)
        tap("Continuar")
        see("20 · 5 · 2,5 por lado")
    }

    @Test
    fun `a backup leaves the app as a file and comes back`() {
        training()
        pressBack()
        tap("Ajustes")
        val place = Uri.parse("content://files/backup.json")
        val written = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(place, written)
        tap("Salvar backup")
        val asked = answer(Intent().setData(place))
        assertTrue(asked.getStringExtra(Intent.EXTRA_TITLE)!!.matches(Regex("onepunch-backup-\\d{4}-\\d\\d-\\d\\d\\.json")))
        see("Backup salvo.")
        val file = written.toByteArray()
        assertEquals("onepunch.backup", JSONObject(String(file)).getString("format"))

        // Another phone, and first two wrong files: a text, and the backup saved again
        // by an editor in another encoding, which would damage every “ã”.
        stored(Saved())
        for (wrong in listOf("não é um backup".toByteArray(), String(file).replace("Pernas", "Pernão").toByteArray(Charsets.ISO_8859_1))) {
            shadowOf(app.contentResolver).registerInputStream(place, ByteArrayInputStream(wrong))
            tap("Restaurar backup")
            answer(Intent().setData(place))
            see("Este arquivo não é um backup")
            tap("Fechar aviso")
            assertEquals(Workspace(), workspace)
        }
        shadowOf(app.contentResolver).registerInputStream(place, ByteArrayInputStream(file))
        tap("Restaurar backup")
        answer(Intent().setData(place))
        see("Vai entrar: 1 treino novo, 1 rotina nova, o treino em andamento.")
        tap("Restaurar")
        see("Backup restaurado.")
        assertEquals("Pernas" to 1, active!!.title to workspace.workouts.size)
        see("Salvar a cópia de antes da última restauração")
    }

    /** Answers the file picker that is open. */
    private fun answer(result: Intent): Intent {
        val shadow = shadowOf(activity())
        val asked = shadow.nextStartedActivityForResult
        shadow.receiveResult(asked.intent, Activity.RESULT_OK, result)
        shadowOf(Looper.getMainLooper()).idle()
        phone.waitForIdle()
        return asked.intent
    }
}
