import { useMemo, useState } from "react";
import { useApp } from "../app.mjs";
import { byRecent, isWarmup, workoutRecords, workoutSummary } from "../domain/history.mjs";
import { plural } from "../domain/numbers.mjs";
import { barFor } from "../domain/plates.mjs";
import { duration, hourLabel } from "../domain/time.mjs";
import { kilos, setText } from "../domain/text.mjs";
import { lastSetTime, reviewWorkout, sessionChanges } from "../domain/workout.mjs";
import { back, go, useRoute } from "../router.mjs";
import { Barbell } from "../ui/Barbell.jsx";
import { Button, Field, Header, Icon, LinkButton, Section, Toggle } from "../ui/base.jsx";
import { DoneSets, WorkoutFacts } from "../ui/plan.jsx";

export function Finish() {
  const { state, store, catalog, attempt } = useApp();
  const { active, workspace } = state;
  const [now] = useState(Date.now);
  const last = lastSetTime(active, now);
  const [atLast, setAtLast] = useState(last !== null);
  const [withRoutine, setWithRoutine] = useState(false);
  const review = useMemo(() => reviewWorkout(active), [active]);
  const routine = workspace.routines.find((other) => other.id === active.routineId);
  const changes = routine && sessionChanges(routine, active);
  const endedAt = atLast && last ? last : now;
  const edit = (patch) => store.edit((session) => ({ ...session, ...patch }));
  const empty = !review.included.length;

  const save = () =>
    attempt(() => {
      const workout = store.finish({ endedAt: atLast && last ? last : undefined, updateRoutine: withRoutine });
      navigator.storage?.persist?.().catch(() => {});
      go(`/treino/resumo/${workout.id}`, { replace: true });
    });
  return (
    <div className="page narrow">
      <Header title="Finalizar treino" parent="/treino" />
      <WorkoutFacts time={endedAt - active.startedAt} sets={review.included.filter((set) => !isWarmup(set)).length} volume={review.volume} />
      {last && (
        <div className="choices" role="group" aria-label="Quando o treino terminou">
          <button type="button" aria-pressed={atLast} onClick={() => setAtLast(true)}>
            Terminou às {hourLabel(last)}, na última série
          </button>
          <button type="button" aria-pressed={!atLast} onClick={() => setAtLast(false)}>
            Terminou agora
          </button>
        </div>
      )}
      <Field label="Nome do treino" error={active.title.trim() ? null : "Dê um nome ao treino."}>
        {(props) => <input {...props} value={active.title} maxLength={80} onChange={(event) => edit({ title: event.target.value })} />}
      </Field>
      <Field label="Como foi? (opcional)">
        {(props) => <textarea {...props} rows={3} maxLength={2000} value={active.note} onChange={(event) => edit({ note: event.target.value })} />}
      </Field>

      <Section title="O que vai para o histórico">
        {review.left > 0 && (
          <p className="problem">
            <Icon name="alert" size={20} />
            {plural(review.left, "série sem concluir fica", "séries sem concluir ficam")} de fora.
          </p>
        )}
        <ul className="rows">
          {review.exercises.map(({ exerciseId, sets }) => {
            const exercise = catalog.get(exerciseId);
            return (
              <li key={exerciseId} className="row">
                <span className="row-text">
                  <strong>{exercise.name}</strong>
                  {sets.length ? <DoneSets sets={sets} exercise={exercise} /> : <small>Nenhuma série concluída</small>}
                </span>
              </li>
            );
          })}
        </ul>
      </Section>
      {changes && (
        <Toggle
          label={`Atualizar a rotina ${routine.name}`}
          detail={describe(changes, catalog)}
          checked={withRoutine}
          onChange={setWithRoutine}
        />
      )}
      <div className="actions stick">
        <Button onClick={() => back("/treino")}>Voltar ao treino</Button>
        <Button kind="primary" icon="check" disabled={empty || !active.title.trim()} onClick={save}>
          Salvar treino
        </Button>
      </div>
      {empty && <p className="hint">Conclua pelo menos uma série para salvar.</p>}
    </div>
  );
}

function describe({ added, removed, resized, reordered }, catalog) {
  const names = (ids) => ids.map((id) => catalog.get(id).name).join(", ");
  return [
    added.length && `Entra ${names(added)}`,
    removed.length && `Sai ${names(removed)}`,
    ...resized.map(({ exerciseId, from, to }) => `${catalog.get(exerciseId).name}: de ${from} para ${to} séries`),
    reordered && "Nova ordem",
  ]
    .filter(Boolean)
    .join(". ");
}

export function Summary() {
  const { state, catalog } = useApp();
  const { path } = useRoute();
  const { workouts } = state.workspace;
  const workout = workouts.find((other) => other.id === path.split("/")[3]);
  if (!workout) return <Gone />;
  const { sets, volume, duration: time } = workoutSummary(workout);
  const records = workoutRecords(workouts, workout);
  const before = workouts
    .filter((other) => other.routineId && other.routineId === workout.routineId && byRecent(workout, other) < 0)
    .sort(byRecent)[0];
  const best = records.map((record) => ({ ...record, exercise: catalog.get(record.exerciseId) })).find(({ exercise }) => barFor(exercise, 0, state.settings));
  const load = best && barFor(best.exercise, best.set.weight, state.settings);
  return (
    <div className="page narrow">
      <Header title="Treino salvo" detail={workout.title} />
      {load && <Barbell perSide={load.perSide} sides={load.sides} curved={best.exercise.load === "ez"} />}
      <WorkoutFacts time={time} sets={sets} volume={volume} />
      {before && <LastTime workout={before} />}
      {records.length > 0 && (
        <Section title={plural(records.length, "recorde", "recordes")}>
          <ul className="rows">
            {records.map(({ exerciseId, kind, set }) => {
              const exercise = catalog.get(exerciseId);
              return (
                <li key={exerciseId} className="row">
                  <Icon name="record" />
                  <span className="row-text">
                    <strong>{exercise.name}</strong>
                    <small className="digits">
                      {setText(set, exercise)}, {kind === "weight" ? "a maior carga até hoje" : "mais repetições com essa carga"}
                    </small>
                  </span>
                </li>
              );
            })}
          </ul>
        </Section>
      )}
      <div className="actions">
        <LinkButton to="/" kind="primary">
          Voltar para Hoje
        </LinkButton>
        <LinkButton to={`/historico/${workout.id}`}>Ver o treino</LinkButton>
      </div>
    </div>
  );
}

function LastTime({ workout }) {
  const { sets, volume, duration: time } = workoutSummary(workout);
  return (
    <p className="hint">
      Na vez anterior: {duration(time)}, {plural(sets, "série", "séries")} e {kilos(volume)}.
    </p>
  );
}

const Gone = () => (
  <div className="page narrow">
    <Header title="Treino não encontrado" parent="/historico" />
    <LinkButton to="/historico">Ver o histórico</LinkButton>
  </div>
);
