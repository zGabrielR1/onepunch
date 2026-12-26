import { isAssisted, plain } from "./catalog.mjs";
import { roundTo } from "./numbers.mjs";
import { addDays, DAY, startOfDay, startOfWeek } from "./time.mjs";

// Everything here is read from finished workouts. Nothing is estimated.

export const isWarmup = (set) => set.kind === "warmup";

/** Most recent first. Ties are settled by stored data, so the order never flips. */
export const byRecent = (a, b) =>
  b.endedAt - a.endedAt || b.startedAt - a.startedAt || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0);

export function volume(sets) {
  let sum = 0;
  for (const set of sets)
    if (!isWarmup(set) && !isAssisted(set.exerciseId)) sum += set.weight * set.reps;
  return roundTo(sum, 2);
}

/** Every finished session of one exercise, most recent first. */
export function exerciseSessions(workouts, exerciseId) {
  const sessions = [];
  for (const workout of workouts) {
    const all = workout.sets.filter((set) => set.exerciseId === exerciseId);
    if (all.length) sessions.push({ workout, all, sets: all.filter((set) => !isWarmup(set)) });
  }
  return sessions.sort((a, b) => byRecent(a.workout, b.workout));
}

export const lastSession = (workouts, exerciseId) =>
  exerciseSessions(workouts, exerciseId)[0] ?? null;

/**
 * The heaviest set; between equal loads, the one with more reps. On an assisted
 * exercise the number is help, so the one with the least help.
 */
export const topSet = (sets) =>
  sets.reduce((best, set) => {
    if (!best) return set;
    const heavier = isAssisted(set.exerciseId) ? best.weight - set.weight : set.weight - best.weight;
    return heavier > 0 || (heavier === 0 && set.reps > best.reps) ? set : best;
  }, null);

/** "weight", "reps" or null, compared with sets finished before. */
export function recordKind(earlier, set) {
  if (!earlier.length) return null;
  if (earlier.some((old) => old.weight >= set.weight && old.reps >= set.reps)) return null;
  return earlier.every((old) => old.weight < set.weight) ? "weight" : "reps";
}

/** The best record among `sets`, compared with the ones finished before them. */
export function bestRecord(earlier, sets) {
  for (const kind of ["weight", "reps"]) {
    const set = topSet(sets.filter((done) => recordKind(earlier, done) === kind));
    if (set) return { kind, set };
  }
  return null;
}

/**
 * The best sets ever done: each one had more reps than any heavier set. Read from
 * top to bottom they say how many reps each load has reached.
 */
export function bestSets(workouts, exerciseId) {
  if (isAssisted(exerciseId)) return [];
  const all = exerciseSessions(workouts, exerciseId)
    .reverse()
    .flatMap(({ workout, sets }) =>
      sets.map((set) => ({ ...set, workoutId: workout.id, endedAt: workout.endedAt })),
    );
  // A stable sort keeps the first time a result happened ahead of its repeats.
  all.sort((a, b) => b.weight - a.weight || b.reps - a.reps);
  const best = [];
  for (const set of all) if (!best.length || set.reps > best.at(-1).reps) best.push(set);
  return best;
}

/** Records set in one finished workout, at most one of each kind per exercise. */
export function workoutRecords(workouts, workout) {
  const earlier = workouts.filter((other) => byRecent(workout, other) < 0);
  const found = [];
  for (const exerciseId of new Set(workout.sets.map((set) => set.exerciseId))) {
    if (isAssisted(exerciseId)) continue;
    const before = earlier.flatMap((other) =>
      other.sets.filter((set) => set.exerciseId === exerciseId && !isWarmup(set)),
    );
    const sets = workout.sets.filter((set) => set.exerciseId === exerciseId && !isWarmup(set));
    const record = bestRecord(before, sets);
    if (record) found.push({ exerciseId, ...record });
  }
  return found;
}

