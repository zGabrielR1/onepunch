import assert from "node:assert/strict";
import test from "node:test";
import { MAX_BYTES, readBackup, writeBackup } from "./backup.mjs";
import { planRestore } from "./merge.mjs";
import { parseWeight } from "./numbers.mjs";
import { emptyWorkspace, readVersion1, readWorkout, readWorkspace } from "./records.mjs";

const known = ["squat", "bench-press"];
const spec = { exerciseId: "squat", sets: 3, reps: 8, restSeconds: 90 };
const routine = { id: "r", name: "Pernas", note: "", updatedAt: 10, archived: false, exercises: [spec] };
const set = { id: "s", exerciseId: "squat", weight: 0, reps: 10, done: true };
const workout = { id: "w", routineId: "r", title: "Treino", startedAt: 1, endedAt: 2, updatedAt: 2, note: "Nota", sets: [set] };
const own = { id: "custom-1", name: "Remada cavalinho", muscle: "Costas", equipment: "Barra", description: "", updatedAt: 5, archived: false };
const active = { id: "a", routineId: null, title: "", startedAt: 3, note: "", restUntil: 90_000, restTotal: 90, focus: "squat", exercises: [spec], sets: [{ id: "p", exerciseId: "squat", weight: "20,", reps: "", done: false }] };
const draft = { original: routine, draft: { ...routine, name: "", exercises: [{ ...spec, sets: 0 }] }, isNew: false };
const everything = { workspace: { routines: [routine], workouts: [workout], exercises: [own], lastSyncedAt: 7 }, active, draft };
const nothing = { workspace: emptyWorkspace(), active: null, draft: null };
const copy = (value) => JSON.parse(JSON.stringify(value));
const change = (alter) => {
  const file = JSON.parse(writeBackup(everything, 100));
  alter(file);
  return () => readBackup(JSON.stringify(file), known);
};

test("a backup brings back everything, half-typed numbers included", () => {
  const restored = readBackup(writeBackup(everything, 100), known);
  assert.deepEqual(restored, { ...everything, exportedAt: 100 });
});

test("files from the first version still restore", () => {
  const { exercises: _, ...old } = everything.workspace;
  const { restTotal: __, focus: ___, ...session } = active;
  const file = { format: "onepunch.backup", version: 1, exportedAt: 100, workspace: { version: 1, ...old, active: session }, routineDraft: { version: 1, ...draft } };
  const restored = readBackup(JSON.stringify(file), known);
  assert.deepEqual([restored.workspace.workouts, restored.workspace.exercises, restored.active, restored.draft], [[workout], [], session, draft]);
});

test("damaged or foreign files are refused as a whole", () => {
  const refused = [
    [change((f) => (f.format = "other")), /não é um backup/],
    [change((f) => (f.format = "onepunch.recovery")), /recuperação/],
    [change((f) => (f.version = 3)), /mais nova/],
    [change((f) => delete f.routineDraft), /incompleto/],
    [change((f) => delete f.workspace.active), /incompleto/],
    [change((f) => (f.workspace.active = "broken")), /danificado/],
    [change((f) => (f.workspace.routines[0].exercises[0].sets = 2.5)), /danificado/],
    [change((f) => (f.workspace.workouts[0].sets[0].weight = -1)), /danificado/],
    [change((f) => (f.workspace.workouts[0].sets[0].kind = "drop")), /danificado/],
    [change((f) => f.workspace.workouts.push(copy(workout))), /repetidos/],
    [change((f) => f.workspace.routines[0].exercises.push(copy(spec))), /repetidos/],
    [change((f) => (f.workspace.workouts[0].sets[0].exerciseId = "unknown")), /não conhece/],
    [change((f) => (f.workspace.exercises = [])), null],
    [change((f) => (f.workspace.routines[0].name = "")), /rotina inválida/],
    [change((f) => (f.workspace.workouts[0].sets = [])), /concluído inválido/],
    [change((f) => (f.workspace.active.id = "w")), /em andamento do backup/],
    [change((f) => (f.exportedAt = 0)), /data/],
    [() => readBackup("{broken", known), /não é um backup/],
    [() => readBackup(" ".repeat(MAX_BYTES + 1), known), /8 MB/],
  ];
  for (const [read, message] of refused) message ? assert.throws(read, message) : read();
});

test("restoring into an empty app brings everything, and twice changes nothing", () => {
  const backup = readBackup(writeBackup(everything, 100), known);
  const first = planRestore(nothing, backup);
  assert.deepEqual([first.active, first.draft, first.activeRestored, first.draftRestored], [active, draft, true, true]);
  assert.deepEqual([first.workoutsAdded, first.routinesAdded, first.exercisesAdded], [1, 1, 1]);
  assert.equal(first.workspace.lastSyncedAt, null);
  const second = planRestore(first, backup);
  assert.deepEqual([second.workoutsAdded, second.routinesAdded, second.routinesCopied], [0, 0, 0]);
  assert.deepEqual(second.workspace, first.workspace);
});

