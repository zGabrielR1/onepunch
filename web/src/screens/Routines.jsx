import { useState } from "react";
import { useApp } from "../app.mjs";
import { plural } from "../domain/numbers.mjs";
import { lastDone, unusedExamples } from "../domain/routines.mjs";
import { ago } from "../domain/time.mjs";
import { go } from "../router.mjs";
import { Button, Confirm, Empty, Header, Hint, Icon, IconButton, LinkButton, Menu, Section } from "../ui/base.jsx";
import { PlanList } from "../ui/plan.jsx";
import { groupTemplates } from "./Today.jsx";

const sets = (routine) => routine.exercises.reduce((sum, spec) => sum + spec.sets, 0);
const size = (routine) =>
  `${plural(routine.exercises.length, "exercício", "exercícios")} · ${plural(sets(routine), "série", "séries")}`;

/** Opens the editor, or explains that another draft is already open. */
function useEditor() {
  const { store, state, attempt, notify } = useApp();
  return (routine, options) =>
    attempt(() => {
      if (!store.openDraft(routine, options) && state.draft.draft.id !== routine?.id)
        notify("Você tem um rascunho aberto. Salve ou descarte antes de editar outra rotina.");
      go("/rotinas/editar");
    });
}

export function Routines({ id }) {
  const { state } = useApp();
  const routine = state.workspace.routines.find((other) => other.id === id);
  return (
    <div className="page split" data-open={!!id || undefined}>
      <RoutineList current={id} />
      {id && (routine ? <RoutineDetail key={id} routine={routine} /> : <Missing />)}
      {!id && <Hint>Escolha uma rotina para ver os exercícios e começar.</Hint>}
    </div>
  );
}

const Missing = () => (
  <div className="split-detail">
    <Header title="Rotina não encontrada" parent="/rotinas" />
  </div>
);

function RoutineList({ current }) {
  const { state, store, templates, attempt } = useApp();
  const { workspace, draft } = state;
  const edit = useEditor();
  const [discarding, setDiscarding] = useState(false);
  const done = lastDone(workspace.workouts);
  const byName = [...workspace.routines].sort((a, b) => a.name.localeCompare(b.name, "pt-BR", { numeric: true }));
  const open = byName.filter((routine) => !routine.archived);
  const archived = byName.filter((routine) => routine.archived);
  const unused = unusedExamples(workspace.routines, workspace.workouts, templates);
  const row = (routine) => (
    <li key={routine.id}>
      <a className="row" href={`#/rotinas/${routine.id}`} aria-current={routine.id === current ? "true" : undefined}>
        <span className="row-text">
          <strong>{routine.name}</strong>
          <small>
            {size(routine)}
            {done.has(routine.id) && ` · feita ${ago(done.get(routine.id))}`}
          </small>
        </span>
      </a>
    </li>
  );
  return (
    <div className="split-list">
      <Header title="Rotinas">
        <Button icon="plus" onClick={() => edit(null)}>
          Criar
        </Button>
      </Header>
      {draft && (
        <div className="notice">
          <p>
            Rascunho aberto: <strong>{draft.draft.name.trim() || "rotina sem nome"}</strong>
          </p>
          <div className="actions">
            <LinkButton to="/rotinas/editar">Continuar editando</LinkButton>
            <Button kind="text" onClick={() => setDiscarding(true)}>
              Descartar
            </Button>
          </div>
        </div>
      )}
      {unused.length > 0 && (
        <div className="notice">
          <p>{plural(unused.length, "exemplo da versão anterior nunca foi usado.", "exemplos da versão anterior nunca foram usados.")}</p>
          <Button icon="archive" onClick={() => attempt(() => store.archiveExamples(), "Exemplos arquivados. Eles continuam no fim desta lista.")}>
            Arquivar exemplos
          </Button>
        </div>
      )}
      {open.length ? (
        <ul className="rows">{open.map(row)}</ul>
      ) : (
        <Empty title="Nenhuma rotina ainda">
          <p>Uma rotina guarda os exercícios, as séries e o descanso de um dia de treino.</p>
        </Empty>
      )}
      <a className="row more-row" href="#/rotinas/exemplos">
        <span className="row-text">
          <strong>Exemplos prontos</strong>
          <small>Divisões para copiar e editar</small>
        </span>
        <Icon name="forward" />
      </a>
      {archived.length > 0 && (
        <details>
          <summary>{plural(archived.length, "rotina arquivada", "rotinas arquivadas")}</summary>
          <ul className="rows">{archived.map(row)}</ul>
        </details>
      )}
      {discarding && (
        <Confirm title="Descartar o rascunho?" action="Descartar rascunho" onClose={() => setDiscarding(false)} onConfirm={() => attempt(() => store.discardDraft())}>
          {draft.isNew ? "A rotina nova não será criada." : "A rotina continua como estava antes de você editar."}
        </Confirm>
      )}
    </div>
  );
}

