import { readBackup, writeBackup } from "../domain/backup.mjs";
import { mergeWorkspaces, planRestore } from "../domain/merge.mjs";
import {
  copyRoutine,
  newDraft,
  newRoutine,
  saveDraft,
  unusedExamples,
  updateRoutine,
} from "../domain/routines.mjs";
import { id } from "../domain/time.mjs";
import {
  adjustRest,
  editExercise,
  finishWorkout,
  planFromSession,
  repeatWorkout,
  sessionChanges,
  startWorkout,
  stopRest,
  tidySpec,
} from "../domain/workout.mjs";
import { hasSetAside, KEYS, moveIn, openStorage, readPart, recoveryFile, setAside, writePart } from "./storage.mjs";
import { exchange } from "./sync.mjs";

const UNREADABLE = "Uma parte dos seus dados não pôde ser lida. Resolva isso antes de continuar.";
const NOT_SAVED = "Não foi possível salvar neste navegador. Libere espaço e tente de novo; nada foi perdido na tela.";
const NOT_KEPT = "Não foi possível guardar os dados originais. Libere espaço e tente de novo.";

/**
 * All app state and the only place that changes it.
 *
 * keep(): what is being typed. The screen always wins; a failed write is reported.
 * commit(): results the user relies on. They only happen if they were stored.
 */
