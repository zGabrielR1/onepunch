// Browsers only allow sound after a tap, so the first tap in a workout gets it ready.
let audio = null;

export function prepareSound() {
  try {
    audio ??= new AudioContext();
    if (audio.state === "suspended") audio.resume();
  } catch {
    // No sound here; the clock on screen still says that the rest is over.
  }
}

export function ring({ sound, vibrate }) {
  if (vibrate) navigator.vibrate?.([220, 120, 220]);
  if (!sound || audio?.state !== "running") return;
  for (const [at, frequency] of [[0, 660], [0.18, 880]]) {
    const start = audio.currentTime + at;
    const tone = audio.createOscillator();
    const level = audio.createGain();
    tone.frequency.value = frequency;
    level.gain.setValueAtTime(0, start);
    level.gain.linearRampToValueAtTime(0.35, start + 0.015);
    level.gain.exponentialRampToValueAtTime(0.001, start + 0.16);
    tone.connect(level).connect(audio.destination);
    tone.start(start);
    tone.stop(start + 0.17);
  }
}
