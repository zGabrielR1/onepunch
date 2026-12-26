import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import { AppContext, useApp } from "./app.mjs";
import { buildCatalog } from "./domain/catalog.mjs";
import { clock } from "./domain/time.mjs";
import { go, useRoute } from "./router.mjs";
import { Exercises } from "./screens/Exercises.jsx";
import { Finish, Summary } from "./screens/Finish.jsx";
import { History } from "./screens/History.jsx";
import { Recovery } from "./screens/Recovery.jsx";
import { RoutineEditor } from "./screens/RoutineEditor.jsx";
import { Routines, Templates } from "./screens/Routines.jsx";
import { Settings } from "./screens/Settings.jsx";
import { Today } from "./screens/Today.jsx";
import { Workout } from "./screens/Workout.jsx";
import { ring } from "./ui/alert.mjs";
import { Button, Icon, IconButton } from "./ui/base.jsx";
import { Elapsed, useRest } from "./ui/clock.jsx";

const brand = __APP_BRAND__;
const TABS = [
  { to: "/", icon: "today", label: "Hoje" },
  { to: "/rotinas", icon: "routines", label: "Rotinas" },
  { to: "/historico", icon: "history", label: "Histórico" },
  { to: "/exercicios", icon: "exercises", label: "Exercícios" },
];
const SETTINGS = { to: "/ajustes", icon: "settings", label: "Ajustes" };

export function App({ store, builtIn, templates }) {
  const state = useSyncExternalStore(store.subscribe, store.get);
  const { exercises } = state.workspace;
  const catalog = useMemo(() => buildCatalog(builtIn, exercises), [builtIn, exercises]);
  const [toast, setToast] = useState(null);
  const notify = useCallback((text, undo = null) => setToast({ text, undo }), []);

  const app = useMemo(() => {
    /** Runs a change and tells the user when it was refused. */
    const attempt = (change, message) => {
      try {
        const result = change();
        if (message) notify(message);
        return result;
      } catch (error) {
        notify(error.message);
        return undefined;
      }
    };
    const begin = (start) => {
      attempt(() => {
        start();
        go("/treino");
      });
    };
    return { attempt, begin };
  }, [notify]);

  useRestAlert(state);
  const value = { state, store, catalog, templates, notify, ...app };
  const message = <Toast toast={toast} onDone={() => setToast(null)} />;
  if (Object.keys(state.unreadable).length)
    return (
      <AppContext value={value}>
        <Recovery />
        <div className="dock">{message}</div>
      </AppContext>
    );
  return (
    <AppContext value={value}>
      <Shell message={message} />
    </AppContext>
  );
}

function useRestAlert({ active, settings }) {
  const latest = useRef(settings);
  useEffect(() => {
    latest.current = settings;
  });
  const until = active?.restUntil ?? null;
  useEffect(() => {
    if (until === null || until <= Date.now()) return;
    const timer = setTimeout(() => ring(latest.current), until - Date.now());
    return () => clearTimeout(timer);
  }, [until]);
}

function Shell({ message }) {
  const { state } = useApp();
  const route = useRoute();
  const content = useRef(null);
  const [section, id] = route.path.slice(1).split("/");
  const inWorkout = section === "treino";

  useLayoutEffect(() => window.scrollTo(0, route.top), [route]);

  const link = ({ to, icon, label }) => (
    <a key={to} href={`#${to}`} aria-current={to === `/${section}` ? "page" : undefined}>
      <Icon name={icon} size={24} />
      <span>{label}</span>
    </a>
  );
  return (
    <div className="app" data-section={section}>
      <button type="button" className="skip" onClick={() => content.current.focus()}>
        Pular para o conteúdo
      </button>
      <nav className="rail" aria-label="Principal">
        <a className="brand" href="#/">
          {brand.displayName}
        </a>
        {TABS.map(link)}
        {link(SETTINGS)}
      </nav>
      <div className="column">
        {state.unsaved && (
          <p className="banner" role="alert">
            <Icon name="alert" />
            As últimas mudanças ainda não foram salvas neste navegador. Libere espaço e continue; o app tenta de novo a cada mudança.
          </p>
        )}
        <main ref={content} tabIndex={-1}>
          <Screen section={section} id={id} />
        </main>
        <div className="dock">
          {message}
          {state.active && inWorkout && !id && <RestBar />}
          {state.active && !inWorkout && <WorkoutBar />}
          {!inWorkout && (
            <nav className="tabs" aria-label="Principal">
              {TABS.map(link)}
            </nav>
          )}
        </div>
      </div>
      <Title section={section} />
    </div>
  );
}

