import { PLATES } from "../domain/plates.mjs";

const PLATE = new Map(PLATES.map((plate) => [plate.kg, plate]));
const [WIDTH, HEIGHT, MIDDLE] = [360, 104, 52];
const COLLAR = 238;
const SLEEVE = 112;
const GAP = 1.5;

/**
 * The bar as it should look when it is loaded. The text beside it says the same,
 * so the drawing itself is hidden from screen readers.
 */
export function Barbell({ perSide = [], sides = 2, curved = false }) {
  const length = perSide.reduce((sum, kg) => sum + PLATE.get(kg).width + GAP, 0);
  // A very heavy bar gets thinner plates instead of running off the sleeve.
  const scale = Math.min(1, (SLEEVE - 10) / length);
  let x = COLLAR + 6;
  const plates = perSide.map((kg, i) => {
    const { color, height, width } = PLATE.get(kg);
    const plate = (
      <rect
        key={`${i}-${kg}`}
        className="plate"
        style={{ animationDelay: `${i * 35}ms` }}
        x={x}
        y={MIDDLE - height / 2}
        width={width * scale}
        height={height}
        rx="2.5"
        fill={color}
      />
    );
    x += (width + GAP) * scale;
    return plate;
  });
  const end = (loaded) => (
    <>
      <rect x={COLLAR} y={MIDDLE - 4.5} width={SLEEVE} height="9" rx="1.5" className="sleeve" />
      {loaded && plates}
      <rect x={COLLAR} y={MIDDLE - 11} width="5" height="22" rx="1.5" className="collar" />
    </>
  );
  return (
    <svg className="barbell" viewBox={`0 0 ${WIDTH} ${HEIGHT}`} aria-hidden="true">
      <path
        className="shaft"
        d={
          curved
            ? `M${WIDTH - COLLAR} ${MIDDLE}h22l14 -6l16 12l14 -6h${2 * COLLAR - WIDTH - 132}l14 6l16 -12l14 6h22`
            : `M${WIDTH - COLLAR} ${MIDDLE}H${COLLAR}`
        }
      />
      {end(true)}
      {sides === 2 ? (
        <g transform={`matrix(-1 0 0 1 ${WIDTH} 0)`}>{end(true)}</g>
      ) : (
        <circle cx={WIDTH - COLLAR} cy={MIDDLE} r="8" className="collar" />
      )}
    </svg>
  );
}
