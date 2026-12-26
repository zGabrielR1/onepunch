// Drives the built web app in a real browser against a real server.
// The server must use a new, disposable data file: these checks write to it.
//
//   PLAYWRIGHT_MODULE  path of playwright's index.mjs, when it is not installed here
//   ONEPUNCH_QA_URL    default http://127.0.0.1:8098
//   ONEPUNCH_QA_OUT    where screenshots go, default /tmp/onepunch-qa
//   ONEPUNCH_QA_ONLY   run only the checks whose name contains this text
import assert from "node:assert/strict";
import { mkdir, readFile } from "node:fs/promises";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || "playwright");
const url = process.env.ONEPUNCH_QA_URL || "http://127.0.0.1:8098";
const out = process.env.ONEPUNCH_QA_OUT || "/tmp/onepunch-qa";
await mkdir(out, { recursive: true });

const WORKSPACE = "onepunch.workspace.v2";
const SESSION = "onepunch.session.v2";
const DRAFT = "onepunch.draft.v2";
const SETTINGS = "onepunch.settings.v2";
const OLD = "onepunch.workspace.v1";
const DAY = 86_400_000;

// ---- Invented records for the disposable browser profiles

const now = Date.now();
const set = (id, exerciseId, weight, reps, kind) => ({ id, exerciseId, weight, reps, done: true, ...(kind ? { kind } : {}) });
const routine = {
  id: "r1",
  name: "Superior",
  note: "",
  updatedAt: now - 60 * DAY,
  archived: false,
  exercises: [
    { exerciseId: "bench-press", sets: 3, reps: 6, repsMax: 8, restSeconds: 150 },
    { exerciseId: "barbell-row", sets: 2, reps: 8, repsMax: 12, restSeconds: 90 },
    { exerciseId: "assisted-pull-up", sets: 2, reps: 8, restSeconds: 90 },
  ],
};
const legs = {
  ...routine,
  id: "r2",
  name: "Inferior",
  exercises: [{ exerciseId: "squat", sets: 3, reps: 5, restSeconds: 180 }],
};
const workout = (id, daysAgo, weight, title = "Superior") => {
  const endedAt = now - daysAgo * DAY;
  return {
    id,
    routineId: "r1",
    title,
    startedAt: endedAt - 50 * 60_000,
    endedAt,
    updatedAt: endedAt,
    note: "",
    sets: [
      set(`${id}-0`, "bench-press", 40, 8, "warmup"),
      set(`${id}-1`, "bench-press", weight, 8),
      set(`${id}-2`, "bench-press", weight, 7),
      set(`${id}-3`, "barbell-row", 60, 10),
      set(`${id}-4`, "assisted-pull-up", 40, 8),
    ],
  };
};
const workspace = (patch = {}) => ({
  version: 2,
  routines: [routine, legs],
  workouts: [workout("w3", 2, 82.5), workout("w2", 9, 80), workout("w1", 40, 77.5)],
  exercises: [],
  lastSyncedAt: null,
  ...patch,
});

// ---- Running

const checks = [];
const check = (name, run) => checks.push({ name, run });
const browser = await chromium.launch({ executablePath: process.env.CHROME_PATH || undefined, args: ["--no-sandbox"] });

/** A new browser profile. `stored` is what an earlier visit left in localStorage. */
async function open(cleanup, { stored = {}, size = [390, 844], path = "/", init, network = false, ...options } = {}) {
  const context = await browser.newContext({
    viewport: { width: size[0], height: size[1] },
    locale: "pt-BR",
    timezoneId: "America/Sao_Paulo",
    reducedMotion: "reduce",
    acceptDownloads: true,
    ...options,
  });
  const errors = [];
  cleanup.push(async () => {
    await context.close();
    assert.deepEqual(errors, [], "errors in the page");
  });
  await context.addInitScript((entries) => {
    if (localStorage.getItem("qa")) return;
    localStorage.setItem("qa", "1");
    for (const [key, value] of Object.entries(entries)) localStorage.setItem(key, typeof value === "string" ? value : JSON.stringify(value));
  }, stored);
  if (init) await context.addInitScript(init);
  const tab = async (to = path) => {
    const page = await context.newPage();
    page.setDefaultTimeout(8000);
    page.on("pageerror", (error) => errors.push(error.message));
    page.on("console", (message) => {
      if (message.type() !== "error") return;
      // Refused and offline requests are logged by the browser itself.
      if (network && message.text().startsWith("Failed to load resource")) return;
      errors.push(message.text());
    });
    await page.goto(`${url}/#${to}`);
    return page;
  };
  return { context, page: await tab(), tab };
}

const read = (page, key) => page.evaluate((name) => JSON.parse(localStorage.getItem(name)), key);
const raw = (page, key) => page.evaluate((name) => localStorage.getItem(name), key);
const active = async (page) => (await read(page, SESSION)).active;
const button = (page, name) => page.getByRole("button", { name, exact: typeof name === "string" }).first();
const link = (page, name) => page.getByRole("link", { name, exact: typeof name === "string" }).first();
const heading = (page, name) => page.getByRole("heading", { name, exact: true }).first().waitFor();
const says = (page, text) => page.getByRole("status").filter({ hasText: text }).first().waitFor();
const visit = (page, path) => page.evaluate((to) => (location.hash = to), path);
const load = (page, setName = "série 1") => page.getByRole("textbox", { name: `Carga em kg, ${setName}`, exact: true });
const reps = (page, setName = "série 1") => page.getByRole("textbox", { name: `Repetições, ${setName}`, exact: true });
/** A person needs a moment for the next tap. The app ignores a quicker one where something new appeared. */
const moment = (page) => page.waitForTimeout(320);
const complete = async (page, ...names) => {
  for (const name of names) {
    await moment(page);
    await button(page, `Concluir ${name}`).click();
  }
};
const eventually = async (value, test, message) => {
  for (let i = 0; ; i++) {
    const got = await value();
    if (test(got)) return got;
    assert.ok(i < 80, `${message}: ${JSON.stringify(got)?.slice(0, 400)}`);
    await new Promise((resolve) => setTimeout(resolve, 50));
  }
};