function Screen({ section, id }) {
  const { state } = useApp();
  switch (section) {
    case "":
      return <Today />;
    case "treino":
      if (id === "resumo") return <Summary />;
      if (!state.active) return <Redirect to="/" />;
      return id === "finalizar" ? <Finish /> : <Workout />;
    case "rotinas":
      if (id === "exemplos") return <Templates />;
      if (id === "editar") return state.draft ? <RoutineEditor /> : <Redirect to="/rotinas" />;
      return <Routines id={id} />;
    case "historico":
      return <History id={id} />;
    case "exercicios":
      return <Exercises id={id} />;
    case "ajustes":
      return <Settings />;
    default:
      return <Redirect to="/" />;
  }
}

function Redirect({ to }) {
  useEffect(() => go(to, { replace: true }), [to]);
  return null;
}

/** The tab shows the rest too, for when another one is in front. */
function Title({ section }) {
  const { state } = useApp();
  const left = useRest(state.active?.restUntil ?? null);
  const tab = [...TABS, SETTINGS].find((other) => other.to === `/${section}`);
  const title = left
    ? `${clock(left)} de descanso`
    : section === "treino" && state.active
      ? state.active.title
      : (tab?.label ?? "Treino");
  useEffect(() => {
    document.title = `${title} · ${brand.displayName}`;
  }, [title]);
  return null;
}

function Toast({ toast, onDone }) {
  const done = useRef(onDone);
  useEffect(() => {
    done.current = onDone;
  });
  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => done.current(), toast.undo ? 8000 : 6000);
    return () => clearTimeout(timer);
  }, [toast]);
  return (
    <div role="status">
      {toast && (
        <div className="toast">
          <p>{toast.text}</p>
          {toast.undo && (
            <Button
              kind="text"
              onClick={() => {
                toast.undo();
                onDone();
              }}
            >
              Desfazer
            </Button>
          )}
          <IconButton icon="close" label="Fechar aviso" onClick={onDone} />
        </div>
      )}
    </div>
  );
}

function RestBar() {
  const { state, store } = useApp();
  const { restUntil, restTotal } = state.active;
  const left = useRest(restUntil);
  if (left === null) return null;
  return (
    <section className="rest" aria-label="Descanso">
      <div className="rest-time">
        <span>{left ? "Descanso" : "Descanso terminado"}</span>
        <strong role="timer" className="digits">
          {clock(left)}
        </strong>
      </div>
      <button type="button" aria-label="Tirar 15 segundos" disabled={!left} onClick={() => store.adjustRest(-15)}>
        −15
      </button>
      <button type="button" aria-label="Somar 15 segundos" onClick={() => store.adjustRest(15)}>
        +15
      </button>
      <button type="button" onClick={() => store.stopRest()}>
        {left ? "Pular" : "Fechar"}
      </button>
      <span className="rest-left" style={{ transform: `scaleX(${restTotal ? Math.min(1, left / restTotal) : 0})` }} />
      <span className="sr" role="status">
        {left ? "" : "Descanso terminado"}
      </span>
    </section>
  );
}

function WorkoutBar() {
  const { active } = useApp().state;
  const left = useRest(active.restUntil);
  const done = active.sets.filter((set) => set.done).length;
  return (
    <a className="workout-bar" href="#/treino">
      <span>
        <strong>{active.title}</strong>
        <small>
          {left ? (
            <>
              Descanso <span className="digits">{clock(left)}</span>
            </>
          ) : (
            <>
              <Elapsed since={active.startedAt} /> · {done} de {active.sets.length} séries
            </>
          )}
        </small>
      </span>
      <span className="workout-bar-action">
        Continuar
        <Icon name="forward" size={20} />
      </span>
    </a>
  );
}
