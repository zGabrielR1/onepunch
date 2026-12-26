import react from "@vitejs/plugin-react";
import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { defineConfig } from "vite";
import { workerSource } from "./service-worker.mjs";

const read = (path) => readFileSync(new URL(path, import.meta.url), "utf8");
const properties = (path) =>
  Object.fromEntries(
    read(path)
      .split(/\r?\n/)
      .filter((line) => line.includes("=") && !line.trim().startsWith("#"))
      .map((line) => [line.slice(0, line.indexOf("=")).trim(), line.slice(line.indexOf("=") + 1).trim()]),
  );
const brand = properties("../shared/brand.properties");
const { version } = properties("../shared/release.properties");
const escape = (text) => text.replaceAll("&", "&amp;").replaceAll("<", "&lt;");

const manifest = {
  name: brand.displayName,
  short_name: brand.displayName,
  lang: "pt-BR",
  start_url: "/",
  display: "standalone",
  background_color: "#16181b",
  theme_color: "#16181b",
  icons: [
    { src: "/icon-192.png", sizes: "192x192", type: "image/png" },
    { src: "/icon-512.png", sizes: "512x512", type: "image/png" },
    { src: "/icon-512.png", sizes: "512x512", type: "image/png", purpose: "maskable" },
  ],
};

/** Names from shared/brand.properties, the install manifest and the offline worker. */
const shell = {
  name: "app-shell",
  transformIndexHtml: (html) => html.replace(/<title>.*?<\/title>/, `<title>${escape(brand.displayName)}</title>`),
  configureServer(server) {
    server.middlewares.use("/app.webmanifest", (_, response) => {
      response.setHeader("Content-Type", "application/manifest+json");
      response.end(JSON.stringify(manifest));
    });
  },
  generateBundle(_, bundle) {
    this.emitFile({ type: "asset", fileName: "app.webmanifest", source: JSON.stringify(manifest) });
    const assets = Object.keys(bundle)
      .filter((name) => /\.(js|css|woff2)$/.test(name))
      .map((name) => `/${name}`)
      .concat("/icon.svg")
      .sort();
    const hash = createHash("sha256").update(version).update(assets.join()).digest("hex").slice(0, 12);
    this.emitFile({ type: "asset", fileName: "sw.js", source: workerSource(assets, hash) });
  },
};

export default defineConfig({
  plugins: [react(), shell],
  define: { __APP_BRAND__: JSON.stringify(brand), __APP_VERSION__: JSON.stringify(version) },
  server: { proxy: { "/api": "http://127.0.0.1:8097" }, fs: { allow: [".."] } },
});