// ---- Every screen at every width

const screens = [
  ["/", "hoje"],
  ["/rotinas", "rotinas"],
  ["/rotinas/r1", "rotina"],
  ["/rotinas/exemplos", "exemplos"],
  ["/historico", "historico"],
  ["/historico/w3", "treino-concluido"],
  ["/exercicios", "exercicios"],
  ["/exercicios/bench-press", "exercicio"],
  ["/ajustes", "ajustes"],
];

/** What is wrong with the page as it is drawn right now. */
const audit = () => {
  const wrong = [];
  const shown = (element) => element.checkVisibility({ visibilityProperty: true }) && !element.closest(".sr, .skip");
  if (document.documentElement.scrollWidth > innerWidth) wrong.push(`${document.documentElement.scrollWidth}px wide`);
  if ([...document.querySelectorAll("h1")].filter(shown).length < 1) wrong.push("no h1");
  for (const element of document.querySelectorAll("a, button, summary, input:not([type=file]), select, textarea")) {
    if (!shown(element)) continue;
    const name = element.getAttribute("aria-label") || element.labels?.[0]?.textContent || element.textContent;
    if (!name.trim()) wrong.push(`no name: ${element.outerHTML.slice(0, 90)}`);
    const { width, height } = element.getBoundingClientRect();
    if (width < 24 || height < 24) wrong.push(`too small to tap (${Math.round(width)}x${Math.round(height)}): ${name.trim()}`);
  }
  const text = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  for (let node = text.nextNode(); node; node = text.nextNode())
    if (node.data.trim() && shown(node.parentElement) && Number.parseFloat(getComputedStyle(node.parentElement).fontSize) < 13)
      wrong.push(`small text: ${node.data}`);
  return [...new Set(wrong)];
};

for (const [width, height] of [
  [1440, 900],
  [1024, 768],
  [768, 1024],
  [390, 844],
  [320, 640],
])
  check(`every screen fits ${width}px`, async (cleanup) => {
    const { page } = await open(cleanup, { size: [width, height], stored: { [WORKSPACE]: workspace() } });
    const look = async (label) => {
      await page.waitForTimeout(60);
      await page.screenshot({ path: `${out}/${width}-${label}.png` });
      assert.deepEqual(await page.evaluate(audit), [], `${label} at ${width}px`);
    };
    for (const [path, label] of screens) {
      await visit(page, path);
      await look(label);
    }
    await visit(page, "/rotinas/r1");
    await button(page, "Começar treino").click();
    await look("treino");
    await complete(page, "aquecimento", "série 1");
    await look("descanso");
    await button(page, "Opções de Supino reto").click();
    await look("opcoes");
    await page.keyboard.press("Escape");
    await visit(page, "/");
    await look("treino-em-andamento");
    await visit(page, "/treino/finalizar");
    await look("finalizar");
    await button(page, "Salvar treino").click();
    await look("resumo");
    await visit(page, "/rotinas/r1");
    await button(page, "Editar").click();
    await button(page, /^Supino reto/).click();
    await look("editor");
  });

// ---- Logging a workout

check("the first visit creates nothing until something is chosen", async (cleanup) => {
  const { page } = await open(cleanup);
  await heading(page, "Monte a sua semana de treino");
  assert.deepEqual(await page.evaluate(() => Object.keys(localStorage)), ["qa"]);
  await button(page, "Usar Superior e inferior").click();
  await heading(page, "Hoje");
  const { routines, workouts } = await read(page, WORKSPACE);
  assert.deepEqual([routines.map((r) => r.name).sort(), workouts], [["Inferior A", "Inferior B", "Superior A", "Superior B"], []]);
  await page.screenshot({ path: `${out}/primeiro-uso.png` });
});

check("a workout survives reloads, half-typed numbers included", async (cleanup) => {
  const { page } = await open(cleanup, { stored: { [WORKSPACE]: workspace({ workouts: [] }) } });
  await button(page, "Começar treino").click();
  assert.equal(await load(page).inputValue(), "", "a load was suggested without history");
  await load(page).fill("20,5");
  await reps(page).fill("10");
  await complete(page, "série 1");
  await page.getByRole("timer").waitFor();
  assert.equal(await load(page, "série 2").inputValue(), "20,5", "straight sets move together");
  await load(page, "série 2").fill("22,");
  const before = await active(page);
  await page.reload();
  await heading(page, "Superior");
  await page.getByRole("timer").waitFor();
  assert.deepEqual(await active(page), before);
  assert.equal(await page.getByRole("button", { name: "Desmarcar série 1" }).getAttribute("aria-pressed"), "true");
  await button(page, /^22, kg|^Série 2/).click();
  assert.equal(await load(page, "série 2").inputValue(), "22,");
  await load(page, "série 2").fill("0");
  await complete(page, "série 2");
  await link(page, "Finalizar").click();
  await page.getByText("205 kg", { exact: true }).waitFor();
  await page.getByText(/séries sem concluir ficam de fora/).waitFor();
  await button(page, "Salvar treino").click();
  await heading(page, "Treino salvo");
  const [saved] = (await read(page, WORKSPACE)).workouts;
  assert.deepEqual(saved.sets.map((s) => [s.weight, s.reps]), [[20.5, 10], [0, 6]]);
  assert.equal(await active(page).catch(() => null), null);
});

