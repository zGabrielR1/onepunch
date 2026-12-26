// Same values as contract/design.json; contract.test.mjs compares them.
export const PLATES = [
  { kg: 25, color: "#d5342b", height: 100, width: 17 },
  { kg: 20, color: "#2f6fd6", height: 94, width: 15 },
  { kg: 15, color: "#f0b400", height: 86, width: 13 },
  { kg: 10, color: "#2e8b57", height: 74, width: 11 },
  { kg: 5, color: "#f1efe8", height: 56, width: 9 },
  { kg: 2.5, color: "#6f757c", height: 44, width: 7 },
  { kg: 2, color: "#8d9094", height: 40, width: 7 },
  { kg: 1.5, color: "#6f757c", height: 36, width: 6 },
  { kg: 1.25, color: "#8d9094", height: 34, width: 6 },
  { kg: 1, color: "#6f757c", height: 31, width: 5 },
  { kg: 0.5, color: "#8d9094", height: 27, width: 5 },
];
export const DEFAULT_PLATES = [25, 20, 15, 10, 5, 2.5, 1.25];
export const DEFAULT_BARS = { barbell: 20, ez: 10, smith: 15 };

const UNIT = 0.25;

/**
 * Plates for one side of the bar: the fewest pieces that make the load, heaviest
 * first. If it cannot be made exactly, the closest load below it.
 */
export function loadBar(total, bar, plates, sides = 2) {
  const sizes = [...new Set(plates)].filter((kg) => kg > 0).sort((a, b) => b - a);
  const target = Math.max(0, Math.floor((total - bar) / sides / UNIT + 1e-9));
  const steps = sizes.map((kg) => Math.round(kg / UNIT));
  const fewest = new Array(target + 1).fill(Infinity);
  fewest[0] = 0;
  for (let amount = 1; amount <= target; amount++)
    for (const step of steps)
      if (step <= amount) fewest[amount] = Math.min(fewest[amount], fewest[amount - step] + 1);

  let left = target;
  while (fewest[left] === Infinity) left--;
  const perSide = [];
  while (left > 0) {
    const pick = steps.findIndex((step) => step <= left && fewest[left - step] === fewest[left] - 1);
    perSide.push(sizes[pick]);
    left -= steps[pick];
  }
  const loaded = bar + sides * perSide.reduce((sum, kg) => sum + kg, 0);
  return { bar, sides, perSide, loaded, missing: total - loaded };
}

const BAR_OF_LOAD = { barbell: "barbell", landmine: "barbell", ez: "ez", smith: "smith" };

/** The loaded bar for an exercise, or null when it does not use plates. */
export function barFor(exercise, total, gear) {
  const bar = BAR_OF_LOAD[exercise.load];
  if (!bar) return null;
  return loadBar(total, gear.bars[bar], gear.plates, exercise.load === "landmine" ? 1 : 2);
}
