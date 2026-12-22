/**
 * bbpPairings als WebAssembly (wp-plugin/lib/bbppairings): Funktions- und Laufzeittest in Node (ab Version 22).
 *
 *   1. Paarung der 2. Runde eines kleinen Turniers (8 Spieler, TRF von Hand erzeugt)
 *   2. mehrere Aufrufe hintereinander in derselben Modul-Instanz
 *   3. Zufallsturniere (Generator der Engine paart jede Runde) mit 20 … 400 Spielern, danach Prüfung (-c)
 *
 * Aufruf: node wasm/bbppairings/test.mjs   (vorher wasm/bbppairings/build.sh)
 */
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import fs from 'node:fs';
import zlib from 'node:zlib';

const OUT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../wp-plugin/lib/bbppairings');
const { default: createBbpPairings } = await import(path.join(OUT, 'bbpPairings.js'));

/**
 * Erzeugt eine Modul-Instanz, deren Ausgaben gesammelt werden.
 *
 * @returns {Promise<{m: object, log: string[]}>}
 */
async function instance() {
  const log = [];
  const m = await createBbpPairings({ print: s => log.push(s), printErr: s => log.push('ERR ' + s) });
  return { m, log };
}

/**
 * Ruft das CLI im Modul auf.
 *
 * @param m    Modul-Instanz
 * @param args Argumente wie auf der Kommandozeile
 * @returns Exit-Code (0 = ok)
 */
function run(m, args) {
  try { return m.callMain(args); } catch (e) { return typeof e?.status === 'number' ? e.status : (console.error(e), -1); }
}

/**
 * Eine Spielerzeile (001) im festen Spaltenformat von TRF.
 *
 * @param sno    Startnummer
 * @param name   Name
 * @param rating Wertungszahl
 * @param points Punkte
 * @param rounds Runden als [Gegner, Farbe w/b, Ergebnis 1/0/=]
 */
function playerLine(sno, name, rating, points, rounds) {
  const a = Array(91).fill(' ');
  const put = (col, s) => [...s].forEach((c, i) => { a[col - 1 + i] = c; });
  put(1, '001'); put(5, String(sno).padStart(4)); put(15, name.padEnd(33).slice(0, 33));
  put(49, String(rating).padStart(4)); put(81, points.toFixed(1).padStart(4)); put(86, String(sno).padStart(4));
  let line = a.join('');
  for (const [opp, col, res] of rounds) line += String(opp).padStart(4) + ' ' + col + ' ' + res + '   ';   // ab Spalte 92, je 10 Zeichen
  return line.trimEnd();
}

let failed = 0;
const check = (ok, msg) => { console.log((ok ? '  OK   ' : '  FEHLER ') + msg); if (!ok) failed++; };

// Größe
const wasm = fs.readFileSync(path.join(OUT, 'bbpPairings.wasm'));
console.log(`bbpPairings.wasm: ${(wasm.length / 1024).toFixed(0)} KB, gzip ${(zlib.gzipSync(wasm).length / 1024).toFixed(0)} KB, ` +
  `brotli ${(zlib.brotliCompressSync(wasm).length / 1024).toFixed(0)} KB`);