/** The top set of every session, oldest first. Without any load, reps are compared. */
export function exerciseSeries(workouts, exerciseId) {
  const tops = exerciseSessions(workouts, exerciseId)
    .reverse()
    .filter(({ sets }) => sets.length)
    .map(({ workout, sets }) => ({ time: workout.endedAt, workoutId: workout.id, set: topSet(sets) }));
  const unit = tops.some(({ set }) => set.weight > 0) ? "kg" : "reps";
  return {
    unit,
    points: tops.map((top) => ({ ...top, value: unit === "kg" ? top.set.weight : top.set.reps })),
  };
}

export function workoutSummary(workout) {
  const working = workout.sets.filter((set) => !isWarmup(set));
  return {
    sets: working.length,
    warmups: workout.sets.length - working.length,
    volume: volume(workout.sets),
    duration: workout.endedAt - workout.startedAt,
    exercises: groupByExercise(workout.sets),
  };
}

export function groupByExercise(sets) {
  const groups = new Map();
  for (const set of sets) {
    if (!groups.has(set.exerciseId)) groups.set(set.exerciseId, []);
    groups.get(set.exerciseId).push(set);
  }
  return [...groups].map(([exerciseId, own]) => ({ exerciseId, sets: own }));
}

export function searchWorkouts(workouts, catalog, { query = "", from = null, until = null } = {}) {
  const terms = plain(query).split(/\s+/).filter(Boolean);
  return workouts
    .filter((workout) => {
      if (from !== null && workout.endedAt < from) return false;
      if (until !== null && workout.endedAt > until) return false;
      if (!terms.length) return true;
      const exercises = [...new Set(workout.sets.map((set) => set.exerciseId))].map((id) => {
        const { name, muscle, target, equipment } = catalog.get(id);
        return [name, muscle, target ?? "", equipment].join(" ");
      });
      const text = plain([workout.title, workout.note, ...exercises].join(" "));
      return terms.every((term) => text.includes(term));
    })
    .sort(byRecent);
}

/** Workouts, days and sets per muscle in the week that contains `now`. */
export function weekSummary(workouts, catalog, now = Date.now()) {
  const start = startOfWeek(now);
  const end = addDays(start, 7);
  const week = workouts.filter(({ endedAt }) => endedAt >= start && endedAt < end).sort(byRecent);
  const days = Array.from({ length: 7 }, (_, i) => {
    const time = addDays(start, i);
    return { time, workouts: week.filter(({ endedAt }) => startOfDay(endedAt) === time) };
  });
  const counts = new Map();
  for (const set of week.flatMap((workout) => workout.sets)) {
    if (isWarmup(set)) continue;
    const exercise = catalog.get(set.exerciseId);
    const muscle = exercise.target ?? exercise.muscle;
    if (muscle) counts.set(muscle, (counts.get(muscle) ?? 0) + 1);
  }
  const muscles = [...counts]
    .map(([muscle, sets]) => ({ muscle, sets }))
    .sort((a, b) => b.sets - a.sets || a.muscle.localeCompare(b.muscle, "pt-BR"));
  return { days, muscles, workouts: week.length };
}

/** Whole weeks, Monday to Sunday, that cover one month. */
export function monthGrid(workouts, time) {
  const first = new Date(startOfDay(time));
  first.setDate(1);
  const next = new Date(first);
  next.setMonth(next.getMonth() + 1);
  const byDay = new Map();
  for (const workout of workouts) {
    const day = startOfDay(workout.endedAt);
    byDay.set(day, [...(byDay.get(day) ?? []), workout]);
  }
  const weeks = [];
  for (let day = startOfWeek(first.getTime()); day < next.getTime(); ) {
    const week = [];
    for (let i = 0; i < 7; i++, day = addDays(day, 1))
      week.push({
        time: day,
        inMonth: day >= first.getTime() && day < next.getTime(),
        workouts: (byDay.get(day) ?? []).sort(byRecent),
      });
    weeks.push(week);
  }
  return { start: first.getTime(), end: next.getTime(), weeks };
}

export const IN_USE = 28 * DAY;