test("what is on this device wins over the file", () => {
  const local = { workspace: emptyWorkspace(), active: { ...active, id: "mine" }, draft: { ...draft, isNew: true } };
  const plan = planRestore(local, everything);
  assert.equal(plan.active, local.active);
  assert.equal(plan.draft, local.draft);
  assert.ok(plan.activeKept && plan.draftKept && !plan.activeRestored && !plan.draftRestored);
});

test("a workout finished here is not reopened by an older file", () => {
  const local = { ...nothing, workspace: { ...emptyWorkspace(), workouts: [{ ...workout, id: "a" }] } };
  assert.equal(planRestore(local, everything).active, null);
  const reversed = { ...nothing, active: { ...active, id: "w" } };
  assert.throws(() => planRestore(reversed, everything), /Finalize ou descarte/);
});

test("different history under the same ID refuses the whole file", () => {
  const local = { ...nothing, workspace: { ...emptyWorkspace(), workouts: [{ ...workout, sets: [{ ...set, weight: 10 }] }] } };
  assert.throws(() => planRestore(local, everything), /conteúdo diferente/);
});

test("newer routines win and equal dates keep both, once", () => {
  const local = { ...nothing, workspace: { ...emptyWorkspace(), routines: [routine] } };
  const file = (changes) => ({ ...everything, workspace: { ...emptyWorkspace(), routines: [{ ...routine, ...changes }] } });
  const newer = planRestore(local, file({ name: "Nova", updatedAt: 20 }));
  assert.deepEqual([newer.workspace.routines.map((r) => r.name), newer.routinesUpdated], [["Nova"], 1]);
  const conflict = file({ name: "Outra" });
  const both = planRestore(local, conflict, 30);
  assert.deepEqual([both.workspace.routines.map((r) => r.name), both.routinesCopied], [["Pernas", "Outra (backup)"], 1]);
  const again = planRestore({ ...nothing, workspace: both.workspace }, conflict, 40);
  assert.deepEqual([again.workspace.routines.length, again.routinesCopied], [2, 0]);
  assert.equal(planRestore(local, file({ name: "Velha", updatedAt: 5 })).workspace.routines[0].name, "Pernas");
});

test("unknown versions and malformed parts are never guessed", () => {
  const one = { version: 1, routines: [], workouts: [], active: null, lastSyncedAt: null };
  assert.deepEqual(readVersion1(one).active, null);
  const { active: _, ...missing } = one;
  for (const wrong of [missing, { ...one, version: 2 }, { ...one, version: "1" }, { ...one, active: [] }, { ...one, active: "x" }, { ...one, routines: {} }, { ...one, lastSyncedAt: "123" }, { ...one, lastSyncedAt: 1.5 }, { ...one, workouts: [{ ...workout, endedAt: null }] }, { ...one, workouts: [{ ...workout, sets: [{ ...set, done: false }] }] }, null, []])
    assert.throws(() => readVersion1(wrong), { name: "UnreadableData" }, JSON.stringify(wrong));
  for (const wrong of [one, { version: 3, routines: [], workouts: [] }, "", null]) assert.throws(() => readWorkspace(wrong), { name: "UnreadableData" });
});

test("loads that mean the same are the same record", () => {
  const { workspace } = readVersion1({ version: 1, active: null, lastSyncedAt: null, routines: [], workouts: [{ ...workout, routineId: "", sets: [{ ...set, weight: "20,50", reps: "010" }, { ...set, id: "z", weight: -0 }] }] });
  assert.equal(workspace.workouts[0].routineId, null);
  assert.deepEqual(workspace.workouts[0].sets.map((s) => [s.weight, s.reps]), [[20.5, 10], [0, 10]]);
  assert.ok(Object.is(workspace.workouts[0].sets[1].weight, 0));
});

test("every load that can be typed can be read back", () => {
  for (const typed of ["0,0000001", "0.1234567", "1999,999"]) {
    const saved = JSON.parse(JSON.stringify({ ...workout, sets: [{ ...set, weight: parseWeight(typed) }] }));
    assert.equal(readWorkout(saved).sets[0].weight, parseWeight(typed));
  }
  for (const weight of [2000.5, -1, null, "", "20 kg"])
    assert.throws(() => readWorkout({ ...workout, sets: [{ ...set, weight }] }), { name: "UnreadableData" }, String(weight));
});
