import { useState } from "react";
import { useApp } from "../app.mjs";
import { parseReps } from "../domain/numbers.mjs";
import {
  addRoutineExercises,
  draftChanged,
  draftOutdated,
  moveRoutineExercise,
  replaceRoutineExercise,
  routineProblem,
  specValid,
} from "../domain/routines.mjs";
import { restLabel } from "../domain/time.mjs";
import { scheme } from "../domain/text.mjs";
import { back, go } from "../router.mjs";
import { Button, Confirm, Field, Header, Icon, IconButton, Section } from "../ui/base.jsx";
import { ExercisePicker } from "../ui/ExercisePicker.jsx";

const RESTS = [0, 30, 45, 60, 90, 120, 150, 180, 240, 300];

/** Every change is kept as a draft at once, so leaving never loses work. */
export function RoutineEditor() {
  const { state, store, attempt, notify } = useApp();
  const value = state.draft;
  const { draft, isNew } = value;
  const [open, setOpen] = useState(null);
  const [sheet, setSheet] = useState(null);
  const [replacing, setReplacing] = useState(null);
  const [tried, setTried] = useState(false);
  const change = (patch) => store.editDraft((current) => ({ ...current, ...patch }));
  const problem = tried ? routineProblem(draft) : null;
  const outdated = draftOutdated(state.workspace, value);
  const close = () => setSheet(null);

  const save = (options) => {
    setTried(true);
    if (routineProblem(draft)) {
      setOpen(draft.exercises.find((spec) => !specValid(spec))?.exerciseId ?? null);
      return;
    }
    const routine = attempt(() => store.saveDraft(options), "Rotina salva.");
    if (routine) go(`/rotinas/${routine.id}`, { replace: true });
  };
  const leave = () => {
    attempt(() => store.discardDraft());
    back("/rotinas");
  };
  return (
    <div className="page narrow">
      <Header title={isNew ? "Nova rotina" : "Editar rotina"} parent="/rotinas">
        <Button kind="text" onClick={() => (draftChanged(value) ? setSheet("discard") : leave())}>
          Descartar
        </Button>
      </Header>
      <p className="hint">O rascunho fica salvo neste aparelho até você salvar ou descartar.</p>
      <Field label="Nome" error={problem && !draft.name.trim() ? "Dê um nome à rotina." : null}>
        {(props) => <input {...props} value={draft.name} maxLength={80} autoComplete="off" onChange={(event) => change({ name: event.target.value })} />}
      </Field>
      <Field label="Nota (opcional)">
        {(props) => <textarea {...props} rows={2} maxLength={200} value={draft.note} onChange={(event) => change({ note: event.target.value })} />}
      </Field>
      <Section title="Exercícios">
        {draft.exercises.length === 0 && <p className={problem ? "problem" : "hint"}>Adicione pelo menos um exercício.</p>}
        <ol className="rows editor">
          {draft.exercises.map((spec, i) => (
            <Spec
              key={spec.exerciseId}
              spec={spec}
              open={open === spec.exerciseId}
              first={i === 0}
              last={i === draft.exercises.length - 1}
              showProblem={tried}
              onOpen={() => setOpen(open === spec.exerciseId ? null : spec.exerciseId)}
              onChange={(patch) =>
                store.editDraft((current) => ({
                  ...current,
                  exercises: current.exercises.map((other) => (other.exerciseId === spec.exerciseId ? { ...other, ...patch } : other)),
                }))
              }
              onMove={(step) => store.editDraft((current) => moveRoutineExercise(current, i, i + step))}
              onReplace={() => setReplacing(spec.exerciseId)}
              onRemove={() => {
                const before = draft;
                change({ exercises: draft.exercises.filter((other) => other !== spec) });
                notify("Exercício removido da rotina.", () => store.editDraft((current) => (current.id === before.id ? before : current)));
              }}
            />
          ))}
        </ol>
        <Button icon="plus" onClick={() => setSheet("add")}>
          Adicionar exercícios
        </Button>
      </Section>
      {problem && (
        <p className="problem" role="alert">
          <Icon name="alert" size={20} />
          {problem}
        </p>
      )}
      {outdated && (
        <p className="problem">
          <Icon name="alert" size={20} />
          Esta rotina mudou depois que você abriu o rascunho. Salve como uma nova para manter as duas.
        </p>
      )}
      <div className="actions stick">
        {outdated ? (
          <Button kind="primary" icon="copy" onClick={() => save({ asCopy: true })}>
            Salvar como nova rotina
          </Button>
        ) : (
          <Button kind="primary" icon="check" onClick={() => save()}>
            Salvar rotina
          </Button>
        )}
      </div>

      {sheet === "add" && (
        <ExercisePicker
          title="Adicionar à rotina"
          multiple
          exclude={draft.exercises.map((spec) => spec.exerciseId)}
          onClose={close}
          onPick={(ids) => {
            store.editDraft((current) => addRoutineExercises(current, ids));
            close();
          }}
        />
      )}
      {replacing && (
        <ExercisePicker
          title="Trocar exercício"
          near={replacing}
          exclude={draft.exercises.map((spec) => spec.exerciseId)}
          onClose={() => setReplacing(null)}
          onPick={([id]) => {
            attempt(() => store.editDraft((current) => replaceRoutineExercise(current, replacing, id)));
            setOpen(id);
            setReplacing(null);
          }}
        />
      )}
      {sheet === "discard" && (
        <Confirm title="Descartar o rascunho?" action="Descartar rascunho" cancel="Continuar editando" onClose={close} onConfirm={leave}>
          {isNew ? "A rotina nova não será criada." : "A rotina continua como estava antes de você editar."}
        </Confirm>
      )}
    </div>
  );
}

