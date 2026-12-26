package app.onepunch.domain

import app.onepunch.builtIn
import app.onepunch.saved
import app.onepunch.workout
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HistoryTest {
    private val catalog = Catalog(builtIn)
    private var count = 0
    private fun set(exerciseId: String, weight: Number, reps: Int, warmup: Boolean = false) = saved("s${count++}", exerciseId, weight, reps, warmup)
    private fun at(day: Int, hour: Int = 18, month: Int = 12, year: Int = 2026) =
        LocalDateTime.of(year, month, day, hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun `sessions of an exercise come from newest to oldest and keep warm-ups apart`() {
        val older = workout("a", at(1), set("squat", 0, 10))
        val newer = workout("b", at(3), set("squat", 40, 8, warmup = true), set("squat", 100, 5), set("bench-press", 60, 5))
        val sessions = exerciseSessions(listOf(older, newer), "squat")
        assertEquals(listOf(Triple("b", 1, 2), Triple("a", 1, 1)), sessions.map { Triple(it.workout.id, it.sets.size, it.all.size) })
        assertEquals(newer, lastSession(listOf(older, newer), "squat")?.workout)
        assertNull(lastSession(listOf(older), "deadlift"))
    }

    @Test
    fun `sessions that ended together keep a stable order`() {
        val a = workout("a", at(1), set("squat", 10, 1))
        val b = workout("b", at(1), set("squat", 20, 1))
        assertEquals(exerciseSessions(listOf(a, b), "squat"), exerciseSessions(listOf(b, a), "squat"))
    }

    @Test
    fun `best sets list how many reps each load has reached`() {
        val history = listOf(
            workout("a", at(1), set("squat", 100, 5), set("squat", 90, 8), set("squat", 80, 8)),
            workout("b", at(4), set("squat", 100, 5), set("squat", 60, 20, warmup = true), set("squat", 110, 2)),
        )
        assertEquals(listOf(Triple(110.0, 2, "b"), Triple(100.0, 5, "a"), Triple(90.0, 8, "a")), bestSets(history, "squat").map { Triple(it.set.weight, it.set.reps, it.workout.id) })
        assertTrue(bestSets(listOf(workout("c", at(1), set("assisted-pull-up", 40, 8))), "assisted-pull-up").isEmpty())
        assertNull(topSet(emptyList()))
        // With assistance the number is help, so less of it is the better set.
        val assisted = listOf(set("assisted-pull-up", 40, 8), set("assisted-pull-up", 25, 5), set("assisted-pull-up", 25, 6))
        assertEquals(assisted[2], topSet(assisted))
    }

    @Test
    fun `records of a workout only look at what came before it`() {
        val first = workout("a", at(1), set("squat", 100, 5))
        val second = workout("b", at(4), set("squat", 105, 3), set("squat", 100, 6), set("bench-press", 60, 5), set("assisted-pull-up", 90, 9))
        val third = workout("c", at(8), set("squat", 140, 1))
        assertEquals(mapOf("squat" to Record(RecordKind.WEIGHT, second.sets[0])), workoutRecords(listOf(third, second, first), second))
        assertTrue(workoutRecords(listOf(first), first).isEmpty())
    }

    @Test
    fun `the summary counts working sets`() {
        val summary = workout("a", at(1), set("squat", 40, 8, warmup = true), set("squat", 100, 5), set("bench-press", 50, 10), startedAt = at(1) - 3_600_000).summary()
        assertEquals(Summary(2, 1000.0, 3_600_000), summary)
    }

    @Test
    fun `the chart follows load, or reps when there is no load`() {
        val history = listOf(
            workout("b", 200, set("squat", 60, 5), set("squat", 70, 3), set("squat", 90, 1, warmup = true)),
            workout("a", 100, set("squat", 50, 5)),
            workout("c", 300, set("squat", 90, 5, warmup = true)),
        )
        val loaded = exerciseSeries(history, "squat")
        assertEquals(true to listOf(100L to 50.0, 200L to 70.0), loaded.inKg to loaded.points.map { it.workout.endedAt to it.value })
        val bodyweight = exerciseSeries(listOf(workout("a", 100, set("push-up", 0, 8), set("push-up", 0, 12))), "push-up")
        assertEquals(false to 12.0, bodyweight.inKg to bodyweight.points[0].value)
        assertTrue(exerciseSeries(emptyList(), "squat").points.isEmpty())
    }

    @Test
    fun `the week starts on Monday and counts sets by muscle`() {
        // 21 December 2026 is a Monday.
        assertEquals(at(21, hour = 0), startOfWeek(at(27, 23)))
        val history = listOf(
            workout("sunday-before", at(20), set("squat", 100, 5)),
            workout("monday", at(21), set("squat", 100, 5), set("squat", 100, 5), set("squat", 40, 5, warmup = true), set("bench-press", 60, 5)),
            workout("sunday", at(27, 23), set("bench-press", 60, 5), set("leg-press", 60, 5)),
        )
        val week = weekSummary(history, catalog, at(24))
        assertEquals(listOf(1, 0, 0, 0, 0, 0, 1), week.days.map { it.workouts.size })
        assertEquals(listOf("Quadríceps" to 3, "Peito" to 2), week.muscles)
        assertEquals(2, week.workouts)
    }

    @Test
    fun `a month is shown in whole weeks`() {
        val month = monthGrid(listOf(workout("a", at(31), set("squat", 1, 1))), at(15))
        assertEquals(5, month.weeks.size)
        assertTrue(month.weeks.all { it.size == 7 && it[0].date.dayOfWeek.value == 1 })
        val days = month.weeks.flatten()
        assertEquals(31, days.count(Day::inMonth))
        assertEquals(listOf(LocalDate.of(2026, 12, 31)), days.filter { it.workouts.isNotEmpty() }.map(Day::date))
        assertTrue(at(31, 23) in month && at(1, 0) in month && at(1, month = 11) !in month)
        // A month that starts on a Monday has no days from the month before.
        assertEquals(4, monthGrid(emptyList(), at(10, month = 2, year = 2027)).weeks.size)
    }

    @Test
    fun `history can be searched by words and accents`() {
        val history = listOf(
            workout("a", at(1), set("triceps-pushdown", 10, 12), title = "Treino superior", note = "Execução controlada"),
            workout("b", at(5), set("squat", 100, 5)),
        )
        fun search(query: String) = history.search(catalog, query).map(Workout::id)
        for (query in listOf("TRICEPS", "bracos", "polia superior", "execucao")) assertEquals(query, listOf("a"), search(query))
        assertEquals(listOf("b", "a"), search(""))
        assertTrue(search("peito").isEmpty())
    }

    @Test
    fun `exercises can be searched and filtered, including the user's own`() {
        val own = Catalog(
            builtIn,
            listOf(
                OwnExercise("custom-1", "Remada cavalinho", "Costas", "Barra", updatedAt = 1),
                OwnExercise("custom-2", "Antigo", "Core", "Polia", updatedAt = 1, archived = true),
            ),
        )
        assertEquals(listOf("smith-incline-bench", "machine-chest-press", "smith-bench-press"), own.list.search(" MAQUINA  supino ").map(Exercise::id))
        assertEquals(listOf("custom-1"), own.list.search("cavalinho").map(Exercise::id))
        assertEquals(4, own.list.search(group = "Costas", equipment = "Barra").size)
        assertEquals(listOf(Load.BARBELL, "Antigo", true), listOf(own["custom-1"].load, own["custom-2"].name, own["nope"].unknown))
        assertEquals(101, own.list.size)
    }

    @Test
    fun `times read naturally`() {
        val now = at(26, 9)
        assertEquals(listOf("hoje", "ontem", "há 5 dias", "1 dez"), listOf(at(26, 1), at(25, 23), at(21), at(1)).map { ago(it, now) })
        assertEquals("1 dez 2025", ago(at(1, year = 2025), now))
        assertEquals(at(1, month = 1, year = 2027), addDays(at(31), 1))
        assertEquals("Sábado, 26 de dezembro", longDay(now))
        assertEquals("Dezembro de 2026", monthLabel(now))
        assertEquals("09:00", hourLabel(now))
        assertEquals(listOf("1 mar", "3 mai"), listOf(at(1, month = 3), at(3, month = 5)).map { dayLabel(it, now) })
        assertEquals("0:00", clock(-5))
    }
}