// 1. Runde 2 eines Turniers mit 8 Spielern: Runde 1 war 1-5 1:0, 6-2 0:1, 3-7 remis, 8-4 1:0
console.log('1. Paarung Runde 2 (8 Spieler)');
let t0 = performance.now();
const { m, log } = await instance();
console.log(`  Instanz erzeugt in ${(performance.now() - t0).toFixed(0)} ms`);
const trf = [
  '012 Probeturnier', 'XXR 5',
  playerLine(1, 'Alpha, Anna', 2200, 1.0, [[5, 'w', '1']]),
  playerLine(2, 'Bravo, Ben', 2150, 1.0, [[6, 'w', '1']]),
  playerLine(3, 'Charlie, Clara', 2100, 0.5, [[7, 'w', '=']]),
  playerLine(4, 'Delta, David', 2050, 0.0, [[8, 'w', '0']]),
  playerLine(5, 'Echo, Emma', 2000, 0.0, [[1, 'b', '0']]),
  playerLine(6, 'Foxtrot, Finn', 1950, 0.0, [[2, 'b', '0']]),
  playerLine(7, 'Golf, Greta', 1900, 0.5, [[3, 'b', '=']]),
  playerLine(8, 'Hotel, Hanna', 1850, 1.0, [[4, 'b', '1']]),
].join('\n') + '\n';
m.FS.writeFile('/in.trf', trf);
t0 = performance.now();
let rc = run(m, ['--dutch', '/in.trf', '-p', '/out.txt']);
const ms = performance.now() - t0;
const out = rc === 0 ? m.FS.readFile('/out.txt', { encoding: 'utf8' }) : '';
check(rc === 0, `Exit-Code ${rc} (${ms.toFixed(1)} ms)` + (rc ? ' ' + log.join(' | ') : ''));
const pairs = out.trim().split('\n').slice(1).map(l => l.trim().split(/\s+/).map(Number));
console.log('  Ausgabe: ' + out.trim().replace(/\n/g, ' | '));
check(pairs.length === 4, '4 Paarungen');
const played = new Set(['1-5', '2-6', '3-7', '4-8']);
check(pairs.every(([w, b]) => !played.has([w, b].sort().join('-'))), 'keine Wiederholung aus Runde 1');
check(new Set(pairs.flat()).size === 8, 'jeder Spieler genau einmal');
const p1 = pairs.find(p => p.includes(1));
check(p1 && p1[1] === 1, 'Startnummer 1 (Runde 1 Weiß) hat jetzt Schwarz');

// 2. derselbe Aufruf noch zweimal in derselben Instanz
console.log('2. Wiederholte Aufrufe in derselben Instanz');
for (let i = 0; i < 2; i++) {
  try { m.FS.unlink('/out.txt'); } catch { /* fehlt nach Fehler in 1. */ }
  rc = run(m, ['--dutch', '/in.trf', '-p', '/out.txt']);
  check(rc === 0 && m.FS.readFile('/out.txt', { encoding: 'utf8' }) === out, `Aufruf ${i + 2}: gleiche Paarung`);
}

// 3. Zufallsturniere: der Generator paart jede Runde mit der Engine; danach Prüfung aller Runden
console.log('3. Zufallsturniere (Generator + Prüfung)');
for (const [players, rounds] of [[20, 7], [100, 9], [200, 9], [400, 11]]) {
  const { m: g, log: glog } = await instance();
  g.FS.writeFile('/cfg.txt', `PlayersNumber=${players}\nRoundsNumber=${rounds}\nDrawPercentage=30\n`);
  t0 = performance.now();
  rc = run(g, ['--dutch', '-g', '/cfg.txt', '-o', '/gen.trf', '-s', '42']);
  const genMs = performance.now() - t0;
  if (rc !== 0) { check(false, `${players} Spieler: Generator Exit-Code ${rc} ${glog.join(' | ')}`); continue; }
  t0 = performance.now();
  const rcCheck = run(g, ['--dutch', '/gen.trf', '-c']);
  const chkMs = performance.now() - t0;
  check(rcCheck === 0, `${players} Spieler, ${rounds} Runden: erzeugt in ${(genMs / 1000).toFixed(2)} s ` +
    `(${(genMs / rounds).toFixed(0)} ms je Runde), geprüft in ${(chkMs / 1000).toFixed(2)} s, Exit-Code ${rcCheck}` +
    (rcCheck ? ' ' + glog.slice(-3).join(' | ') : ''));
}

console.log(failed ? `${failed} Fehler` : 'Alle Prüfungen ok');
process.exit(failed ? 1 : 0);
