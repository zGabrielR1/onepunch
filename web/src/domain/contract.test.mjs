import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { buildCatalog, EQUIPMENT, GROUPS, isAssisted, loadHint, TARGETS } from "./catalog.mjs";
import { recordKind, volume } from "./history.mjs";
import { HistoryConflict, mergeWorkspaces } from "./merge.mjs";
import { formatNumber, inputText, parseReps, parseWeight, validSet } from "./numbers.mjs";
import { DEFAULT_BARS, DEFAULT_PLATES, loadBar, PLATES } from "./plates.mjs";
import { emptyWorkspace, readCollections, readVersion1 } from "./records.mjs";
import { nextRoutine, routineProblem } from "./routines.mjs";
import { plannedSets } from "./workout.mjs";

const root = new URL("../../../", import.meta.url);
const load = (path) => JSON.parse(readFileSync(new URL(path, root), "utf8"));
const cases = load("contract/cases.json");
const design = load("contract/design.json");
const catalog = load("shared/catalog.json");
const templates = load("shared/routines.json");

test("typed numbers", () => {
  for (const { text, value } of cases.weights) assert.equal(parseWeight(text), value, `weight "${text}"`);
  for (const { text, value } of cases.reps) assert.equal(parseReps(text), value, `reps "${text}"`);
  for (const { value, text, input } of cases.format) {
    assert.equal(formatNumber(value), text);
    assert.equal(inputText(value), input);
    assert.equal(parseWeight(input), value);
  }
  for (const set of cases.validSets) assert.equal(validSet(set), set.valid, JSON.stringify(set));
});

test("volume", () => {
  for (const { name, sets, volume: expected } of cases.volume) assert.equal(volume(sets), expected, name);
});

test("plates", () => {
  for (const { total, bar, sides, plates, perSide, loaded } of cases.plates) {
    const result = loadBar(total, bar, plates, sides);
    assert.deepEqual(result.perSide, perSide, `${total} kg`);
    assert.equal(result.loaded, loaded, `${total} kg`);
    assert.equal(result.missing, total - loaded);
  }
});

test("records", () => {
  const set = ([weight, reps]) => ({ weight, reps });
  for (const { history, set: done, record } of cases.records)
    assert.equal(recordKind(history.map(set), set(done)), record, JSON.stringify({ history, done }));
});

test("sets filled from the last session", () => {
  for (const { name, spec, last, sets } of cases.prefill) {
    const workouts = last.length
      ? [{ id: "w", startedAt: 1, endedAt: 2, sets: last.map((set, i) => ({ id: `s${i}`, exerciseId: spec.exerciseId, done: true, ...set })) }]
      : [];
    const planned = plannedSets(spec, workouts);
    assert.ok(planned.every((set) => !set.done && set.exerciseId === spec.exerciseId), name);
    assert.equal(new Set(planned.map((set) => set.id)).size, sets.length);
    assert.deepEqual(planned.map(({ id, exerciseId, done, ...set }) => set), sets, name);
  }
});

test("next routine", () => {
  for (const { name, routines, workouts, next } of cases.nextRoutine)
    assert.equal(nextRoutine(routines, workouts)?.id ?? null, next, name);
});

test("merging two copies", () => {
  for (const entry of cases.merge) {
    const local = { ...emptyWorkspace(), ...readCollections(entry.local) };
    const before = JSON.stringify(local);
    const merge = () => mergeWorkspaces(local, readCollections(entry.remote), 5000);
    if (entry.conflict) assert.throws(merge, HistoryConflict, entry.name);
    else {
      const merged = merge();
      const names = (records) => Object.fromEntries(records.map((record) => [record.id, record.name]));
      assert.deepEqual(names(merged.routines), entry.routineNames, entry.name);
      assert.deepEqual(names(merged.exercises), entry.exerciseNames, entry.name);
      assert.deepEqual(merged.workouts.map((workout) => workout.id), entry.workoutIds, entry.name);
      assert.equal(merged.lastSyncedAt, 5000);
    }
    assert.equal(JSON.stringify(local), before, "merging must not change its input");
  }
});

test("data written by version 1 loads without losing anything", () => {
  for (const client of ["web", "android"]) {
    const old = cases.stateV1[client];
    const { workspace, active } = readVersion1(structuredClone(old));
    assert.deepEqual(workspace.routines, old.routines);
    assert.deepEqual(workspace.workouts, old.workouts);
    assert.equal(workspace.lastSyncedAt, old.lastSyncedAt);
    assert.deepEqual(workspace.exercises, []);
    assert.deepEqual(active, old.active);
  }
});

test("both clients share the same colours and plates", () => {
  assert.deepEqual(PLATES, design.plates);
  assert.deepEqual(DEFAULT_PLATES, design.defaults.plates);
  assert.deepEqual(DEFAULT_BARS, design.defaults.bars);
  const css = readFileSync(new URL("web/src/styles/tokens.css", root), "utf8");
  for (const [name, value] of Object.entries(design.colors))
    assert.match(css, new RegExp(`--${name}:\\s*${value};`), `--${name} should be ${value}`);
});

test("the built-in catalogue is complete and consistent", () => {
  assert.equal(catalog.length, 100);
  assert.equal(new Set(catalog.map((exercise) => exercise.id)).size, 100);
  assert.equal(new Set(catalog.map((exercise) => exercise.name)).size, 100);
  for (const exercise of catalog) {
    assert.ok(exercise.name && exercise.description.endsWith("."), exercise.id);
    assert.ok(GROUPS.includes(exercise.muscle) && EQUIPMENT.includes(exercise.equipment), exercise.id);
    assert.ok([exercise.target, ...exercise.secondary].every((name) => TARGETS.includes(name)), exercise.id);
    assert.match(loadHint(exercise), /^Registre .+\.$/, exercise.id);
    assert.equal(exercise.load === "assisted", isAssisted(exercise.id), exercise.id);
  }
});

test("every template can be used as it is", () => {
  const known = buildCatalog(catalog);
  assert.equal(templates.length, 17);
  assert.equal(new Set(templates.map((template) => template.id)).size, 17);
  for (const template of templates) {
    assert.equal(routineProblem(template), null, template.id);
    assert.ok(template.group && template.groupNote, template.id);
    const ids = template.exercises.map((spec) => spec.exerciseId);
    assert.ok(ids.every(known.has) && new Set(ids).size === ids.length, template.id);
  }
});
