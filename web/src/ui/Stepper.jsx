import { useEffect, useRef } from "react";
import { Icon } from "./base.jsx";

/** One step per tap; holding keeps going. A scroll that starts here changes nothing. */
function StepButton({ icon, label, onStep }) {
  const latest = useRef(onStep);
  const timer = useRef(0);
  const repeated = useRef(false);
  useEffect(() => {
    latest.current = onStep;
  });
  const stop = () => clearTimeout(timer.current);
  useEffect(() => stop, []);
  const hold = () => {
    repeated.current = false;
    const again = () => {
      repeated.current = true;
      latest.current();
      timer.current = setTimeout(again, 90);
    };
    timer.current = setTimeout(again, 450);
  };
  return (
    <button
      type="button"
      className="step"
      aria-label={label}
      onPointerDown={hold}
      onPointerUp={stop}
      onPointerLeave={stop}
      onPointerCancel={stop}
      onContextMenu={(event) => event.preventDefault()}
      onClick={() => {
        if (!repeated.current) onStep();
        repeated.current = false;
      }}
    >
      <Icon name={icon} />
    </button>
  );
}

export const Stepper = ({ label, unit, value, less, more, onChange, onStep, inputRef, onEnter, ...input }) => (
  <div className="stepper">
    <input
      ref={inputRef}
      className={value.length > 5 ? "figure long" : "figure"}
      aria-label={label}
      autoComplete="off"
      placeholder="–"
      value={value}
      onChange={(event) => onChange(event.target.value)}
      onFocus={(event) => event.target.select()}
      onKeyDown={(event) => {
        if (event.key !== "Enter") return;
        event.preventDefault();
        onEnter();
      }}
      {...input}
    />
    <span className="unit" aria-hidden="true">
      {unit}
    </span>
    <div className="steps">
      <StepButton icon="minus" label={less} onStep={() => onStep(-1)} />
      <StepButton icon="plus" label={more} onStep={() => onStep(1)} />
    </div>
  </div>
);
