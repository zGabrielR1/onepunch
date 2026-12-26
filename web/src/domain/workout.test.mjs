import assert from "node:assert/strict";
import test from "node:test";
import { emptyWorkspace, readActive } from "./records.mjs";
import {
  addExercise,
  addSet,
  adjustRest,
  alreadyFinished,
  editExercise,
  editSet,
  finishWorkout,
  focusedExercise,
  lastSetTime,
  moveExercise,
  nextExercise,
  removeExercise,
  removeSet,
  repeatWorkout,
  replaceExercise,
  reviewWorkout,
  runRest,
  sessionChanges,
  setWarmup,
  startWorkout,
  stopRest,
  toggleSet,
} from "./workout.mjs";

const open = (id, exerciseId, weight, reps, extra = {}) => ({ id, exerciseId, weight, reps, done: false, ...extra });
const done = (id, exerciseId, weight, reps, extra = {}) => ({ ...open(id, exerciseId, weight, reps, extra), done: true });
const saved = (id, exerciseId, weight, reps, extra = {}) => ({ id, exerciseId, weight, reps, done: true, ...extra });
const workout = (id, endedAt, sets, extra = {}) => ({ id, routineId: null, title: "Anterior", startedAt: 1, endedAt, updatedAt: endedAt, note: "", sets, ...extra });
const routine = { id: "r", name: "Pernas", note: "", updatedAt: 1, archived: false, exercises: [{ exerciseId: "squat", sets: 2, reps: 5, restSeconds: 120 }, { exerciseId: "leg-press", sets: 1, reps: 8, restSeconds: 0 }] };
const session = (sets, extra = {}) => ({ id: "a", routineId: "r", title: "Pernas", startedAt: 1000, note: "Ombro ok", restUntil: null, exercises: routine.exercises, sets, ...extra });
const mixed = session(
  [done("done", "squat", "20,5", "8"), open("pending", "squat", "35", ""), done("other", "leg-press", "0", "10")],
  { restUntil: 120_000, restTotal: 120 },
);
const frozen = (value) => {
  if (value && typeof value === "object") Object.values(Object.freeze(value)).forEach(frozen);
  return value;
};
[routine, mixed].forEach(frozen);

test("a workout starts from its routine with everything pending", () => {
  const active = startWorkout(routine, [workout("w", 5, [saved("s", "squat", 100, 5)])], 1000);
  assert.deepEqual([active.routineId, active.title, active.startedAt, active.restUntil], ["r", "Pernas", 1000, null]);
  assert.deepEqual(active.sets.map((set) => [set.exerciseId, set.weight, set.reps, set.done]), [
    ["squat", "100", "5", false],
    ["squat", "100", "5", false],
    ["leg-press", "", "8", false],
  ]);
  const free = startWorkout(null, [], 1000);
  assert.deepEqual([free.routineId, free.title, free.sets], [null, "Treino livre", []]);
  assert.deepEqual(readActive(JSON.parse(JSON.stringify(active))), active);
});

test("completing a set needs valid numbers and starts the rest", () => {
  const active = session([open("a", "squat", "", "5"), open("b", "squat", "100", "5"), open("c", "leg-press", "80", "8")]);
  assert.equal(toggleSet(active, "a", 2000), active);
  assert.equal(toggleSet(active, "missing", 2000), active);
  const rested = toggleSet(active, "b", 2000);
  assert.deepEqual([rested.sets[1].done, rested.sets[1].doneAt, rested.restUntil, rested.restTotal], [true, 2000, 122_000, 120]);
  // This exercise is planned without rest, so the timer that was running stops.
  assert.equal(toggleSet(rested, "c", 3000).restUntil, null);
  const undone = toggleSet(rested, "b", 9000);
  assert.deepEqual([undone.sets[1].done, "doneAt" in undone.sets[1], undone.restUntil], [false, false, 122_000]);
});

test("warm-ups and the very last set do not start a rest", () => {
  const active = session([open("w", "squat", "40", "8", { kind: "warmup" }), open("a", "squat", "100", "5")]);
  const warm = toggleSet({ ...active, restUntil: 50_000, restTotal: 60 }, "w", 2000);
  assert.equal(warm.restUntil, 50_000);
  assert.equal(toggleSet(warm, "a", 3000).restUntil, null);
});

