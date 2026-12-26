const QUICK = 300; // ms
const NEAR = 24; // px
const BUTTONS = "button, a, summary"; // Enter presses these too.
const CONTROLS = `${BUTTONS}, label, input, select, textarea`;

/**
 * A double tap must not press what the first tap brought up, such as the button for
 * the next set. A quick second tap in the same place counts only when the same control
 * is still there and says the same. Holding Enter down follows that rule too.
 */
export function ignoreDoubleTaps() {
  let last = null;
  let ignored = false;
  const press = (event) => {
    const byKey = event.type === "keydown";
    const control = event.target.closest(byKey ? BUTTONS : CONTROLS);
    if (byKey && (!control || (event.key !== "Enter" && event.key !== " "))) return;
    const words = control && (control.getAttribute("aria-label") ?? control.textContent);
    const { clientX: x = 0, clientY: y = 0, timeStamp: time } = event;
    const again = last && (event.repeat || (time - last.time < QUICK && Math.hypot(x - last.x, y - last.y) < NEAR));
    ignored = !!again && (control !== last.control || words !== last.words);
    if (!ignored) last = { control, words, time, x, y };
  };
  const click = (event) => {
    if (ignored) {
      event.preventDefault();
      event.stopPropagation();
    } else if (last) last.time = event.timeStamp;
    ignored = false;
  };
  addEventListener("pointerdown", press, true);
  addEventListener("keydown", press, true);
  addEventListener("click", click, true);
  // With typing in between, it was not a double tap.
  addEventListener("input", () => (last = null), true);
}