check("a set without a valid load or reps is refused and explained", async (cleanup) => {
  const { page } = await open(cleanup, { stored: { [WORKSPACE]: workspace({ workouts: [] }) } });
  await button(page, "Começar treino").click();
  const refused = async (text) => {
    await complete(page, "série 1");
    await page.getByRole("alert").filter({ hasText: text }).waitFor();
    assert.equal((await active(page)).sets.some((s) => s.done), false);
  };
  await refused("Falta a carga. Sem peso, use 0.");
  await eventually(() => load(page).evaluate((input) => input === document.activeElement), Boolean, "the empty field has focus");
  await load(page).fill("vinte");
  await refused("A carga precisa ser um número, como 22,5.");
  await load(page).fill("2500");
  await refused("A carga pode ir até 2.000 kg.");
  await load(page).fill("60");
  await reps(page).fill("0");
  await refused("Faltam as repetições.");
  // Enter goes from the load to the reps and then completes the set.
  await load(page).fill("60");
  await load(page).press("Enter");
  await page.keyboard.type("8");
  await page.keyboard.press("Enter");
  await button(page, "Concluir série 2").waitFor();
  assert.deepEqual((await active(page)).sets.filter((s) => s.done).map((s) => [s.weight, s.reps]), [["60", "8"]]);
});

check("last time's loads come back and the bar shows them", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/rotinas/r1", stored: { [WORKSPACE]: workspace() } });
  await button(page, "Começar treino").click();
  const { sets } = await active(page);
  assert.deepEqual(
    sets.filter((s) => s.exerciseId === "bench-press").map((s) => [s.weight, s.reps, s.kind ?? "", s.done]),
    [["40", "8", "warmup", false], ["82,5", "8", "", false], ["82,5", "7", "", false], ["82,5", "7", "", false]],
  );
  await page.getByText("10 por lado", { exact: true }).waitFor();
  await complete(page, "aquecimento");
  assert.equal(await page.getByRole("timer").count(), 0, "a warm-up started a rest");
  await page.getByText("25 · 5 · 1,25 por lado", { exact: true }).waitFor();
  assert.equal(await page.locator(".barbell .plate").count(), 6);
  await button(page, "Aumentar carga").click();
  await page.getByText("25 · 5 · 2,5 por lado", { exact: true }).waitFor();
  await complete(page, "série 1");
  await page.getByText("Recorde de carga", { exact: true }).waitFor();
});

check("a double tap or a held key never completes a set nobody did", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/rotinas/r1", stored: { [WORKSPACE]: workspace() }, hasTouch: true });
  const twice = async (target) => {
    const { x, y, width, height } = await target.boundingBox();
    for (let i = 0; i < 2; i++) {
      await page.touchscreen.tap(x + width / 2, y + height / 2);
      await page.waitForTimeout(60);
    }
    await moment(page);
  };
  const done = async () => (await active(page)).sets.filter((s) => s.done).length;
  await twice(button(page, "Começar treino"));
  assert.equal(await done(), 0);
  await button(page, "Aquecimento").click();
  // The big button turns into the one for the next set.
  await twice(button(page, "Concluir aquecimento 1"));
  assert.equal(await done(), 1);
  // The one in the row turns into its opposite.
  await twice(page.locator(".sets").getByRole("button", { name: "Concluir aquecimento 2" }));
  assert.equal(await done(), 2);
  await twice(button(page, "Aumentar carga"));
  assert.equal(await load(page).inputValue(), "87,5", "two quick steps are two steps");
  // The button keeps the focus, so Enter can go on from there, one set at a time.
  await button(page, "Concluir série 1").focus();
  await page.keyboard.press("Enter");
  await page.keyboard.press("Enter");
  assert.equal(await done(), 3);
  await moment(page);
  for (let i = 0; i < 4; i++) await page.keyboard.down("Enter");
  await page.keyboard.up("Enter");
  assert.equal(await done(), 4);
  await moment(page);
  await page.keyboard.press("Enter");
  assert.equal(await page.evaluate(() => document.activeElement.textContent), "Remada curvada com barra", "the next exercise has the focus");
});

check("the rest deadline is kept, adjustable and announced", async (cleanup) => {
  const { page } = await open(cleanup, {
    stored: { [WORKSPACE]: workspace() },
    path: "/rotinas/r1",
    init: () => {
      globalThis.buzzes = [];
      Object.defineProperty(navigator, "vibrate", { value: (pattern) => globalThis.buzzes.push(pattern) });
    },
  });
  await page.clock.install({ time: now });
  await page.reload();
  await button(page, "Começar treino").click();
  await complete(page, "aquecimento", "série 1");
  const { restUntil } = await active(page);
  assert.ok(Math.abs(restUntil - now - 150_000) < 5000, `${restUntil - now}`);
  await button(page, "Somar 15 segundos").click();
  assert.equal((await active(page)).restUntil, restUntil + 15_000);
  await button(page, "Tirar 15 segundos").click();
  await button(page, "Tirar 15 segundos").click();
  assert.equal((await active(page)).restUntil, restUntil - 15_000);
  await page.clock.fastForward(100_000);
  assert.match(await page.title(), /^0:3\d de descanso/);
  assert.deepEqual(await page.evaluate(() => globalThis.buzzes), []);
  await page.clock.fastForward(40_000);
  await page.getByText("Descanso terminado").first().waitFor();
  assert.equal((await page.evaluate(() => globalThis.buzzes)).length, 1);
  await button(page, "Fechar").click();
  assert.equal(await page.getByRole("timer").count(), 0);
  assert.equal((await active(page)).restUntil, null);
});

