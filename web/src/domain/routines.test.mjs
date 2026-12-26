import assert from "node:assert/strict";
import test from "node:test";
import { emptyWorkspace, readDraft, readRoutine } from "./records.mjs";
import {
  addRoutineExercises,
  copyRoutine,
  draftChanged,
  draftOutdated,
  moveRoutineExercise,
  newDraft,
  newRoutine,
  replaceRoutineExercise,
  routineProblem,
  saveDraft,
  unusedExamples,
  updateRoutine,
} from "./routines.mjs";

const spec = (exerciseId, extra = {}) => ({ exerciseId, sets: 3, reps: 8, restSeconds: 90, ...extra });
const routine = (extra = {}) => ({ id: "r", name: "Treino A", note: "", updatedAt: 10, archived: false, exercises: [spec("squat")], ...extra });
const state = (...routines) => ({ ...emptyWorkspace(), routines });
const edit = (draft, patch) => ({ ...draft, draft: { ...draft.draft, ...patch } });

test("a routine says what is missing before it can be saved", () => {
  assert.equal(routineProblem(routine()), null);
  assert.equal(routineProblem(routine({ exercises: [spec("squat", { repsMax: 12, note: "Banco 4" })] })), null);
  assert.match(routineProblem(routine({ name: "  " })), /nome/);
  assert.match(routineProblem(routine({ name: "x".repeat(81) })), /80/);
  assert.match(routineProblem(routine({ note: "x".repeat(201) })), /200/);
  assert.match(routineProblem(routine({ exercises: [] })), /exercício/);
  for (const wrong of [{ sets: 0 }, { sets: 21 }, { sets: 2.5 }, { reps: 0 }, { reps: 1001 }, { repsMax: 8 }, { restSeconds: -1 }, { restSeconds: 601 }, { note: "x".repeat(201) }])
    assert.match(routineProblem(routine({ exercises: [spec("squat", wrong)] })), /Confira/, JSON.stringify(wrong));
});

test("copies are new and leave their source alone", () => {
  const source = Object.freeze(routine({ archived: true, group: "Exemplo", exercises: Object.freeze([spec("squat", { repsMax: 12 })]) }));
  const copy = copyRoutine(source, 30);
  assert.notEqual(copy.id, source.id);
  assert.deepEqual([copy.name, copy.updatedAt, copy.archived, "group" in copy], ["Treino A", 30, false, false]);
  assert.deepEqual(copy.exercises, source.exercises);
  assert.notEqual(copy.exercises[0], source.exercises[0]);
});

test("exercises in a routine can be added, moved and replaced", () => {
  const start = routine({ exercises: [spec("squat", { sets: 5, note: "Banco 4" }), spec("leg-press")] });
  const added = addRoutineExercises(start, ["leg-press", "crunch", "deadlift"]);
  assert.deepEqual(added.exercises.map((e) => e.exerciseId), ["squat", "leg-press", "crunch", "deadlift"]);
  assert.deepEqual(moveRoutineExercise(added, 3, 0).exercises.map((e) => e.exerciseId), ["deadlift", "squat", "leg-press", "crunch"]);
  assert.equal(moveRoutineExercise(added, 0, 9), added);
  const replaced = replaceRoutineExercise(start, "squat", "hack-squat");
  assert.deepEqual(replaced.exercises[0], spec("hack-squat", { sets: 5 }));
  assert.equal(replaceRoutineExercise(start, "squat", "squat"), start);
  assert.throws(() => replaceRoutineExercise(start, "squat", "leg-press"), /já está/);
});

test("saving a draft changes only its routine", () => {
  const workspace = state(routine(), routine({ id: "other" }));
  const draft = edit(newDraft(workspace.routines[0], false), { name: "  Editado  ", note: " Nota " });
  assert.ok(draftChanged(draft) && !draftChanged(newDraft(routine(), false)));
  const saved = saveDraft(workspace, draft, { now: 5 });
  // The clock went back, and the edit still counts as newer.
  assert.deepEqual([saved.routine.name, saved.routine.note, saved.routine.updatedAt], ["Editado", "Nota", 11]);
  assert.equal(saved.workspace.routines[1], workspace.routines[1]);
  assert.equal(workspace.routines[0].name, "Treino A");
  assert.throws(() => saveDraft(workspace, edit(draft, { name: "" })), /nome/);
});

test("a draft never overwrites a routine that changed meanwhile", () => {
  const draft = edit(newDraft(routine(), false), { name: "x".repeat(80) });
  const changed = state(routine({ name: "Outro aparelho", updatedAt: 20, archived: true }));
  assert.ok(draftOutdated(changed, draft));
  assert.throws(() => saveDraft(changed, draft), /mudou/);
  const { workspace, routine: copy } = saveDraft(changed, draft, { asCopy: true, now: 30 });
  assert.equal(workspace.routines.length, 2);
  assert.equal(workspace.routines[0], changed.routines[0]);
  assert.deepEqual([copy.id === "r", copy.archived, copy.name.length, copy.name.endsWith(" (cópia)")], [false, false, 80, true]);
  assert.ok(draftOutdated(state(), draft));
});

test("a new routine is added once", () => {
  const draft = edit(newDraft(newRoutine(40), true), { name: "Nova", exercises: [spec("squat")] });
  const { workspace } = saveDraft(state(routine()), draft, { now: 41 });
  assert.deepEqual(workspace.routines.map((r) => r.name), ["Treino A", "Nova"]);
  assert.throws(() => saveDraft(workspace, draft), /mudou/);
});

test("the same content is the same routine whatever the field order", () => {
  const { exercises, ...rest } = routine();
  assert.ok(!draftOutdated(state({ exercises, ...rest }), newDraft(routine(), false)));
});

test("unfinished drafts survive being stored", () => {
  const draft = edit(newDraft(routine(), true), { name: "", exercises: [spec("squat", { sets: 0, reps: 0, restSeconds: 0 })] });
  assert.deepEqual(readDraft(JSON.parse(JSON.stringify(draft))), draft);
  assert.equal(readDraft(null), null);
  assert.throws(() => readDraft({ ...draft, draft: routine({ id: "x" }) }), /rascunho/);
  assert.throws(() => readDraft(edit(draft, { exercises: [spec("squat"), spec("squat")] })), /rascunho/);
  assert.throws(() => readDraft({ ...draft, isNew: "yes" }), /rascunho/);
});

test("archiving always counts as the later edit", () => {
  const next = updateRoutine(state(routine({ updatedAt: 1000 })), "r", { archived: true }, 5);
  assert.deepEqual([next.routines[0].archived, next.routines[0].updatedAt], [true, 1001]);
});

test("only untouched examples from the first version are offered for clean-up", () => {
  const templates = [{ id: "a" }, { id: "b" }, { id: "c" }, { id: "d" }];
  const routines = [
    routine({ id: "a", updatedAt: 1 }),
    routine({ id: "b", updatedAt: 1 }),
    routine({ id: "c", updatedAt: 50 }),
    routine({ id: "d", updatedAt: 1, archived: true }),
    routine({ id: "mine", updatedAt: 1 }),
  ];
  assert.deepEqual(unusedExamples(routines, [{ routineId: "b", endedAt: 9 }], templates).map((r) => r.id), ["a"]);
});

test("counts typed as text by the first web version still load", () => {
  assert.deepEqual(readRoutine(routine({ exercises: [{ exerciseId: "squat", sets: "4", reps: "10", restSeconds: "60" }] })).exercises[0], { exerciseId: "squat", sets: 4, reps: 10, restSeconds: 60 });
});
