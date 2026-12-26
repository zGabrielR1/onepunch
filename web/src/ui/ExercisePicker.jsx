import { useMemo, useState } from "react";
import { useApp } from "../app.mjs";
import { EQUIPMENT, GROUPS, searchExercises } from "../domain/catalog.mjs";
import { plural } from "../domain/numbers.mjs";
import { Button, Icon, Sheet } from "./base.jsx";
import { ExerciseForm } from "./ExerciseForm.jsx";

export function useExerciseSearch(list, start = {}) {
  const [filter, setFilter] = useState({ query: "", group: "", equipment: "", ...start });
  const found = useMemo(() => searchExercises(list, filter), [list, filter]);
  return { filter, setFilter, found, change: (patch) => setFilter({ ...filter, ...patch }) };
}

export const SearchField = ({ label, value, onChange }) => (
  <div className="search">
    <Icon name="search" size={20} />
    <input type="search" aria-label={label} placeholder={label} autoComplete="off" value={value} onChange={(event) => onChange(event.target.value)} />
  </div>
);

export const ExerciseFilters = ({ filter, change }) => (
  <div className="filters">
    <SearchField label="Buscar exercício" value={filter.query} onChange={(query) => change({ query })} />
    <select aria-label="Grupo muscular" value={filter.group} onChange={(event) => change({ group: event.target.value })}>
      <option value="">Grupo</option>
      {GROUPS.map((group) => (
        <option key={group}>{group}</option>
      ))}
    </select>
    <select aria-label="Equipamento" value={filter.equipment} onChange={(event) => change({ equipment: event.target.value })}>
      <option value="">Equipamento</option>
      {EQUIPMENT.map((equipment) => (
        <option key={equipment}>{equipment}</option>
      ))}
    </select>
  </div>
);

/** near: an exercise to replace; the list opens on its muscle group. */
export function ExercisePicker({ title, exclude = [], near, multiple = false, onPick, onClose }) {
  const { catalog } = useApp();
  const taken = new Set(exclude);
  const { filter, change, found } = useExerciseSearch(catalog.list, near ? { group: catalog.get(near).muscle } : {});
  const [chosen, setChosen] = useState([]);
  const [creating, setCreating] = useState(false);
  const target = near && catalog.get(near).target;
  const list = found.filter((exercise) => !taken.has(exercise.id));
  // For a swap, exercises for the same muscle come first.
  if (target) list.sort((a, b) => (b.target === target) - (a.target === target));

  const pick = (id) => {
    if (!multiple) onPick([id]);
    else setChosen(chosen.includes(id) ? chosen.filter((other) => other !== id) : [...chosen, id]);
  };
  return (
    <Sheet
      title={title}
      tall
      onClose={onClose}
      footer={
        multiple && (
          <Button kind="primary" disabled={!chosen.length} onClick={() => onPick(chosen)}>
            {chosen.length ? `Adicionar ${plural(chosen.length, "exercício", "exercícios")}` : "Escolha os exercícios"}
          </Button>
        )
      }
    >
      <ExerciseFilters filter={filter} change={change} />
      <ul className="rows">
        {list.map((exercise) => {
          const on = chosen.includes(exercise.id);
          return (
            <li key={exercise.id}>
              <button type="button" className="row" aria-pressed={multiple ? on : undefined} onClick={() => pick(exercise.id)}>
                <span className="row-text">
                  <strong>{exercise.name}</strong>
                  <small>
                    {exercise.target ?? exercise.muscle} · {exercise.equipment}
                  </small>
                </span>
                {multiple && <span className="box">{on && <Icon name="check" size={18} />}</span>}
              </button>
            </li>
          );
        })}
      </ul>
      {!list.length && <p className="hint">Nenhum exercício com esses filtros.</p>}
      <Button icon="plus" onClick={() => setCreating(true)}>
        Criar exercício
      </Button>
      {creating && (
        <ExerciseForm
          exercise={{ name: filter.query.trim(), muscle: filter.group, equipment: filter.equipment }}
          onClose={() => setCreating(false)}
          onSaved={(exercise) => pick(exercise.id)}
        />
      )}
    </Sheet>
  );
}
