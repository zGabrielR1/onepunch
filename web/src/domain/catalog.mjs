export const GROUPS = ["Peito", "Costas", "Pernas", "Ombros", "Braços", "Core"];
export const EQUIPMENT = ["Barra", "Halteres", "Máquina", "Polia", "Peso corporal"];
export const TARGETS = [
  "Peito",
  "Costas",
  "Trapézio",
  "Lombar",
  "Ombros",
  "Bíceps",
  "Tríceps",
  "Antebraços",
  "Quadríceps",
  "Posteriores",
  "Glúteos",
  "Adutores",
  "Panturrilhas",
  "Abdômen",
];

const LOAD_OF_EQUIPMENT = {
  Barra: "barbell",
  Halteres: "dumbbells",
  Máquina: "machine",
  Polia: "cable",
  "Peso corporal": "bodyweight",
};

// These two record help from the machine. The IDs are stable, so volume and
// records can leave them out without looking anything up.
const ASSISTED = new Set(["assisted-pull-up", "assisted-chin-up"]);
export const isAssisted = (exerciseId) => ASSISTED.has(exerciseId);

/** Built-in exercises plus the user's own, in one lookup. */
export function buildCatalog(builtIn, custom = []) {
  const own = custom.map((exercise) => ({
    ...exercise,
    target: exercise.muscle === "Core" ? "Abdômen" : null,
    secondary: [],
    load: LOAD_OF_EQUIPMENT[exercise.equipment] ?? "machine",
    custom: true,
  }));
  const all = [...builtIn, ...own];
  const index = new Map(all.map((exercise) => [exercise.id, exercise]));
  return {
    /** What a picker offers: archived custom exercises stay readable but hidden. */
    list: all
      .filter((exercise) => !exercise.archived)
      .sort((a, b) => a.name.localeCompare(b.name, "pt-BR")),
    has: (id) => index.has(id),
    get: (id) =>
      index.get(id) ?? {
        id,
        name: "Exercício desconhecido",
        muscle: "",
        equipment: "",
        target: null,
        secondary: [],
        load: "machine",
        description: "",
        unknown: true,
      },
  };
}

export const plain = (text) =>
  text
    .normalize("NFD")
    .replace(/\p{M}+/gu, "")
    .toLowerCase();

export function searchExercises(list, { query = "", group = "", equipment = "" } = {}) {
  const terms = plain(query).split(/\s+/).filter(Boolean);
  return list.filter((exercise) => {
    if (group && exercise.muscle !== group) return false;
    if (equipment && exercise.equipment !== equipment) return false;
    const text = plain(
      [exercise.name, exercise.muscle, exercise.target, exercise.equipment].filter(Boolean).join(" "),
    );
    return terms.every((term) => text.includes(term));
  });
}

const HINTS = {
  barbell: "Registre a carga total, com a barra.",
  ez: "Registre a carga total, com a barra W.",
  smith: "Registre a carga total, com a barra do Smith.",
  landmine: "Registre a carga total, com a barra.",
  dumbbells: "Registre a soma dos dois halteres.",
  dumbbell: "Registre o peso do halter.",
  cable: "Registre o peso marcado no aparelho.",
  machine: "Registre o peso marcado no aparelho.",
  bodyweight: "Registre só a carga extra. Sem carga, use 0.",
  assisted: "Registre os kg de assistência. Essas séries não entram no volume nem nos recordes.",
};

export const loadHint = (exercise) =>
  HINTS[exercise.load] + (exercise.perSide ? " Conte as repetições de um lado." : "");

export const loadUnit = (exercise) => (exercise.load === "assisted" ? "kg de assistência" : "kg");

/** The smallest change that usually exists for this kind of load. */
export const loadStep = (exercise) =>
  ({ dumbbells: 2, dumbbell: 1, machine: 5, assisted: 5 })[exercise.load] ?? 2.5;
