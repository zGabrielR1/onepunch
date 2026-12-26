import { readCollections } from "../domain/records.mjs";

const VERSION = 2;

async function call(fetch, path, options) {
  let response;
  try {
    response = await fetch(path, { cache: "no-store", signal: AbortSignal.timeout(15_000), ...options });
  } catch (error) {
    throw Error(
      error.name === "TimeoutError"
        ? "O servidor demorou demais para responder."
        : "Não foi possível falar com o servidor. Seus dados continuam neste aparelho.",
    );
  }
  const body = await response.json().catch(() => null);
  if (!response.ok) throw Error(body?.error ?? `O servidor respondeu com erro ${response.status}.`);
  if (body === null) throw Error("A resposta do servidor não pôde ser lida.");
  return body;
}

/** Sends routines, finished workouts and own exercises. Returns the server's copy. */
export async function exchange({ routines, workouts, exercises }, fetch = globalThis.fetch) {
  const health = await call(fetch, "/api/health");
  if (health.service !== "onepunch") throw Error("Este endereço não é de um servidor do app.");
  if (health.version < VERSION)
    throw Error("O servidor é de uma versão anterior. Atualize o servidor antes de sincronizar.");
  if (health.version > VERSION)
    throw Error("O servidor é de uma versão mais nova. Atualize o app antes de sincronizar.");
  const body = await call(fetch, "/api/sync", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ contract: VERSION, routines, workouts, exercises }),
  });
  return readCollections(body);
}
