import { useEffect, useRef, useState } from "react";
import { useApp } from "../app.mjs";
import { inputText, parseWeight, plural } from "../domain/numbers.mjs";
import { PLATES } from "../domain/plates.mjs";
import { ago, dayLabel, hourLabel } from "../domain/time.mjs";
import licenses from "../../../shared/licenses.txt?raw";
import { Button, Confirm, Field, Header, Icon, Section, Sheet, Toggle } from "../ui/base.jsx";
import { prepareSound, ring } from "../ui/alert.mjs";
import { download, fileName, readText } from "../ui/files.mjs";

const brand = __APP_BRAND__;
const BARS = { barbell: "Barra reta", ez: "Barra W", smith: "Barra do Smith" };

export function Settings() {
  const { state, store } = useApp();
  const { settings } = state;
  const set = (name) => (value) => store.setSettings({ [name]: value });
  return (
    <div className="page narrow">
      <Header title="Ajustes" parent="/" />
      <Section title="Barras e anilhas">
        <p className="hint">Use o que existe na sua academia. O app desenha a barra com essas anilhas.</p>
        <div className="bars">
          {Object.entries(BARS).map(([name, label]) => (
            <BarField key={name} label={label} value={settings.bars[name]} onChange={(kg) => store.setSettings({ bars: { ...settings.bars, [name]: kg } })} />
          ))}
        </div>
        <div className="plates" role="group" aria-label="Anilhas disponíveis">
          {PLATES.map(({ kg, color, height }) => {
            const on = settings.plates.includes(kg);
            return (
              <button
                key={kg}
                type="button"
                aria-pressed={on}
                onClick={() => store.setSettings({ plates: on ? settings.plates.filter((other) => other !== kg) : [...settings.plates, kg].sort((a, b) => b - a) })}
              >
                <span className="plate-swatch">
                  <span style={{ height: `${height}%`, background: color }} />
                </span>
                {inputText(kg)} kg
              </button>
            );
          })}
        </div>
      </Section>
      <Section title="Durante o treino">
        <Toggle
          label="Som no fim do descanso"
          checked={settings.sound}
          onChange={(value) => {
            set("sound")(value);
            prepareSound();
            if (value) setTimeout(() => ring({ sound: true }), 100);
          }}
        />
        {"vibrate" in navigator && <Toggle label="Vibrar no fim do descanso" checked={settings.vibrate} onChange={set("vibrate")} />}
        {"wakeLock" in navigator && <Toggle label="Manter a tela ligada" checked={settings.keepAwake} onChange={set("keepAwake")} />}
      </Section>
      <Sync />
      <Backup />
      <About />
    </div>
  );
}

function BarField({ label, value, onChange }) {
  const [text, setText] = useState(inputText(value));
  const kg = parseWeight(text);
  const wrong = kg === null || kg > 100;
  return (
    <Field label={`${label} (kg)`} error={wrong ? "Use um peso de 0 a 100." : null}>
      {(props) => (
        <input
          {...props}
          inputMode="decimal"
          autoComplete="off"
          value={text}
          onChange={(event) => {
            setText(event.target.value);
            const next = parseWeight(event.target.value);
            if (next !== null && next <= 100) onChange(next);
          }}
        />
      )}
    </Field>
  );
}

function Sync() {
  const { state, store, notify } = useApp();
  const { workspace, settings, syncing, syncError } = state;
  const at = workspace.lastSyncedAt;
  return (
    <Section title="Sincronização">
      <p className="hint">Leva rotinas, exercícios criados e treinos concluídos para o seu servidor. O treino em andamento fica só neste aparelho.</p>
      <p>{at ? `Última vez: ${ago(at)}, às ${hourLabel(at)}.` : "Ainda não sincronizado neste aparelho."}</p>
      {syncError && (
        <p className="problem" role="alert">
          <Icon name="alert" size={20} />
          {syncError}
        </p>
      )}
      <div className="actions">
        <Button icon="sync" disabled={syncing} onClick={() => store.sync().then(() => notify("Tudo sincronizado."), () => {})}>
          {syncing ? "Sincronizando…" : "Sincronizar agora"}
        </Button>
      </div>
      <Toggle
        label="Sincronizar sozinho"
        detail="Ao abrir o app e ao salvar um treino"
        checked={settings.autoSync}
        onChange={(autoSync) => store.setSettings({ autoSync })}
      />
    </Section>
  );
}

