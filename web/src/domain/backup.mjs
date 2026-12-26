import {
  emptyWorkspace,
  readActive,
  readDraft,
  readVersion1,
  readWorkspace,
  UnreadableData,
} from "./records.mjs";
import { MAX_NOTE, routineValid } from "./routines.mjs";

export const MAX_BYTES = 8 * 1024 * 1024;
const LIMITS = { routines: 500, exercises: 500, workouts: 10_000, sets: 1000, note: 2000 };
const size = (text) => new TextEncoder().encode(text).length;

export function writeBackup({ workspace, active, draft }, now = Date.now()) {
  const text = JSON.stringify(
    {
      format: "onepunch.backup",
      version: 2,
      exportedAt: now,
      workspace: { version: 2, ...workspace, active },
      routineDraft: draft,
    },
    null,
    2,
  );
  if (size(text) > MAX_BYTES) throw Error("Os dados passam do limite de 8 MB de um backup.");
  return text;
}

const must = (ok, message) => {
  if (!ok) throw Error(message);
};
const unique = (values) =>
  values.every((value) => value && value.length <= 100) && new Set(values).size === values.length;

/** Reads a file the user chose. Anything doubtful rejects the whole file. */
export function readBackup(text, builtInIds) {
  must(size(text) <= MAX_BYTES, "O arquivo passa do limite de 8 MB.");
  let root;
  try {
    root = JSON.parse(text);
  } catch {
    throw Error("Este arquivo não é um backup do app.");
  }
  must(
    root?.format !== "onepunch.recovery",
    "Este é um arquivo de recuperação, com dados que não puderam ser lidos. Ele não pode ser restaurado direto.",
  );
  must(root?.format === "onepunch.backup", "Este arquivo não é um backup do app.");
  must(root.version === 1 || root.version === 2, "Este backup é de uma versão mais nova do app.");
  must(Number.isSafeInteger(root.exportedAt) && root.exportedAt > 0, "A data do backup é inválida.");

  let workspace, active, draft;
  try {
    must("routineDraft" in root, "O backup está incompleto.");
    if (root.version === 1) ({ workspace, active } = readVersion1(root.workspace));
    else {
      must(root.workspace && "active" in root.workspace, "O backup está incompleto.");
      workspace = readWorkspace(root.workspace);
      active = readActive(root.workspace.active);
    }
    draft = readDraft(root.routineDraft);
  } catch (error) {
    if (error instanceof UnreadableData) throw Error(`O backup está danificado. ${error.message}`);
    throw error;
  }

  const { routines, workouts, exercises } = workspace;
  must(
    routines.length <= LIMITS.routines &&
      workouts.length <= LIMITS.workouts &&
      exercises.length <= LIMITS.exercises,
    "O backup tem registros demais.",
  );
  const damaged = "O backup está danificado: há registros repetidos ou sem identificação.";
  for (const records of [routines, workouts, exercises])
    must(unique(records.map((record) => record.id)), damaged);
  for (const record of [...routines, ...(active ? [active] : [])])
    must(unique(record.exercises.map((spec) => spec.exerciseId)), damaged);
  for (const record of [...workouts, ...(active ? [active] : [])])
    must(unique(record.sets.map((set) => set.id)), damaged);

  const known = new Set([...builtInIds, ...exercises.map((exercise) => exercise.id)]);
  const used = [
    ...routines.flatMap((routine) => routine.exercises),
    ...workouts.flatMap((workout) => workout.sets),
    ...(active ? [...active.exercises, ...active.sets] : []),
    ...(draft ? draft.draft.exercises : []),
  ];
  must(
    used.every((entry) => known.has(entry.exerciseId)),
    "O backup usa exercícios que esta versão do app não conhece.",
  );
  must(routines.every(routineValid), "O backup tem uma rotina inválida.");
  must(
    workouts.every(
      (workout) =>
        workout.title.trim() &&
        workout.endedAt >= workout.startedAt &&
        workout.note.length <= LIMITS.note &&
        workout.sets.length > 0 &&
        workout.sets.length <= LIMITS.sets,
    ),
    "O backup tem um treino concluído inválido.",
  );
  must(
    !active ||
      (active.sets.length <= LIMITS.sets &&
        active.note.length <= LIMITS.note &&
        !workouts.some((workout) => workout.id === active.id) &&
        active.sets.every((set) =>
          active.exercises.some((spec) => spec.exerciseId === set.exerciseId),
        )),
    "O treino em andamento do backup é inválido.",
  );
  must(!draft || draft.draft.note.length <= MAX_NOTE, "O rascunho do backup é inválido.");
  return { workspace: { ...emptyWorkspace(), ...workspace }, active, draft, exportedAt: root.exportedAt };
}
