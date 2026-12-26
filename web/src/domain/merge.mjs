import { byRecent } from "./history.mjs";
import { sameRoutine, sameWorkout } from "./records.mjs";
import { MAX_NAME } from "./routines.mjs";
import { id } from "./time.mjs";

export class HistoryConflict extends Error {
  constructor(title) {
    super(`O treino “${title}” já existe com conteúdo diferente. Nada foi alterado neste aparelho.`);
    this.name = "HistoryConflict";
  }
}

/** The later edit wins and a tie keeps the local copy. */
export function mergeNewer(local, remote) {
  const all = new Map(local.map((record) => [record.id, record]));
  for (const record of remote) {
    const own = all.get(record.id);
    if (!own || record.updatedAt > own.updatedAt) all.set(record.id, record);
  }
  return [...all.values()];
}

/** Finished workouts never change, so a different copy stops everything. */
export function mergeWorkouts(local, remote) {
  const all = new Map(local.map((workout) => [workout.id, workout]));
  for (const workout of remote) {
    const own = all.get(workout.id);
    if (!own) all.set(workout.id, workout);
    else if (!sameWorkout(own, workout)) throw new HistoryConflict(own.title);
  }
  return [...all.values()].sort(byRecent);
}

export const mergeWorkspaces = (local, remote, now = Date.now()) => ({
  // First, because it is the one that can refuse.
  workouts: mergeWorkouts(local.workouts, remote.workouts),
  routines: mergeNewer(local.routines, remote.routines),
  exercises: mergeNewer(local.exercises, remote.exercises),
  lastSyncedAt: now,
});

const SUFFIX = " (backup)";

/** What restoring a backup would do. Nothing is written until the user accepts. */
export function planRestore(local, backup, now = Date.now()) {
  const { workspace: incoming } = backup;
  if (local.active && incoming.workouts.some((workout) => workout.id === local.active.id))
    throw Error("O arquivo tem uma versão concluída do treino em andamento. Finalize ou descarte o treino antes de restaurar.");
  const workouts = mergeWorkouts(local.workspace.workouts, incoming.workouts);
  const exercises = mergeNewer(local.workspace.exercises, incoming.exercises);
  const routines = new Map(local.workspace.routines.map((routine) => [routine.id, routine]));
  const counts = { routinesAdded: 0, routinesUpdated: 0, routinesCopied: 0 };
  for (const routine of incoming.routines) {
    const own = routines.get(routine.id);
    if (!own) {
      routines.set(routine.id, routine);
      counts.routinesAdded++;
    } else if (routine.updatedAt > own.updatedAt) {
      routines.set(routine.id, routine);
      counts.routinesUpdated++;
    } else if (routine.updatedAt === own.updatedAt && !sameRoutine(own, routine)) {
      // Neither is newer, so both stay. Restoring twice must not add it twice.
      const name = routine.name.slice(0, MAX_NAME - SUFFIX.length) + SUFFIX;
      const copy = { ...routine, name };
      const exists = [...routines.values()].some((other) =>
        sameRoutine({ ...other, id: copy.id, updatedAt: copy.updatedAt }, copy),
      );
      if (!exists) {
        const own = { ...copy, id: id(), updatedAt: Math.max(now, routine.updatedAt + 1) };
        routines.set(own.id, own);
        counts.routinesCopied++;
      }
    }
  }
  const active =
    backup.active && !workouts.some((workout) => workout.id === backup.active.id)
      ? backup.active
      : null;
  return {
    workspace: { routines: [...routines.values()], workouts, exercises, lastSyncedAt: null },
    active: local.active ?? active,
    draft: local.draft ?? backup.draft,
    ...counts,
    workoutsAdded: workouts.length - local.workspace.workouts.length,
    exercisesAdded: exercises.length - local.workspace.exercises.length,
    activeRestored: !local.active && !!active,
    activeKept: !!local.active && !!active,
    draftRestored: !local.draft && !!backup.draft,
    draftKept: !!local.draft && !!backup.draft,
  };
}