export function createStore(storage, { templates = [], builtInIds = [], now = Date.now, fetch } = {}) {
  const listeners = new Set();
  /** Parts whose newest value is on screen but could not be stored. */
  const waiting = new Set();
  /** Until version 1 has moved in, the next start would read it again. */
  let moving = false;
  let state;

  const publish = (patch) => {
    state = { ...state, ...patch };
    for (const listener of listeners) listener();
  };
  const open = () => {
    const opened = openStorage(storage);
    waiting.clear();
    moving = opened.moving;
    return { ...opened.state, unreadable: opened.unreadable, unsaved: moving, syncing: false, syncError: null };
  };
  state = open();
  const blocked = () => Object.keys(state.unreadable).length > 0;

  function write(part, value) {
    if (moving) moveIn(storage, state);
    moving = false;
    writePart(storage, part, value);
  }
  /** True when nothing is left waiting. What fails is tried again with the next change. */
  function catchUp() {
    try {
      for (const part of waiting) {
        write(part, state[part]);
        waiting.delete(part);
      }
      return true;
    } catch {
      return false;
    }
  }

  function keep(part, value) {
    if (blocked()) return;
    state = { ...state, [part]: value };
    waiting.add(part);
    publish({ unsaved: !catchUp() });
  }
  function commit(parts) {
    if (blocked()) throw Error(UNREADABLE);
    const written = [];
    try {
      for (const [part, value] of Object.entries(parts)) {
        written.push(part);
        write(part, value);
      }
    } catch {
      // Back to what was there before.
      for (const part of written) waiting.add(part);
      catchUp();
      publish({ unsaved: true });
      throw Error(NOT_SAVED);
    }
    for (const part of written) waiting.delete(part);
    state = { ...state, ...parts };
    publish({ unsaved: !catchUp() });
  }
  const need = (value, message) => {
    if (!value) throw Error(message);
    return value;
  };
  const begin = (active) => {
    need(!state.active, "Finalize ou descarte o treino em andamento antes de começar outro.");
    commit({ active });
  };

  const store = {
    get: () => state,
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },

    // ---- Workout in progress
    start: (routine) => begin(startWorkout(routine, state.workspace.workouts, now())),
    repeat: (workout) => begin(repeatWorkout(workout, now())),
    /** change: active => active */
    edit(change) {
      const next = state.active && change(state.active);
      if (next && next !== state.active) keep("active", next);
    },
    adjustRest: (seconds) => store.edit((active) => adjustRest(active, seconds, now())),
    stopRest: () => store.edit(stopRest),
    /** Rest and notes belong to the plan, so the routine of this workout learns them too. */
    editPlan(exerciseId, patch) {
      const { routineId } = need(state.active, "Não há treino em andamento.");
      // In the workout it shows at once, saved or not, like everything that is typed.
      store.edit((active) => editExercise(active, exerciseId, patch));
      const routine = state.workspace.routines.find((other) => other.id === routineId);
      if (!routine?.exercises.some((spec) => spec.exerciseId === exerciseId)) return;
      const exercises = routine.exercises.map((spec) =>
        spec.exerciseId === exerciseId ? tidySpec({ ...spec, ...patch }) : spec,
      );
      commit({ workspace: updateRoutine(state.workspace, routine.id, { exercises }, now()) });
    },
    discard: () => commit({ active: null }),
    finish({ endedAt = now(), updateRoutine: withRoutine = false } = {}) {
      const active = need(state.active, "Não há treino em andamento.");
      let { workspace, workout } = finishWorkout(state.workspace, active, { now: now(), endedAt });
      const routine = workspace.routines.find((other) => other.id === active.routineId);
      if (withRoutine && routine && sessionChanges(routine, active))
        workspace = updateRoutine(workspace, routine.id, { exercises: planFromSession(active) }, now());
      // History first: see openStorage for what happens if the app closes in between.
      commit({ workspace, active: null });
      if (state.settings.autoSync) store.sync().catch(() => {});
      return workout;
    },

    // ---- Routines
    /** Opens the editor. A draft that is already open is never replaced. */
    openDraft(routine = null, { copy = false } = {}) {
      if (state.draft) return false;
      const isNew = copy || !routine;
      commit({ draft: newDraft(isNew ? (routine ? copyRoutine(routine, now()) : newRoutine(now())) : routine, isNew) });
      return true;
    },
    editDraft(change) {
      if (state.draft) keep("draft", { ...state.draft, draft: change(state.draft.draft) });
    },
    discardDraft: () => commit({ draft: null }),
    saveDraft(options) {
      const draft = need(state.draft, "Não há rascunho aberto.");
      const { workspace, routine } = saveDraft(state.workspace, draft, { ...options, now: now() });
      commit({ workspace, draft: null });
      return routine;
    },
    addTemplates(list) {
      const routines = list.map((template) => copyRoutine(template, now()));
      commit({ workspace: { ...state.workspace, routines: [...state.workspace.routines, ...routines] } });
      return routines;
    },
    archiveRoutine: (routineId, archived = true) =>
      commit({ workspace: updateRoutine(state.workspace, routineId, { archived }, now()) }),
    archiveExamples() {
      const { routines, workouts } = state.workspace;
      const unused = unusedExamples(routines, workouts, templates);
      commit({
        workspace: unused.reduce(
          (workspace, routine) => updateRoutine(workspace, routine.id, { archived: true }, now()),
          state.workspace,
        ),
      });
      return unused.length;
    },

    // ---- The user's own exercises
    saveExercise({ id: exerciseId, name, muscle, equipment, description = "" }) {
      need(name.trim() && name.trim().length <= 80, "Dê um nome de até 80 letras ao exercício.");
      need(muscle && equipment, "Escolha o grupo muscular e o equipamento.");
      const { exercises } = state.workspace;
      const before = exercises.find((other) => other.id === exerciseId);
      const exercise = {
        id: before?.id ?? `custom-${id()}`,
        name: name.trim(),
        muscle,
        equipment,
        description: description.trim(),
        updatedAt: Math.max(now(), (before?.updatedAt ?? 0) + 1),
        archived: false,
      };
      commit({
        workspace: {
          ...state.workspace,
          exercises: before
            ? exercises.map((other) => (other.id === before.id ? exercise : other))
            : [...exercises, exercise],
        },
      });
      return exercise;
    },
    archiveExercise: (exerciseId, archived = true) =>
      commit({
        workspace: {
          ...state.workspace,
          exercises: state.workspace.exercises.map((exercise) =>
            exercise.id === exerciseId
              ? { ...exercise, archived, updatedAt: Math.max(now(), exercise.updatedAt + 1) }
              : exercise,
          ),
        },
      }),

    setSettings: (patch) => keep("settings", { ...state.settings, ...patch }),

    // ---- Sync
    async sync() {
      if (state.syncing || blocked()) return;
      publish({ syncing: true, syncError: null });
      try {
        const remote = await exchange(state.workspace, fetch);
        // Merged into what is here now, so edits made during the request survive.
        commit({ workspace: mergeWorkspaces(state.workspace, remote, now()) });
        publish({ syncing: false });
      } catch (error) {
        publish({ syncing: false, syncError: error.message });
        throw error;
      }
    },

    // ---- Backup and recovery
    exportBackup: () => writeBackup(state, now()),
    /** Says what restoring this file would do. Nothing changes yet. */
    previewRestore(text) {
      const backup = readBackup(text, builtInIds);
      return { backup, plan: planRestore(state, backup, now()) };
    },
    restore(backup) {
      // Planned again: something may have arrived while the user was deciding.
      const { workspace, active, draft } = planRestore(state, backup, now());
      try {
        storage.setItem(KEYS.safety, writeBackup(state, now()));
      } catch {
        throw Error("Não foi possível guardar uma cópia do estado atual. Nada foi restaurado.");
      }
      commit({ workspace, active, draft });
    },
    safetyCopy: () => storage.getItem(KEYS.safety),
    exportOriginals: () => recoveryFile(storage, now()),
    hasSetAside: () => hasSetAside(storage),
    setUnreadableAside() {
      try {
        setAside(storage, state.unreadable, now());
      } catch {
        throw Error(NOT_KEPT);
      }
      publish(open());
    },

    /** Another tab changed something: show it here instead of overwriting it later. */
    refresh(key) {
      const part = Object.keys(KEYS).find((name) => KEYS[name] === key);
      if (key !== null && (!part || part === "safety")) return;
      try {
        if (key === null) publish(open());
        else publish({ [part]: readPart(storage, part) ?? openStorage(storage).state[part] });
      } catch {
        publish(open());
      }
    },
  };
  return store;
}