function RoutineDetail({ routine }) {
  const { state, store, begin, attempt } = useApp();
  const edit = useEditor();
  const [menu, setMenu] = useState(false);
  const last = lastDone(state.workspace.workouts).get(routine.id);
  const archive = (archived) => {
    if (attempt(() => (store.archiveRoutine(routine.id, archived), true), archived ? `${routine.name} foi para as arquivadas.` : `${routine.name} voltou para as suas rotinas.`) && archived)
      go("/rotinas", { replace: true });
  };
  return (
    <div className="split-detail">
      <Header title={routine.name} parent="/rotinas" detail={last ? `${size(routine)} · feita ${ago(last)}` : size(routine)}>
        <IconButton icon="more" label={`Opções de ${routine.name}`} onClick={() => setMenu(true)} />
      </Header>
      {routine.note && <p className="lead">{routine.note}</p>}
      <div className="actions">
        {routine.archived ? (
          <Button kind="primary" icon="restore" onClick={() => archive(false)}>
            Restaurar rotina
          </Button>
        ) : state.active ? (
          <LinkButton to="/treino">Continuar treino em andamento</LinkButton>
        ) : (
          <Button kind="primary" icon="play" onClick={() => begin(() => store.start(routine))}>
            Começar treino
          </Button>
        )}
        <Button icon="edit" onClick={() => edit(routine)}>
          Editar
        </Button>
      </div>
      <PlanList exercises={routine.exercises} />
      {menu && (
        <Menu
          title={routine.name}
          onClose={() => setMenu(false)}
          actions={[
            { icon: "copy", label: "Duplicar", detail: "Abre uma cópia para editar", onSelect: () => edit(routine, { copy: true }) },
            routine.archived
              ? { icon: "restore", label: "Restaurar", onSelect: () => archive(false) }
              : { icon: "archive", label: "Arquivar", detail: "Sai da lista; os treinos feitos continuam no histórico", onSelect: () => archive(true) },
          ]}
        />
      )}
    </div>
  );
}

export function Templates() {
  const { store, templates, attempt } = useApp();
  const add = (list) => {
    const message = list.length === 1 ? `${list[0].name} foi adicionada às suas rotinas.` : `${list.length} rotinas adicionadas.`;
    if (attempt(() => store.addTemplates(list), message)) go("/rotinas");
  };
  return (
    <div className="page narrow">
      <Header title="Exemplos prontos" parent="/rotinas" />
      <p className="lead">Pontos de partida para editar, não uma prescrição. Copiar um exemplo cria rotinas suas; o original continua aqui.</p>
      {groupTemplates(templates).map(({ name, note, routines }) => (
        <Section
          key={name}
          title={name}
          action={
            name !== "Avulsos" && (
              <Button aria-label={`Usar as ${routines.length} rotinas de ${name}`} onClick={() => add(routines)}>
                Usar as {routines.length}
              </Button>
            )
          }
        >
          <p className="hint">{note}</p>
          {routines.map((routine) => (
            <details key={routine.id}>
              <summary>
                <span className="row-text">
                  <strong>{routine.name}</strong>
                  <small>{routine.note}</small>
                </span>
              </summary>
              <PlanList exercises={routine.exercises} />
              <Button icon="plus" onClick={() => add([routine])}>
                Usar só {routine.name}
              </Button>
            </details>
          ))}
        </Section>
      ))}
    </div>
  );
}
