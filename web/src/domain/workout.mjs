import { byRecent, groupByExercise, isWarmup, lastSession, volume } from "./history.mjs";
import { inputText, parseReps, parseWeight, validSet } from "./numbers.mjs";
import { id } from "./time.mjs";

// The workout in progress. Every function returns a new session and leaves the
// one it was given alone; when nothing changes it returns the same object.

export const DEFAULT_SPEC = { sets: 3, reps: 10, restSeconds: 90 };

const newSet = (exerciseId, weight, reps, warmup) => ({
  id: id(),
  exerciseId,
  weight,
  reps,
  done: false,
  ...(warmup ? { kind: "warmup" } : {}),
});

/** Sets for a planned exercise, filled from the last time it was done. */
export function plannedSets(spec, workouts) {
  const last = lastSession(workouts, spec.exerciseId);
  const warmups = last ? last.all.filter(isWarmup) : [];
  const working = last ? last.sets : [];
  return [
    ...warmups.map((set) =>
      newSet(spec.exerciseId, inputText(set.weight), String(set.reps), true),
    ),
    ...Array.from({ length: spec.sets }, (_, i) => {
      const set = working[i] ?? working.at(-1);
      return newSet(
        spec.exerciseId,
        set ? inputText(set.weight) : "",
        String(set ? set.reps : spec.reps),
      );
    }),
  ];
}

export function startWorkout(routine, workouts, now = Date.now()) {
  const exercises = (routine?.exercises ?? []).map((spec) => ({ ...spec }));
  return {
    id: id(),
    routineId: routine?.id ?? null,
    title: routine?.name ?? "Treino livre",
    startedAt: now,
    note: "",
    restUntil: null,
    exercises,
    sets: exercises.flatMap((spec) => plannedSets(spec, workouts)),
  };
}

/** Same exercises, loads and reps as a finished workout, all pending again. */
export function repeatWorkout(workout, now = Date.now()) {
  if (!workout.sets.length) throw Error("Este treino não tem séries para repetir.");
  const exercises = groupByExercise(workout.sets).map(({ exerciseId, sets }) => {
    const working = sets.filter((set) => !isWarmup(set));
    return {
      exerciseId,
      sets: Math.min(20, Math.max(1, working.length)),
      reps: (working[0] ?? sets[0]).reps,
      // History does not store rest times, so a repeated workout starts at 90 s.
      restSeconds: DEFAULT_SPEC.restSeconds,
    };
  });
  const sets = workout.sets.map((set) =>
    newSet(set.exerciseId, inputText(set.weight), String(set.reps), isWarmup(set)),
  );
  return {
    ...startWorkout(null, [], now),
    routineId: workout.routineId,
    title: workout.title,
    exercises,
    sets: inExerciseOrder(sets, exercises),
  };
}

export function inExerciseOrder(sets, exercises) {
  const order = new Map(exercises.map((spec, i) => [spec.exerciseId, i]));
  const rank = (set) => order.get(set.exerciseId) ?? Infinity;
  return [...sets].sort((a, b) => (rank(a) === rank(b) ? 0 : rank(a) - rank(b)));
}

export const setsOf = (active, exerciseId) =>
  active.sets.filter((set) => set.exerciseId === exerciseId);

/** The exercise on screen: the chosen one, or the first with something left to do. */
export function focusedExercise(active) {
  const chosen = active.exercises.find((spec) => spec.exerciseId === active.focus);
  if (chosen) return chosen.exerciseId;
  const open = active.exercises.find((spec) =>
    setsOf(active, spec.exerciseId).some((set) => !set.done),
  );
  return (open ?? active.exercises[0])?.exerciseId ?? null;
}

export const nextPending = (active, exerciseId) =>
  setsOf(active, exerciseId).find((set) => !set.done) ?? null;

/** The next exercise with pending sets, looking forward first and then from the top. */
export function nextExercise(active, exerciseId) {
  const at = active.exercises.findIndex((spec) => spec.exerciseId === exerciseId);
  const order = [...active.exercises.slice(at + 1), ...active.exercises.slice(0, Math.max(0, at))];
  return order.find((spec) => nextPending(active, spec.exerciseId))?.exerciseId ?? null;
}

// ---- Sets

export function editSet(active, setId, patch) {
  const at = active.sets.findIndex((set) => set.id === setId);
  if (at < 0) return active;
  const { doneAt: _, ...before } = active.sets[at];
  const follows = (set, i) =>
    "weight" in patch &&
    !before.done &&
    i > at &&
    !set.done &&
    set.exerciseId === before.exerciseId &&
    set.kind === before.kind &&
    set.weight === before.weight;
  return {
    ...active,
    sets: active.sets.map((set, i) => {
      // Changing a completed set makes it pending: it has to be confirmed again.
      if (i === at) return { ...before, ...patch, done: false };
      // Straight sets move together. A pyramid has different loads, so it does not.
      return follows(set, i) ? { ...set, weight: patch.weight } : set;
    }),
  };
}