function Spec({ spec, open, first, last, showProblem, onOpen, onChange, onMove, onReplace, onRemove }) {
  const exercise = useApp().catalog.get(spec.exerciseId);
  const wrong = showProblem && !specValid(spec);
  const count = (name) => ({
    inputMode: "numeric",
    autoComplete: "off",
    value: spec[name] || "",
    onFocus: (event) => event.target.select(),
    onChange: (event) => onChange({ [name]: parseReps(event.target.value) ?? 0 }),
  });
  return (
    <li>
      <div className="spec">
        <button type="button" className="row" aria-expanded={open} onClick={onOpen}>
          <span className="row-text">
            <strong>{exercise.name}</strong>
            <small>
              {scheme(spec)} · {spec.restSeconds ? `descanso ${restLabel(spec.restSeconds)}` : "sem descanso"}
            </small>
          </span>
        </button>
        <IconButton icon="up" label={`Subir ${exercise.name}`} disabled={first} onClick={() => onMove(-1)} />
        <IconButton icon="lower" label={`Descer ${exercise.name}`} disabled={last} onClick={() => onMove(1)} />
      </div>
      {open && (
        <div className="spec-fields">
          <Field label="Séries">{(props) => <input {...props} {...count("sets")} />}</Field>
          <Field label="Repetições">{(props) => <input {...props} {...count("reps")} />}</Field>
          <Field label="Até (opcional)">
            {(props) => (
              <input
                {...props}
                {...count("repsMax")}
                onChange={(event) => onChange({ repsMax: event.target.value.trim() ? (parseReps(event.target.value) ?? 0) : undefined })}
              />
            )}
          </Field>
          <Field label="Descanso">
            {(props) => (
              <select {...props} value={spec.restSeconds} onChange={(event) => onChange({ restSeconds: Number(event.target.value) })}>
                {[...new Set([...RESTS, spec.restSeconds])]
                  .sort((a, b) => a - b)
                  .map((seconds) => (
                    <option key={seconds} value={seconds}>
                      {restLabel(seconds)}
                    </option>
                  ))}
              </select>
            )}
          </Field>
          <div className="wide">
            <Field label="Nota (opcional)">
              {(props) => <input {...props} maxLength={200} autoComplete="off" value={spec.note ?? ""} onChange={(event) => onChange({ note: event.target.value })} />}
            </Field>
          </div>
          {wrong && (
            <p className="problem wide">
              <Icon name="alert" size={18} />
              Use de 1 a 20 séries e de 1 a 1.000 repetições. O segundo número de repetições precisa ser maior que o primeiro.
            </p>
          )}
          <div className="actions wide">
            <Button kind="text" icon="replace" onClick={onReplace}>
              Trocar
            </Button>
            <Button kind="text" icon="remove" onClick={onRemove}>
              Remover
            </Button>
          </div>
        </div>
      )}
    </li>
  );
}
