import { useEffect, useMemo, useRef, useState } from "react";
import { useApp } from "../app.mjs";
import { isAssisted, loadHint, loadStep, loadUnit } from "../domain/catalog.mjs";
import { bestRecord, exerciseSessions, isWarmup } from "../domain/history.mjs";
import { parseReps, parseWeight, setProblem, stepReps, stepWeight, validSet } from "../domain/numbers.mjs";
import { barFor } from "../domain/plates.mjs";
import { restLabel } from "../domain/time.mjs";
import { handsText, platesText, scheme, setText } from "../domain/text.mjs";
import {
  addExercise,
  addSet,
  editSet,
  focusedExercise,
  moveExercise,
  nextExercise,
  nextPending,
  removeExercise,
  removeSet,
  replaceExercise,
  runRest,
  setsOf,
  setWarmup,
  toggleSet,
} from "../domain/workout.mjs";
import { go } from "../router.mjs";
import { prepareSound } from "../ui/alert.mjs";
import { Barbell } from "../ui/Barbell.jsx";
import { Button, Confirm, Empty, Field, Header, Icon, IconButton, LinkButton, Menu, Sheet } from "../ui/base.jsx";
import { Elapsed } from "../ui/clock.jsx";
import { ExercisePicker } from "../ui/ExercisePicker.jsx";
import { Stepper } from "../ui/Stepper.jsx";

const RESTS = [0, 30, 45, 60, 90, 120, 150, 180, 240, 300];

/** The phone usually lies on a bench between sets, so the screen stays on. */
function useWakeLock(enabled) {
  useEffect(() => {
    if (!enabled || !navigator.wakeLock) return;
    let lock = null;
    let ended = false;
    const hold = async () => {
      if (document.visibilityState !== "visible") return;
      try {
        lock = await navigator.wakeLock.request("screen");
        if (ended) lock.release();
      } catch {
        // Low battery or not allowed: the screen just follows the system.
      }
    };
    hold();
    document.addEventListener("visibilitychange", hold);
    return () => {
      ended = true;
      lock?.release();
      document.removeEventListener("visibilitychange", hold);
    };
  }, [enabled]);
}

