package app.onepunch.domain

import java.time.LocalDate

// Everything here is read from finished workouts. Nothing is estimated.

/** Most recent first. Ties are settled by stored data, so the order never flips. */
val byRecent: Comparator<Workout> =
    compareByDescending(Workout::endedAt).thenByDescending(Workout::startedAt).thenBy(Workout::id)

fun volume(sets: List<DoneSet>): Double =
    roundTo(sets.filterNot { it.warmup || isAssisted(it.exerciseId) }.sumOf { it.weight * it.reps }, 2)

/** One exercise in one workout. [sets] leaves warm-ups out; [all] has them. */
data class ExerciseSession(val workout: Workout, val all: List<DoneSet>) {
    val sets = all.filterNot(DoneSet::warmup)
}

/** Every finished session of one exercise, most recent first. */
fun exerciseSessions(workouts: List<Workout>, exerciseId: String): List<ExerciseSession> = workouts
    .mapNotNull { workout ->
        workout.sets.filter { it.exerciseId == exerciseId }.ifEmpty { null }?.let { ExerciseSession(workout, it) }
    }
    .sortedWith(compareBy(byRecent, ExerciseSession::workout))

fun lastSession(workouts: List<Workout>, exerciseId: String): ExerciseSession? = workouts
    .filter { workout -> workout.sets.any { it.exerciseId == exerciseId } }
    .minWithOrNull(byRecent)
    ?.let { workout -> ExerciseSession(workout, workout.sets.filter { it.exerciseId == exerciseId }) }

/**
 * The heaviest set; between equal loads, the one with more reps. On an assisted
 * exercise the number is help, so the one with the least help.
 */
fun topSet(sets: List<DoneSet>): DoneSet? = sets.reduceOrNull { best, set ->
    val heavier = if (isAssisted(set.exerciseId)) best.weight - set.weight else set.weight - best.weight
    if (heavier > 0 || (heavier == 0.0 && set.reps > best.reps)) set else best
}

enum class RecordKind(val label: String) { WEIGHT("Recorde de carga"), REPS("Recorde de repetições") }
data class Record(val kind: RecordKind, val set: DoneSet)

/** What kind of record a set is, compared with sets finished before, or null. */
fun recordKind(earlier: List<DoneSet>, set: DoneSet): RecordKind? = when {
    earlier.isEmpty() || earlier.any { it.weight >= set.weight && it.reps >= set.reps } -> null
    earlier.all { it.weight < set.weight } -> RecordKind.WEIGHT
    else -> RecordKind.REPS
}

/** The best record among [sets], compared with the ones finished before them. */
fun bestRecord(earlier: List<DoneSet>, sets: List<DoneSet>): Record? = RecordKind.entries.firstNotNullOfOrNull { kind ->
    topSet(sets.filter { recordKind(earlier, it) == kind })?.let { Record(kind, it) }
}

data class BestSet(val set: DoneSet, val workout: Workout)

/**
 * The best sets ever done: each one had more reps than any heavier set. Read from
 * top to bottom they say how many reps each load has reached.
 */
fun bestSets(workouts: List<Workout>, exerciseId: String): List<BestSet> {
    if (isAssisted(exerciseId)) return emptyList()
    // A stable sort keeps the first time a result happened ahead of its repeats.
    val all = exerciseSessions(workouts, exerciseId).asReversed()
        .flatMap { session -> session.sets.map { BestSet(it, session.workout) } }
        .sortedWith(compareByDescending<BestSet> { it.set.weight }.thenByDescending { it.set.reps })
    return buildList { for (best in all) if (isEmpty() || best.set.reps > last().set.reps) add(best) }
}

/** Records set in one finished workout, at most one per exercise. */
fun workoutRecords(workouts: List<Workout>, workout: Workout): Map<String, Record> {
    val earlier = workouts.filter { byRecent.compare(workout, it) < 0 }
    return workout.sets.filterNot { it.warmup || isAssisted(it.exerciseId) }.groupBy(DoneSet::exerciseId)
        .mapNotNull { (exerciseId, sets) ->
            val before = earlier.flatMap { other -> other.sets.filter { it.exerciseId == exerciseId && !it.warmup } }
            bestRecord(before, sets)?.let { exerciseId to it }
        }
        .toMap()
}

data class SeriesPoint(val workout: Workout, val set: DoneSet, val value: Double)

/** [inKg] is false when no load was ever used, and then reps are compared. */
data class Series(val inKg: Boolean, val points: List<SeriesPoint>)

/** The top set of every session, oldest first. */
fun exerciseSeries(workouts: List<Workout>, exerciseId: String): Series {
    val tops = exerciseSessions(workouts, exerciseId).asReversed()
        .mapNotNull { session -> topSet(session.sets)?.let { session.workout to it } }
    val inKg = tops.any { (_, set) -> set.weight > 0 }
    return Series(inKg, tops.map { (workout, set) -> SeriesPoint(workout, set, if (inKg) set.weight else set.reps.toDouble()) })
}

data class Summary(val sets: Int, val volume: Double, val duration: Long)

fun Workout.summary() = Summary(sets.count { !it.warmup }, volume(sets), endedAt - startedAt)

fun List<Workout>.search(catalog: Catalog, query: String): List<Workout> {
    val terms = searchTerms(query)
    return filter { workout ->
        val exercises = workout.sets.map(DoneSet::exerciseId).distinct().map(catalog::get)
            .flatMap { listOfNotNull(it.name, it.muscle, it.target, it.equipment) }
        val text = plain((listOf(workout.title, workout.note) + exercises).joinToString(" "))
        terms.all(text::contains)
    }.sortedWith(byRecent)
}

data class Day(val date: LocalDate, val inMonth: Boolean, val workouts: List<Workout>) {
    val time get() = startOfDay(date)
}
data class Week(val days: List<Day>, val muscles: List<Pair<String, Int>>, val workouts: Int)

/** Workouts, days and sets per muscle in the week that contains [now]. */
fun weekSummary(workouts: List<Workout>, catalog: Catalog, now: Long): Week {
    val monday = dateOf(startOfWeek(now))
    val byDay = workouts.sortedWith(byRecent).groupBy { dateOf(it.endedAt) }
    val days = List(7) { i -> monday.plusDays(i.toLong()).let { Day(it, true, byDay[it].orEmpty()) } }
    val week = days.flatMap(Day::workouts)
    val muscles = week.flatMap(Workout::sets).filterNot(DoneSet::warmup)
        .groupingBy { set -> catalog[set.exerciseId].let { it.target ?: it.muscle } }.eachCount()
        .filterKeys(String::isNotEmpty).toList()
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy(alphabetical) { it.first })
    return Week(days, muscles, week.size)
}

data class Month(val first: LocalDate, val weeks: List<List<Day>>) {
    val next: LocalDate get() = first.plusMonths(1)
    operator fun contains(time: Long) = dateOf(time).let { it.year == first.year && it.month == first.month }
}

/** Whole weeks, Monday to Sunday, that cover one month. */
fun monthGrid(workouts: List<Workout>, time: Long): Month {
    val first = dateOf(time).withDayOfMonth(1)
    val next = first.plusMonths(1)
    val byDay = workouts.sortedWith(byRecent).groupBy { dateOf(it.endedAt) }
    val monday = first.minusDays(first.dayOfWeek.value - 1L)
    val weeks = generateSequence(monday) { it.plusWeeks(1) }.takeWhile { it < next }.map { start ->
        List(7) { i -> start.plusDays(i.toLong()).let { Day(it, it >= first && it < next, byDay[it].orEmpty()) } }
    }
    return Month(first, weeks.toList())
}
