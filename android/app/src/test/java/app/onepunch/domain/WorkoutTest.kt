package app.onepunch.domain

import app.onepunch.done
import app.onepunch.legs
import app.onepunch.open
import app.onepunch.refused
import app.onepunch.saved
import app.onepunch.session
import app.onepunch.workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WorkoutTest {
    private val mixed = session(done("done", "squat", "20,5", "8"), open("pending", "squat", "35", ""), done("other", "leg-press", "0", "10"))
        .copy(restUntil = 120_000, restTotal = 120)

    private fun Active.ids() = exercises.map(Spec::exerciseId)
    private fun Active.numbers() = sets.map { listOf(it.exerciseId, it.weight, it.reps) }

    @Test
    fun `a workout starts from its routine with everything pending`() {
        val active = startWorkout(legs, listOf(workout("w", 5, saved("s", "squat", 100, 5))), 1000)
        assertEquals(listOf("r", "Pernas", 1000L, null), listOf(active.routineId, active.title, active.startedAt, active.restUntil))
        assertEquals(listOf(listOf("squat", "100", "5"), listOf("squat", "100", "5"), listOf("leg-press", "", "8")), active.numbers())
        assertTrue(active.sets.none(OpenSet::done))
        val free = startWorkout(null, emptyList(), 1000)
        assertEquals(listOf(null, "Treino livre", emptyList<OpenSet>()), listOf(free.routineId, free.title, free.sets))
        assertEquals(active, readActive(readJson(active.json().toString())))
    }

    @Test
    fun `completing a set needs valid numbers and starts the rest`() {
        val active = session(open("a", "squat", "", "5"), open("b", "squat", "100", "5"), open("c", "leg-press", "80", "8"))
        assertSame(active, active.toggleSet("a", 2000))
        assertSame(active, active.toggleSet("missing", 2000))
        val rested = active.toggleSet("b", 2000)
        assertEquals(listOf(true, 2000L, 122_000L, 120), listOf(rested.sets[1].done, rested.sets[1].doneAt, rested.restUntil, rested.restTotal))
        // This exercise is planned without rest, so the timer that was running stops.
        assertNull(rested.toggleSet("c", 3000).restUntil)
        val undone = rested.toggleSet("b", 9000)
        assertEquals(listOf(false, null, 122_000L), listOf(undone.sets[1].done, undone.sets[1].doneAt, undone.restUntil))
    }

    @Test
    fun `warm-ups and the very last set do not start a rest`() {
        val active = session(open("w", "squat", "40", "8", warmup = true), open("a", "squat", "100", "5"))
        val warm = active.copy(restUntil = 50_000, restTotal = 60).toggleSet("w", 2000)
        assertEquals(50_000L, warm.restUntil)
        assertNull(warm.toggleSet("a", 3000).restUntil)
    }

    @Test
    fun `changing a completed set makes it pending again`() {
        val active = session(done("a", "squat", "100", "5", at = 5), open("b", "squat", "100", "5"))
        val edited = active.editSet("a", weight = "95")
        assertEquals(open("a", "squat", "95", "5"), edited.sets[0])
        // A correction to the past says nothing about the next set.
        assertEquals("100", edited.sets[1].weight)
        assertSame(active, active.editSet("missing", weight = "1"))
    }

    @Test
    fun `straight sets follow the load being typed, other loads do not`() {
        var active = session(
            open("w", "squat", "", "5", warmup = true),
            open("a", "squat", "", "5"),
            open("b", "squat", "", "5"),
            open("c", "squat", "80", "5"),
            done("d", "squat", "", "5"),
            open("e", "leg-press", "", "8"),
        )
        for (weight in listOf("1", "10", "100", "100,", "100,5")) active = active.editSet("a", weight = weight)
        assertEquals(listOf("", "100,5", "100,5", "80", "", ""), active.sets.map(OpenSet::weight))
        assertEquals(listOf("5", "3", "5", "5", "5", "8"), active.editSet("a", reps = "3").sets.map(OpenSet::reps))
    }

    @Test
    fun `sets can be added, removed and turned into warm-ups`() {
        val active = session(open("a", "squat", "100", "5"), open("c", "leg-press", "80", "8"))
        val more = active.addSet("squat")
        assertEquals(listOf(listOf("squat", "100", "5"), listOf("squat", "100", "5"), listOf("leg-press", "80", "8")), more.numbers())
        val warm = more.addSet("squat", warmup = true)
        assertEquals(listOf(true, false, false, false), warm.sets.map(OpenSet::warmup))
        assertEquals("", warm.sets[0].weight)
        assertEquals(listOf("c"), active.removeSet("a").sets.map(OpenSet::id))
        val turned = active.setWarmup("a", true)
        assertTrue(turned.sets[0].warmup)
        assertEquals(active, turned.setWarmup("a", false))
        assertSame(active, active.addSet("missing"))
        assertEquals(listOf("squat", "leg-press"), active.removeSet("a").addSet("squat").sets.map(OpenSet::exerciseId))
    }

    @Test
    fun `rest uses the time of the tap, not a stale tick`() {
        assertEquals(95_000L to 90, mixed.runRest(90, 5000).let { it.restUntil to it.restTotal })
        assertNull(mixed.runRest(0, 5000).restUntil)
        assertEquals(150_000L, mixed.adjustRest(30, 100_000).restUntil)
        assertEquals(90_000L, mixed.adjustRest(-30, 50_000).restUntil)
        assertNull(mixed.adjustRest(-30, 100_000).restUntil)
        // Finished: more time counts from now, less time does not bring it back.
        assertEquals(515_000L, mixed.adjustRest(15, 500_000).restUntil)
        assertNull(mixed.adjustRest(-15, 500_000).restUntil)
        val stopped = mixed.stopRest()
        assertEquals(mixed.copy(restUntil = null, restTotal = null), stopped)
        assertSame(stopped, stopped.adjustRest(30, 1))
    }

    @Test
    fun `moving an exercise carries its sets and keeps everything else`() {
        val moved = mixed.moveExercise("leg-press", -1)
        assertEquals(listOf("leg-press", "squat"), moved.ids())
        assertEquals(listOf("other", "done", "pending"), moved.sets.map(OpenSet::id))
        assertEquals(mixed, moved.moveExercise("leg-press", 1))
        for ((id, direction) in listOf("squat" to -1, "leg-press" to 1, "missing" to 1)) assertSame(mixed, mixed.moveExercise(id, direction))
    }

    @Test
    fun `replacing keeps what was done and uses only the new exercise's history`() {
        val past = workout("past", 200, saved("old", "hack-squat", 70, 12))
        val result = mixed.replaceExercise("squat", "hack-squat", listOf(past))
        assertEquals(listOf(Triple("squat", 1, 120), Triple("hack-squat", 1, 120), Triple("leg-press", 1, 0)), result.exercises.map { Triple(it.exerciseId, it.sets, it.restSeconds) })
        assertEquals(listOf(Triple("squat", "20,5", true), Triple("hack-squat", "70", false), Triple("leg-press", "0", true)), result.sets.map { Triple(it.exerciseId, it.weight, it.done) })
        assertTrue(result.sets.none { it.id == "old" || it.id == "pending" })
        assertEquals(listOf(120_000L, "Ombro ok", "r", "hack-squat"), listOf(result.restUntil, result.note, result.routineId, result.focus))
    }

    @Test
    fun `replacing an exercise nobody started does not carry its loads over`() {
        val active = session(open("a", "squat", "100", "5"), open("b", "squat", "100", "5"), open("c", "leg-press", "80", "8"))
        val result = active.replaceExercise("squat", "hack-squat", emptyList())
        assertEquals(listOf("hack-squat", "leg-press"), result.ids())
        assertEquals(listOf(listOf("hack-squat", "", "5"), listOf("hack-squat", "", "5"), listOf("leg-press", "80", "8")), result.numbers())
        val none = session(open("c", "leg-press", "80", "8")).replaceExercise("squat", "hack-squat", emptyList())
        assertEquals(2, none.setsOf("hack-squat").size)
    }

    @Test
    fun `impossible replacements are refused`() {
        val finished = session(done("a", "squat", "100", "5"), open("c", "leg-press", "80", "8"))
        refused("pendentes") { finished.replaceExercise("squat", "hack-squat", emptyList()) }
        refused("já está neste treino") { mixed.replaceExercise("squat", "leg-press", emptyList()) }
        refused("não está mais") { mixed.replaceExercise("missing", "hack-squat", emptyList()) }
    }

    @Test
    fun `exercises can be added once, edited and removed`() {
        val added = mixed.addExercise(Spec("crunch"), emptyList())
        assertEquals(Spec("crunch", 3, 10, null, 90, ""), added.exercises.last())
        assertEquals(6, added.sets.size)
        assertSame(added, added.addExercise(Spec("crunch"), emptyList()))
        assertEquals(mixed, added.removeExercise("crunch"))
        val noted = mixed.editExercise("squat") { it.copy(note = "Banco 4", restSeconds = 60) }
        assertEquals(Spec("squat", 2, 5, null, 60, "Banco 4"), noted.exercises[0])
        assertEquals("", noted.editExercise("squat") { it.copy(note = "  ") }.exercises[0].note)
    }

    @Test
    fun `the screen opens on the first exercise with work left`() {
        val active = session(done("a", "squat", "100", "5"), open("c", "leg-press", "80", "8"))
        assertEquals("leg-press", active.focused)
        assertEquals("squat", active.copy(focus = "squat").focused)
        assertEquals("leg-press", active.copy(focus = "gone").focused)
        assertNull(active.copy(exercises = emptyList(), sets = emptyList()).focused)
        assertEquals("leg-press", active.nextExercise("squat"))
        assertNull(active.nextExercise("leg-press"))
    }

    @Test
    fun `the review separates what counts from what does not`() {
        val review = session(
            done("v", "leg-press", "20,5", "8"),
            done("z", "squat", "0", "10"),
            open("p", "squat", "30", "10"),
            done("bad", "squat", "", "10"),
            done("w", "squat", "60", "5", warmup = true),
        ).review()
        assertEquals(listOf("z", "w", "v"), review.included.map(DoneSet::id))
        assertEquals(2 to 164.0, review.left to review.volume)
        assertEquals(listOf(Triple("squat", 2, 2), Triple("leg-press", 1, 0)), review.exercises.map { Triple(it.exerciseId, it.sets.size, it.left) })
        assertEquals(Triple(emptyList<DoneSet>(), 0, 0.0), session().review().let { Triple(it.included, it.left, it.volume) })
    }

    @Test
    fun `finishing saves exactly the reviewed sets and leaves history alone`() {
        val old = workout("old", 500, saved("s", "squat", 50, 5))
        val state = Workspace(workouts = listOf(old))
        val active = session(done("z", "squat", "20,5", "010", at = 1500), open("p", "squat", "1", "1"), done("w", "leg-press", "40", "8", warmup = true))
            .copy(title = "  Pernas pesado  ", note = " Bom ")
        val (workspace, workout) = finishWorkout(state, active, now = 9000)
        val sets = listOf(saved("z", "squat", 20.5, 10), saved("w", "leg-press", 40, 8, warmup = true))
        assertEquals(Workout("a", "r", "Pernas pesado", 1000, 9000, 9000, "Bom", sets), workout)
        assertEquals(listOf(workout, old), workspace.workouts)
        assertTrue(alreadyFinished(workspace, active))
        assertFalse(alreadyFinished(workspace, active.editSet("z", weight = "30")))
        assertFalse(alreadyFinished(state, active))
    }

    @Test
    fun `a workout that cannot be saved explains why`() {
        val state = Workspace()
        refused("pelo menos uma série") { finishWorkout(state, session(open("a", "squat", "10", "5")), 1) }
        refused("nome") { finishWorkout(state, session(done("a", "squat", "10", "5")).copy(title = " "), 1) }
        val taken = Workspace(workouts = listOf(workout("a", 5, saved("s", "squat", 1, 1))))
        refused("já está no histórico") { finishWorkout(taken, session(done("a", "squat", "10", "5")), 1) }
    }

    @Test
    fun `a forgotten workout can end with its last set`() {
        val active = session(done("a", "squat", "10", "5", at = 60_000), done("b", "squat", "10", "5", at = 90_000))
        assertNull(active.lastSetTime(100_000))
        assertEquals(90_000L, active.lastSetTime(90_000 + 21 * 60_000))
        assertNull(session(open("a", "squat", "10", "5")).lastSetTime(1_000_000_000))
        assertEquals(90_000L, finishWorkout(Workspace(), active, now = 9_000_000, endedAt = 90_000).workout.endedAt)
    }

    @Test
    fun `repeating a workout copies its loads as new pending sets`() {
        val source = workout("old", 200, saved("a", "squat", 20.5, 5), saved("b", "bench-press", 0, 8), saved("c", "squat", 25, 4), saved("d", "squat", 10, 9, warmup = true), routineId = "r", note = "Nota antiga")
        val active = repeatWorkout(source, 1000)
        assertEquals(listOf("Anterior", "r", 1000L, "", null), listOf(active.title, active.routineId, active.startedAt, active.note, active.restUntil))
        assertEquals(listOf(Spec("squat", 2, 5), Spec("bench-press", 1, 8)), active.exercises)
        assertEquals(listOf("20,5", "25", "10", "0"), active.sets.map(OpenSet::weight))
        assertTrue(active.sets.none { new -> new.done || source.sets.any { it.id == new.id } })
        assertNotEquals("old", active.id)
        refused("não tem séries") { repeatWorkout(workout("x", 1), 1) }
    }

    @Test
    fun `changes made during a workout can be compared with the routine`() {
        val same = startWorkout(legs, emptyList(), 1)
        assertNull(sessionChanges(legs, same))
        assertNull(sessionChanges(legs, same.copy(exercises = emptyList(), sets = emptyList())))
        val bigger = same.addExercise(Spec("crunch"), emptyList()).addSet("squat")
        assertEquals(Changes(listOf("crunch"), emptyList(), listOf(Resized("squat", 2, 3)), false), sessionChanges(legs, bigger))
        assertEquals(Changes(emptyList(), emptyList(), emptyList(), true), sessionChanges(legs, same.moveExercise("squat", 1)))
        assertEquals(listOf("squat"), sessionChanges(legs, same.removeExercise("squat"))!!.removed)
    }
}
