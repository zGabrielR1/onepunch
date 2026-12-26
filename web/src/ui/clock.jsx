import { useEffect, useState } from "react";
import { clock } from "../domain/time.mjs";

/** The current time, refreshed while `running`. Only small components should use it. */
export function useNow(running = true, every = 1000) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    if (!running) return;
    const tick = () => setNow(Date.now());
    tick();
    const timer = setInterval(tick, every);
    document.addEventListener("visibilitychange", tick);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", tick);
    };
  }, [running, every]);
  return now;
}

export const Elapsed = ({ since }) => <span className="digits">{clock((useNow() - since) / 1000)}</span>;

/** A finished rest stays on screen for a while, then it is just old. */
export const RECENT = 10 * 60_000;

export function useRest(restUntil) {
  const now = useNow(restUntil !== null, 250);
  if (restUntil === null || now - restUntil > RECENT) return null;
  // The first render can be a moment older than the tap that started the rest.
  return Math.max(0, Math.ceil((restUntil - now) / 1000));
}
