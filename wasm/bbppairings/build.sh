#!/usr/bin/env bash
# bbpPairings (Schweizer System Schach, FIDE Dutch) als WebAssembly-Modul für das Plugin.
#
# Lädt bbpPairings in der festgelegten Version nach target/chess-wasm/bbpPairings und übersetzt es mit Emscripten im
# Docker-Image emscripten/emsdk (keine lokale Installation nötig). Ergebnis in wp-plugin/lib/bbppairings (im Git, damit
# packageWp ohne Docker auskommt):
#   bbpPairings.js    ES-Modul (Fabrik createBbpPairings), lädt bbpPairings.wasm
#   bbpPairings.wasm  übersetzte Engine (Dutch, Burstein, Checker und Zufallsgenerator; OMIT_BURSTEIN
#                     ist in v6.0.0 defekt: trf.cpp verweist trotzdem auf swisssystems::BURSTEIN)
#   LICENSE.txt, Apache-2.0.txt  Lizenz von bbpPairings
#   VERSION           bbpPairings- und Emscripten-Version, SHA-256 der Dateien
# worker.js im selben Verzeichnis ist eigener Code (Web Worker, services.BbpPairings im Client).
# Endung .js statt .mjs: manche Webserver liefern .mjs nicht als JavaScript aus.
#
# Aufruf: wasm/bbppairings/build.sh        danach: node wasm/bbppairings/test.mjs
set -euo pipefail

BBP_TAG=v6.0.0                 # bbpPairings-Version (Apache 2.0)
EMSDK=emscripten/emsdk:4.0.10  # Emscripten-Version

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="$ROOT/target/chess-wasm"
SRC="$WORK/bbpPairings"
OUT="$ROOT/wp-plugin/lib/bbppairings"
mkdir -p "$OUT"

if [ ! -d "$SRC" ]; then
  git -c advice.detachedHead=false clone -q --depth 1 --branch "$BBP_TAG" \
    https://github.com/BieremaBoyzProgramming/bbpPairings.git "$SRC"
fi

# Build-Datum (bbpPairings schreibt __DATE__ in die Versionsangabe) = Datum des Commits: reproduzierbarer Build
EPOCH=$(git -C "$SRC" log -1 --format=%ct)
docker run --rm -e SOURCE_DATE_EPOCH="$EPOCH" -v "$SRC":/src:ro -v "$OUT":/out -w /src "$EMSDK" bash -c '
  em++ -std=c++20 -O3 -flto -DNDEBUG -DVERSION_INFO="\"'"$BBP_TAG"' (wasm)\"" -Isrc \
    $(find src -name "*.cpp") \
    -fwasm-exceptions -Wno-deprecated-declarations \
    -sMODULARIZE -sEXPORT_ES6 -sEXPORT_NAME=createBbpPairings \
    -sINVOKE_RUN=0 -sEXIT_RUNTIME=0 -sALLOW_MEMORY_GROWTH \
    -sENVIRONMENT=web,worker,node \
    -sEXPORTED_RUNTIME_METHODS=callMain,FS \
    -o /out/bbpPairings.js'

cp "$SRC/LICENSE.txt" "$SRC/Apache-2.0.txt" "$OUT/"
{
  echo "bbpPairings $BBP_TAG (https://github.com/BieremaBoyzProgramming/bbpPairings, Apache License 2.0)"
  echo "commit $(git -C "$SRC" rev-parse HEAD)"
  echo "built with $EMSDK by wasm/bbppairings/build.sh"
  (cd "$OUT" && shasum -a 256 bbpPairings.js bbpPairings.wasm)
} > "$OUT/VERSION"
ls -l "$OUT"