export function Workout() {
  const { state, store, catalog, attempt, notify } = useApp();
  const { active, workspace, settings } = state;
  const { workouts } = workspace;
  const [sheet, setSheet] = useState(null);
  const close = () => setSheet(null);
  useWakeLock(settings.keepAwake);

  const exerciseId = focusedExercise(active);
  const spec = active.exercises.find((other) => other.exerciseId === exerciseId);
  const at = active.exercises.indexOf(spec);
  const name = exerciseId && catalog.get(exerciseId).name;
  const own = exerciseId ? setsOf(active, exerciseId) : [];
  const done = active.sets.filter((set) => set.done).length;
  const focus = (id) => {
    store.edit((session) => ({ ...session, focus: id }));
    close();
  };

  // A pressed button goes away together with its exercise. Then the next one takes the focus.
  const shown = useRef(exerciseId);
  useEffect(() => {
    if (shown.current !== exerciseId && document.activeElement === document.body)
      document.querySelector(".current h2")?.focus({ preventScroll: true });
    shown.current = exerciseId;
  }, [exerciseId]);

  /** Applies a change that can be taken back while its notice is on screen. */
  const change = (edit, message) => {
    const before = active;
    store.edit(edit);
    const after = store.get().active;
    notify(message, () => {
      if (store.get().active === after) store.edit(() => before);
      else notify("O treino já mudou depois disso. Nada foi desfeito.");
    });
  };

  return (
    <div className="page workout">
      <Header
        title={active.title}
        parent="/"
        detail={
          <>
            <Elapsed since={active.startedAt} /> · {done} de {active.sets.length}
            <span className="roomy"> séries</span>
          </>
        }
      >
        <LinkButton to="/treino/finalizar">Finalizar</LinkButton>
        <IconButton icon="more" label="Opções do treino" onClick={() => setSheet("workout")} />
      </Header>

      <div className="workout-columns">
        {active.exercises.length > 0 && (
          <div className="workout-list">
            <ExerciseList current={exerciseId} onPick={focus} />
            <Button icon="plus" kind="text" onClick={() => setSheet("add")}>
              Adicionar exercício
            </Button>
          </div>
        )}
        {exerciseId ? (
          <div>
            <Strip current={exerciseId} onPick={focus} onList={() => setSheet("list")} />
            <Current
              key={exerciseId}
              spec={spec}
              onMenu={() => setSheet("exercise")}
              onNote={() => setSheet("note")}
              onFocus={focus}
              onRemoveSet={(set, label) => change((session) => removeSet(session, set.id), `${label} saiu do treino.`)}
            />
          </div>
        ) : (
          <Empty title="Este treino ainda não tem exercícios">
            <p>Escolha o primeiro. Você pode adicionar outros a qualquer momento.</p>
            <Button kind="primary" icon="plus" onClick={() => setSheet("add")}>
              Adicionar exercício
            </Button>
          </Empty>
        )}
      </div>

      {sheet === "list" && (
        <Sheet
          title="Exercícios do treino"
          onClose={close}
          footer={
            <Button icon="plus" onClick={() => setSheet("add")}>
              Adicionar exercício
            </Button>
          }
        >
          <ExerciseList current={exerciseId} onPick={focus} />
        </Sheet>
      )}
      {sheet === "add" && (
        <ExercisePicker
          title="Adicionar ao treino"
          multiple
          exclude={active.exercises.map((other) => other.exerciseId)}
          onClose={close}
          onPick={(ids) => {
            store.edit((session) => ({
              ...ids.reduce((all, id) => addExercise(all, { exerciseId: id }, workouts), session),
              focus: ids[0],
            }));
            close();
          }}
        />
      )}
      {sheet === "replace" && (
        <ExercisePicker
          title={`Trocar ${name}`}
          near={exerciseId}
          exclude={active.exercises.map((other) => other.exerciseId)}
          onClose={close}
          onPick={([id]) => {
            close();
            attempt(() => change((session) => replaceExercise(session, exerciseId, id, workouts), `${name} deu lugar a ${catalog.get(id).name}.`));
          }}
        />
      )}
      {sheet === "exercise" && (
        <Menu
          title={name}
          onClose={close}
          actions={[
            { icon: "replace", label: "Trocar exercício", detail: "O que já foi concluído continua no treino", onSelect: () => setSheet("replace") },
            { icon: "note", label: spec.note ? "Editar nota" : "Escrever nota", detail: "Ajuste do banco, pegada, o que quiser lembrar", onSelect: () => setSheet("note") },
            { icon: "timer", label: "Tempo de descanso", detail: restLabel(spec.restSeconds), onSelect: () => setSheet("rest") },
            spec.restSeconds > 0 && {
              icon: "play",
              label: "Iniciar descanso agora",
              onSelect: () => {
                prepareSound();
                store.edit((session) => runRest(session, spec.restSeconds));
              },
            },
            at > 0 && { icon: "up", label: "Fazer antes", onSelect: () => store.edit((session) => moveExercise(session, exerciseId, -1)) },
            at < active.exercises.length - 1 && { icon: "lower", label: "Fazer depois", onSelect: () => store.edit((session) => moveExercise(session, exerciseId, 1)) },
            { icon: "history", label: "Ver histórico do exercício", onSelect: () => go(`/exercicios/${exerciseId}`) },
            {
              icon: "remove",
              label: "Remover do treino",
              onSelect: () =>
                own.some((set) => set.done)
                  ? setSheet("remove")
                  : change((session) => removeExercise(session, exerciseId), `${name} saiu do treino.`),
            },
          ]}
        />
      )}
      {sheet === "remove" && (
        <Confirm
          title={`Remover ${name}?`}
          action="Remover exercício"
          onClose={close}
          onConfirm={() => change((session) => removeExercise(session, exerciseId), `${name} saiu do treino.`)}
        >
          As séries que você já concluiu dele também saem deste treino.
        </Confirm>
      )}
      {sheet === "rest" && (
        <Sheet title="Tempo de descanso" onClose={close}>
          <p className="hint">Começa sozinho ao concluir uma série{active.routineId ? " e fica salvo na rotina" : ""}.</p>
          <div className="choices" role="group" aria-label="Tempo de descanso">
            {[...new Set([...RESTS, spec.restSeconds])]
              .sort((a, b) => a - b)
              .map((seconds) => (
                <button
                  key={seconds}
                  type="button"
                  aria-pressed={seconds === spec.restSeconds}
                  onClick={() => {
                    attempt(() => store.editPlan(exerciseId, { restSeconds: seconds }));
                    close();
                  }}
                >
                  {restLabel(seconds)}
                </button>
              ))}
          </div>
        </Sheet>
      )}
      {sheet === "note" && (
        <NoteSheet
          name={name}
          value={spec.note ?? ""}
          inRoutine={!!active.routineId}
          onClose={close}
          onSave={(note) => {
            attempt(() => store.editPlan(exerciseId, { note }));
            close();
          }}
        />
      )}
      {sheet === "workout" && (
        <Menu
          title={active.title}
          onClose={close}
          actions={[
            { icon: "plus", label: "Adicionar exercício", onSelect: () => setSheet("add") },
            { icon: "remove", label: "Descartar treino", onSelect: () => setSheet("discard") },
          ]}
        />
      )}
      {sheet === "discard" && (
        <Confirm
          title="Descartar este treino?"
          action="Descartar treino"
          cancel="Continuar treinando"
          onClose={close}
          onConfirm={() => attempt(() => store.discard(), "Treino descartado.")}
        >
          {done
            ? `${done === 1 ? "A série concluída" : `As ${done} séries concluídas`} não ${done === 1 ? "vai" : "vão"} para o histórico. Não dá para desfazer.`
            : "Nenhuma série foi concluída ainda. Não dá para desfazer."}
        </Confirm>
      )}
    </div>
  );
}

