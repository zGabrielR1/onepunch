import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { editSet, toggleSet } from "../domain/workout.mjs";
import { KEYS, VERSION_1 } from "./storage.mjs";
import { createStore } from "./store.mjs";

const load = (path) => JSON.parse(readFileSync(new URL(`../../../${path}`, import.meta.url), "utf8"));
const version1 = load("contract/cases.json").stateV1.web;
const templates = load("shared/routines.json");
const builtInIds = load("shared/catalog.json").map((exercise) => exercise.id);

/** localStorage with a limit that a test can lower, for every key or for one. */
function memory(initial = {}) {
  const data = new Map(Object.entries(initial));
  return {
    limit: Infinity,
    full: null,
    get length() {
      return data.size;
    },
    key: (i) => [...data.keys()][i],
    getItem: (key) => data.get(key) ?? null,
    setItem(key, value) {
      if (key === this.full || String(value).length > this.limit) throw new DOMException("full", "QuotaExceededError");
      data.set(key, String(value));
    },
    removeItem: (key) => data.delete(key),
    dump: () => Object.fromEntries(data),
  };
}
let clock = 1_800_000_000_000;
const now = () => (clock += 1000);
const make = (storage, options = {}) => createStore(storage, { templates, builtInIds, now, ...options });
const reopen = (storage) => make(storage).get();
const answers = (...bodies) => async () => {
  const { status = 200, ...body } = bodies.shift();
  return { ok: status < 400, status, json: async () => body };
};
const health = { ok: true, service: "onepunch", version: 2 };
const completeAll = (store, weight = "50") =>
  store.edit((active) => active.sets.reduce((all, set) => toggleSet(editSet(all, set.id, { weight }), set.id, now()), active));

test("a new device starts empty and writes nothing by itself", () => {
  const storage = memory();
  const { workspace, active, draft, unreadable } = make(storage).get();
  assert.deepEqual([workspace.routines, workspace.workouts, active, draft, unreadable], [[], [], null, null, {}]);
  assert.deepEqual(storage.dump(), {});
});

test("version 1 data moves over once and the original stays", () => {
  const raw = JSON.stringify(version1);
  const storage = memory({ [VERSION_1]: raw });
  const state = make(storage).get();
  assert.deepEqual([state.workspace.workouts, state.workspace.routines], [version1.workouts, version1.routines]);
  assert.deepEqual(state.active.sets.map((set) => set.weight), ["22,5", "22,"]);
  assert.equal(state.active.restUntil, 99_000);
  assert.equal(storage.getItem(VERSION_1), raw);
  const store = make(storage);
  store.discard();
  assert.equal(reopen(storage).active, null, "the old session must not come back");
  assert.equal(storage.getItem(VERSION_1), raw);
});

test("an interrupted move runs again", () => {
  const storage = memory({ [VERSION_1]: JSON.stringify(version1) });
  storage.limit = 10;
  const store = make(storage);
  assert.equal(storage.getItem(KEYS.workspace), null);
  assert.equal(store.get().workspace.workouts.length, 1);
  assert.ok(store.get().unsaved);
  storage.limit = Infinity;
  assert.deepEqual(reopen(storage).workspace.workouts, version1.workouts);
  assert.ok(storage.getItem(KEYS.workspace));
});

test("nothing counts as stored until version 1 has moved in", () => {
  const storage = memory({ [VERSION_1]: JSON.stringify(version1) });
  storage.full = KEYS.workspace;
  const store = make(storage);
  const { id } = store.get().active.sets[1];
  const type = (weight) => store.edit((active) => editSet(active, id, { weight }));
  type("80");
  assert.ok(store.get().unsaved, "the next start would bring the old session back");
  assert.throws(() => store.discard(), /Não foi possível salvar/);
  assert.equal(store.get().active.sets[1].weight, "80");
  storage.full = null;
  type("82,5");
  assert.equal(store.get().unsaved, false);
  assert.deepEqual([reopen(storage).active, reopen(storage).workspace], [store.get().active, store.get().workspace]);
});

