import { EQUIPMENT, GROUPS } from "./catalog.mjs";
import { MAX_REPS, MAX_WEIGHT, parseReps, parseWeight } from "./numbers.mjs";

// Reading a stored or received record checks its shape and returns it with known
// fields in a fixed order. Two equal records therefore serialize to equal text.

export class UnreadableData extends Error {
  constructor(what) {
    super(`Dados não reconhecidos (${what}).`);
    this.name = "UnreadableData";
  }
}
const check = (ok, what) => {
  if (!ok) throw new UnreadableData(what);
};
const isRecord = (value) => value !== null && typeof value === "object" && !Array.isArray(value);
const isText = (value) => typeof value === "string";
const isTime = (value) => Number.isSafeInteger(value) && value > 0;

function text(value, what) {
  check(isText(value), what);
  return value;
}
const optionalText = (value, what) => (value == null ? "" : text(value, what));
function reference(value, what) {
  check(value == null || isText(value), what);
  return value || null;
}
function identity(value, what) {
  check(isText(value) && value !== "", what);
  return value;
}
function time(value, what) {
  check(isTime(value), what);
  return value;
}
const optionalTime = (value, what) => (value == null ? null : time(value, what));
function flag(value, what) {
  check(value == null || typeof value === "boolean", what);
  return value === true;
}
/** Counts. The first web version sometimes stored them as typed text. */
function count(value, what) {
  const number = typeof value === "string" ? parseReps(value) : value;
  check(Number.isSafeInteger(number) && number >= 0, what);
  return number;
}
export function list(value, read, what) {
  check(Array.isArray(value), what);
  return value.map(read);
}

export function readSpec(value) {
  check(isRecord(value), "exercício da rotina");
  const reps = count(value.reps, "repetições");
  const repsMax = value.repsMax == null ? 0 : count(value.repsMax, "repetições");
  const note = optionalText(value.note, "nota do exercício");
  return {
    exerciseId: identity(value.exerciseId, "exercício da rotina"),
    sets: count(value.sets, "séries"),
    reps,
    ...(repsMax > reps ? { repsMax } : {}),
    restSeconds: count(value.restSeconds, "descanso"),
    ...(note.trim() ? { note } : {}),
  };
}

export function readRoutine(value) {
  check(isRecord(value), "rotina");
  return {
    id: identity(value.id, "rotina"),
    name: text(value.name, "nome da rotina"),
    note: optionalText(value.note, "nota da rotina"),
    updatedAt: time(value.updatedAt, "data da rotina"),
    archived: flag(value.archived, "rotina arquivada"),
    exercises: list(value.exercises, readSpec, "exercícios da rotina"),
  };
}

export function readExercise(value) {
  check(isRecord(value), "exercício criado");
  check(GROUPS.includes(value.muscle), "grupo do exercício");
  check(EQUIPMENT.includes(value.equipment), "equipamento do exercício");
  return {
    id: identity(value.id, "exercício criado"),
    name: identity(value.name, "nome do exercício"),
    muscle: value.muscle,
    equipment: value.equipment,
    description: optionalText(value.description, "descrição do exercício"),
    updatedAt: time(value.updatedAt, "data do exercício"),
    archived: flag(value.archived, "exercício arquivado"),
  };
}

function readKind(value) {
  check(value == null || value === "warmup", "tipo de série");
  return value ? { kind: "warmup" } : {};
}

function readFinishedSet(value) {
  check(isRecord(value) && value.done === true, "série concluída");
  // Numbers are taken as they are, with -0 as 0. Old files may hold typed text.
  const weight = typeof value.weight === "number" ? value.weight + 0 : parseWeight(value.weight);
  const reps = count(value.reps, "série concluída");
  check(weight !== null && weight >= 0 && weight <= MAX_WEIGHT, "série concluída");
  check(reps >= 1 && reps <= MAX_REPS, "série concluída");
  return {
    id: identity(value.id, "série concluída"),
    exerciseId: identity(value.exerciseId, "série concluída"),
    weight,
    reps,
    done: true,
    ...readKind(value.kind),
  };
}

