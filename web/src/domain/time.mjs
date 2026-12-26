export const DAY = 86_400_000;

export const id = () =>
  globalThis.crypto?.randomUUID?.() ??
  `id-${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`;

/** 1:12, or 1:02:03 from one hour on. */
export function clock(seconds) {
  const total = Math.max(0, Math.floor(seconds));
  const pad = (value) => String(value).padStart(2, "0");
  const [h, m, s] = [Math.floor(total / 3600), Math.floor(total / 60) % 60, total % 60];
  return h ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`;
}

/** A number never leaves its unit at the end of a line. */
export const keep = (text) => text.replaceAll(" ", "\u00a0");

/** 48 min, 1 h 05 min */
export function duration(ms) {
  const minutes = Math.max(0, Math.round(ms / 60_000));
  if (minutes < 60) return keep(`${minutes} min`);
  return keep(`${Math.floor(minutes / 60)} h ${String(minutes % 60).padStart(2, "0")} min`);
}

/** Rest between sets: 45 s, 2 min, 2 min 30 s */
export function restLabel(seconds) {
  if (seconds === 0) return "sem descanso";
  const [m, s] = [Math.floor(seconds / 60), seconds % 60];
  return keep([m ? `${m} min` : "", s ? `${s} s` : ""].filter(Boolean).join(" "));
}

export function startOfDay(time) {
  const day = new Date(time);
  day.setHours(0, 0, 0, 0);
  return day.getTime();
}

// Calendar arithmetic goes through Date so a daylight-saving day is still one day.
export function addDays(time, days) {
  const day = new Date(time);
  day.setDate(day.getDate() + days);
  return day.getTime();
}

export const daysBetween = (from, to) =>
  Math.round((startOfDay(to) - startOfDay(from)) / DAY);

/** Weeks start on Monday. */
export const startOfWeek = (time) => {
  const day = startOfDay(time);
  return addDays(day, -((new Date(day).getDay() + 6) % 7));
};

const date = (options) => new Intl.DateTimeFormat("pt-BR", options);
const short = date({ day: "numeric", month: "short" });
const shortYear = date({ day: "numeric", month: "short", year: "numeric" });
const long = date({ weekday: "long", day: "numeric", month: "long" });
const month = date({ month: "long", year: "numeric" });
const hour = date({ hour: "2-digit", minute: "2-digit" });
const tidy = (text) => text.replaceAll(".", "").replace(/ de /g, " ");

/** 12 dez, or 12 dez 2025 when it was another year */
export const dayLabel = (time, now = Date.now()) =>
  tidy(
    (new Date(time).getFullYear() === new Date(now).getFullYear() ? short : shortYear).format(time),
  );
export const longDay = (time) => capital(long.format(time));
export const monthLabel = (time) => capital(month.format(time));
export const hourLabel = (time) => hour.format(time);
export const capital = (text) => text.charAt(0).toUpperCase() + text.slice(1);

/** hoje, ontem, há 5 dias, 12 dez */
export function ago(time, now = Date.now()) {
  const days = daysBetween(time, now);
  if (days <= 0) return "hoje";
  if (days === 1) return "ontem";
  if (days < 14) return `há ${days} dias`;
  return dayLabel(time, now);
}