test("unreadable data is shown, exported and kept, never replaced", () => {
  for (const raw of ["{broken", "", '{"version":9}']) {
    const storage = memory({ [KEYS.workspace]: raw, [KEYS.draft]: "null" });
    const store = make(storage);
    assert.deepEqual(store.get().unreadable, { [KEYS.workspace]: raw });
    assert.equal(storage.getItem(KEYS.workspace), raw);
    assert.equal(JSON.parse(store.exportOriginals()).original[KEYS.workspace], raw);
    assert.equal(store.hasSetAside(), false);
    store.setUnreadableAside();
    assert.ok(store.hasSetAside());
    for (const state of [store.get(), reopen(storage)]) assert.deepEqual([state.unreadable, state.workspace.workouts], [{}, []]);
    assert.ok(Object.entries(storage.dump()).some(([key, value]) => key.startsWith("onepunch.unreadable.") && value === raw));
  }
  const old = memory({ [VERSION_1]: "{broken" });
  const store = make(old);
  assert.deepEqual(store.get().unreadable, { [VERSION_1]: "{broken" });
  store.setUnreadableAside();
  assert.ok(store.hasSetAside());
  assert.deepEqual([reopen(old).unreadable, old.getItem(VERSION_1)], [{}, "{broken"]);
});

test("unreadable data stays where it is when there is no room to set it aside", () => {
  const storage = memory({ [KEYS.workspace]: "{broken", [VERSION_1]: JSON.stringify(version1) });
  const before = storage.dump();
  const store = make(storage);
  storage.limit = 0;
  assert.throws(() => store.setUnreadableAside(), /guardar os dados originais/);
  assert.deepEqual([storage.dump(), Object.keys(store.get().unreadable)], [before, [KEYS.workspace]]);
  storage.limit = Infinity;
  store.setUnreadableAside();
  assert.deepEqual([reopen(storage).workspace.workouts, reopen(storage).unreadable], [[], {}]);
});

test("nothing is written while unreadable data waits, not even by a sync", async () => {
  const storage = memory({ [KEYS.workspace]: "{broken", [KEYS.settings]: '{"autoSync":true}' });
  const store = make(storage, { fetch: answers(health, { routines: [], workouts: [], exercises: [] }) });
  await store.sync();
  store.setSettings({ sound: false });
  assert.throws(() => store.start(null), /não pôde ser lida/);
  assert.deepEqual(storage.dump(), { [KEYS.workspace]: "{broken", [KEYS.settings]: '{"autoSync":true}' });
});

test("setting the workspace aside does not bring version 1 back", () => {
  const storage = memory({ [VERSION_1]: JSON.stringify(version1) });
  make(storage);
  storage.setItem(KEYS.workspace, "{broken");
  const store = make(storage);
  store.setUnreadableAside();
  for (const state of [store.get(), reopen(storage)]) assert.deepEqual([state.workspace.workouts, state.unreadable], [[], {}]);
});

test("one unreadable part does not hide the others", () => {
  const storage = memory();
  const store = make(storage);
  store.addTemplates(templates.slice(0, 2));
  storage.setItem(KEYS.active, "{broken");
  const state = reopen(storage);
  assert.deepEqual([state.workspace.routines.length, Object.keys(state.unreadable)], [2, [KEYS.active]]);
});

test("typing is saved on every change and survives a restart", () => {
  const storage = memory();
  const store = make(storage);
  const [routine] = store.addTemplates([templates[0]]);
  store.start(routine);
  const [first] = store.get().active.sets;
  for (const weight of ["2", "22", "22,"]) {
    store.edit((active) => editSet(active, first.id, { weight }));
    assert.equal(reopen(storage).active.sets[0].weight, weight);
  }
  store.edit((active) => toggleSet(active, first.id, 5000));
  assert.deepEqual(reopen(storage).active, store.get().active);
  assert.ok(reopen(storage).active.restUntil > 5000);
  assert.throws(() => store.start(routine), /em andamento/);
});

test("a full disk keeps the screen and warns", () => {
  const storage = memory();
  const store = make(storage);
  store.start(store.addTemplates([templates[0]])[0]);
  const { id } = store.get().active.sets[0];
  storage.limit = 10;
  store.edit((active) => editSet(active, id, { weight: "80" }));
  assert.deepEqual([store.get().active.sets[0].weight, store.get().unsaved], ["80", true]);
  storage.limit = Infinity;
  store.edit((active) => editSet(active, id, { weight: "85" }));
  assert.deepEqual([reopen(storage).active.sets[0].weight, store.get().unsaved], ["85", false]);
});

test("what could not be saved keeps the warning up until it is", () => {
  const storage = memory();
  const store = make(storage);
  store.start(store.addTemplates([templates[0]])[0]);
  const { id } = store.get().active.sets[0];
  storage.full = KEYS.active;
  store.edit((active) => editSet(active, id, { weight: "80" }));
  store.setSettings({ sound: false });
  assert.ok(store.get().unsaved);
  store.addTemplates([templates[1]]);
  assert.ok(store.get().unsaved);
  storage.full = null;
  store.setSettings({ sound: true });
  assert.deepEqual([store.get().unsaved, reopen(storage).active.sets[0].weight], [false, "80"]);
});

