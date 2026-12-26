import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import builtIn from "../../shared/catalog.json";
import templates from "../../shared/routines.json";
import { App } from "./App.jsx";
import { createStore } from "./data/store.mjs";
import { ignoreDoubleTaps } from "./ui/taps.mjs";
import "./styles/tokens.css";
import "./styles/base.css";
import "./styles/parts.css";
import "./styles/screens.css";

const root = createRoot(document.getElementById("root"));

function start(storage) {
  const store = createStore(storage, { templates, builtInIds: builtIn.map((exercise) => exercise.id) });
  addEventListener("storage", (event) => {
    if (event.storageArea === storage) store.refresh(event.key);
  });
  if (store.get().settings.autoSync) store.sync().catch(() => {});
  ignoreDoubleTaps();
  root.render(
    <StrictMode>
      <App store={store} builtIn={builtIn} templates={templates} />
    </StrictMode>,
  );
}

let storage = null;
try {
  storage = window.localStorage;
} catch {
  // Blocked by the browser's privacy settings.
}
if (storage) start(storage);
else
  root.render(
    <main className="page narrow recovery">
      <h1>Este navegador não deixa o app guardar dados</h1>
      <p className="lead">
        Seus treinos ficam salvos no próprio navegador. Permita cookies e dados de sites para este endereço e abra o app de novo.
      </p>
    </main>,
  );

if (import.meta.env.PROD && "serviceWorker" in navigator)
  addEventListener("load", () => navigator.serviceWorker.register("/sw.js").catch(() => {}));
