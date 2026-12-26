import { DEFAULT_BARS, DEFAULT_PLATES, PLATES } from "../domain/plates.mjs";

export const DEFAULT_SETTINGS = {
  bars: DEFAULT_BARS,
  plates: DEFAULT_PLATES,
  sound: true,
  vibrate: true,
  keepAwake: true,
  autoSync: false,
};

/** Preferences are not records: anything odd falls back to its default. */
export function readSettings(value) {
  const settings = { ...DEFAULT_SETTINGS };
  if (value === null || typeof value !== "object") return settings;
  settings.bars = Object.fromEntries(
    Object.entries(DEFAULT_BARS).map(([name, kg]) => {
      const own = value.bars?.[name];
      return [name, Number.isFinite(own) && own >= 0 && own <= 100 ? own : kg];
    }),
  );
  if (Array.isArray(value.plates))
    settings.plates = PLATES.map((plate) => plate.kg).filter((kg) => value.plates.includes(kg));
  for (const name of ["sound", "vibrate", "keepAwake", "autoSync"])
    if (typeof value[name] === "boolean") settings[name] = value[name];
  return settings;
}