test("changing a completed set makes it pending again", () => {
  const active = session([done("a", "squat", "100", "5", { doneAt: 5 }), open("b", "squat", "100", "5")]);
  const edited = editSet(active, "a", { weight: "95" });
  assert.deepEqual(edited.sets[0], open("a", "squat", "95", "5"));
  // A correction to the past says nothing about the next set.
  assert.equal(edited.sets[1].weight, "100");
  assert.equal(editSet(active, "missing", { weight: "1" }), active);
});

test("straight sets follow the load being typed, other loads do not", () => {
  const sets = [
    open("w", "squat", "", "5", { kind: "warmup" }),
    open("a", "squat", "", "5"),
    open("b", "squat", "", "5"),
    open("c", "squat", "80", "5"),
    done("d", "squat", "", "5"),
    open("e", "leg-press", "", "8"),
  ];
  let active = session(sets);
  for (const weight of ["1", "10", "100", "100,", "100,5"]) active = editSet(active, "a", { weight });
  assert.deepEqual(active.sets.map((set) => set.weight), ["", "100,5", "100,5", "80", "", ""]);
  assert.deepEqual(editSet(active, "a", { reps: "3" }).sets.map((set) => set.reps), ["5", "3", "5", "5", "5", "8"]);
});

test("sets can be added, removed and turned into warm-ups", () => {
  const active = session([open("a", "squat", "100", "5"), open("c", "leg-press", "80", "8")]);
  const more = addSet(active, "squat");
  assert.deepEqual(more.sets.map((set) => [set.exerciseId, set.weight, set.reps]), [["squat", "100", "5"], ["squat", "100", "5"], ["leg-press", "80", "8"]]);
  const warm = addSet(more, "squat", true);
  assert.deepEqual(warm.sets.map((set) => set.kind ?? ""), ["warmup", "", "", ""]);
  assert.equal(warm.sets[0].weight, "");
  assert.deepEqual(removeSet(active, "a").sets.map((set) => set.id), ["c"]);
  const turned = setWarmup(active, "a", true);
  assert.equal(turned.sets[0].kind, "warmup");
  assert.deepEqual(setWarmup(turned, "a", false).sets[0], active.sets[0]);
  assert.equal(addSet(active, "missing"), active);
  const empty = addSet(removeSet(active, "a"), "squat");
  assert.deepEqual(empty.sets.map((set) => set.exerciseId), ["squat", "leg-press"]);
});

test("rest uses the time of the tap, not a stale tick", () => {
  assert.deepEqual([runRest(mixed, 90, 5000).restUntil, runRest(mixed, 90, 5000).restTotal], [95_000, 90]);
  assert.equal(runRest(mixed, 0, 5000).restUntil, null);
  assert.equal(adjustRest(mixed, 30, 100_000).restUntil, 150_000);
  assert.equal(adjustRest(mixed, -30, 50_000).restUntil, 90_000);
  assert.equal(adjustRest(mixed, -30, 100_000).restUntil, null);
  // Finished: more time counts from now, less time does not bring it back.
  assert.equal(adjustRest(mixed, 15, 500_000).restUntil, 515_000);
  assert.equal(adjustRest(mixed, -15, 500_000).restUntil, null);
  const stopped = stopRest(mixed);
  assert.deepEqual([stopped.restUntil, "restTotal" in stopped, stopped.sets], [null, false, mixed.sets]);
  assert.equal(adjustRest(stopped, 30, 1), stopped);
});

test("moving an exercise carries its sets and keeps everything else", () => {
  const moved = moveExercise(mixed, "leg-press", -1);
  assert.deepEqual(moved.exercises.map((spec) => spec.exerciseId), ["leg-press", "squat"]);
  assert.deepEqual(moved.sets.map((set) => set.id), ["other", "done", "pending"]);
  assert.deepEqual([moved.restUntil, moved.note, moved.id, moved.startedAt], [120_000, "Ombro ok", "a", 1000]);
  assert.deepEqual(moveExercise(moved, "leg-press", 1), mixed);
  assert.equal(moveExercise(mixed, "squat", -1), mixed);
  assert.equal(moveExercise(mixed, "leg-press", 1), mixed);
  assert.equal(moveExercise(mixed, "missing", 1), mixed);
});

