import { useApp } from "../app.mjs";
import { weekSummary } from "../domain/history.mjs";
import { plural } from "../domain/numbers.mjs";
import { lastDone, nextRoutine } from "../domain/routines.mjs";
import { ago, longDay, startOfDay } from "../domain/time.mjs";
import { go } from "../router.mjs";
import { Barbell } from "../ui/Barbell.jsx";
import { Button, Header, LinkButton, Section } from "../ui/base.jsx";
import { MainLift, PlanList } from "../ui/plan.jsx";

const DAYS = ["S", "T", "Q", "Q", "S", "S", "D"];

const SettingsLink = () => (
  <span className="narrow-only">
    <LinkButton to="/ajustes" icon="settings" kind="text">
      Ajustes
    </LinkButton>
  </span>
);

export function Today() {
  const { state, store, begin } = useApp();
  const { workspace, active } = state;
  const open = workspace.routines.filter((routine) => !routine.archived);
  if (!open.length && !workspace.workouts.length && !active) return <Welcome />;

  const next = nextRoutine(workspace.routines, workspace.workouts);
  const done = lastDone(workspace.workouts);
  const others = open
    .filter((routine) => routine !== next)
    .sort((a, b) => (done.get(b.id) ?? 0) - (done.get(a.id) ?? 0))
    .slice(0, 4);
  return (
    <div className="page">
      <Header title="Hoje" detail={longDay(Date.now())}>
        <SettingsLink />
      </Header>
      <div className="two-columns">
        <div>
          {next ? (
            <section className="next">
              <p className="hint">{active ? "Depois deste treino" : "Próximo treino"}</p>
              <h2>{next.name}</h2>
              <p>{done.has(next.id) ? `Feito ${ago(done.get(next.id))}` : "Ainda não foi feito"}</p>
              <MainLift exercises={next.exercises} />
              {!active && (
                <Button kind="primary" icon="play" onClick={() => begin(() => store.start(next))}>
                  Começar treino
                </Button>
              )}
              <PlanList exercises={next.exercises} />
            </section>
          ) : (
            <section className="next">
              <h2>Você ainda não tem rotinas</h2>
              <p>Crie a sua ou comece por um exemplo pronto para editar.</p>
              <LinkButton to="/rotinas" kind="primary">
                Montar rotinas
              </LinkButton>
            </section>
          )}
        </div>
        <div>
          <Week />
          <Section title="Outro treino">
            <ul className="rows">
              {others.map((routine) => (
                <li key={routine.id}>
                  <a className="row" href={`#/rotinas/${routine.id}`}>
                    <span className="row-text">
                      <strong>{routine.name}</strong>
                      <small>{done.has(routine.id) ? `Feito ${ago(done.get(routine.id))}` : "Ainda não foi feito"}</small>
                    </span>
                  </a>
                </li>
              ))}
            </ul>
            <div className="actions">
              {!active && <Button onClick={() => begin(() => store.start(null))}>Treino livre</Button>}
              {open.length > others.length + 1 && <LinkButton to="/rotinas">Ver as {open.length} rotinas</LinkButton>}
            </div>
          </Section>
        </div>
      </div>
    </div>
  );
}

function Week() {
  const { state, catalog } = useApp();
  const { workouts } = state.workspace;
  const today = startOfDay(Date.now());
  const week = weekSummary(workouts, catalog);
  return (
    <Section title={week.workouts ? `${plural(week.workouts, "treino", "treinos")} nesta semana` : "Nenhum treino nesta semana ainda"}>
      <ol className="week">
        {week.days.map((day, i) => (
          <li key={day.time} aria-current={day.time === today ? "date" : undefined} data-trained={day.workouts.length > 0 || undefined}>
            <span aria-hidden="true">{DAYS[i]}</span>
            <span className="day" aria-hidden="true">
              {new Date(day.time).getDate()}
            </span>
            <span className="sr">
              {longDay(day.time)}: {day.workouts.length ? day.workouts.map((workout) => workout.title).join(", ") : "sem treino"}
            </span>
          </li>
        ))}
      </ol>
      {week.muscles.length > 0 && (
        <>
          <h3>Séries por músculo</h3>
          <ul className="muscles">
            {week.muscles.map(({ muscle, sets }) => (
              <li key={muscle}>
                <span>{muscle}</span>
                <span className="blocks" aria-hidden="true">
                  {Array.from({ length: sets }, (_, i) => (
                    <i key={i} />
                  ))}
                </span>
                <span className="digits">{sets}</span>
              </li>
            ))}
          </ul>
        </>
      )}
    </Section>
  );
}

/** First visit: nothing is created until the user picks something. */
function Welcome() {
  const { store, begin, attempt } = useApp();
  return (
    <div className="page welcome">
      <Barbell perSide={[25, 20, 15, 10]} />
      <Header title="Monte a sua semana de treino">
        <SettingsLink />
      </Header>
      <p className="lead">
        Escolha uma divisão para começar. São exemplos: troque exercícios, séries e descanso como preferir.
      </p>
      <Splits />
      <Section title="Ou comece do seu jeito">
        <div className="actions">
          <Button
            icon="plus"
            onClick={() =>
              attempt(() => {
                store.openDraft();
                go("/rotinas/editar");
              })
            }
          >
            Criar minha rotina
          </Button>
          <Button icon="play" onClick={() => begin(() => store.start(null))}>
            Treino livre
          </Button>
          <LinkButton to="/ajustes" icon="upload">
            Restaurar um backup
          </LinkButton>
        </div>
      </Section>
    </div>
  );
}

export function groupTemplates(templates) {
  const groups = new Map();
  for (const template of templates) {
    if (!groups.has(template.group)) groups.set(template.group, { name: template.group, note: template.groupNote, routines: [] });
    groups.get(template.group).routines.push(template);
  }
  return [...groups.values()];
}

function Splits() {
  const { store, templates, attempt } = useApp();
  // The last group holds loose workouts, which do not make a week.
  const splits = groupTemplates(templates).slice(0, -1);
  return (
    <ul className="splits">
      {splits.map(({ name, note, routines }) => (
        <li key={name}>
          <div>
            <h2>{name}</h2>
            <p>{note}</p>
            <p className="hint">{routines.map((routine) => routine.name).join(" · ")}</p>
          </div>
          <Button
            aria-label={`Usar ${name}`}
            onClick={() => attempt(() => store.addTemplates(routines), `${routines.length} rotinas adicionadas. Edite quando quiser em Rotinas.`)}
          >
            Usar
          </Button>
        </li>
      ))}
    </ul>
  );
}
