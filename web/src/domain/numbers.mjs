// Typed text becomes a number only when it clearly is one. Both the Brazilian
// comma and the point work as the decimal mark.
export function parseWeight(text) {
  const clean = String(text ?? "")
    .trim()
    .replace(",", ".");
  return /^(\d+\.?\d*|\.\d+)$/.test(clean) ? Number(clean) : null;
}

export function parseReps(text) {
  const clean = String(text ?? "").trim();
  return /^\d{1,9}$/.test(clean) ? Number(clean) : null;
}

export const MAX_WEIGHT = 2000;
export const MAX_REPS = 1000;

/** What stops a set from being completed: { field, text } or null. */
export function setProblem(set) {
  const weight = parseWeight(set.weight);
  const reps = parseReps(set.reps);
  if (weight === null)
    return String(set.weight ?? "").trim()
      ? { field: "weight", text: "A carga precisa ser um número, como 22,5." }
      : { field: "weight", text: "Falta a carga. Sem peso, use 0." };
  if (weight > MAX_WEIGHT) return { field: "weight", text: "A carga pode ir até 2.000 kg." };
  if (!reps) return { field: "reps", text: "Faltam as repetições." };
  if (reps > MAX_REPS) return { field: "reps", text: "As repetições podem ir até 1.000." };
  return null;
}
export const validSet = (set) => setProblem(set) === null;

export const roundTo = (value, places) => {
  const scale = 10 ** places;
  return Math.floor(value * scale + 0.5) / scale;
};

const decimal = new Intl.NumberFormat("pt-BR", { maximumFractionDigits: 2 });

/** For reading: 1.250,5 */
export const formatNumber = (value) => decimal.format(value);

/** For an input the user can keep editing: 1250,5 */
export const inputText = (value) => String(roundTo(value, 3)).replace(".", ",");

export const plural = (count, one, many) => `${formatNumber(count)} ${count === 1 ? one : many}`;

/** One step up or down from what is typed. An empty input starts at zero. */
export function stepWeight(text, delta) {
  const next = roundTo((parseWeight(text) ?? 0) + delta, 3);
  return inputText(Math.min(MAX_WEIGHT, Math.max(0, next)));
}

export function stepReps(text, delta) {
  return String(Math.min(MAX_REPS, Math.max(1, (parseReps(text) ?? 0) + delta)));
}
