import { useMemo, useState } from "react";
import { useApp } from "../app.mjs";
import { isAssisted, loadHint } from "../domain/catalog.mjs";
import { bestSets, exerciseSeries, exerciseSessions, groupByExercise, isWarmup, topSet } from "../domain/history.mjs";
import { plural } from "../domain/numbers.mjs";
import { ago, dayLabel } from "../domain/time.mjs";
import { setsText, setText } from "../domain/text.mjs";
import { addExercise } from "../domain/workout.mjs";
import { go } from "../router.mjs";
import { Button, Header, Hint, IconButton, Menu, Section } from "../ui/base.jsx";
import { ExerciseForm } from "../ui/ExerciseForm.jsx";
import { ExerciseFilters, useExerciseSearch } from "../ui/ExercisePicker.jsx";
import { TopSetChart } from "../ui/TopSetChart.jsx";

export function Exercises({ id }) {
  const { catalog } = useApp();
  return (
    <div className="page split" data-open={!!id || undefined}>
      <ExerciseList current={id} />
      {id &&
        (catalog.has(id) ? (
          <ExerciseDetail key={id} id={id} />
        ) : (
          <div className="split-detail">
            <Header title="Exercício não encontrado" parent="/exercicios" />
          </div>
        ))}
      {!id && <Hint>Escolha um exercício para ver como fazer, as cargas e as sessões.</Hint>}
    </div>
  );
}

// Search and filters survive opening an exercise and coming back.
let lastFilter = {};

function ExerciseList({ current }) {
  const { state, catalog } = useApp();
  const { workouts } = state.workspace;
  const [creating, setCreating] = useState(false);
  const { filter, change, found } = useExerciseSearch(catalog.list, lastFilter);
  lastFilter = filter;
  // workouts are stored newest first, so the first one found is the latest.
  const latest = useMemo(() => {
    const tops = new Map();
    for (const workout of workouts)
      for (const { exerciseId, sets } of groupByExercise(workout.sets)) {
        if (tops.has(exerciseId)) continue;
        const working = sets.filter((set) => !isWarmup(set));
        tops.set(exerciseId, { set: topSet(working.length ? working : sets), time: workout.endedAt });
      }
    return tops;
  }, [workouts]);
  return (
    <div className="split-list">
      <Header title="Exercícios" detail={found.length === catalog.list.length ? null : plural(found.length, "resultado", "resultados")}>
        <Button icon="plus" onClick={() => setCreating(true)}>
          Criar
        </Button>
      </Header>
      <ExerciseFilters filter={filter} change={change} />
      <ul className="rows">
        {found.map((exercise) => {
          const last = latest.get(exercise.id);
          return (
            <li key={exercise.id}>
              <a className="row" href={`#/exercicios/${exercise.id}`} aria-current={exercise.id === current ? "true" : undefined}>
                <span className="row-text">
                  <strong>{exercise.name}</strong>
                  <small>
                    {exercise.target ?? exercise.muscle} · {exercise.equipment}
                  </small>
                </span>
                {last && (
                  <span className="row-end digits">
                    {setText(last.set, exercise)}
                    <small>{ago(last.time)}</small>
                  </span>
                )}
              </a>
            </li>
          );
        })}
      </ul>
      {!found.length && (
        <>
          <p className="hint">Nenhum exercício com esses filtros.</p>
          <div className="actions">
            <Button onClick={() => change({ query: "", group: "", equipment: "" })}>Limpar filtros</Button>
          </div>
        </>
      )}
      {creating && (
        <ExerciseForm
          exercise={{ name: filter.query.trim(), muscle: filter.group, equipment: filter.equipment }}
          onClose={() => setCreating(false)}
          onSaved={(exercise) => go(`/exercicios/${exercise.id}`)}
        />
      )}
    </div>
  );
}

const SHOWN = 20;

