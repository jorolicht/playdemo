/**
 * Web Worker für bbpPairings (Schweizer System Schach): hält die Engine aus dem Haupt-Thread heraus, damit die
 * Oberfläche bei großen Turnieren nicht hängt. Gestartet von services.BbpPairings (Client) als Modul-Worker.
 *
 * Nachricht an den Worker: { id, trf, cfg, args, files }
 *   trf   TRF-Text, wird als /in.trf abgelegt (optional)
 *   cfg   Konfiguration des Zufallsgenerators, wird als /cfg.txt abgelegt (optional)
 *   args  Argumente wie auf der Kommandozeile, z. B. ["--dutch", "/in.trf", "-p", "/out.txt"]
 *   files Dateien, die danach gelesen werden, z. B. ["/out.txt"]
 * Antwort: { id, code, files: {pfad: text}, log: [zeilen], ms }
 */
import createBbpPairings from './bbpPairings.js';

self.onmessage = async ({ data: { id, trf, cfg, args, files = [] } }) => {
  const log = [];
  // je Auftrag eine frische Instanz: kein Zustand aus früheren Aufrufen (die übersetzte Engine bleibt im Cache)
  const m = await createBbpPairings({ print: s => log.push(s), printErr: s => log.push(s) });
  if (trf !== undefined) m.FS.writeFile('/in.trf', trf);
  if (cfg !== undefined) m.FS.writeFile('/cfg.txt', cfg);
  const t0 = performance.now();
  let code;
  try { code = m.callMain(args); } catch (e) { code = typeof e?.status === 'number' ? e.status : -1; log.push(String(e)); }
  const ms = performance.now() - t0;
  const out = {};
  for (const f of files) { try { out[f] = m.FS.readFile(f, { encoding: 'utf8' }); } catch { /* nicht erzeugt */ } }
  self.postMessage({ id, code, files: out, log, ms });
};
