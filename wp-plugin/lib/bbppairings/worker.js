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
 *
 * Wartung
 * -------
 * Dateien in diesem Verzeichnis (wp-plugin/lib/bbppairings/):
 *   worker.js          eigener Code (diese Datei), von Hand gepflegt
 *   bbpPairings.js     Emscripten-Lader, erzeugt von wasm/bbppairings/build.sh – nicht von Hand ändern
 *   bbpPairings.wasm   übersetzte Engine, ebenfalls von build.sh – nicht von Hand ändern
 *   VERSION            Engine-Version, Commit, emsdk-Version und SHA-256 der beiden erzeugten Dateien
 *   LICENSE.txt, Apache-2.0.txt   Lizenz der Engine (Apache 2.0, siehe readme.txt „Source code and build“)
 * Neue Engine-Version: BBP_TAG (bbpPairings) bzw. EMSDK (Emscripten) in build.sh anpassen, build.sh ausführen
 * (Docker-Image emscripten/emsdk), VERSION prüfen, danach sharedJVM/test, Konsole `test --group chess` und E2E
 * chess_pairing.spec.ts / chess.spec.ts.
 *
 * Abhängigkeiten vom Build (wasm/bbppairings/build.sh, emcc-Optionen):
 *   -sMODULARIZE -sEXPORT_ES6 -sEXPORT_NAME=createBbpPairings   → Default-Export `createBbpPairings` (Import unten)
 *   -sINVOKE_RUN=0                                              → main() läuft erst mit callMain(args)
 *   -sEXIT_RUNTIME=0                                            → callMain kehrt zurück statt die Instanz zu beenden
 *   -sEXPORTED_RUNTIME_METHODS=callMain,FS                      → callMain und virtuelles Dateisystem FS
 *   -sENVIRONMENT=web,worker,node                               → lauffähig im Worker (und in Node für test.mjs)
 * Wer diese Optionen ändert, muss diese Datei prüfen. Der Lader findet die .wasm-Datei selbst relativ zu sich
 * (new URL("bbpPairings.wasm", import.meta.url)); beide Dateien müssen daher im selben Verzeichnis liegen.
 *
 * Laden und Auslieferung:
 *   - Der Client leitet die Adresse dieses Verzeichnisses aus der Datenadresse des Plugins ab
 *     (services.BbpPairings.libUrl: …/plugins/tourney/data/ → …/plugins/tourney/lib/bbppairings/).
 *   - Modul-Worker (type: "module") wegen `import`; ältere Browser ohne Modul-Worker können nicht paaren.
 *   - Der Webserver muss .wasm als `application/wasm` ausliefern, sonst schlägt die Übersetzung im Browser fehl.
 *   - Der Worker wird erst beim ersten Paarungsauftrag gestartet und bleibt danach bestehen.
 *
 * Fehlerverhalten (Auswertung im Client, shared.format.BbpPairingsOutput):
 *   - code = Exit-Code der Engine: 0 ok, 1 keine Paarung möglich, 2 unerwarteter Fehler, 3 ungültige Eingabe,
 *     4 Turnier zu groß, 5 Dateizugriff; Meldungen der Engine stehen in log.
 *   - code = -1, wenn callMain eine Ausnahme ohne Exit-Status wirft (die Ausnahme steht dann in log).
 *   - Kann der Worker oder das Modul nicht geladen werden, meldet der Browser einen Worker-Fehler; der Client
 *     beendet den Worker und lässt alle offenen Aufträge mit code -1 enden (nächster Aufruf lädt neu).
 *   - Jede Antwort trägt die id des Auftrags; der Client ordnet sie damit zu. Der Handler ist async: Während eine
 *     Instanz geladen wird (await), kann schon der nächste Auftrag beginnen, Antworten können also in anderer
 *     Reihenfolge kommen. Das ist unkritisch, weil jeder Auftrag eine eigene Instanz und ein eigenes log hat;
 *     callMain selbst läuft synchron und blockiert den Worker bis zum Ende der Paarung.
 */
import createBbpPairings from './bbpPairings.js';

self.onmessage = async ({ data: { id, trf, cfg, args, files = [] } }) => {
  // Ausgaben der Engine (stdout und stderr) sammeln; sie gehen als log an den Client zurück
  const log = [];
  // je Auftrag eine frische Instanz: kein Zustand aus früheren Aufrufen (die übersetzte Engine bleibt im Cache).
  // Wichtig: Eine Instanz nicht wiederverwenden – das Dateisystem und globale Variablen der Engine blieben sonst
  // vom vorigen Auftrag stehen.
  const m = await createBbpPairings({ print: s => log.push(s), printErr: s => log.push(s) });
  // Eingaben ins virtuelle Dateisystem (MEMFS im Speicher des Workers); die Pfade müssen zu args passen
  if (trf !== undefined) m.FS.writeFile('/in.trf', trf);
  if (cfg !== undefined) m.FS.writeFile('/cfg.txt', cfg);
  const t0 = performance.now();
  let code;
  // callMain liefert den Exit-Code; ruft die Engine exit() auf, wirft Emscripten eine ExitStatus-Ausnahme mit status
  try { code = m.callMain(args); } catch (e) { code = typeof e?.status === 'number' ? e.status : -1; log.push(String(e)); }
  const ms = performance.now() - t0;
  // angeforderte Ausgabedateien zurücklesen; fehlende Dateien (z. B. bei einem Fehler) werden ausgelassen
  const out = {};
  for (const f of files) { try { out[f] = m.FS.readFile(f, { encoding: 'utf8' }); } catch { /* nicht erzeugt */ } }
  self.postMessage({ id, code, files: out, log, ms });
};
