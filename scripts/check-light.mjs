// Checks that need nothing but Node: shared data, contract files and the web app's
// rules. No installation, build or browser.
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { globSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { EQUIPMENT, GROUPS, TARGETS } from "../web/src/domain/catalog.mjs";
import { routineProblem } from "../web/src/domain/routines.mjs";

const root = fileURLToPath(new URL("../", import.meta.url));
const read = (path) => readFileSync(new URL(`../${path}`, import.meta.url), "utf8");
const json = (path) => JSON.parse(read(path));
const LOADS = ["barbell", "ez", "smith", "landmine", "dumbbells", "dumbbell", "cable", "machine", "bodyweight", "assisted"];

const catalog = json("shared/catalog.json");
const ids = new Set(catalog.map((exercise) => exercise.id));
assert.equal(ids.size, catalog.length, "Two exercises share an ID");
assert.equal(new Set(catalog.map((exercise) => exercise.name)).size, catalog.length, "Two exercises share a name");
for (const { id, name, muscle, equipment, target, secondary, load, description } of catalog) {
  assert.ok(id && name && description?.trim(), `${id}: missing text`);
  assert.ok(GROUPS.includes(muscle) && EQUIPMENT.includes(equipment) && LOADS.includes(load), `${id}: unknown group, equipment or load`);
  assert.ok(TARGETS.includes(target) && !secondary.includes(target), `${id}: wrong muscles`);
  assert.ok(secondary.every((muscle) => TARGETS.includes(muscle)), `${id}: unknown secondary muscle`);
}

const templates = json("shared/routines.json");
assert.equal(new Set(templates.map((routine) => routine.id)).size, templates.length, "Two templates share an ID");
for (const template of templates) {
  const used = template.exercises.map((spec) => spec.exerciseId);
  assert.equal(routineProblem(template), null, `${template.id}: not a valid routine`);
  assert.equal(new Set(used).size, used.length, `${template.id}: repeated exercise`);
  assert.deepEqual(used.filter((id) => !ids.has(id)), [], `${template.id}: unknown exercise`);
  assert.ok(template.group && template.groupNote, `${template.id}: no group`);
}

const icons = json("contract/icons.json");
for (const file of globSync("web/src/**/*.jsx", { cwd: root }))
  for (const [, name] of read(file.replaceAll("\\", "/")).matchAll(/(?:\bicon[=:]\s*|<Icon name=)"(\w+)"/g))
    assert.ok(icons[name], `${file}: no icon called ${name}`);

console.log(`Shared data is valid: ${catalog.length} exercises, ${templates.length} templates, ${Object.keys(icons).length} icons.`);

const tests = globSync("web/src/**/*.test.mjs", { cwd: root }).sort();
assert.ok(tests.length, "No tests found");
const { status, error } = spawnSync(process.execPath, ["--max-old-space-size=128", "--test", "--test-concurrency=1", ...tests], {
  cwd: root,
  stdio: "inherit",
});
if (error) throw error;
process.exitCode = status ?? 1;