function ExerciseDetail({ id }) {
  const { state, store, catalog, begin, attempt } = useApp();
  const { active, workspace } = state;
  const exercise = catalog.get(id);
  const sessions = useMemo(() => exerciseSessions(workspace.workouts, id), [workspace.workouts, id]);
  const best = useMemo(() => bestSets(workspace.workouts, id), [workspace.workouts, id]);
  const series = useMemo(() => exerciseSeries(workspace.workouts, id), [workspace.workouts, id]);
  const [shown, setShown] = useState(SHOWN);
  const [sheet, setSheet] = useState(null);
  const inWorkout = active?.exercises.some((spec) => spec.exerciseId === id);
  const add = () => store.edit((session) => ({ ...addExercise(session, { exerciseId: id }, workspace.workouts), focus: id }));
  const others = exercise.secondary.join(" e ").toLowerCase();
  return (
    <div className="split-detail">
      <Header title={exercise.name} parent="/exercicios" detail={`${exercise.target ?? exercise.muscle} · ${exercise.equipment}`}>
        {exercise.custom && <IconButton icon="more" label={`Opções de ${exercise.name}`} onClick={() => setSheet("menu")} />}
      </Header>
      {exercise.description && <p className="lead">{exercise.description}</p>}
      <p className="hint">
        {others && `Também trabalha ${others}. `}
        {loadHint(exercise)}
      </p>
      <div className="actions">
        {active ? (
          <Button
            icon={inWorkout ? "forward" : "plus"}
            onClick={() => {
              add();
              go("/treino");
            }}
          >
            {inWorkout ? "Ir para ele no treino" : "Adicionar ao treino"}
          </Button>
        ) : (
          <Button
            icon="play"
            onClick={() =>
              begin(() => {
                store.start(null);
                add();
              })
            }
          >
            Começar treino com ele
          </Button>
        )}
      </div>
      {series.points.length > 1 && <TopSetChart points={series.points} unit={series.unit} exercise={exercise} />}
      {best.length > 0 && (
        <Section title="Melhores séries">
          <ul className="best">
            {best.slice(0, 8).map((set) => (
              <li key={set.id}>
                <strong className="digits">{setText(set, exercise)}</strong>
                <a href={`#/historico/${set.workoutId}`}>{dayLabel(set.endedAt)}</a>
              </li>
            ))}
          </ul>
        </Section>
      )}
      {sessions.length > 0 ? (
        <Section title={plural(sessions.length, "sessão", "sessões")}>
          <ul className="rows">
            {sessions.slice(0, shown).map(({ workout, sets, all }) => (
              <li key={workout.id}>
                <a className="row" href={`#/historico/${workout.id}`}>
                  <span className="row-text">
                    <span className="digits">{setsText(sets.length ? sets : all, exercise)}</span>
                    <small>
                      {dayLabel(workout.endedAt)} · {workout.title}
                    </small>
                  </span>
                </a>
              </li>
            ))}
          </ul>
          {sessions.length > shown && <Button onClick={() => setShown(shown + 50)}>Mostrar mais</Button>}
        </Section>
      ) : (
        <p className="hint">Você ainda não registrou este exercício.</p>
      )}
      {isAssisted(id) && sessions.length > 0 && <p className="hint">Quanto menor a ajuda, mais do seu peso você levanta.</p>}
      {sheet === "menu" && (
        <Menu
          title={exercise.name}
          onClose={() => setSheet(null)}
          actions={[
            { icon: "edit", label: "Editar", onSelect: () => setSheet("edit") },
            exercise.archived
              ? { icon: "restore", label: "Restaurar", onSelect: () => attempt(() => store.archiveExercise(id, false), "Exercício restaurado.") }
              : {
                  icon: "archive",
                  label: "Arquivar",
                  detail: "Sai das buscas; rotinas e histórico continuam iguais",
                  onSelect: () => {
                    attempt(() => store.archiveExercise(id), "Exercício arquivado.");
                    go("/exercicios", { replace: true });
                  },
                },
          ]}
        />
      )}
      {sheet === "edit" && <ExerciseForm exercise={exercise} onClose={() => setSheet(null)} />}
    </div>
  );
}
