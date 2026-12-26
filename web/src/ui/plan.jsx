import { useApp } from "../app.mjs";
import { isWarmup, lastSession, topSet } from "../domain/history.mjs";
import { formatNumber } from "../domain/numbers.mjs";
import { barFor } from "../domain/plates.mjs";
import { kilos, loadText, platesText, scheme, setsText, setText } from "../domain/text.mjs";
import { duration } from "../domain/time.mjs";
import { Barbell } from "./Barbell.jsx";
import { Facts } from "./base.jsx";

const lastTop = (workouts, exerciseId) => {
  const last = lastSession(workouts, exerciseId);
  return last && topSet(last.sets.length ? last.sets : last.all);
};

/** What a routine asks for and, when there is history, the load used last. */
export function PlanList({ exercises }) {
  const { state, catalog } = useApp();
  return (
    <ul className="plan">
      {exercises.map((spec) => {
        const exercise = catalog.get(spec.exerciseId);
        const top = lastTop(state.workspace.workouts, spec.exerciseId);
        return (
          <li key={spec.exerciseId}>
            <span className="plan-name">
              {exercise.name}
              {spec.note && <small>{spec.note}</small>}
            </span>
            <span className="plan-scheme digits">{scheme(spec)}</span>
            <span className="plan-load digits">{top ? loadText(top.weight, exercise) : ""}</span>
          </li>
        );
      })}
    </ul>
  );
}

/** The first bar of a routine, loaded as it was last time. Empty if it never was. */
export function MainLift({ exercises }) {
  const { state, catalog } = useApp();
  const { settings, workspace } = state;
  const exercise = exercises
    .map((spec) => catalog.get(spec.exerciseId))
    .find((candidate) => barFor(candidate, 0, settings));
  if (!exercise) return null;
  const top = lastTop(workspace.workouts, exercise.id);
  const load = top && barFor(exercise, top.weight, settings);
  return (
    <figure className="lift">
      <Barbell perSide={load?.perSide} sides={exercise.load === "landmine" ? 1 : 2} curved={exercise.load === "ez"} />
      <figcaption>
        <strong>{exercise.name}</strong>
        <span>{top ? `${setText(top, exercise)} na última vez` : "Ainda sem registro"}</span>
        {load && <span>{platesText(load)}</span>}
      </figcaption>
    </figure>
  );
}

export const WorkoutFacts = ({ time, sets, volume }) => (
  <Facts
    items={[
      ["Duração", duration(time)],
      [sets === 1 ? "Série" : "Séries", formatNumber(sets)],
      ["Volume", kilos(volume)],
    ]}
  />
);

/** What was done of an exercise. Warm-ups stand apart because they do not count. */
export function DoneSets({ sets, exercise }) {
  const warmups = sets.filter(isWarmup);
  const working = sets.filter((set) => !isWarmup(set));
  return (
    <>
      {working.length > 0 && <span className="digits">{setsText(working, exercise)}</span>}
      {warmups.length > 0 && <small className="digits">Aquecimento: {setsText(warmups, exercise)}</small>}
    </>
  );
}