check("changes in a workout can be undone", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/rotinas/r1", stored: { [WORKSPACE]: workspace() } });
  await button(page, "Começar treino").click();
  const start = await active(page);
  await button(page, "Opções de Supino reto").click();
  await button(page, /^Trocar exercício/).click();
  await page.getByRole("searchbox", { name: "Buscar exercício" }).fill("maquina");
  await button(page, /^Supino na máquina/).click();
  await heading(page, "Supino na máquina");
  await says(page, "Supino reto deu lugar a Supino na máquina.");
  await button(page, "Desfazer").click();
  await heading(page, "Supino reto");
  assert.deepEqual(await active(page), start);

  await button(page, /^Série 2,/).click();
  await button(page, "Remover").click();
  await says(page, "Série 2 saiu do treino.");
  assert.equal((await active(page)).sets.length, start.sets.length - 1);
  await button(page, "Desfazer").click();
  assert.deepEqual((await active(page)).sets, start.sets);

  await complete(page, "aquecimento");
  await button(page, "Opções de Supino reto").click();
  await button(page, "Remover do treino").click();
  await button(page, "Remover exercício").click();
  await heading(page, "Remada curvada com barra");
  await moment(page);
  await button(page, "Desfazer").click();
  assert.equal((await active(page)).sets.filter((s) => s.done).length, 1);

  await button(page, "Opções do treino").click();
  await button(page, "Descartar treino").click();
  await button(page, "Continuar treinando").click();
  assert.equal((await active(page)).id, start.id);
  await button(page, "Opções do treino").click();
  await button(page, "Descartar treino").click();
  await moment(page);
  await page.getByRole("dialog").getByRole("button", { name: "Descartar treino" }).click();
  await heading(page, "Hoje");
  assert.equal(await raw(page, SESSION), null);
  assert.equal((await read(page, WORKSPACE)).workouts.length, 3);
});

check("warm-ups and assistance never count as volume or records", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/exercicios/assisted-pull-up", stored: { [WORKSPACE]: workspace({ routines: [] }) } });
  await button(page, "Começar treino com ele").click();
  const help = page.getByRole("textbox", { name: "Carga em kg de assistência, série 1", exact: true });
  await help.fill("50,5");
  await complete(page, "série 1");
  assert.equal(await page.getByText(/^Recorde/).count(), 0);
  await link(page, "Finalizar").click();
  await page.getByText("50,5 kg de ajuda × 8", { exact: true }).waitFor();
  await page.getByText("0 kg", { exact: true }).waitFor();
  await button(page, "Salvar treino").click();
  await heading(page, "Treino salvo");
  assert.equal(await page.getByText(/recorde/).count(), 0);
  assert.equal((await read(page, WORKSPACE)).workouts[0].sets[0].weight, 50.5);
});

check("a forgotten workout can end at its last set, and the routine can learn from it", async (cleanup) => {
  const started = now - 5 * 3_600_000;
  const session = {
    id: "a1",
    routineId: "r2",
    title: "Inferior",
    startedAt: started,
    note: "",
    restUntil: null,
    exercises: [legs.exercises[0], { exerciseId: "plank", sets: 1, reps: 30, restSeconds: 60 }],
    sets: [
      { id: "s1", exerciseId: "squat", weight: "100", reps: "5", done: true, doneAt: started + 600_000 },
      { id: "s2", exerciseId: "plank", weight: "0", reps: "30", done: true, doneAt: started + 1_200_000 },
    ],
  };
  const { page } = await open(cleanup, { path: "/treino/finalizar", stored: { [WORKSPACE]: workspace(), [SESSION]: { version: 2, active: session } } });
  await page.getByText("20 min", { exact: true }).waitFor();
  await button(page, "Terminou agora").click();
  await page.getByText("5 h 00 min", { exact: true }).waitFor();
  await button(page, /^Terminou às/).click();
  await page.getByRole("switch", { name: /^Atualizar a rotina Inferior/ }).check();
  await button(page, "Salvar treino").click();
  await heading(page, "Treino salvo");
  const { workouts, routines } = await read(page, WORKSPACE);
  assert.equal(workouts.find((w) => w.id === "a1").endedAt, started + 1_200_000);
  assert.deepEqual(routines.find((r) => r.id === "r2").exercises.map((s) => [s.exerciseId, s.sets]), [["squat", 1], ["plank", 1]]);
});

check("a workout already in history is not saved twice", async (cleanup) => {
  const session = {
    id: "w3",
    routineId: "r1",
    title: "Outro conteúdo",
    startedAt: now - 3_600_000,
    note: "",
    restUntil: null,
    exercises: [legs.exercises[0]],
    sets: [{ id: "s1", exerciseId: "squat", weight: "100", reps: "5", done: true, doneAt: now }],
  };
  const { page } = await open(cleanup, { path: "/treino/finalizar", stored: { [WORKSPACE]: workspace(), [SESSION]: { version: 2, active: session } } });
  const before = await raw(page, WORKSPACE);
  await button(page, "Salvar treino").click();
  await says(page, "Este treino já está no histórico. Nada foi alterado.");
  assert.equal(await raw(page, WORKSPACE), before);
  assert.equal((await active(page)).id, "w3");
});

check("rest and notes set during a workout reach the routine", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/rotinas/r1", stored: { [WORKSPACE]: workspace() } });
  await button(page, "Começar treino").click();
  await button(page, "Opções de Supino reto").click();
  await button(page, /^Tempo de descanso/).click();
  await button(page, "3 min").click();
  await button(page, "Opções de Supino reto").click();
  await button(page, /^Escrever nota/).click();
  await page.getByRole("textbox", { name: "Nota" }).fill("Banco no furo 4");
  await button(page, "Salvar nota").click();
  await button(page, "Banco no furo 4").waitFor();
  const { restSeconds, note } = (await read(page, WORKSPACE)).routines.find((r) => r.id === "r1").exercises[0];
  assert.deepEqual([restSeconds, note], [180, "Banco no furo 4"]);
});