test("a workout that could not be stored is not finished", () => {
  const storage = memory();
  const store = make(storage);
  store.start(store.addTemplates([templates[0]])[0]);
  completeAll(store);
  const before = store.get().active;
  storage.limit = storage.getItem(KEYS.workspace).length;
  assert.throws(() => store.finish(), /Não foi possível salvar/);
  assert.deepEqual([store.get().active, store.get().workspace.workouts], [before, []]);
  assert.deepEqual(reopen(storage).active, before);
  storage.limit = Infinity;
  const workout = store.finish();
  assert.deepEqual([reopen(storage).active, reopen(storage).workspace.workouts], [null, [workout]]);
});

test("closing between the two steps of finishing loses nothing and repeats nothing", () => {
  const storage = memory();
  const store = make(storage);
  store.start(store.addTemplates([templates[0]])[0]);
  completeAll(store);
  const session = storage.getItem(KEYS.active);
  store.finish();
  storage.setItem(KEYS.active, session);
  const state = reopen(storage);
  assert.deepEqual([state.active, state.workspace.workouts.length], [null, 1]);
  assert.equal(storage.getItem(KEYS.active), null);
});

test("finishing can take the changes back to the routine", () => {
  const store = make(memory());
  const [routine] = store.addTemplates([templates[0]]);
  store.start(routine);
  const dropped = routine.exercises[0].exerciseId;
  store.edit((active) => ({ ...active, exercises: active.exercises.slice(1), sets: active.sets.filter((set) => set.exerciseId !== dropped) }));
  completeAll(store);
  store.finish({ updateRoutine: true });
  const [updated] = store.get().workspace.routines;
  assert.deepEqual(updated.exercises.map((spec) => spec.exerciseId), routine.exercises.slice(1).map((spec) => spec.exerciseId));
  assert.ok(updated.updatedAt > routine.updatedAt);
  store.start(updated);
  completeAll(store);
  store.finish();
  assert.equal(store.get().workspace.routines[0], updated);
});

test("rest and notes changed during a workout also change its routine", () => {
  const storage = memory();
  const store = make(storage);
  const [routine, other] = store.addTemplates(templates.slice(0, 2));
  store.start(routine);
  const { exerciseId } = routine.exercises[0];
  store.editPlan(exerciseId, { note: "Banco 4", restSeconds: 60 });
  const saved = reopen(storage);
  for (const exercises of [saved.active.exercises, saved.workspace.routines[0].exercises])
    assert.deepEqual([exercises[0].note, exercises[0].restSeconds, exercises[1]], ["Banco 4", 60, routine.exercises[1]]);
  assert.deepEqual(saved.workspace.routines[1], other);
  assert.equal(saved.active.sets.length, store.get().active.sets.length);
});

test("a note that cannot be saved stays on the exercise", () => {
  const storage = memory();
  const store = make(storage);
  const [routine] = store.addTemplates(templates.slice(0, 1));
  store.start(routine);
  const { exerciseId } = routine.exercises[0];
  storage.limit = 0;
  assert.throws(() => store.editPlan(exerciseId, { note: "Banco 4" }), /Não foi possível salvar/);
  assert.deepEqual([store.get().active.exercises[0].note, store.get().unsaved], ["Banco 4", true]);
  storage.limit = Infinity;
  store.editPlan(exerciseId, { note: "Banco 4" });
  const { active, workspace } = reopen(storage);
  assert.deepEqual([active.exercises[0].note, workspace.routines[0].exercises[0].note], ["Banco 4", "Banco 4"]);
});

test("drafts are saved, resumed and never overwritten by another", () => {
  const storage = memory();
  const store = make(storage);
  const [routine] = store.addTemplates([templates[0]]);
  assert.ok(store.openDraft(routine));
  store.editDraft((draft) => ({ ...draft, name: "" }));
  assert.equal(store.openDraft(), false);
  assert.equal(reopen(storage).draft.draft.name, "");
  assert.throws(() => store.saveDraft(), /nome/);
  store.editDraft((draft) => ({ ...draft, name: "Novo nome" }));
  store.saveDraft();
  assert.deepEqual([store.get().draft, reopen(storage).workspace.routines[0].name], [null, "Novo nome"]);
  store.openDraft(store.get().workspace.routines[0], { copy: true });
  store.saveDraft();
  assert.equal(store.get().workspace.routines.length, 2);
});

test("another tab's changes show up here", () => {
  const storage = memory();
  const [one, two] = [make(storage), make(storage)];
  one.addTemplates([templates[0]]);
  two.refresh(KEYS.workspace);
  assert.equal(two.get().workspace.routines.length, 1);
  one.start(null);
  two.refresh(KEYS.active);
  assert.equal(two.get().active.id, one.get().active.id);
  one.discard();
  two.refresh(KEYS.active);
  assert.equal(two.get().active, null);
});