test("replacing keeps what was done and uses only the new exercise's history", () => {
  const past = workout("past", 200, [saved("old", "hack-squat", 70, 12)]);
  const result = replaceExercise(mixed, "squat", "hack-squat", [past]);
  assert.deepEqual(result.exercises.map((spec) => [spec.exerciseId, spec.sets, spec.restSeconds]), [["squat", 1, 120], ["hack-squat", 1, 120], ["leg-press", 1, 0]]);
  assert.deepEqual(result.sets.map((set) => [set.exerciseId, set.weight, set.done]), [["squat", "20,5", true], ["hack-squat", "70", false], ["leg-press", "0", true]]);
  assert.ok(!result.sets.some((set) => set.id === "old" || set.id === "pending"));
  assert.deepEqual([result.restUntil, result.note, result.routineId, result.focus], [120_000, "Ombro ok", "r", "hack-squat"]);
});

test("replacing an exercise nobody started does not carry its loads over", () => {
  const active = session([open("a", "squat", "100", "5"), open("b", "squat", "100", "5"), open("c", "leg-press", "80", "8")]);
  const result = replaceExercise(active, "squat", "hack-squat", []);
  assert.deepEqual(result.exercises.map((spec) => spec.exerciseId), ["hack-squat", "leg-press"]);
  assert.deepEqual(result.sets.map((set) => [set.exerciseId, set.weight, set.reps]), [["hack-squat", "", "5"], ["hack-squat", "", "5"], ["leg-press", "80", "8"]]);
  const none = replaceExercise(session([open("c", "leg-press", "80", "8")]), "squat", "hack-squat", []);
  assert.equal(none.sets.filter((set) => set.exerciseId === "hack-squat").length, 2);
});

test("impossible replacements are refused", () => {
  const finished = session([done("a", "squat", "100", "5"), open("c", "leg-press", "80", "8")]);
  assert.throws(() => replaceExercise(finished, "squat", "hack-squat", []), /pendentes/);
  assert.throws(() => replaceExercise(mixed, "squat", "leg-press", []), /já está neste treino/);
  assert.throws(() => replaceExercise(mixed, "missing", "hack-squat", []), /não está mais/);
});

test("exercises can be added once, edited and removed", () => {
  const added = addExercise(mixed, { exerciseId: "crunch" }, []);
  assert.deepEqual(added.exercises.at(-1), { sets: 3, reps: 10, restSeconds: 90, exerciseId: "crunch" });
  assert.equal(added.sets.length, 6);
  assert.equal(addExercise(added, { exerciseId: "crunch" }, []), added);
  assert.deepEqual(removeExercise(added, "crunch"), mixed);
  const noted = editExercise(mixed, "squat", { note: "Banco 4", restSeconds: 60 });
  assert.deepEqual(noted.exercises[0], { exerciseId: "squat", sets: 2, reps: 5, restSeconds: 60, note: "Banco 4" });
  assert.ok(!("note" in editExercise(noted, "squat", { note: "  " }).exercises[0]));
});

test("the screen opens on the first exercise with work left", () => {
  const active = session([done("a", "squat", "100", "5"), open("c", "leg-press", "80", "8")]);
  assert.equal(focusedExercise(active), "leg-press");
  assert.equal(focusedExercise({ ...active, focus: "squat" }), "squat");
  assert.equal(focusedExercise({ ...active, focus: "gone" }), "leg-press");
  assert.equal(focusedExercise({ ...active, exercises: [], sets: [] }), null);
  assert.equal(nextExercise(active, "squat"), "leg-press");
  assert.equal(nextExercise(active, "leg-press"), null);
});

test("the review separates what counts from what does not", () => {
  const active = session([
    done("v", "leg-press", "20,5", "8"),
    done("z", "squat", "0", "10"),
    open("p", "squat", "30", "10"),
    done("bad", "squat", "", "10"),
    done("w", "squat", "60", "5", { kind: "warmup" }),
  ]);
  const review = reviewWorkout(active);
  assert.deepEqual(review.included.map((set) => set.id), ["z", "w", "v"]);
  assert.deepEqual([review.left, review.volume], [2, 164]);
  assert.deepEqual(review.exercises.map((entry) => [entry.exerciseId, entry.sets.length, entry.left]), [["squat", 2, 2], ["leg-press", 1, 0]]);
  const none = reviewWorkout(session([]));
  assert.deepEqual([none.included, none.left, none.volume], [[], 0, 0]);
});