// ---- Routines and exercises

check("the routine editor keeps a draft and saves only when it is valid", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/rotinas", stored: { [WORKSPACE]: workspace() } });
  await button(page, "Criar").click();
  await button(page, "Salvar rotina").click();
  await page.getByRole("alert").filter({ hasText: "Dê um nome à rotina." }).waitFor();
  await page.getByRole("textbox", { name: "Nome" }).fill("  Braços  ");
  await button(page, "Adicionar exercícios").click();
  await page.getByRole("searchbox", { name: "Buscar exercício" }).fill("rosca direta");
  await button(page, /^Rosca direta/).click();
  await page.getByRole("searchbox", { name: "Buscar exercício" }).fill("triceps");
  await page.getByRole("dialog").getByRole("button", { name: /Tríceps/ }).first().click();
  await button(page, "Adicionar 2 exercícios").click();
  await page.reload();
  await heading(page, "Nova rotina");
  assert.equal(await page.getByRole("textbox", { name: "Nome" }).inputValue(), "  Braços  ");
  const first = (await read(page, DRAFT)).draft.exercises[0].exerciseId;
  await page.getByRole("button", { name: /^Descer/ }).first().click();
  assert.equal((await read(page, DRAFT)).draft.exercises[1].exerciseId, first);
  await page.locator(".spec .row").first().click();
  await page.getByRole("textbox", { name: "Séries" }).fill("0");
  await button(page, "Salvar rotina").click();
  await page.getByRole("alert").filter({ hasText: "Confira séries, repetições e descanso." }).waitFor();
  await page.getByRole("textbox", { name: "Séries" }).fill("4");
  await button(page, "Salvar rotina").click();
  await heading(page, "Braços");
  assert.equal(await raw(page, DRAFT), null);
  const saved = (await read(page, WORKSPACE)).routines.at(-1);
  assert.deepEqual([saved.name, saved.exercises.length, saved.exercises[0].sets], ["Braços", 2, 4]);
});

check("a draft of a routine that changed elsewhere is saved as a copy", async (cleanup) => {
  const draft = { original: routine, draft: { ...routine, name: "Superior novo" }, isNew: false };
  const changed = { ...routine, name: "Mudou no celular", updatedAt: now };
  const { page } = await open(cleanup, { path: "/rotinas/editar", stored: { [WORKSPACE]: workspace({ routines: [changed] }), [DRAFT]: draft } });
  await page.getByText(/^Esta rotina mudou depois/).waitFor();
  await button(page, "Salvar como nova rotina").click();
  await heading(page, "Superior novo (cópia)");
  assert.deepEqual((await read(page, WORKSPACE)).routines.map((r) => r.name), ["Mudou no celular", "Superior novo (cópia)"]);
});

check("routines can be duplicated, archived and restored", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/rotinas/r1", stored: { [WORKSPACE]: workspace() } });
  await button(page, "Opções de Superior").click();
  await button(page, /^Duplicar/).click();
  await heading(page, "Nova rotina");
  await visit(page, "/rotinas/r2");
  await button(page, "Editar").click();
  await says(page, "Você tem um rascunho aberto.");
  await heading(page, "Nova rotina");
  await button(page, "Descartar").click();
  await visit(page, "/rotinas/r1");
  await button(page, "Opções de Superior").click();
  await button(page, /^Arquivar/).click();
  await heading(page, "Rotinas");
  await page.getByText("1 rotina arquivada").click();
  await link(page, /^Superior/).click();
  await button(page, "Restaurar rotina").click();
  await button(page, "Começar treino").waitFor();
  assert.equal((await read(page, WORKSPACE)).routines.find((r) => r.id === "r1").archived, false);
});

check("own exercises work like the built-in ones", async (cleanup) => {
  const { page } = await open(cleanup, { stored: { [WORKSPACE]: workspace({ routines: [], workouts: [] }) } });
  await button(page, "Treino livre").click();
  await button(page, "Adicionar exercício").click();
  await page.getByRole("searchbox", { name: "Buscar exercício" }).fill("Remada cavalinho da academia");
  await button(page, "Criar exercício").click();
  const form = page.getByRole("dialog", { name: "Criar exercício" });
  await button(form, "Salvar exercício").click();
  await form.getByText("Escolha o grupo muscular e o equipamento.").waitFor();
  await form.getByRole("combobox", { name: "Grupo muscular" }).selectOption("Costas");
  await form.getByRole("combobox", { name: "Equipamento" }).selectOption("Barra");
  await button(form, "Salvar exercício").click();
  await moment(page);
  await button(page, "Adicionar 1 exercício").click();
  await heading(page, "Remada cavalinho da academia");
  await load(page).fill("60");
  await page.getByText("20 por lado", { exact: true }).waitFor();
  await complete(page, "série 1");
  await link(page, "Finalizar").click();
  await button(page, "Salvar treino").click();
  const { exercises, workouts } = await read(page, WORKSPACE);
  assert.match(exercises[0].id, /^custom-/);
  assert.equal(workouts[0].sets[0].exerciseId, exercises[0].id);
  await visit(page, `/exercicios/${exercises[0].id}`);
  await button(page, /^Opções de/).click();
  await button(page, /^Arquivar/).click();
  await visit(page, "/exercicios");
  await page.getByRole("searchbox").fill("cavalinho");
  await page.getByText("Nenhum exercício com esses filtros.").waitFor();
  await visit(page, `/historico/${workouts[0].id}`);
  await page.getByText("Remada cavalinho da academia").first().waitFor();
});

