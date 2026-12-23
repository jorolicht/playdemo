#!/usr/bin/env python3
"""
Grunddaten des Schach-Demo-Turniers (site/data/demo_tourney_ch.json).

Erzeugt Vereine, Spieler (Elo/DWZ im Feld meta.ttr, teils mit FIDE-ID und Verband) und zwei Wettbewerbe (Open mit
12 Spielern für das Schweizer System, Senioren mit 6 Spielern für das Rundenturnier) mit gemeldeten Teilnehmern, ohne
Abschnitte. Abschnitte und Ergebnisse legt danach test/e2e/tests/tool_demo_chess.spec.ts über die App an und
exportiert das fertige Turnier in dieselbe Datei.

Aufruf: python3 site/data/make_demo_chess.py [ausgabe.json]
Namen und Vereine sind erfunden (Wortspiele wie im Tischtennis-Demo). Zufallswerte mit festem Startwert, damit die
Datei reproduzierbar ist.
"""
import json
import random
import sys

random.seed(64)

CLUBS = [
    "SC Rochade Regensburg", "SK Springer Speyer", "Schachfreunde Patt Paderborn",
    "SV Läufer Lübeck", "SC Gambit Gera", "SK Turm Tübingen",
]

PLAYERS = [
    # (Vorname, Nachname, Geschlecht 1 = m / 2 = w, Geburtsjahr)
    ("Bernd", "Brett", 1, 1958), ("Klara", "Kombination", 2, 1991), ("Siegfried", "Sizilianisch", 1, 1949),
    ("Doris", "Damengambit", 2, 1987), ("Egon", "Endspiel", 1, 1955), ("Ronja", "Remis", 2, 2004),
    ("Theo", "Turm", 1, 1999), ("Lena", "Läufer", 2, 2001), ("Konrad", "König", 1, 1962),
    ("Paula", "Patt", 2, 1995), ("Zacharias", "Zugzwang", 1, 1978), ("Fiona", "Fianchetto", 2, 2006),
    ("Gustav", "Gabel", 1, 1951), ("Hertha", "Holländisch", 2, 1953), ("Otto", "Opfer", 1, 1957),
    ("Rita", "Rochade", 2, 1960), ("Bruno", "Bauer", 1, 1948), ("Sieglinde", "Spieß", 2, 1956),
]


def norm(name: str) -> str:
    """Normalisierter Vereinsname wie im Client (Wörter klein, sortiert)."""
    return " ".join(sorted(w.lower() for w in name.replace("&", " ").split()))


clubs = [{"id": i + 1, "name": n, "normalizedName": norm(n)} for i, n in enumerate(CLUBS)]

players = []
for first, last, sex, year in PLAYERS:
    pid = len(players) + 1
    meta = {"ttr": random.randint(120, 225) * 10}
    if meta["ttr"] >= 1700:   # wer eine Elo-Zahl hat, hat auch eine (erfundene) FIDE-ID
        meta["fideId"] = str(4690000 + random.randint(100, 9999))
        meta["nationality"] = random.choice(["GER", "GER", "GER", "AUT"])
    players.append({"id": pid, "firstName": first, "lastName": last, "clubId": random.randint(1, len(clubs)),
                    "birthYear": year, "sex": sex, "meta": meta})
by_id = {p["id"]: p for p in players}
club_name = {c["id"]: c["name"] for c in clubs}


def single(pid: int) -> dict:
    """Teilnehmer im Einzel."""
    p = by_id[pid]
    return {"id": f"[{pid}]", "name": f"{p['lastName']}, {p['firstName']}", "club": club_name[p["clubId"]],
            "rating": p["meta"]["ttr"], "birthYear": str(p["birthYear"]), "status": "PLAY", "active": True,
            "clubId": p["clubId"]}


def comp(cid, name, start, pants):
    """Wettbewerb (Einzel) mit Wertungssystem ch_001, noch ohne Abschnitte."""
    return {"id": cid, "name": name, "typ": "SINGLE", "category": "CH", "startDate": start, "status": "CFG",
            "version": 1, "scoring": "ch_001", "pants1Stage": pants}


seniors = [p["id"] for p in players if p["birthYear"] <= 1962][:6]
open_ = [p["id"] for p in players if p["id"] not in seniors][:12]
competitions = [
    comp(1, "Open", "2030-11-16 10:00", [single(p) for p in open_]),
    comp(2, "Senioren", "2030-11-16 10:00", [single(p) for p in seniors]),
]

tourney = {
    "wpId": 999999, "name": "1. Schach Open", "organizer": "Schachclub Demo",
    "startDate": 20301116, "endDate": 20301117, "ident": "CH-DEMO", "category": "CH",
    "clubs": clubs, "players": players, "competitions": competitions, "stages": [],
}

out = sys.argv[1] if len(sys.argv) > 1 else "site/data/demo_tourney_ch.json"
with open(out, "w", encoding="utf-8") as f:
    json.dump({"tourney": {"version": 1, "tourney": tourney}}, f, ensure_ascii=False, indent=1)
print(f"{out}: {len(clubs)} Vereine, {len(players)} Spieler, {len(competitions)} Wettbewerbe "
      f"(Open {len(open_)}, Senioren {len(seniors)})")
