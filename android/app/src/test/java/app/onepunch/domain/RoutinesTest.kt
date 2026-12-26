package app.onepunch.domain

import app.onepunch.refused
import app.onepunch.templates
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
class RoutinesTest {
    private val squat = Spec("squat", 3, 8)
    private val routine = Routine("r", "Treino A", updatedAt = 10, exercises = listOf(squat))
    private fun state(vararg routines: Routine) = Workspace(routines = routines.toList())
    private fun Draft.edit(change: (Routine) -> Routine) = copy(draft = change(draft))
    private fun Routine.ids() = exercises.map(Spec::exerciseId)

    @Test
    fun `a routine says what is missing before it can be saved`() {
        fun problem(change: (Routine) -> Routine) = change(routine).problem().orEmpty()
        assertNull(routine.problem())
        assertEquals("", problem { it.copy(exercises = listOf(squat.copy(repsMax = 12, note = "Banco 4"))) })
        assertTrue("nome" in problem { it.copy(name = "  ") })
        assertTrue("80" in problem { it.copy(name = "x".repeat(81)) })
        assertTrue("200" in problem { it.copy(note = "x".repeat(201)) })
        assertTrue("exercício" in problem { it.copy(exercises = emptyList()) })
        val wrong = listOf(
            squat.copy(sets = 0), squat.copy(sets = 21), squat.copy(reps = 0), squat.copy(reps = 1001), squat.copy(repsMax = 8),
            squat.copy(restSeconds = -1), squat.copy(restSeconds = 601), squat.copy(note = "x".repeat(201)),
        )
        for (spec in wrong) assertTrue("$spec", "Confira" in problem { it.copy(exercises = listOf(spec)) })
    }

    @Test
    fun `copies are new and leave their source alone`() {
        val source = routine.copy(archived = true, exercises = listOf(squat.copy(repsMax = 12)))
        val copy = source.asNew(30)
        assertNotEquals(source.id, copy.id)
        assertEquals(source.copy(id = copy.id, updatedAt = 30, archived = false), copy)
    }

    @Test
    fun `exercises in a routine can be added, moved and replaced`() {
        val start = routine.copy(exercises = listOf(Spec("squat", 5, 8, note = "Banco 4"), Spec("leg-press")))
        val added = start.addExercises(listOf("leg-press", "crunch", "deadlift"))
        assertEquals(listOf("squat", "leg-press", "crunch", "deadlift"), added.ids())
        assertEquals(listOf("deadlift", "squat", "leg-press", "crunch"), added.moveExercise(3, 0).ids())
        assertSame(added, added.moveExercise(0, 9))
        assertEquals(Spec("hack-squat", 5, 8), start.replaceExercise("squat", "hack-squat").exercises[0])
        assertSame(start, start.replaceExercise("squat", "squat"))
        refused("já está") { start.replaceExercise("squat", "leg-press") }
    }

    @Test
    fun `saving a draft changes only its routine`() {
        val workspace = state(routine, routine.copy(id = "other"))
        val draft = newDraft(routine, isNew = false).edit { it.copy(name = "  Editado  ", note = " Nota ") }
        assertTrue(draft.changed && !newDraft(routine, isNew = false).changed)
        val saved = saveDraft(workspace, draft, now = 5)
        // The clock went back, and the edit still counts as newer.
        assertEquals(routine.copy(name = "Editado", note = "Nota", updatedAt = 11), saved.routine)
        assertEquals(listOf(saved.routine, workspace.routines[1]), saved.workspace.routines)
        refused("nome") { saveDraft(workspace, draft.edit { it.copy(name = "") }, 5) }
    }

    @Test
    fun `a draft never overwrites a routine that changed meanwhile`() {
        val draft = newDraft(routine, isNew = false).edit { it.copy(name = "x".repeat(80)) }
        val changed = state(routine.copy(name = "Outro aparelho", updatedAt = 20, archived = true))
        assertTrue(draft.outdated(changed))
        refused("mudou") { saveDraft(changed, draft, 30) }
        val (workspace, copy) = saveDraft(changed, draft, now = 30, asCopy = true)
        assertEquals(listOf(changed.routines[0], copy), workspace.routines)
        assertTrue(copy.id != "r" && !copy.archived && copy.name.length == 80 && copy.name.endsWith(" (cópia)"))
        assertTrue(draft.outdated(state()))
    }

    @Test
    fun `a new routine is added once`() {
        val draft = newDraft(newRoutine(40), isNew = true).edit { it.copy(name = "Nova", exercises = listOf(squat)) }
        val (workspace) = saveDraft(state(routine), draft, now = 41)
        assertEquals(listOf("Treino A", "Nova"), workspace.routines.map(Routine::name))
        refused("mudou") { saveDraft(workspace, draft, 42) }
    }

    @Test
    fun `unfinished drafts survive being stored`() {
        val draft = newDraft(routine, isNew = true).edit { it.copy(name = "", exercises = listOf(Spec("squat", 0, 0, restSeconds = 0))) }
        assertEquals(draft, readDraft(readJson(draft.json().toString())))
        val wrong = listOf(
            draft.copy(draft = routine.copy(id = "x")).json(),
            draft.edit { it.copy(exercises = listOf(squat, squat)) }.json(),
            draft.json().put("isNew", "yes"),
        )
        for (json in wrong) refused("rascunho") { readDraft(json) }
    }

    @Test
    fun `archiving always counts as the later edit`() {
        val next = state(routine.copy(updatedAt = 1000)).updateRoutine("r", now = 5) { it.copy(archived = true) }
        assertEquals(true to 1001L, next.routines[0].let { it.archived to it.updatedAt })
    }

    @Test
    fun `only untouched examples from the first version are offered for clean-up`() {
        val (a, b, c, d) = templates.map(Template::routine)
        val workspace = state(a, b, c.copy(updatedAt = 50), d.copy(archived = true), routine.copy(id = "mine", updatedAt = 1))
            .copy(workouts = listOf(workout("w", 9, routineId = b.id)))
        assertEquals(listOf(a), unusedExamples(workspace, templates))
        assertFalse(a in unusedExamples(workspace, emptyList()))
    }

    @Test
    fun `counts typed as text by the first web version still load`() {
        val json = routine.json()
        json.getJSONArray("exercises").getJSONObject(0).put("sets", "4").put("reps", "10").put("restSeconds", "60")
        assertEquals(Spec("squat", 4, 10, restSeconds = 60), readRoutine(json).exercises[0])
    }
}