const progress = (active, exerciseId) => {
  const sets = setsOf(active, exerciseId);
  return { done: sets.filter((set) => set.done).length, total: sets.length };
};

/** One segment per exercise: how far the workout has come, and a way to jump. */
function Strip({ current, onPick, onList }) {
  const { state, catalog } = useApp();
  const { active } = state;
  return (
    <div className="strip">
      <ol aria-label="Exercícios do treino">
        {active.exercises.map(({ exerciseId }) => {
          const { done, total } = progress(active, exerciseId);
          return (
            <li key={exerciseId}>
              <button
                type="button"
                aria-current={exerciseId === current ? "step" : undefined}
                aria-label={`${catalog.get(exerciseId).name}, ${done} de ${total} séries`}
                onClick={() => onPick(exerciseId)}
              >
                <span>
                  <span style={{ transform: `scaleX(${total ? done / total : 0})` }} />
                </span>
              </button>
            </li>
          );
        })}
      </ol>
      <IconButton icon="list" label="Ver todos os exercícios" onClick={onList} />
    </div>
  );
}

function ExerciseList({ current, onPick }) {
  const { state, catalog } = useApp();
  const { active } = state;
  return (
    <ol className="rows">
      {active.exercises.map((spec) => {
        const { done, total } = progress(active, spec.exerciseId);
        return (
          <li key={spec.exerciseId}>
            <button type="button" className="row" aria-current={spec.exerciseId === current ? "step" : undefined} onClick={() => onPick(spec.exerciseId)}>
              <span className="row-text">
                <strong>{catalog.get(spec.exerciseId).name}</strong>
                <small>{scheme(spec)}</small>
              </span>
              {total > 0 && done === total ? (
                <span className="row-end">
                  <Icon name="check" size={20} />
                  <span className="sr">concluído</span>
                </span>
              ) : (
                <span className="row-end digits">
                  {done}/{total}
                </span>
              )}
            </button>
          </li>
        );
      })}
    </ol>
  );
}

function NoteSheet({ name, value, inRoutine, onSave, onClose }) {
  const [text, setText] = useState(value);
  return (
    <Sheet
      title={`Nota de ${name}`}
      onClose={onClose}
      footer={
        <Button kind="primary" onClick={() => onSave(text.trim())}>
          Salvar nota
        </Button>
      }
    >
      <Field label="Nota" hint={inRoutine ? "Aparece sempre que este exercício vier nesta rotina." : "Vale para este treino."}>
        {(field) => <textarea {...field} rows={3} maxLength={200} value={text} onChange={(event) => setText(event.target.value)} />}
      </Field>
    </Sheet>
  );
}