export function addSet(active, exerciseId, warmup = false) {
  const spec = active.exercises.find((other) => other.exerciseId === exerciseId);
  if (!spec) return active;
  const own = setsOf(active, exerciseId).filter((set) => isWarmup(set) === warmup);
  const last = own.at(-1);
  const set = newSet(exerciseId, last?.weight ?? "", last?.reps ?? String(spec.reps), warmup);
  const sets = [...active.sets];
  const firstWorking = sets.findIndex((other) => other.exerciseId === exerciseId && !isWarmup(other));
  const lastOwn = sets.findLastIndex((other) => other.exerciseId === exerciseId);
  sets.splice(warmup && firstWorking >= 0 ? firstWorking : lastOwn < 0 ? sets.length : lastOwn + 1, 0, set);
  return { ...active, sets: inExerciseOrder(sets, active.exercises) };
}

export const removeSet = (active, setId) => ({
  ...active,
  sets: active.sets.filter((set) => set.id !== setId),
});

export const setWarmup = (active, setId, warmup) => ({
  ...active,
  sets: active.sets.map((set) => {
    if (set.id !== setId) return set;
    const { kind: _, ...rest } = set;
    return warmup ? { ...rest, kind: "warmup" } : rest;
  }),
});

export function toggleSet(active, setId, now = Date.now()) {
  const target = active.sets.find((set) => set.id === setId);
  if (!target || (!target.done && !validSet(target))) return active;
  const { doneAt: _, ...rest } = target;
  const changed = target.done ? { ...rest, done: false } : { ...rest, done: true, doneAt: now };
  const next = { ...active, sets: active.sets.map((set) => (set.id === setId ? changed : set)) };
  // Warm-ups flow into the next set, and nothing is left to rest for at the end.
  if (target.done || isWarmup(target)) return next;
  if (next.sets.every((set) => set.done)) return stopRest(next);
  const spec = active.exercises.find((other) => other.exerciseId === target.exerciseId);
  return runRest(next, spec?.restSeconds ?? DEFAULT_SPEC.restSeconds, now);
}

// ---- Rest. The deadline is stored, never a countdown, so it survives a reload.

export function stopRest(active) {
  const { restTotal: _, ...rest } = active;
  return { ...rest, restUntil: null };
}

export const runRest = (active, seconds, now = Date.now()) =>
  seconds > 0
    ? { ...active, restUntil: now + seconds * 1000, restTotal: seconds }
    : stopRest(active);

export function adjustRest(active, seconds, now = Date.now()) {
  if (active.restUntil === null) return active;
  // More time on a finished rest counts from the tap. Less time never revives it.
  const until = Math.max(active.restUntil, now) + seconds * 1000;
  if (until <= now || (seconds < 0 && active.restUntil <= now)) return stopRest(active);
  const total = Math.max(1, (active.restTotal ?? 0) + seconds, Math.ceil((until - now) / 1000));
  return { ...active, restUntil: until, restTotal: total };
}

// ---- Exercises

export function addExercise(active, spec, workouts) {
  if (active.exercises.some((other) => other.exerciseId === spec.exerciseId)) return active;
  const full = { ...DEFAULT_SPEC, ...spec };
  return {
    ...active,
    exercises: [...active.exercises, full],
    sets: [...active.sets, ...plannedSets(full, workouts)],
  };
}

export const removeExercise = (active, exerciseId) => ({
  ...active,
  exercises: active.exercises.filter((spec) => spec.exerciseId !== exerciseId),
  sets: active.sets.filter((set) => set.exerciseId !== exerciseId),
});

export function moveExercise(active, exerciseId, direction) {
  const from = active.exercises.findIndex((spec) => spec.exerciseId === exerciseId);
  const to = from + direction;
  if (from < 0 || to < 0 || to >= active.exercises.length) return active;
  const exercises = [...active.exercises];
  [exercises[from], exercises[to]] = [exercises[to], exercises[from]];
  return { ...active, exercises, sets: inExerciseOrder(active.sets, exercises) };
}

/** Swaps what is still pending. Sets already done stay under the original exercise. */
export function replaceExercise(active, exerciseId, replacementId, workouts) {
  const at = active.exercises.findIndex((spec) => spec.exerciseId === exerciseId);
  if (at < 0) throw Error("O exercício original não está mais neste treino.");
  if (active.exercises.some((spec) => spec.exerciseId === replacementId))
    throw Error("O exercício escolhido já está neste treino.");
  const original = active.exercises[at];
  const own = setsOf(active, exerciseId);
  const done = own.filter((set) => set.done);
  const pending = own.filter((set) => !set.done && !isWarmup(set)).length;
  if (done.length && !pending) throw Error("Este exercício não tem séries pendentes para trocar.");
  const { note: _, ...plan } = original;
  const replacement = { ...plan, exerciseId: replacementId, sets: pending || original.sets };
  const exercises = [...active.exercises];
  if (done.length)
    exercises.splice(at, 1, { ...original, sets: Math.max(1, done.filter((s) => !isWarmup(s)).length) }, replacement);
  else exercises.splice(at, 1, replacement);
  const sets = [
    ...active.sets.filter((set) => set.exerciseId !== exerciseId || set.done),
    ...plannedSets(replacement, workouts),
  ];
  return {
    ...active,
    focus: replacementId,
    exercises,
    sets: inExerciseOrder(sets, exercises),
  };
}

