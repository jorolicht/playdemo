#!/usr/bin/env python3
"""
Prüft, dass jeder seitenbezogene Meldungsschlüssel (gMP("…") bzw. tM("…") in Templates und Scala-Code des Clients)
als "<Seite>.<Schlüssel>" in wp-plugin/data/msgs_de.json und msgs_en.json existiert. Die Seite ergibt sich in Templates
aus dem Import des Seiten-Objekts (@import pages.X.*), im Scala-Code aus dem umschließenden Objekt (def name).
Dynamische Schlüssel (gMP(s"…")) werden nicht geprüft.

Aufruf: test/check_gmp_keys.py [Projektverzeichnis]   (Exit-Code 1, wenn Schlüssel fehlen)
"""
import re, glob, json, sys
root = sys.argv[1] if len(sys.argv) > 1 else '.'
msgs = {l: json.load(open(f"{root}/wp-plugin/data/msgs_{l}.json")) for l in ("de", "en")}
# Objekt -> Seitenname (def name = PageNameTyp("…"))
names = {}
for p in glob.glob(f"{root}/client/src/main/scala/**/*.scala", recursive=True):
    s = open(p).read()
    for m in re.finditer(r'object (\w+)\b[^\n]*\n(?:(?!\nobject ).)*?def name\s*=\s*PageNameTyp\("([^"]+)"\)', s, re.S):
        names[m.group(1)] = m.group(2)
def keys_in(text):
    ks = set(re.findall(r'gMP\("([^"]+)"', text))
    for m in re.finditer(r'gMP\(if[^\n]*', text):
        ks |= set(re.findall(r'"([a-zA-Z_][a-zA-Z0-9_.]*)"', m.group(0).split(', ')[0] if ', "' not in m.group(0) else m.group(0)))
    for k in re.findall(r'tM\("([^"]+)"', text):
        ks |= {k, k + "_team"}
    return ks
missing, checked = [], 0
# Templates: Seiten aus @import <paket>.<Objekt>.*
for p in glob.glob(f"{root}/client/src/main/twirl/**/*.scala.html", recursive=True):
    s = open(p).read()
    ks = keys_in(s)
    if not ks: continue
    objs = [o for o in re.findall(r'@import (?:\w+\.)*?(\w+)\.\*', s) if o in names]
    pages = [names[o] for o in objs]
    for k in sorted(ks):
        if k.startswith('tourneyInfo.') : continue
        checked += 1
        for l in ("de", "en"):
            if not any(f"{pg}.{k}" in msgs[l] for pg in pages):
                missing.append((p.split('twirl/')[1], k, l, pages))
# Scala: Seite = umschließendes Objekt
for p in glob.glob(f"{root}/client/src/main/scala/**/*.scala", recursive=True):
    s = open(p).read()
    for m in re.finditer(r'gMP\("([^"]+)"', s):
        objs = [o for o in re.findall(r'object (\w+)\b', s[:m.start()]) if o in names]
        pg = names[objs[-1]] if objs else None
        checked += 1
        for l in ("de", "en"):
            if pg is None or f"{pg}.{m.group(1)}" not in msgs[l]:
                missing.append((p.split('scala/')[-1], m.group(1), l, [pg]))
print(f"{checked} Schlüssel geprüft, {len(missing)} fehlen")
for f, k, l, pg in missing: print(f"  {l} {f}: {k}  (Seiten {pg})")
sys.exit(1 if missing else 0)
