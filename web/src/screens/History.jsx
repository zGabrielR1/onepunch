import { useMemo, useState } from "react";
import { useApp } from "../app.mjs";
import { monthGrid, searchWorkouts, workoutRecords, workoutSummary } from "../domain/history.mjs";
import { plural } from "../domain/numbers.mjs";
import { dayLabel, duration, hourLabel, longDay, monthLabel, startOfDay } from "../domain/time.mjs";
import { kilos } from "../domain/text.mjs";
import { Button, Empty, Header, Hint, Icon, IconButton } from "../ui/base.jsx";
import { SearchField } from "../ui/ExercisePicker.jsx";
import { DoneSets, WorkoutFacts } from "../ui/plan.jsx";

const DAYS = ["S", "T", "Q", "Q", "S", "S", "D"];
const SHOWN = 100;

export function History({ id }) {
  const { state } = useApp();
  const workout = state.workspace.workouts.find((other) => other.id === id);
  return (
    <div className="page split" data-open={!!id || undefined}>
      <HistoryList current={id} />
      {id && (workout ? <WorkoutDetail key={id} workout={workout} /> : <Missing />)}
      {!id && state.workspace.workouts.length > 0 && <Hint>Escolha um treino para ver cada série.</Hint>}
    </div>
  );
}

const Missing = () => (
  <div className="split-detail">
    <Header title="Treino não encontrado" parent="/historico" />
  </div>
);

// The month stays where it was while the user opens workouts and comes back.
let lastMonth = null;

function HistoryList({ current }) {
  const { state, catalog } = useApp();
  const { workouts } = state.workspace;
  const [query, setQuery] = useState("");
  const [month, setMonthState] = useState(() => lastMonth ?? workouts[0]?.endedAt ?? Date.now());
  const [day, setDay] = useState(null);
  const grid = useMemo(() => monthGrid(workouts, month), [workouts, month]);
  const setMonth = (time) => {
    lastMonth = time;
    setMonthState(time);
    setDay(null);
  };
  const shown = useMemo(
    () =>
      query.trim()
        ? searchWorkouts(workouts, catalog, { query })
        : searchWorkouts(workouts, catalog, { from: grid.start, until: grid.end - 1 }).filter(
            (workout) => day === null || startOfDay(workout.endedAt) === day,
          ),
    [workouts, catalog, query, grid, day],
  );
  if (!workouts.length)
    return (
      <div className="split-list">
        <Header title="Histórico" />
        <Empty title="Nenhum treino concluído ainda">
          <p>Quando você salvar o primeiro, ele aparece aqui com cada série, carga e repetição.</p>
        </Empty>
      </div>
    );
  return (
    <div className="split-list">
      <Header title="Histórico" detail={plural(workouts.length, "treino", "treinos")} />
      <SearchField label="Buscar treino, exercício ou nota" value={query} onChange={setQuery} />
      {!query.trim() && (
        <div className="calendar">
          <div className="calendar-title">
            <h2 aria-live="polite">{monthLabel(grid.start)}</h2>
            <IconButton icon="back" label="Mês anterior" onClick={() => setMonth(grid.start - 1)} />
            <IconButton icon="forward" label="Próximo mês" disabled={grid.end > Date.now()} onClick={() => setMonth(grid.end)} />
          </div>
          <div className="calendar-grid">
            {DAYS.map((letter, i) => (
              <span key={i} aria-hidden="true">
                {letter}
              </span>
            ))}
            {grid.weeks.flat().map((cell) => {
              const number = new Date(cell.time).getDate();
              if (!cell.inMonth) return <span key={cell.time} />;
              if (!cell.workouts.length)
                return (
                  <span key={cell.time} className="day">
                    {number}
                  </span>
                );
              return (
                <button
                  key={cell.time}
                  type="button"
                  className="day"
                  data-trained
                  aria-pressed={day === cell.time}
                  aria-label={`${longDay(cell.time)}: ${cell.workouts.map((workout) => workout.title).join(", ")}`}
                  onClick={() => setDay(day === cell.time ? null : cell.time)}
                >
                  {number}
                </button>
              );
            })}
          </div>
        </div>
      )}
      <ul className="rows">
        {shown.slice(0, SHOWN).map((workout) => {
          const { sets, volume, duration: time } = workoutSummary(workout);
          return (
            <li key={workout.id}>
              <a className="row" href={`#/historico/${workout.id}`} aria-current={workout.id === current ? "true" : undefined}>
                <span className="row-text">
                  <strong>{workout.title}</strong>
                  <small>
                    {dayLabel(workout.endedAt)} · {duration(time)} · {plural(sets, "série", "séries")}
                    {volume > 0 && ` · ${kilos(volume)}`}
                  </small>
                </span>
              </a>
            </li>
          );
        })}
      </ul>
      {!shown.length && <p className="hint">{query.trim() ? "Nenhum treino com essa busca." : "Nenhum treino neste mês."}</p>}
      {shown.length > SHOWN && <p className="hint">Mostrando os {SHOWN} mais recentes. Escreva mais para filtrar.</p>}
    </div>
  );
}

function WorkoutDetail({ workout }) {
  const { state, store, catalog, begin } = useApp();
  const { sets, volume, duration: time, exercises } = workoutSummary(workout);
  const records = new Map(workoutRecords(state.workspace.workouts, workout).map((record) => [record.exerciseId, record]));
  return (
    <div className="split-detail">
      <Header title={workout.title} parent="/historico" detail={`${longDay(workout.endedAt)}, das ${hourLabel(workout.startedAt)} às ${hourLabel(workout.endedAt)}`} />
      <WorkoutFacts time={time} sets={sets} volume={volume} />
      {workout.note && <p className="quote">{workout.note}</p>}
      <ul className="rows">
        {exercises.map(({ exerciseId, sets: own }) => {
          const exercise = catalog.get(exerciseId);
          const record = records.get(exerciseId);
          return (
            <li key={exerciseId}>
              <a className="row" href={`#/exercicios/${exerciseId}`}>
                <span className="row-text">
                  <strong>{exercise.name}</strong>
                  <DoneSets sets={own} exercise={exercise} />
                  {record && (
                    <span className="record">
                      <Icon name="record" size={18} />
                      {record.kind === "weight" ? "Recorde de carga" : "Recorde de repetições"}
                    </span>
                  )}
                </span>
              </a>
            </li>
          );
        })}
      </ul>
      {!state.active && (
        <div className="actions">
          <Button icon="repeat" onClick={() => begin(() => store.repeat(workout))}>
            Repetir este treino
          </Button>
        </div>
      )}
    </div>
  );
}