check("the exercise search ignores accents and combines filters", async (cleanup) => {
  const catalog = JSON.parse(await readFile(new URL("../shared/catalog.json", import.meta.url), "utf8"));
  const { page } = await open(cleanup, { path: "/exercicios" });
  const rows = page.locator(".split-list .rows .row");
  await rows.first().waitFor();
  assert.equal(await rows.count(), catalog.length);
  await page.getByRole("searchbox").fill("TRICEPS");
  const all = await eventually(() => rows.count(), (count) => count < catalog.length, "the search filters");
  assert.ok(all > 3);
  await page.getByRole("combobox", { name: "Equipamento" }).selectOption("Polia");
  const some = await eventually(() => rows.count(), (count) => count < all, "the filter narrows");
  assert.ok(some > 0);
  await page.getByRole("searchbox").fill("nada disso");
  await button(page, "Limpar filtros").click();
  await eventually(() => rows.count(), (count) => count === catalog.length, "the filters clear");
});

check("an exercise shows its records and a chart that works by keyboard", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/exercicios/bench-press", stored: { [WORKSPACE]: workspace() } });
  const chart = page.getByRole("slider", { name: "Série mais pesada de cada treino" });
  assert.match(await chart.getAttribute("aria-valuetext"), /^82,5/);
  await chart.press("Home");
  assert.match(await chart.getAttribute("aria-valuetext"), /^77,5/);
  await chart.press("ArrowRight");
  assert.match(await chart.getAttribute("aria-valuetext"), /^80/);
  assert.deepEqual(await page.locator(".best strong").allInnerTexts(), ["82,5\u00a0kg ×\u00a08"]);
  await heading(page, "3 sessões");
});

check("history has a calendar, a search and a way to repeat", async (cleanup) => {
  const other = { ...workout("w9", 2, 60, "Treino do hotel"), endedAt: now - 2 * DAY + 60_000 };
  const { page } = await open(cleanup, { path: "/historico", stored: { [WORKSPACE]: workspace({ workouts: [other, ...workspace().workouts] }) } });
  const rows = page.locator(".split-list .rows .row");
  await rows.first().waitFor();
  const day = page.getByRole("button", { name: /Treino do hotel, Superior$/ });
  await day.click();
  assert.equal(await rows.count(), 2);
  await day.click();
  await button(page, "Mês anterior").click();
  await button(page, "Mês anterior").click();
  await button(page, "Mês anterior").click();
  await page.getByText("Nenhum treino neste mês.").waitFor();
  await page.getByRole("searchbox").fill("hotel");
  await eventually(() => rows.count(), (count) => count === 1, "the search finds one");
  await rows.first().click();
  await heading(page, "Treino do hotel");
  await button(page, "Repetir este treino").click();
  const session = await active(page);
  assert.equal(session.sets.length, 5);
  assert.ok(session.sets.every((s) => !s.done) && session.id !== "w9");
});

check("back returns to the same place", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/exercicios", stored: { [WORKSPACE]: workspace() } });
  await page.locator(".split-list .row").nth(60).scrollIntoViewIfNeeded();
  const top = await page.evaluate(() => scrollY);
  assert.ok(top > 1000);
  await page.locator(".split-list .row").nth(60).click();
  await button(page, "Voltar").click();
  await heading(page, "Exercícios");
  await eventually(() => page.evaluate(() => scrollY), (y) => Math.abs(y - top) < 80, `scroll returns to ${top}`);
  await visit(page, "/exercicios/bench-press");
  await page.goBack();
  await heading(page, "Exercícios");
});

// ---- Data on this device

check("the app opens and records offline, and caches nothing personal", async (cleanup) => {
  const { page, context } = await open(cleanup, { stored: { [WORKSPACE]: workspace() }, network: true });
  await visit(page, "/ajustes");
  await button(page, "Sincronizar agora").click();
  await says(page, "Tudo sincronizado.");
  await page.evaluate(() => navigator.serviceWorker.ready);
  await context.setOffline(true);
  await page.reload();
  await heading(page, "Ajustes");
  await button(page, "Sincronizar agora").click();
  await page.getByRole("alert").filter({ hasText: "Não foi possível falar com o servidor." }).waitFor();
  await visit(page, "/rotinas/r1");
  await button(page, "Começar treino").click();
  await complete(page, "aquecimento");
  await page.reload();
  assert.equal((await active(page)).sets.filter((s) => s.done).length, 1);
  const cached = await page.evaluate(async () => {
    const all = await Promise.all((await caches.keys()).map(async (name) => (await (await caches.open(name)).keys()).map((request) => new URL(request.url).pathname)));
    return all.flat();
  });
  assert.ok(cached.includes("/") && cached.length > 3);
  assert.deepEqual(cached.filter((path) => path.startsWith("/api")), []);
});

check("version 1 data moves over and the original stays", async (cleanup) => {
  const { exercises: _, ...rest } = workspace();
  const old = JSON.stringify({
    ...rest,
    version: 1,
    routines: [{ ...legs, exercises: [{ exerciseId: "squat", sets: "3", reps: "5", restSeconds: "180" }] }],
    workouts: [workout("w1", 40, 77.5)].map((w) => ({ ...w, sets: w.sets.map(({ kind, ...s }) => ({ ...s, weight: String(s.weight), reps: String(s.reps) })) })),
    active: {
      id: "a1",
      routineId: null,
      title: "Em andamento",
      startedAt: now - 60_000,
      note: "",
      restUntil: null,
      exercises: [{ exerciseId: "squat", sets: 1, reps: 5, restSeconds: 90 }],
      sets: [{ id: "s1", exerciseId: "squat", weight: "102,", reps: "5", done: false }],
    },
  });
  const { page } = await open(cleanup, { stored: { [OLD]: old } });
  await link(page, /^Em andamento/).click();
  assert.equal(await load(page).inputValue(), "102,");
  const moved = await read(page, WORKSPACE);
  assert.deepEqual([moved.version, moved.routines[0].exercises[0].sets, moved.workouts[0].sets[1].weight], [2, 3, 77.5]);
  assert.equal(await raw(page, OLD), old);
});

