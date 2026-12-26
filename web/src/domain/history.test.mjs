import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { buildCatalog, searchExercises } from "./catalog.mjs";
import { bestSets, exerciseSessions, lastSession, monthGrid, searchWorkouts, topSet, weekSummary, workoutRecords, workoutSummary } from "./history.mjs";
import { addDays, ago, clock, duration, keep, restLabel, startOfWeek } from "./time.mjs";

const builtIn = JSON.parse(readFileSync(new URL("../../../shared/catalog.json", import.meta.url), "utf8"));
const catalog = buildCatalog(builtIn);
let count = 0;
const set = (exerciseId, weight, reps, extra = {}) => ({ id: `s${count++}`, exerciseId, weight, reps, done: true, ...extra });
const workout = (id, endedAt, sets, extra = {}) => ({ id, routineId: null, title: `Treino ${id}`, startedAt: endedAt - 3_600_000, endedAt, updatedAt: endedAt, note: "", sets, ...extra });
const at = (day, hour = 18) => new Date(2026, 11, day, hour).getTime();

test("sessions of an exercise come from newest to oldest and keep warm-ups apart", () => {
  const older = workout("a", at(1), [set("squat", 0, 10)]);
  const newer = workout("b", at(3), [set("squat", 40, 8, { kind: "warmup" }), set("squat", 100, 5), set("bench-press", 60, 5)]);
  const sessions = exerciseSessions([older, newer], "squat");
  assert.deepEqual(sessions.map((entry) => [entry.workout.id, entry.sets.length, entry.all.length]), [["b", 1, 2], ["a", 1, 1]]);
  assert.equal(lastSession([older, newer], "squat").workout, newer);
  assert.equal(lastSession([older], "deadlift"), null);
});

test("sessions that ended together keep a stable order", () => {
  const a = workout("a", at(1), [set("squat", 10, 1)]);
  const b = workout("b", at(1), [set("squat", 20, 1)]);
  const order = (list) => exerciseSessions(list, "squat").map((entry) => entry.workout.id);
  assert.deepEqual(order([a, b]), order([b, a]));
});

test("best sets list how many reps each load has reached", () => {
  const history = [
    workout("a", at(1), [set("squat", 100, 5), set("squat", 90, 8), set("squat", 80, 8)]),
    workout("b", at(4), [set("squat", 100, 5), set("squat", 60, 20, { kind: "warmup" }), set("squat", 110, 2)]),
  ];
  assert.deepEqual(bestSets(history, "squat").map((s) => [s.weight, s.reps, s.workoutId]), [[110, 2, "b"], [100, 5, "a"], [90, 8, "a"]]);
  assert.deepEqual(bestSets([workout("c", at(1), [set("assisted-pull-up", 40, 8)])], "assisted-pull-up"), []);
  assert.equal(topSet([]), null);
  // With assistance the number is help, so less of it is the better set.
  const assisted = [set("assisted-pull-up", 40, 8), set("assisted-pull-up", 25, 5), set("assisted-pull-up", 25, 6)];
  assert.deepEqual([topSet(assisted).weight, topSet(assisted).reps], [25, 6]);
});

test("records of a workout only look at what came before it", () => {
  const first = workout("a", at(1), [set("squat", 100, 5)]);
  const second = workout("b", at(4), [set("squat", 105, 3), set("squat", 100, 6), set("bench-press", 60, 5), set("assisted-pull-up", 90, 9)]);
  const third = workout("c", at(8), [set("squat", 140, 1)]);
  const found = workoutRecords([third, second, first], second);
  assert.deepEqual(found.map((entry) => [entry.exerciseId, entry.kind, entry.set.weight]), [["squat", "weight", 105]]);
  assert.deepEqual(workoutRecords([first], first), []);
});

test("the summary counts working sets", () => {
  const summary = workoutSummary(workout("a", at(1), [set("squat", 40, 8, { kind: "warmup" }), set("squat", 100, 5), set("bench-press", 50, 10)]));
  assert.deepEqual([summary.sets, summary.warmups, summary.volume, summary.duration], [2, 1, 1000, 3_600_000]);
  assert.deepEqual(summary.exercises.map((entry) => entry.exerciseId), ["squat", "bench-press"]);
});

