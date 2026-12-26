import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { exerciseSeries } from "./history.mjs";
import { setProblem } from "./numbers.mjs";
import { DEFAULT_PLATES, loadBar } from "./plates.mjs";
import { handsText, loadText, platesText, scheme, setsText, setText } from "./text.mjs";
import { clock, duration, restLabel } from "./time.mjs";

const { wording } = JSON.parse(readFileSync(new URL("../../../contract/cases.json", import.meta.url), "utf8"));
const spaced = (text) => text?.replaceAll("\u00a0", " ") ?? null;

test("numbers read the same in both clients", () => {
  for (const { text, ...spec } of wording.scheme) assert.equal(spaced(scheme(spec)), text);
  for (const { load, weight, text } of wording.load) assert.equal(spaced(loadText(weight, { load })), text);
  for (const { load, sets, text } of wording.sets) {
    const done = sets.map(([weight, reps]) => ({ weight, reps }));
    assert.equal(spaced(setsText(done, { load })), text);
    if (done.length === 1) assert.equal(spaced(setText(done[0], { load })), text);
  }
  for (const { total, bar, sides, text } of wording.plates)
    assert.equal(spaced(platesText(loadBar(total, bar, DEFAULT_PLATES, sides))), text);
  for (const { load, weight, text } of wording.hands) assert.equal(spaced(handsText(weight, { load })), text);
  for (const { seconds, text } of wording.rest) assert.equal(spaced(restLabel(seconds)), text);
  for (const { minutes, text } of wording.duration) assert.equal(spaced(duration(minutes * 60_000)), text);
  for (const { seconds, text } of wording.clock) assert.equal(clock(seconds), text);
});

test("a set that cannot be completed says what is missing", () => {
  for (const { weight, reps, field, text } of wording.problem)
    assert.deepEqual(setProblem({ weight, reps }), field && { field, text });
});

test("the chart follows load, or reps when there is no load", () => {
  const workout = (id, endedAt, sets) => ({
    id,
    startedAt: 1,
    endedAt,
    sets: sets.map(([weight, reps, kind], i) => ({ id: `${id}${i}`, exerciseId: "x", weight, reps, done: true, ...(kind ? { kind } : {}) })),
  });
  const loaded = exerciseSeries(
    [workout("b", 200, [[60, 5], [70, 3], [90, 1, "warmup"]]), workout("a", 100, [[50, 5]]), workout("c", 300, [[90, 5, "warmup"]])],
    "x",
  );
  assert.deepEqual([loaded.unit, loaded.points.map((point) => [point.time, point.value])], ["kg", [[100, 50], [200, 70]]]);
  const bodyweight = exerciseSeries([workout("a", 100, [[0, 8], [0, 12]])], "x");
  assert.deepEqual([bodyweight.unit, bodyweight.points[0].value], ["reps", 12]);
  assert.deepEqual(exerciseSeries([], "x").points, []);
});