for (const [name, key, value] of [
  ["empty", WORKSPACE, ""],
  ["broken", WORKSPACE, "{invalid"],
  ["incomplete", WORKSPACE, JSON.stringify({ ...workspace(), routines: [null] })],
  ["version 1", OLD, "{invalid"],
  ["session", SESSION, JSON.stringify({ version: 2, active: "broken" })],
])
  check(`unreadable data is never replaced (${name})`, async (cleanup) => {
    const { page } = await open(cleanup, { stored: { [WORKSPACE]: workspace(), ...(key === OLD ? { [WORKSPACE]: undefined } : {}), [key]: value } });
    await heading(page, "Uma parte dos seus dados não pôde ser lida");
    assert.equal(await raw(page, key), value);
    const [file] = await Promise.all([page.waitForEvent("download"), button(page, "Baixar os dados originais").click()]);
    const saved = JSON.parse(await readFile(await file.path(), "utf8"));
    assert.deepEqual([saved.format, saved.original[key]], ["onepunch.recovery", value]);
    await button(page, "Continuar sem essa parte").click();
    await button(page, "Continuar").click();
    await heading(page, key === SESSION ? "Hoje" : "Monte a sua semana de treino");
    const kept = await page.evaluate((k) => Object.entries(localStorage).find(([other]) => other.startsWith("onepunch.unreadable.") && other.endsWith(k))?.[1], key);
    assert.equal(kept, value);
    await visit(page, "/ajustes");
    await button(page, "Baixar os dados que não puderam ser lidos").waitFor();
  });

/** Runs in the page. From then on `full = true` there refuses every write. */
const limitedStorage = () => {
  const store = Storage.prototype.setItem;
  Storage.prototype.setItem = function (...args) {
    if (globalThis.full) throw new DOMException("full", "QuotaExceededError");
    return store.apply(this, args);
  };
};

check("unreadable data stays where it is when there is no room to set it aside", async (cleanup) => {
  const { page } = await open(cleanup, { stored: { [WORKSPACE]: "{invalid" }, init: limitedStorage });
  const goOn = async () => {
    await button(page, "Continuar sem essa parte").click();
    await button(page, "Continuar").click();
  };
  await page.evaluate(() => (globalThis.full = true));
  await goOn();
  await says(page, "Não foi possível guardar os dados originais.");
  assert.equal(await raw(page, WORKSPACE), "{invalid");
  await page.evaluate(() => (globalThis.full = false));
  await goOn();
  await heading(page, "Monte a sua semana de treino");
});

check("a full browser storage never loses the workout on screen", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/rotinas/r1", stored: { [WORKSPACE]: workspace() }, init: limitedStorage });
  await button(page, "Começar treino").click();
  await page.evaluate(() => (globalThis.full = true));
  await complete(page, "aquecimento");
  await page.getByRole("alert").filter({ hasText: "ainda não foram salvas" }).waitFor();
  await link(page, "Finalizar").click();
  await button(page, "Salvar treino").click();
  await says(page, "Não foi possível salvar neste navegador.");
  assert.equal((await read(page, WORKSPACE)).workouts.length, 3);
  await page.evaluate(() => (globalThis.full = false));
  await button(page, "Salvar treino").click();
  await heading(page, "Treino salvo");
  assert.equal((await read(page, WORKSPACE)).workouts.length, 4);
  assert.equal(await page.getByRole("alert").count(), 0);
});

check("two tabs show the same workout", async (cleanup) => {
  const { page, tab } = await open(cleanup, { path: "/rotinas/r1", stored: { [WORKSPACE]: workspace() } });
  const second = await tab("/");
  await button(page, "Começar treino").click();
  await link(second, /^Superior/).first().click();
  await complete(second, "aquecimento");
  await page.getByRole("button", { name: "Desmarcar aquecimento" }).waitFor();
  await complete(page, "série 1");
  await second.getByRole("button", { name: "Desmarcar série 1" }).waitFor();
});

check("a backup restores in another browser, and only once", async (cleanup) => {
  const session = { ...workspace().routines[1] };
  const { page } = await open(cleanup, { path: "/ajustes", stored: { [WORKSPACE]: workspace(), [DRAFT]: { original: session, draft: { ...session, name: "Variação" }, isNew: false } } });
  const [file] = await Promise.all([page.waitForEvent("download"), button(page, "Baixar backup").click()]);
  assert.match(file.suggestedFilename(), /^onepunch-backup-\d{4}-\d\d-\d\d\.json$/);
  const { page: other } = await open(cleanup, { path: "/ajustes" });
  const choose = async (path) => other.getByLabel("Arquivo de backup").setInputFiles(path);
  await choose(await file.path());
  await other.getByText(/^Vai entrar: 3 treinos novos, 2 rotinas novas, o rascunho de rotina\./).waitFor();
  await button(other, "Restaurar").click();
  await says(other, "Backup restaurado.");
  const [before, after] = [await read(page, WORKSPACE), await read(other, WORKSPACE)];
  assert.deepEqual([after.workouts, after.routines], [before.workouts, before.routines]);
  assert.equal((await read(other, DRAFT)).draft.name, "Variação");
  await button(other, "Baixar a cópia de antes da última restauração").waitFor();
  await choose(await file.path());
  await other.getByText(/^Tudo o que está no arquivo já existe aqui\./).waitFor();
  await button(other.getByRole("dialog"), "Voltar").click();
  await choose({ name: "foto.json", mimeType: "application/json", buffer: Buffer.from("{}") });
  await says(other, "Este arquivo não é um backup do app.");
  await button(other, "Fechar aviso").click();
  // Saved again by a text editor in another encoding, which would damage every “ç”.
  await choose({ name: "editado.json", mimeType: "application/json", buffer: Buffer.from(await readFile(await file.path(), "utf8"), "latin1") });
  await says(other, "Este arquivo não é um backup do app.");
  assert.deepEqual(await read(other, WORKSPACE), after);
});