function Current({ spec, onMenu, onNote, onFocus, onRemoveSet }) {
  const { state, store, catalog } = useApp();
  const { active, workspace, settings } = state;
  const { exerciseId } = spec;
  const exercise = catalog.get(exerciseId);
  const sessions = useMemo(() => exerciseSessions(workspace.workouts, exerciseId), [workspace.workouts, exerciseId]);
  const earlier = useMemo(() => sessions.flatMap((session) => session.sets), [sessions]);
  const [picked, setPicked] = useState(null);
  const [problem, setProblemText] = useState(null);
  const inputs = { weight: useRef(null), reps: useRef(null) };

  const sets = setsOf(active, exerciseId);
  const pending = nextPending(active, exerciseId);
  const current = sets.find((set) => set.id === picked) ?? pending;
  const next = nextExercise(active, exerciseId);
  const last = sessions[0];

  // Working sets are counted. Warm-ups only need a number when there are several.
  const labels = new Map();
  const before = new Map();
  for (const warmup of [true, false])
    sets
      .filter((set) => isWarmup(set) === warmup)
      .forEach((set, i, own) => {
        labels.set(set.id, warmup && own.length === 1 ? "Aquecimento" : `${warmup ? "Aquecimento" : "Série"} ${i + 1}`);
        before.set(set.id, last?.all.filter((old) => isWarmup(old) === warmup)[i]);
      });

  const done = sets.filter((set) => set.done && validSet(set) && !isWarmup(set));
  const record = isAssisted(exerciseId)
    ? null
    : bestRecord(earlier, done.map((set) => ({ id: set.id, weight: parseWeight(set.weight), reps: parseReps(set.reps) })));

  const edit = (patch) => {
    setPicked(current.id);
    setProblemText(null);
    // The value comes from the newest state: holding a button steps many times.
    store.edit((session) => {
      const now = session.sets.find((set) => set.id === current.id);
      return editSet(session, current.id, typeof patch === "function" ? patch(now) : patch);
    });
  };
  const complete = (set) => {
    const wrong = setProblem(set);
    if (wrong) {
      setPicked(set.id);
      setProblemText(wrong.text);
      requestAnimationFrame(() => inputs[wrong.field].current?.focus());
      return;
    }
    prepareSound();
    // This closes the keyboard on a phone. A pressed button keeps the focus.
    if (document.activeElement?.matches("input")) document.activeElement.blur();
    store.edit((session) => toggleSet(session, set.id));
    setPicked(null);
    setProblemText(null);
  };

  const name = (id) => labels.get(id).toLowerCase();
  const main =
    current && !current.done
      ? { icon: "check", label: `Concluir ${name(current.id)}`, run: () => complete(current) }
      : pending
        ? { icon: "forward", label: `Ir para ${isWarmup(pending) ? "o" : "a"} ${name(pending.id)}`, run: () => setPicked(null) }
        : next
          ? { icon: "forward", label: `Ir para ${catalog.get(next).name}`, run: () => onFocus(next) }
          : { icon: "check", label: "Finalizar treino", run: () => go("/treino/finalizar") };

  const weight = current ? parseWeight(current.weight) : null;
  const bar = barFor(exercise, weight ?? 0, settings);
  const load = weight === null ? null : bar ? platesText(bar) : handsText(weight, exercise);

  return (
    <article className="current">
      <div className="current-title">
        <div>
          <h2 tabIndex={-1}>{exercise.name}</h2>
          <p>
            {scheme(spec)} · {spec.restSeconds ? `descanso ${restLabel(spec.restSeconds)}` : "sem descanso"}
          </p>
        </div>
        <IconButton icon="more" label={`Opções de ${exercise.name}`} onClick={onMenu} />
      </div>
      {spec.note && (
        <button type="button" className="note" onClick={onNote}>
          <Icon name="note" size={20} />
          <span>{spec.note}</span>
        </button>
      )}

      {current && (
        <>
          {bar && <Barbell perSide={weight === null ? [] : bar.perSide} sides={bar.sides} curved={exercise.load === "ez"} />}
          <p className="load-text" aria-live="polite">
            {load ?? (last ? "" : loadHint(exercise))}
          </p>
          <div className="steppers">
            <Stepper
              inputRef={inputs.weight}
              label={`Carga em ${loadUnit(exercise)}, ${name(current.id)}`}
              unit={loadUnit(exercise)}
              inputMode="decimal"
              enterKeyHint="next"
              less="Diminuir carga"
              more="Aumentar carga"
              value={current.weight}
              onChange={(text) => edit({ weight: text })}
              onStep={(direction) => edit((set) => ({ weight: stepWeight(set.weight, direction * loadStep(exercise)) }))}
              onEnter={() => inputs.reps.current.focus()}
            />
            <Stepper
              inputRef={inputs.reps}
              label={`Repetições, ${name(current.id)}`}
              unit={exercise.perSide ? "repetições por lado" : "repetições"}
              inputMode="numeric"
              enterKeyHint="done"
              less="Diminuir repetições"
              more="Aumentar repetições"
              value={current.reps}
              onChange={(text) => edit({ reps: text })}
              onStep={(direction) => edit((set) => ({ reps: stepReps(set.reps, direction) }))}
              onEnter={() => complete(current)}
            />
          </div>
        </>
      )}
      {!current && sets.length > 0 && <p className="finished">Todas as séries concluídas.</p>}
      {problem && (
        <p className="problem" role="alert">
          <Icon name="alert" size={20} />
          {problem}
        </p>
      )}
      <Button kind="primary" icon={main.icon} onClick={main.run}>
        {main.label}
      </Button>

      <ol className="sets" aria-label={`Séries de ${exercise.name}`}>
        {sets.map((set) => {
          const label = labels.get(set.id);
          const old = before.get(set.id);
          const selected = set.id === current?.id;
          return (
            <li key={set.id} data-selected={selected || undefined} data-done={set.done || undefined}>
              <div className="set">
                <button
                  type="button"
                  className="set-pick"
                  aria-label={`${label}, ${set.weight || "sem carga"} kg por ${set.reps || "sem"} repetições${old ? `. Na última vez, ${setText(old, exercise)}` : ""}`}
                  aria-current={selected || undefined}
                  onClick={() => {
                    setPicked(set.id);
                    setProblemText(null);
                  }}
                >
                  <span className="set-label">{isWarmup(set) ? <abbr title={label}>A{label.slice(12)}</abbr> : label.slice(6)}</span>
                  <span className="set-value digits">
                    {set.weight || "–"} kg × {set.reps || "–"}
                  </span>
                  <span className="set-before digits">{old ? setText(old, exercise) : ""}</span>
                </button>
                <button
                  type="button"
                  className="check"
                  aria-pressed={set.done}
                  aria-label={`${set.done ? "Desmarcar" : "Concluir"} ${label.toLowerCase()}`}
                  onClick={() => (set.done ? store.edit((session) => toggleSet(session, set.id)) : complete(set))}
                >
                  <span>{set.done && <Icon name="check" size={20} />}</span>
                </button>
              </div>
              {record?.set.id === set.id && (
                <p className="record">
                  <Icon name="record" size={18} />
                  {record.kind === "weight" ? "Recorde de carga" : "Recorde de repetições"}
                </p>
              )}
              {selected && picked === set.id && (
                <div className="set-actions">
                  <Button kind="text" onClick={() => store.edit((session) => setWarmup(session, set.id, !isWarmup(set)))}>
                    {isWarmup(set) ? "Contar como série" : "Marcar como aquecimento"}
                  </Button>
                  <Button kind="text" onClick={() => onRemoveSet(set, label)}>
                    Remover
                  </Button>
                </div>
              )}
            </li>
          );
        })}
      </ol>
      <div className="add-sets">
        <Button kind="text" icon="plus" onClick={() => store.edit((session) => addSet(session, exerciseId))}>
          Série
        </Button>
        <Button kind="text" icon="plus" onClick={() => store.edit((session) => addSet(session, exerciseId, true))}>
          Aquecimento
        </Button>
      </div>
      {!last && load !== null && <p className="hint">{loadHint(exercise)}</p>}
    </article>
  );
}