export function editExercise(active, exerciseId, patch) {
  return {
    ...active,
    exercises: active.exercises.map((spec) =>
      spec.exerciseId === exerciseId ? tidySpec({ ...spec, ...patch }) : spec,
    ),
  };
}

/** Optional fields are left out instead of stored empty. */
export function tidySpec({ exerciseId, sets, reps, repsMax, restSeconds, note }) {
  return {
    exerciseId,
    sets,
    reps,
    ...(repsMax > reps ? { repsMax } : {}),
    restSeconds,
    ...(note?.trim() ? { note } : {}),
  };
}

// ---- Finishing

const finishedSet = (set) => ({
  id: set.id,
  exerciseId: set.exerciseId,
  weight: parseWeight(set.weight),
  reps: parseReps(set.reps),
  done: true,
  ...(isWarmup(set) ? { kind: "warmup" } : {}),
});

/** What would be saved right now, and what would be left out. */
export function reviewWorkout(active) {
  const ordered = inExerciseOrder(active.sets, active.exercises);
  const included = ordered.filter((set) => set.done && validSet(set)).map(finishedSet);
  const ids = new Set(included.map((set) => set.id));
  const order = [...new Set([...active.exercises, ...ordered].map((entry) => entry.exerciseId))];
  return {
    included,
    left: active.sets.length - included.length,
    volume: volume(included),
    exercises: order.map((exerciseId) => {
      const own = setsOf(active, exerciseId);
      return {
        exerciseId,
        sets: included.filter((set) => set.exerciseId === exerciseId),
        left: own.filter((set) => !ids.has(set.id)).length,
      };
    }),
  };
}

const FORGOTTEN = 20 * 60_000;

/** When the last set was long ago the workout probably ended then, not now. */
export function lastSetTime(active, now = Date.now()) {
  const last = Math.max(0, ...active.sets.map((set) => (set.done && set.doneAt) || 0));
  return last && now - last > FORGOTTEN ? last : null;
}

export function finishWorkout(workspace, active, { now = Date.now(), endedAt = now } = {}) {
  if (workspace.workouts.some((workout) => workout.id === active.id))
    throw Error("Este treino já está no histórico. Nada foi alterado.");
  const { included } = reviewWorkout(active);
  if (!included.length) throw Error("Conclua pelo menos uma série para salvar o treino.");
  const title = active.title.trim();
  if (!title) throw Error("Dê um nome ao treino antes de salvar.");
  const workout = {
    id: active.id,
    routineId: active.routineId,
    title,
    startedAt: active.startedAt,
    endedAt: Math.max(endedAt, active.startedAt),
    updatedAt: now,
    note: active.note.trim(),
    sets: included,
  };
  return {
    workout,
    workspace: { ...workspace, workouts: [workout, ...workspace.workouts].sort(byRecent) },
  };
}

/** True when this session was already saved and only its cleanup is missing. */
export function alreadyFinished(workspace, active) {
  const saved = workspace.workouts.find((workout) => workout.id === active.id);
  return !!saved && JSON.stringify(saved.sets) === JSON.stringify(reviewWorkout(active).included);
}

// ---- Bringing changes made during a workout back to its routine

const workingSets = (active, exerciseId) =>
  setsOf(active, exerciseId).filter((set) => !isWarmup(set)).length;

export const planFromSession = (active) =>
  active.exercises
    .map((spec) => ({ ...spec, sets: Math.min(20, workingSets(active, spec.exerciseId)) }))
    .filter((spec) => spec.sets > 0)
    .map(tidySpec);

/** What differs from the routine: { added, removed, resized, reordered } or null. */
export function sessionChanges(routine, active) {
  const before = routine.exercises;
  const after = planFromSession(active);
  const old = new Map(before.map((spec) => [spec.exerciseId, spec]));
  const now = new Map(after.map((spec) => [spec.exerciseId, spec]));
  const added = after.filter((spec) => !old.has(spec.exerciseId)).map((spec) => spec.exerciseId);
  const removed = before.filter((spec) => !now.has(spec.exerciseId)).map((spec) => spec.exerciseId);
  const resized = after
    .filter((spec) => old.has(spec.exerciseId) && old.get(spec.exerciseId).sets !== spec.sets)
    .map((spec) => ({ exerciseId: spec.exerciseId, from: old.get(spec.exerciseId).sets, to: spec.sets }));
  const kept = (list, other) =>
    list.filter((spec) => other.has(spec.exerciseId)).map((spec) => spec.exerciseId).join();
  const reordered = kept(before, now) !== kept(after, old);
  return after.length && (added.length || removed.length || resized.length || reordered)
    ? { added, removed, resized, reordered }
    : null;
}
