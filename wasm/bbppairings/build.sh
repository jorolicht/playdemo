#!/usr/bin/env bash
# Probebau: bbpPairings (Schweizer System Schach, FIDE Dutch) als WebAssembly-Modul.
#
# Lädt bbpPairings in der festgelegten Version nach target/chess-wasm/bbpPairings und übersetzt es mit Emscripten im
# Docker-Image emscripten/emsdk (keine lokale Installation nötig). Ergebnis in target/chess-wasm/out:
#   bbpPairings.mjs   ES-Modul (Fabrik createBbpPairings), lädt bbpPairings.wasm
#   bbpPairings.wasm  übersetzte Engine (Dutch, Burstein, Checker und Zufallsgenerator; OMIT_BURSTEIN
#                     ist in v6.0.0 defekt: trf.cpp verweist trotzdem auf swisssystems::BURSTEIN)
#
# Aufruf: wasm/bbppairings/build.sh        danach: node wasm/bbppairings/test.mjs
set -euo pipefail

BBP_TAG=v6.0.0                 # bbpPairings-Version (Apache 2.0)
EMSDK=emscripten/emsdk:4.0.10  # Emscripten-Version

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="$ROOT/target/chess-wasm"
SRC="$WORK/bbpPairings"
OUT="$WORK/out"
mkdir -p "$OUT"

if [ ! -d "$SRC" ]; then
  git -c advice.detachedHead=false clone -q --depth 1 --branch "$BBP_TAG" \
    https://github.com/BieremaBoyzProgramming/bbpPairings.git "$SRC"
fi

docker run --rm -v "$SRC":/src:ro -v "$OUT":/out -w /src "$EMSDK" bash -c '
  em++ -std=c++20 -O3 -flto -DNDEBUG -DVERSION_INFO="\"'"$BBP_TAG"' (wasm)\"" -Isrc \
    $(find src -name "*.cpp") \
    -fwasm-exceptions -Wno-deprecated-declarations \
    -sMODULARIZE -sEXPORT_ES6 -sEXPORT_NAME=createBbpPairings \
    -sINVOKE_RUN=0 -sEXIT_RUNTIME=0 -sALLOW_MEMORY_GROWTH \
    -sENVIRONMENT=web,worker,node \
    -sEXPORTED_RUNTIME_METHODS=callMain,FS \
    -o /out/bbpPairings.mjs'

ls -l "$OUT"
