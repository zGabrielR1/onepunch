import { MAX_BYTES } from "../domain/backup.mjs";

export function download(name, text) {
  const link = document.createElement("a");
  link.href = URL.createObjectURL(new Blob([text], { type: "application/json" }));
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 60_000);
}

/** The text of a file the user chose. Letters it cannot read are refused, never replaced. */
export async function readText(file) {
  if (file.size > MAX_BYTES) throw Error("O arquivo passa do limite de 8 MB.");
  const bytes = await file.arrayBuffer().catch(() => {
    throw Error("Não foi possível abrir o arquivo.");
  });
  try {
    return new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  } catch {
    throw Error("Este arquivo não é um backup do app.");
  }
}

/** backup-2026-12-26.json, in local time */
export function fileName(kind, now = new Date()) {
  const pad = (value) => String(value).padStart(2, "0");
  return `${__APP_BRAND__.name}-${kind}-${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}.json`;
}