function Backup() {
  const { state, store, attempt, notify } = useApp();
  const input = useRef(null);
  const [preview, setPreview] = useState(null);
  const [persisted, setPersisted] = useState(null);
  const hasSafety = store.safetyCopy() !== null;
  useEffect(() => {
    navigator.storage?.persisted?.().then(setPersisted, () => {});
  }, []);
  const open = async (file) => {
    if (!file) return;
    try {
      setPreview(store.previewRestore(await readText(file)));
    } catch (error) {
      notify(error.message);
    }
  };
  const total = state.workspace.workouts.length;
  return (
    <Section title="Backup">
      <p className="hint">
        Um arquivo com tudo: rotinas, histórico, treino em andamento e rascunho. Ele não é criptografado, então guarde em um lugar seu.
      </p>
      <div className="actions">
        <Button
          icon="download"
          onClick={() => attempt(() => (download(fileName("backup"), store.exportBackup()), true), `Backup criado com ${plural(total, "treino", "treinos")}.`)}
        >
          Baixar backup
        </Button>
        <Button icon="upload" onClick={() => input.current.click()}>
          Restaurar backup
        </Button>
        <input
          ref={input}
          type="file"
          accept="application/json,.json"
          aria-label="Arquivo de backup"
          hidden
          onChange={(event) => {
            open(event.target.files[0]);
            event.target.value = "";
          }}
        />
      </div>
      {hasSafety && (
        <Button kind="text" icon="download" onClick={() => download(fileName("antes-da-restauracao"), store.safetyCopy())}>
          Baixar a cópia de antes da última restauração
        </Button>
      )}
      {store.hasSetAside() && (
        <Button kind="text" icon="download" onClick={() => download(fileName("dados-originais"), store.exportOriginals())}>
          Baixar os dados que não puderam ser lidos
        </Button>
      )}
      {persisted === false && (
        <div className="notice">
          <p>Este navegador pode apagar dados de sites quando falta espaço.</p>
          <Button
            onClick={async () => {
              const granted = await navigator.storage.persist();
              setPersisted(granted);
              notify(granted ? "Os dados deste app estão protegidos." : "O navegador não permitiu. Faça backups com frequência.");
            }}
          >
            Proteger os dados
          </Button>
        </div>
      )}
      {preview && (
        <Confirm
          title="Restaurar este backup?"
          action="Restaurar"
          onClose={() => setPreview(null)}
          onConfirm={() => attempt(() => store.restore(preview.backup), "Backup restaurado. O estado anterior ficou guardado.")}
        >
          {describe(preview.plan)}
        </Confirm>
      )}
    </Section>
  );
}

function describe(plan) {
  const lines = [
    plan.workoutsAdded && plural(plan.workoutsAdded, "treino novo", "treinos novos"),
    plan.routinesAdded && plural(plan.routinesAdded, "rotina nova", "rotinas novas"),
    plan.routinesUpdated && plural(plan.routinesUpdated, "rotina atualizada", "rotinas atualizadas"),
    plan.routinesCopied && plural(plan.routinesCopied, "rotina guardada como cópia", "rotinas guardadas como cópia"),
    plan.exercisesAdded && plural(plan.exercisesAdded, "exercício criado", "exercícios criados"),
    plan.activeRestored && "o treino em andamento",
    plan.draftRestored && "o rascunho de rotina",
  ].filter(Boolean);
  const kept = [plan.activeKept && "o treino em andamento", plan.draftKept && "o rascunho"].filter(Boolean);
  return [
    lines.length ? `Vai entrar: ${lines.join(", ")}.` : "Tudo o que está no arquivo já existe aqui.",
    kept.length ? `Continua o deste aparelho: ${kept.join(" e ")}.` : "",
    "Nada daqui é apagado, e o estado atual fica guardado em uma cópia.",
  ]
    .filter(Boolean)
    .join(" ");
}

function About() {
  const [open, setOpen] = useState(false);
  return (
    <Section title="Sobre">
      <p>
        {brand.displayName} {__APP_VERSION__}
      </p>
      <p className="hint">Funciona sem internet e sem conta. Os números vêm só do que você registra.</p>
      <Button kind="text" onClick={() => setOpen(true)}>
        Licenças de código aberto
      </Button>
      {open && (
        <Sheet title="Licenças" tall onClose={() => setOpen(false)}>
          <pre className="licenses">{licenses}</pre>
        </Sheet>
      )}
    </Section>
  );
}