export function readWorkout(value) {
  check(isRecord(value), "treino");
  return {
    id: identity(value.id, "treino"),
    routineId: reference(value.routineId, "rotina do treino"),
    title: text(value.title, "nome do treino"),
    startedAt: time(value.startedAt, "início do treino"),
    endedAt: time(value.endedAt, "fim do treino"),
    updatedAt: time(value.updatedAt, "data do treino"),
    note: optionalText(value.note, "nota do treino"),
    sets: list(value.sets, readFinishedSet, "séries do treino"),
  };
}

const typed = (value, what) => {
  check(isText(value) || Number.isFinite(value), what);
  return String(value);
};

function readOpenSet(value) {
  check(isRecord(value) && typeof value.done === "boolean", "série em andamento");
  const doneAt = optionalTime(value.doneAt, "hora da série");
  return {
    id: identity(value.id, "série em andamento"),
    exerciseId: identity(value.exerciseId, "série em andamento"),
    // Kept exactly as typed, half-finished or not.
    weight: typed(value.weight, "carga em andamento"),
    reps: typed(value.reps, "repetições em andamento"),
    done: value.done,
    ...(value.done && doneAt ? { doneAt } : {}),
    ...readKind(value.kind),
  };
}

export function readActive(value) {
  if (value === null) return null;
  check(isRecord(value), "treino em andamento");
  const restUntil = optionalTime(value.restUntil, "descanso");
  const restTotal = value.restTotal == null ? 0 : count(value.restTotal, "descanso");
  const focus = reference(value.focus, "exercício em andamento");
  return {
    id: identity(value.id, "treino em andamento"),
    routineId: reference(value.routineId, "rotina em andamento"),
    title: text(value.title, "nome do treino em andamento"),
    startedAt: time(value.startedAt, "início do treino em andamento"),
    note: optionalText(value.note, "nota do treino em andamento"),
    restUntil,
    ...(restUntil && restTotal ? { restTotal } : {}),
    ...(focus ? { focus } : {}),
    exercises: list(value.exercises, readSpec, "exercícios em andamento"),
    sets: list(value.sets, readOpenSet, "séries em andamento"),
  };
}

export function readDraft(value) {
  if (value === null) return null;
  check(isRecord(value) && typeof value.isNew === "boolean", "rascunho");
  const original = readRoutine(value.original);
  const draft = readRoutine(value.draft);
  check(original.id === draft.id, "rascunho");
  const ids = draft.exercises.map((spec) => spec.exerciseId);
  check(new Set(ids).size === ids.length, "rascunho");
  return { original, draft, isNew: value.isNew };
}

export const emptyWorkspace = () => ({
  routines: [],
  workouts: [],
  exercises: [],
  lastSyncedAt: null,
});

/** The collections every version has, wherever they came from. */
export const readCollections = (value) => ({
  routines: list(value.routines, readRoutine, "rotinas"),
  workouts: list(value.workouts, readWorkout, "treinos"),
  exercises: value.exercises == null ? [] : list(value.exercises, readExercise, "exercícios"),
});

export function readWorkspace(value) {
  check(isRecord(value) && value.version === 2, "versão dos dados");
  return {
    ...readCollections(value),
    lastSyncedAt: optionalTime(value.lastSyncedAt, "data da sincronização"),
  };
}

/** Version 1 kept everything together. Returns the same data in today's shape. */
export function readVersion1(value) {
  check(isRecord(value) && value.version === 1 && "active" in value, "versão dos dados");
  return {
    workspace: {
      ...readCollections(value),
      lastSyncedAt: optionalTime(value.lastSyncedAt, "data da sincronização"),
    },
    active: readActive(value.active),
  };
}

export const sameRoutine = (a, b) =>
  JSON.stringify(readRoutine(a)) === JSON.stringify(readRoutine(b));
export const sameWorkout = (a, b) =>
  JSON.stringify(readWorkout(a)) === JSON.stringify(readWorkout(b));