test("finishing saves exactly the reviewed sets and leaves history alone", () => {
  const old = workout("old", 500, [saved("s", "squat", 50, 5)]);
  const state = frozen({ ...emptyWorkspace(), workouts: [old] });
  const active = session([done("z", "squat", "20,5", "010", { doneAt: 1500 }), open("p", "squat", "1", "1"), done("w", "leg-press", "40", "8", { kind: "warmup" })], { title: "  Pernas pesado  ", note: " Bom " });
  const { workspace, workout: result } = finishWorkout(state, active, { now: 9000 });
  assert.deepEqual(result, {
    id: "a", routineId: "r", title: "Pernas pesado", startedAt: 1000, endedAt: 9000, updatedAt: 9000, note: "Bom",
    sets: [saved("z", "squat", 20.5, 10), saved("w", "leg-press", 40, 8, { kind: "warmup" })],
  });
  assert.deepEqual(workspace.workouts, [result, old]);
  assert.ok(alreadyFinished(workspace, active));
  assert.ok(!alreadyFinished(workspace, editSet(active, "z", { weight: "30" })));
  assert.ok(!alreadyFinished(state, active));
});

test("a workout that cannot be saved explains why", () => {
  const state = emptyWorkspace();
  assert.throws(() => finishWorkout(state, session([open("a", "squat", "10", "5")])), /pelo menos uma série/);
  assert.throws(() => finishWorkout(state, session([done("a", "squat", "10", "5")], { title: " " })), /nome/);
  const taken = { ...state, workouts: [workout("a", 5, [saved("s", "squat", 1, 1)])] };
  assert.throws(() => finishWorkout(taken, session([done("a", "squat", "10", "5")])), /já está no histórico/);
});

test("a forgotten workout can end with its last set", () => {
  const active = session([done("a", "squat", "10", "5", { doneAt: 60_000 }), done("b", "squat", "10", "5", { doneAt: 90_000 })]);
  assert.equal(lastSetTime(active, 100_000), null);
  assert.equal(lastSetTime(active, 90_000 + 21 * 60_000), 90_000);
  assert.equal(lastSetTime(session([open("a", "squat", "10", "5")]), 1e9), null);
  assert.equal(finishWorkout(emptyWorkspace(), active, { now: 9e6, endedAt: 90_000 }).workout.endedAt, 90_000);
});

test("repeating a workout copies its loads as new pending sets", () => {
  const source = frozen(workout("old", 200, [saved("a", "squat", 20.5, 5), saved("b", "bench-press", 0, 8), saved("c", "squat", 25, 4), saved("d", "squat", 10, 9, { kind: "warmup" })], { routineId: "r", note: "Nota antiga" }));
  const active = repeatWorkout(source, 1000);
  assert.deepEqual([active.title, active.routineId, active.startedAt, active.note, active.restUntil], ["Anterior", "r", 1000, "", null]);
  assert.deepEqual(active.exercises, [{ exerciseId: "squat", sets: 2, reps: 5, restSeconds: 90 }, { exerciseId: "bench-press", sets: 1, reps: 8, restSeconds: 90 }]);
  assert.deepEqual(active.sets.map((set) => [set.weight, set.done]), [["20,5", false], ["25", false], ["10", false], ["0", false]]);
  assert.ok(active.id !== "old" && active.sets.every((set) => !source.sets.some((other) => other.id === set.id)));
  assert.throws(() => finishWorkout(emptyWorkspace(), active), /pelo menos uma série/);
  assert.throws(() => repeatWorkout(workout("x", 1, [])), /não tem séries/);
});

test("changes made during a workout can be compared with the routine", () => {
  const same = startWorkout(routine, [], 1);
  assert.equal(sessionChanges(routine, same), null);
  assert.equal(sessionChanges(routine, { ...same, exercises: [], sets: [] }), null);
  const bigger = addSet(addExercise(same, { exerciseId: "crunch" }, []), "squat");
  assert.deepEqual(sessionChanges(routine, bigger), { added: ["crunch"], removed: [], resized: [{ exerciseId: "squat", from: 2, to: 3 }], reordered: false });
  assert.deepEqual(sessionChanges(routine, moveExercise(same, "squat", 1)), { added: [], removed: [], resized: [], reordered: true });
  assert.deepEqual(sessionChanges(routine, removeExercise(same, "squat")).removed, ["squat"]);
});
