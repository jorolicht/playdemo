/**
 * Kleiner Webserver für die Demo des Probebaus: liefert wasm/bbppairings/ und unter /out/ den Build aus
 * target/chess-wasm/out (WASM braucht http, file:// genügt nicht). Aufruf: node wasm/bbppairings/serve.mjs [port]
 */
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path'; import { fileURLToPath } from 'node:url';
const DIR = path.dirname(fileURLToPath(import.meta.url));
const OUT = path.resolve(DIR, '../../target/chess-wasm/out');
const TYPES = { '.html': 'text/html', '.mjs': 'text/javascript', '.js': 'text/javascript', '.wasm': 'application/wasm' };
const port = Number(process.argv[2] || 8790);
http.createServer((req, res) => {
  const url = decodeURIComponent(new URL(req.url, 'http://x').pathname);
  const base = url.startsWith('/out/') ? OUT : DIR;
  const file = path.join(base, url.startsWith('/out/') ? url.slice(5) : (url === '/' ? 'demo.html' : url.slice(1)));
  if (!file.startsWith(base) || !fs.existsSync(file) || fs.statSync(file).isDirectory()) { res.writeHead(404).end(); return; }
  res.writeHead(200, { 'Content-Type': TYPES[path.extname(file)] || 'application/octet-stream' });
  fs.createReadStream(file).pipe(res);
}).listen(port, '127.0.0.1', () => console.log(`http://127.0.0.1:${port}/`));