test("the week starts on Monday and counts sets by muscle", () => {
  // 21 December 2026 is a Monday.
  assert.equal(startOfWeek(at(27, 23)), new Date(2026, 11, 21).getTime());
  const history = [
    workout("sunday-before", at(20), [set("squat", 100, 5)]),
    workout("monday", at(21), [set("squat", 100, 5), set("squat", 100, 5), set("squat", 40, 5, { kind: "warmup" }), set("bench-press", 60, 5)]),
    workout("sunday", at(27, 23), [set("bench-press", 60, 5), set("leg-press", 60, 5)]),
  ];
  const week = weekSummary(history, catalog, at(24));
  assert.deepEqual(week.days.map((day) => day.workouts.length), [1, 0, 0, 0, 0, 0, 1]);
  assert.deepEqual(week.muscles, [{ muscle: "Quadríceps", sets: 3 }, { muscle: "Peito", sets: 2 }]);
  assert.equal(week.workouts, 2);
});

test("a month is shown in whole weeks", () => {
  const { weeks } = monthGrid([workout("a", at(31), [set("squat", 1, 1)])], at(15));
  assert.equal(weeks.length, 5);
  assert.ok(weeks.every((week) => week.length === 7 && new Date(week[0].time).getDay() === 1));
  const days = weeks.flat();
  assert.equal(days.filter((day) => day.inMonth).length, 31);
  assert.deepEqual(days.filter((day) => day.workouts.length).map((day) => new Date(day.time).getDate()), [31]);
  // A month that starts on a Monday has no days from the month before.
  assert.equal(monthGrid([], new Date(2027, 1, 10).getTime()).weeks.length, 4);
});

test("history can be searched by words, accents and period", () => {
  const history = [
    workout("a", at(1), [set("triceps-pushdown", 10, 12)], { title: "Treino superior", note: "Execução controlada" }),
    workout("b", at(5), [set("squat", 100, 5)]),
  ];
  const search = (options) => searchWorkouts(history, catalog, options).map((entry) => entry.id);
  for (const query of ["TRICEPS", "bracos", "polia superior", "execucao"]) assert.deepEqual(search({ query }), ["a"], query);
  assert.deepEqual(search({}), ["b", "a"]);
  assert.deepEqual(search({ from: at(1), until: at(1) }), ["a"]);
  assert.deepEqual(search({ query: "peito" }), []);
});

test("exercises can be searched and filtered, including the user's own", () => {
  const own = buildCatalog(builtIn, [
    { id: "custom-1", name: "Remada cavalinho", muscle: "Costas", equipment: "Barra", description: "", updatedAt: 1, archived: false },
    { id: "custom-2", name: "Antigo", muscle: "Core", equipment: "Polia", description: "", updatedAt: 1, archived: true },
  ]);
  const ids = (options) => searchExercises(own.list, options).map((exercise) => exercise.id);
  assert.deepEqual(ids({ query: " MAQUINA  supino " }), ["smith-incline-bench", "machine-chest-press", "smith-bench-press"]);
  assert.deepEqual(ids({ query: "cavalinho" }), ["custom-1"]);
  assert.equal(ids({ group: "Costas", equipment: "Barra" }).length, 4);
  assert.deepEqual([own.get("custom-1").load, own.get("custom-2").name, own.get("nope").unknown], ["barbell", "Antigo", true]);
  assert.equal(own.list.length, 101);
});

test("times read naturally", () => {
  assert.deepEqual([clock(72), clock(9), clock(3723), clock(-5)], ["1:12", "0:09", "1:02:03", "0:00"]);
  assert.deepEqual([duration(48 * 60_000), duration(65 * 60_000), duration(0)], ["48 min", "1 h 05 min", "0 min"].map(keep));
  assert.deepEqual([restLabel(45), restLabel(120), restLabel(150), restLabel(0)], [...["45 s", "2 min", "2 min 30 s"].map(keep), "sem descanso"]);
  const now = at(26, 9);
  assert.deepEqual([ago(at(26, 1), now), ago(at(25, 23), now), ago(at(21), now), ago(at(1), now)], ["hoje", "ontem", "há 5 dias", "1 dez"]);
  assert.equal(ago(new Date(2025, 11, 1).getTime(), now), "1 dez 2025");
  assert.equal(addDays(at(31), 1), new Date(2027, 0, 1, 18).getTime());
});
