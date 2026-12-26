import { useState } from "react";
import { useApp } from "../app.mjs";
import { KEYS } from "../data/storage.mjs";
import { Button, Confirm, Icon } from "../ui/base.jsx";
import { download, fileName } from "../ui/files.mjs";

const PARTS = {
  [KEYS.active]: "o treino em andamento",
  [KEYS.draft]: "o rascunho de rotina",
};

/** Nothing is written over unreadable data. The user decides when to go on without it. */
export function Recovery() {
  const { state, store, attempt } = useApp();
  const [asking, setAsking] = useState(false);
  const keys = Object.keys(state.unreadable);
  const parts = [...new Set(keys.map((key) => PARTS[key] ?? "as rotinas e o histórico"))];
  return (
    <main className="page narrow recovery">
      <Icon name="alert" size={32} />
      <h1>Uma parte dos seus dados não pôde ser lida</h1>
      <p className="lead">
        O app não conseguiu ler {parts.join(" e ")}. Nada foi apagado nem alterado: o original continua guardado neste navegador.
      </p>
      <p>Baixe uma cópia antes de continuar. Ela serve para tentar recuperar os dados depois.</p>
      <div className="actions">
        <Button kind="primary" icon="download" onClick={() => download(fileName("dados-originais"), store.exportOriginals())}>
          Baixar os dados originais
        </Button>
        <Button onClick={() => location.reload()}>Tentar de novo</Button>
        <Button kind="text" onClick={() => setAsking(true)}>
          Continuar sem essa parte
        </Button>
      </div>
      {asking && (
        <Confirm title="Continuar sem essa parte?" action="Continuar" onClose={() => setAsking(false)} onConfirm={() => attempt(() => store.setUnreadableAside())}>
          O app abre sem {parts.join(" e ")}. O original fica guardado neste navegador e ainda pode ser baixado em Ajustes.
        </Confirm>
      )}
    </main>
  );
}
