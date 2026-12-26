import { useSyncExternalStore } from "react";

// Hash routes work offline and behind any server. Every history entry remembers
// its position, so the browser's Back button and the app's own arrow agree.

const read = () => {
  try {
    return decodeURI(location.hash.slice(1)) || "/";
  } catch {
    return "/"; // A stray % in the address.
  }
};
const scrolls = new Map();
const listeners = new Set();
let index = history.state?.index ?? 0;
let route = { path: read(), top: 0 };

history.scrollRestoration = "manual";
history.replaceState({ index }, "");

function show(path, top) {
  route = { path, top };
  for (const listener of listeners) listener();
}

export function go(path, { replace = false } = {}) {
  if (path === route.path) return;
  scrolls.set(index, scrollY);
  if (!replace) index++;
  history[replace ? "replaceState" : "pushState"]({ index }, "", `#${path}`);
  show(path, 0);
}

/** One step back, or to `parent` when the app was opened right here. */
export const back = (parent = "/") => (index > 0 ? history.back() : go(parent, { replace: true }));

addEventListener("popstate", ({ state }) => {
  scrolls.set(index, scrollY);
  // A plain link has no state yet: it is a new entry, not a step back.
  if (state?.index === undefined) history.replaceState({ index: ++index }, "");
  else index = state.index;
  show(read(), state?.index === undefined ? 0 : (scrolls.get(index) ?? 0));
});

const subscribe = (listener) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};
export const useRoute = () => useSyncExternalStore(subscribe, () => route);
