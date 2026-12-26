// Redraws the PNG icons of the web app after web/public/icon.svg changes.
// Usage: PLAYWRIGHT_MODULE=/path/to/playwright/index.mjs node scripts/render-icons.mjs
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || "playwright");
const folder = new URL("../web/public/", import.meta.url);
const svg = await readFile(new URL("icon.svg", folder), "utf8");
const browser = await chromium.launch({ args: ["--no-sandbox"] });
for (const size of [180, 192, 512]) {
  const page = await browser.newPage({ viewport: { width: size, height: size } });
  await page.setContent(`<style>body{margin:0}svg{display:block;width:${size}px}</style>${svg}`);
  await page.screenshot({ path: fileURLToPath(new URL(`icon-${size}.png`, folder)) });
}
await browser.close();
console.log("Rendered icon-180.png, icon-192.png and icon-512.png");