check("the gym's bars and plates change what is drawn", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/ajustes", stored: { [WORKSPACE]: workspace() } });
  await button(page, "25 kg").click();
  await button(page, "1,25 kg").click();
  await page.getByRole("textbox", { name: "Barra reta (kg)" }).fill("quinze");
  await page.getByText("Use um peso de 0 a 100.").waitFor();
  await page.getByRole("textbox", { name: "Barra reta (kg)" }).fill("15");
  await page.reload();
  assert.equal(await page.getByRole("button", { name: "25 kg", exact: true }).getAttribute("aria-pressed"), "false");
  const stored = await read(page, SETTINGS);
  assert.deepEqual([stored.bars.barbell, stored.plates], [15, [20, 15, 10, 5, 2.5]]);
  await visit(page, "/rotinas/r1");
  await button(page, "Começar treino").click();
  await complete(page, "aquecimento");
  await page.getByText("20 · 10 · 2,5 por lado, soma 80 kg: faltam 2,5 kg", { exact: true }).waitFor();
});

// ---- Sync, against the real server

check("sync carries finished work between browsers and never the workout in progress", async (cleanup) => {
  const mine = { id: "custom-qa", name: "Do meu jeito", muscle: "Core", equipment: "Polia", description: "", updatedAt: now, archived: false };
  const shared = { ...legs, id: "sync-r", name: "Sincronizada" };
  const done = { ...workout("sync-w", 3, 70), routineId: "sync-r" };
  const { page } = await open(cleanup, { path: "/", stored: { [WORKSPACE]: workspace({ routines: [shared], workouts: [done], exercises: [mine] }) } });
  await button(page, "Treino livre").click();
  const { id } = await active(page);
  await visit(page, "/ajustes");
  const [request] = await Promise.all([page.waitForRequest("**/api/sync"), button(page, "Sincronizar agora").click()]);
  await says(page, "Tudo sincronizado.");
  assert.deepEqual(Object.keys(request.postDataJSON()).sort(), ["contract", "exercises", "routines", "workouts"]);
  assert.equal(request.postData().includes(id), false);
  assert.equal((await active(page)).id, id);

  const { page: other } = await open(cleanup, { path: "/ajustes" });
  await other.getByRole("switch", { name: /^Sincronizar sozinho/ }).check();
  await other.reload();
  const got = await eventually(() => read(other, WORKSPACE), (w) => w?.workouts.some((x) => x.id === "sync-w"), "the workout arrives");
  assert.deepEqual(got.workouts.find((w) => w.id === "sync-w"), done);
  assert.deepEqual(got.exercises.find((e) => e.id === "custom-qa"), mine);
  assert.equal(await raw(other, SESSION), null);
});

check("a refused or strange sync answer changes nothing", async (cleanup) => {
  const { page } = await open(cleanup, { path: "/ajustes", stored: { [WORKSPACE]: workspace({ workouts: [workout("conflict-w", 3, 70)] }) }, network: true });
  const sync = () => button(page, "Sincronizar agora").click();
  await sync();
  await says(page, "Tudo sincronizado.");
  const before = await raw(page, WORKSPACE);
  const { routines, workouts, exercises } = JSON.parse(before);
  const later = (records) => records.map((r) => ({ ...r, name: "Não pode entrar", updatedAt: r.updatedAt + DAY }));
  const answers = [
    [{ routines: later(routines), workouts: workouts.map((w) => ({ ...w, title: "Outro" })), exercises }, "já existe com conteúdo diferente"],
    [{ routines: [{ ...later(routines)[0], name: null }], workouts: [], exercises }, "Dados não reconhecidos"],
    [{ error: "O treino já existe no servidor com conteúdo diferente." }, "já existe no servidor", 409],
  ];
  for (const [json, text, status = 200] of answers) {
    await page.route("**/api/sync", (route) => route.fulfill({ status, json }));
    await sync();
    await page.getByRole("alert").filter({ hasText: text }).waitFor();
    assert.equal(await raw(page, WORKSPACE), before, text);
    await page.unroute("**/api/sync");
  }
  await page.route("**/api/health", (route) => route.fulfill({ json: { ok: true, service: "onepunch", version: 1 } }));
  await sync();
  await page.getByRole("alert").filter({ hasText: "Atualize o servidor antes de sincronizar." }).waitFor();
  assert.equal(await raw(page, WORKSPACE), before);
});

// ---- Run a few at a time; each has its own browser profile

const queue = checks.filter(({ name }) => name.includes(process.env.ONEPUNCH_QA_ONLY ?? ""));
const total = queue.length;
const failed = [];
const worker = async () => {
  for (let next = queue.shift(); next; next = queue.shift()) {
    const cleanup = [];
    const problems = [];
    await next.run(cleanup).catch((error) => problems.push(error));
    for (const close of cleanup) await close().catch((error) => problems.push(error));
    if (problems.length) failed.push(next.name);
    console.log(`${problems.length ? "FAILED" : "ok    "} ${next.name}`);
    for (const { message } of problems) console.log(`       ${message.split("\n").slice(0, 14).join("\n       ")}`);
  }
};
await Promise.all(Array.from({ length: Number(process.env.ONEPUNCH_QA_JOBS ?? 3) }, worker));
await browser.close();
if (failed.length || !total) {
  console.log(`${failed.length} of ${total} browser checks failed.`);
  process.exitCode = 1;
} else console.log(`${total} browser checks passed.`);
