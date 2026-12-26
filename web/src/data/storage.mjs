import {
  emptyWorkspace,
  readActive,
  readDraft,
  readVersion1,
  readWorkspace,
} from "../domain/records.mjs";
import { alreadyFinished } from "../domain/workout.mjs";
import { readSettings } from "./settings.mjs";

export const KEYS = {
  workspace: "onepunch.workspace.v2",
  active: "onepunch.session.v2",
  draft: "onepunch.draft.v2",
  settings: "onepunch.settings.v2",
  safety: "onepunch.safety.v2",
};
export const VERSION_1 = "onepunch.workspace.v1";
const SET_ASIDE = "onepunch.unreadable.";

const encode = {
  workspace: (value) => ({ version: 2, ...value }),
  active: (value) => ({ version: 2, active: value }),
};
const decode = {
  workspace: readWorkspace,
  active: (value) => {
    if (value?.version !== 2 || !("active" in value)) throw Error("session");
    return readActive(value.active);
  },
  draft: readDraft,
  settings: readSettings,
};

export function writePart(storage, part, value) {
  if (value === null) storage.removeItem(KEYS[part]);
  else storage.setItem(KEYS[part], JSON.stringify(encode[part]?.(value) ?? value));
}

/** null when nothing is stored. An empty text is stored data that cannot be read. */
export function readPart(storage, part) {
  const raw = storage.getItem(KEYS[part]);
  return raw === null ? null : decode[part](JSON.parse(raw));
}

/**
 * Copies what version 1 had, which stays where it is. The workspace goes last
 * because it marks the move as finished: an interrupted one simply runs again.
 */
export function moveIn(storage, { workspace, active }) {
  writePart(storage, "active", active);
  writePart(storage, "workspace", workspace);
}

/**
 * Everything on this device. `unreadable` maps the key of each part that could not
 * be read to its original text; those parts are never written over. `moving` means
 * that version 1 could not be moved in, for example because the storage is full.
 */
export function openStorage(storage) {
  const state = { workspace: emptyWorkspace(), active: null, draft: null, settings: readSettings(null) };
  const unreadable = {};
  let moving = false;

  const attempt = (key, read) => {
    try {
      return read();
    } catch {
      unreadable[key] = storage.getItem(key);
      return null;
    }
  };
  const first = storage.getItem(KEYS.workspace) === null && storage.getItem(VERSION_1) !== null;
  if (first) {
    const old = attempt(VERSION_1, () => readVersion1(JSON.parse(storage.getItem(VERSION_1))));
    if (old) {
      Object.assign(state, old);
      try {
        moveIn(storage, old);
      } catch {
        moving = true;
      }
    }
  } else {
    state.workspace = attempt(KEYS.workspace, () => readPart(storage, "workspace")) ?? state.workspace;
    state.active = attempt(KEYS.active, () => readPart(storage, "active"));
  }
  state.draft = attempt(KEYS.draft, () => readPart(storage, "draft"));
  try {
    state.settings = readPart(storage, "settings") ?? state.settings;
  } catch {
    // Preferences have safe defaults.
  }
  // Finishing saves history first and clears the session after. If the app closed
  // in between, the workout is safe and only the second step is missing.
  if (state.active && alreadyFinished(state.workspace, state.active)) {
    state.active = null;
    writePart(storage, "active", null);
  }
  return { state, unreadable, moving };
}

/**
 * Copies unreadable parts to their own keys, unchanged, so the app can start. What
 * version 1 had also stays where it is; an empty workspace keeps it from moving in.
 */
export function setAside(storage, unreadable, now = Date.now()) {
  for (const [key, raw] of Object.entries(unreadable)) {
    const copy = `${SET_ASIDE}${now}.${key}`;
    storage.setItem(copy, raw);
    if (storage.getItem(copy) !== raw) throw Error("The copy is not the same");
    if (key === KEYS.workspace || key === VERSION_1) writePart(storage, "workspace", emptyWorkspace());
    else storage.removeItem(key);
  }
}

export function hasSetAside(storage) {
  for (let i = 0; i < storage.length; i++) if (storage.key(i).startsWith(SET_ASIDE)) return true;
  return false;
}

/** The stored text as it is, including what was set aside before. */
export function recoveryFile(storage, now = Date.now()) {
  const original = {};
  for (let i = 0; i < storage.length; i++) {
    const key = storage.key(i);
    if (key.startsWith("onepunch.") && key !== KEYS.settings) original[key] = storage.getItem(key);
  }
  return JSON.stringify({ format: "onepunch.recovery", version: 2, exportedAt: now, original }, null, 2);
}
