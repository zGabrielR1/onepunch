import { IN_USE } from "./history.mjs";
import { sameRoutine } from "./records.mjs";
import { id } from "./time.mjs";
import { DEFAULT_SPEC, tidySpec } from "./workout.mjs";

export const MAX_NAME = 80;
export const MAX_NOTE = 200;
export const MAX_EXERCISES = 50;

const whole = (value, min, max) => Number.isInteger(value) && value >= min && value <= max;

export const specValid = (spec) =>
  whole(spec.sets, 1, 20) &&
  whole(spec.reps, 1, 1000) &&
  (spec.repsMax === undefined || whole(spec.repsMax, spec.reps + 1, 1000)) &&
  whole(spec.restSeconds, 0, 600) &&
  (spec.note ?? "").length <= MAX_NOTE;

/** Why a routine cannot be saved yet, in the user's words, or null. */
export function routineProblem(routine) {
  if (!routine.name.trim()) return "Dê um nome à rotina.";
  if (routine.name.trim().length > MAX_NAME) return `O nome pode ter até ${MAX_NAME} letras.`;
  if ((routine.note ?? "").length > MAX_NOTE) return `A nota pode ter até ${MAX_NOTE} letras.`;
  if (!routine.exercises.length) return "Adicione pelo menos um exercício.";
  if (routine.exercises.length > MAX_EXERCISES)
    return `Uma rotina pode ter até ${MAX_EXERCISES} exercícios.`;
  if (!routine.exercises.every(specValid)) return "Confira séries, repetições e descanso.";
  return null;
}
export const routineValid = (routine) => routineProblem(routine) === null;

export const newRoutine = (now = Date.now()) => ({
  id: id(),
  name: "",
  note: "",
  updatedAt: now,
  archived: false,
  exercises: [],
});

/** A template or another routine as a new one. The source never changes. */
export const copyRoutine = ({ name, note, exercises }, now = Date.now()) => ({
  ...newRoutine(now),
  name,
  note,
  exercises: exercises.map(tidySpec),
});

export const addRoutineExercises = (routine, exerciseIds) => ({
  ...routine,
  exercises: [
    ...routine.exercises,
    ...exerciseIds
      .filter((exerciseId) => !routine.exercises.some((spec) => spec.exerciseId === exerciseId))
      .map((exerciseId) => ({ exerciseId, ...DEFAULT_SPEC })),
  ],
});

export function moveRoutineExercise(routine, from, to) {
  if (from === to || !routine.exercises[from] || !routine.exercises[to]) return routine;
  const exercises = [...routine.exercises];
  exercises.splice(to, 0, ...exercises.splice(from, 1));
  return { ...routine, exercises };
}

export function replaceRoutineExercise(routine, exerciseId, replacementId) {
  if (exerciseId === replacementId) return routine;
  if (routine.exercises.some((spec) => spec.exerciseId === replacementId))
    throw Error("O exercício escolhido já está nesta rotina.");
  return {
    ...routine,
    exercises: routine.exercises.map((spec) => {
      if (spec.exerciseId !== exerciseId) return spec;
      // The plan carries over; a note about the old exercise does not.
      const { note: _, ...plan } = spec;
      return { ...plan, exerciseId: replacementId };
    }),
  };
}

// ---- Drafts: { original, draft, isNew }. They stay on this device.

export const newDraft = (routine, isNew) => ({ original: routine, draft: routine, isNew });

export const draftChanged = ({ original, draft }) => !sameRoutine(original, draft);

/** True when the routine was changed elsewhere after the draft was opened. */
export function draftOutdated(workspace, { original, isNew }) {
  const current = workspace.routines.find((routine) => routine.id === original.id);
  return isNew ? !!current : !current || !sameRoutine(current, original);
}

export function saveDraft(workspace, value, { asCopy = false, now = Date.now() } = {}) {
  const problem = routineProblem(value.draft);
  if (problem) throw Error(problem);
  if (!asCopy && draftOutdated(workspace, value))
    throw Error("Esta rotina mudou depois que você abriu o rascunho. Salve como uma nova rotina para manter as duas.");
  const name = value.draft.name.trim();
  const routine = {
    ...value.draft,
    id: asCopy ? id() : value.draft.id,
    name: asCopy ? `${name.slice(0, MAX_NAME - 8)} (cópia)` : name,
    note: value.draft.note.trim(),
    archived: asCopy ? false : value.draft.archived,
    updatedAt: Math.max(now, value.original.updatedAt + 1),
    exercises: value.draft.exercises.map(tidySpec),
  };
  return {
    routine,
    workspace: {
      ...workspace,
      routines:
        asCopy || value.isNew
          ? [...workspace.routines, routine]
          : workspace.routines.map((other) => (other.id === routine.id ? routine : other)),
    },
  };
}

export const updateRoutine = (workspace, routineId, patch, now = Date.now()) => ({
  ...workspace,
  routines: workspace.routines.map((routine) =>
    routine.id === routineId
      ? { ...routine, ...patch, updatedAt: Math.max(now, routine.updatedAt + 1) }
      : routine,
  ),
});

// ---- Which one comes next

/** routineId -> when it was last finished */
export function lastDone(workouts) {
  const times = new Map();
  for (const { routineId, endedAt } of workouts)
    if (routineId) times.set(routineId, Math.max(endedAt, times.get(routineId) ?? 0));
  return times;
}

export function nextRoutine(routines, workouts) {
  const open = routines.filter((routine) => !routine.archived);
  if (!open.length || !workouts.length) return open[0] ?? null;
  const done = lastDone(workouts);
  const since = Math.max(...workouts.map((workout) => workout.endedAt)) - IN_USE;
  const inUse = open.filter((routine) => (done.get(routine.id) ?? routine.updatedAt) >= since);
  const candidates = inUse.length ? inUse : open;
  return candidates.reduce((best, routine) =>
    (done.get(routine.id) ?? 0) < (done.get(best.id) ?? 0) ? routine : best,
  );
}

/** Examples the first version added on its own and that were never touched or used. */
export function unusedExamples(routines, workouts, templates) {
  const examples = new Set(templates.map((template) => template.id));
  const done = lastDone(workouts);
  return routines.filter(
    (routine) =>
      !routine.archived &&
      routine.updatedAt === 1 &&
      examples.has(routine.id) &&
      !done.has(routine.id),
  );
}
