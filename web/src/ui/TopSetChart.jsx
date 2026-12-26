import { useEffect, useRef, useState } from "react";
import { isAssisted } from "../domain/catalog.mjs";
import { formatNumber } from "../domain/numbers.mjs";
import { dayLabel } from "../domain/time.mjs";
import { setText } from "../domain/text.mjs";

const HEIGHT = 176;
const AXIS = 26;
const TOP = 14;
const LEFT = 44;
const RIGHT = 14;

function ticks(low, high) {
  const span = high - low || Math.max(1, high * 0.1);
  const step = [0.5, 1, 2, 2.5, 5, 10, 20, 25, 50, 100, 200, 500].find((size) => span / size <= 3.5) ?? 1000;
  // The same value every time: a flat line in the middle.
  if (low === high) [low, high] = [Math.max(0, low - step), high + step];
  const list = [];
  for (let value = Math.floor(low / step) * step; value < high + step; value += step) list.push(value);
  return list;
}

/** One line: the heaviest set of each session. The sessions listed below hold every value. */
export function TopSetChart({ points, exercise, unit }) {
  const box = useRef(null);
  const [width, setWidth] = useState(0);
  const [at, setAt] = useState(null);
  useEffect(() => {
    const observer = new ResizeObserver(([entry]) => setWidth(entry.contentRect.width));
    observer.observe(box.current);
    return () => observer.disconnect();
  }, []);

  const values = points.map((point) => point.value);
  const marks = ticks(Math.min(...values), Math.max(...values));
  const [low, high] = [marks[0], marks.at(-1)];
  const [first, last] = [points[0].time, points.at(-1).time];
  const x = (time) => LEFT + ((time - first) / (last - first || 1)) * (width - LEFT - RIGHT);
  const y = (value) => TOP + (1 - (value - low) / (high - low)) * (HEIGHT - TOP);
  const label = (point) => `${setText(point.set, exercise)}, ${dayLabel(point.time)}`;
  const shown = at === null ? null : points[at];
  const heaviest = isAssisted(exercise.id) ? "Menor ajuda em cada treino" : "Série mais pesada de cada treino";
  const name = unit === "kg" ? heaviest : "Mais repetições em cada treino";

  const nearest = (clientX) => {
    const px = clientX - box.current.getBoundingClientRect().left;
    let best = 0;
    points.forEach((point, i) => {
      if (Math.abs(x(point.time) - px) < Math.abs(x(points[best].time) - px)) best = i;
    });
    return best;
  };
  return (
    <figure className="chart">
      <figcaption>
        {name}
        <strong className="digits">{label(shown ?? points.at(-1))}</strong>
      </figcaption>
      <div
        ref={box}
        className="chart-plot"
        role="slider"
        tabIndex={0}
        aria-label={name}
        aria-valuemin={1}
        aria-valuemax={points.length}
        aria-valuenow={(at ?? points.length - 1) + 1}
        aria-valuetext={label(shown ?? points.at(-1))}
        onPointerMove={(event) => setAt(nearest(event.clientX))}
        onPointerDown={(event) => setAt(nearest(event.clientX))}
        onPointerLeave={() => setAt(null)}
        onBlur={() => setAt(null)}
        onKeyDown={(event) => {
          const now = at ?? points.length - 1;
          const to = { ArrowLeft: now - 1, ArrowRight: now + 1, Home: 0, End: points.length - 1 }[event.key];
          if (to === undefined) return;
          event.preventDefault();
          setAt(Math.min(points.length - 1, Math.max(0, to)));
        }}
      >
        {width > 0 && (
          <svg width={width} height={HEIGHT + AXIS} aria-hidden="true">
            {marks.map((value) => (
              <g key={value}>
                <line x1={LEFT} x2={width - RIGHT} y1={y(value)} y2={y(value)} className="grid" />
                <text x={LEFT - 8} y={y(value)} dy="0.35em" textAnchor="end">
                  {formatNumber(value)}
                </text>
              </g>
            ))}
            <text x={LEFT} y={HEIGHT + AXIS - 6}>
              {dayLabel(first)}
            </text>
            <text x={width - RIGHT} y={HEIGHT + AXIS - 6} textAnchor="end">
              {dayLabel(last)}
            </text>
            {shown && <line x1={x(shown.time)} x2={x(shown.time)} y1={TOP} y2={HEIGHT} className="cross" />}
            <polyline points={points.map((point) => `${x(point.time)},${y(point.value)}`).join(" ")} />
            {(points.length <= 30 ? points : [points.at(-1)]).map((point) => (
              <circle key={point.workoutId} cx={x(point.time)} cy={y(point.value)} r={point === (shown ?? points.at(-1)) ? 5.5 : 4} />
            ))}
            {shown && <circle cx={x(shown.time)} cy={y(shown.value)} r="5.5" />}
          </svg>
        )}
      </div>
    </figure>
  );
}