test("sync merges into what is here now", async () => {
  const store = make(memory());
  const remote = { ...templates[1], id: "remote", updatedAt: 5 };
  let sent;
  const fetch = async (path, options) => {
    if (path === "/api/health") return { ok: true, status: 200, json: async () => health };
    sent = JSON.parse(options.body);
    store.addTemplates([templates[2]]);
    return { ok: true, status: 200, json: async () => ({ routines: [remote], workouts: [], exercises: [], revision: 1 }) };
  };
  const synced = make(memory(), { fetch });
  synced.start(null);
  await synced.sync();
  assert.deepEqual(Object.keys(sent), ["contract", "routines", "workouts", "exercises"]);
  assert.equal(synced.get().workspace.routines[0].id, "remote");
  assert.ok(synced.get().workspace.lastSyncedAt && synced.get().active);
});

test("sync problems are explained and change nothing", async () => {
  const problems = [
    [answers({ ...health, version: 1 }), /versão anterior/],
    [answers({ ...health, version: 3 }), /mais nova/],
    [answers({ service: "outro", version: 2 }), /não é de um servidor/],
    [answers(health, { status: 409, error: "Conflito." }), /Conflito/],
    [answers(health, { status: 500 }), /erro 500/],
    [answers(health, { routines: "x", workouts: [] }), /não reconhecidos/],
    [async () => { throw new TypeError("failed to fetch"); }, /Seus dados continuam/],
  ];
  for (const [fetch, message] of problems) {
    const store = make(memory(), { fetch });
    store.addTemplates([templates[0]]);
    const before = store.get().workspace;
    await assert.rejects(store.sync(), message);
    assert.equal(store.get().workspace, before);
    assert.match(store.get().syncError, message);
    assert.equal(store.get().syncing, false);
  }
});

test("restoring keeps a safety copy of what was here", () => {
  const source = make(memory());
  source.start(source.addTemplates([templates[0]])[0]);
  completeAll(source);
  source.finish();
  const file = source.exportBackup();
  const store = make(memory());
  store.addTemplates([templates[1]]);
  const { backup, plan } = store.previewRestore(file);
  assert.deepEqual([plan.workoutsAdded, plan.routinesAdded], [1, 1]);
  assert.equal(store.get().workspace.routines.length, 1, "a preview changes nothing");
  // A sync or another tab can bring something while the question is on screen.
  store.addTemplates([templates[2]]);
  store.restore(backup);
  assert.deepEqual([store.get().workspace.routines.length, store.get().workspace.workouts.length], [3, 1]);
  const safety = JSON.parse(store.safetyCopy());
  assert.deepEqual([safety.workspace.routines.length, safety.workspace.workouts.length], [2, 0]);
});

test("the user's own exercises can be created, edited and hidden", () => {
  const store = make(memory());
  assert.throws(() => store.saveExercise({ name: " ", muscle: "Core", equipment: "Polia" }), /nome/);
  const made = store.saveExercise({ name: " Remada cavalinho ", muscle: "Costas", equipment: "Barra" });
  assert.match(made.id, /^custom-/);
  store.saveExercise({ ...made, name: "Remada baixa cavalinho" });
  store.archiveExercise(made.id);
  const [saved] = store.get().workspace.exercises;
  assert.deepEqual([saved.name, saved.archived, store.get().workspace.exercises.length], ["Remada baixa cavalinho", true, 1]);
});

test("examples left by the first version can be archived together", () => {
  const storage = memory({ [VERSION_1]: JSON.stringify({ ...version1, routines: templates, active: null }) });
  const store = make(storage);
  // One of the seventeen was used in the stored workout.
  assert.equal(store.archiveExamples(), 16);
  assert.deepEqual(store.get().workspace.routines.filter((routine) => !routine.archived).map((routine) => routine.id), ["upper-a"]);
});

test("odd preferences fall back to their defaults", () => {
  const storage = memory({ [KEYS.settings]: JSON.stringify({ bars: { barbell: "20", ez: 8 }, plates: [20, 3, 10], sound: "yes", autoSync: true }) });
  const { settings } = make(storage).get();
  assert.deepEqual(settings, { bars: { barbell: 20, ez: 8, smith: 15 }, plates: [20, 10], sound: true, vibrate: true, keepAwake: true, autoSync: true });
  assert.deepEqual(make(memory({ [KEYS.settings]: "{broken" })).get().unreadable, {});
});
