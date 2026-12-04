// Usage: node scenes.mjs <registry index.jsx> <checks.json> <outDir>
// checks.json: [{"id": "shot_040", "durationInFrames": 120}, ...]. Renders three frames of every scene (start, middle,
// near the end) at quarter size and writes <outDir>/results.json: {"<id>": {"ok": true, "frames": [...]}} or
// {"ok": false, "error": "..."}. One bundle for all the scenes; a scene that throws fails alone.
import { ensureBrowser, openBrowser, renderStill, selectComposition } from '@remotion/renderer';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { bundleProject } from './bundle.mjs';

const [registry, checksPath, outDir] = process.argv.slice(2);
if (!registry || !checksPath || !outDir) {
  console.error('Usage: node scenes.mjs <registry index.jsx> <checks.json> <outDir>');
  process.exit(2);
}

const here = path.dirname(fileURLToPath(import.meta.url));
const checks = JSON.parse(fs.readFileSync(checksPath, 'utf8'));
fs.mkdirSync(outDir, { recursive: true });
const results = {};
const glMode = process.env.RENDER_GL || 'angle';
const chromiumOptions = glMode === 'default' ? {} : { gl: glMode };
const save = () => fs.writeFileSync(path.join(outDir, 'results.json'), JSON.stringify(results, null, 2));
// A scene that throws makes Chrome close its tab; the renderer's late "Target closed" rejection is expected then.
process.on('unhandledRejection', (error) => {
  console.log(`(ignored after a failed scene: ${String(error && error.message ? error.message : error).slice(0, 120)})`);
});

let browser = null;
try {
  await ensureBrowser();
  console.log('Bundling scenes...');
  let serveUrl;
  try {
    serveUrl = await bundleProject(here, registry);
  } catch (error) {
    // A scene that does not compile breaks the whole bundle: every scene is reported with the compiler's message.
    const message = String(error && error.message ? error.message : error).slice(0, 3000);
    for (const check of checks) results[check.id] = { ok: false, error: `does not compile: ${message}` };
    fs.writeFileSync(path.join(outDir, 'results.json'), JSON.stringify(results, null, 2));
    console.log('Bundle failed');
    process.exit(0);
  }
  browser = await openBrowser('chrome', { chromiumOptions });
  for (const check of checks) {
    const inputProps = { id: check.id, durationInFrames: check.durationInFrames };
    const last = Math.max(0, check.durationInFrames - 1);
    const frames = [Math.min(last, 12), Math.round(last / 2), Math.max(0, last - 10)];
    try {
      const composition = await selectComposition({ serveUrl, id: 'SceneCheck', inputProps, puppeteerInstance: browser });
      const files = [];
      for (const [i, frame] of frames.entries()) {
        const output = path.join(outDir, `${check.id}-${i}.png`);
        await renderStill({ composition, serveUrl, output, frame, inputProps, scale: 0.25, puppeteerInstance: browser });
        files.push(output);
      }
      results[check.id] = { ok: true, frames: files };
      console.log(`${check.id} ok`);
    } catch (error) {
      results[check.id] = { ok: false, error: String(error && error.message ? error.message : error).slice(0, 1500) };
      console.log(`${check.id} failed`);
      // The failed scene took its tab (and sometimes the browser) down: the next scene gets a fresh browser.
      await browser.close({ silent: true }).catch(() => {});
      browser = await openBrowser('chrome', { chromiumOptions });
    }
    save();
  }
} finally {
  if (browser) await browser.close({ silent: true }).catch(() => {});
  save();
}
