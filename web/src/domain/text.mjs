import { formatNumber } from "./numbers.mjs";
import { keep } from "./time.mjs";

// How loads and sets read on screen. The Android client uses the same wording.

/** 4 × 6–8 */
export const scheme = ({ sets, reps, repsMax }) =>
  keep(`${sets} × ${reps}${repsMax > reps ? `–${repsMax}` : ""}`);

export const kilos = (weight) => keep(`${formatNumber(weight)} kg`);

/** 80 kg, peso do corpo, +10 kg, 40 kg de ajuda */
export function loadText(weight, { load }) {
  const kg = kilos(weight);
  if (load === "assisted") return `${kg} de ajuda`;
  if (load === "bodyweight") return weight === 0 ? "peso do corpo" : `+${kg}`;
  return kg;
}

export const setText = (set, exercise) => `${loadText(set.weight, exercise)} ×\u00a0${set.reps}`;

/** Sets in the order they were done, equal loads together: 80 kg × 8, 8, 7 · 85 kg × 5 */
export function setsText(sets, exercise) {
  const runs = [];
  for (const { weight, reps } of sets) {
    if (runs.at(-1)?.weight === weight) runs.at(-1).reps.push(reps);
    else runs.push({ weight, reps: [reps] });
  }
  return runs.map(({ weight, reps }) => `${loadText(weight, exercise)} ×\u00a0${reps.join(", ")}`).join(" · ");
}

/** What goes on the bar: 25 · 5 por lado */
export function platesText({ bar, sides, perSide, loaded, missing }) {
  if (missing < 0) return `Menos que a barra, que pesa ${kilos(bar)}`;
  const plates = perSide.length
    ? `${perSide.map(formatNumber).join(" · ")} ${sides === 2 ? "por lado" : "de um lado"}`
    : `Só a barra de ${kilos(bar)}`;
  return missing > 0
    ? `${plates}, soma ${kilos(loaded)}: faltam ${kilos(missing)}`
    : plates;
}

/** The part of a load each hand holds, when the number is a sum. */
export const handsText = (weight, { load }) =>
  load === "dumbbells" && weight > 0 ? `2 halteres de ${kilos(weight / 2)}` : null;
