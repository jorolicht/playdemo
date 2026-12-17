#!/usr/bin/env python3
"""
Grunddaten des Badminton-Demo-Turniers (site/data/demo_tourney_bd.json).

Erzeugt Vereine, Spieler (ohne Spielstärke, Badminton hat keine) und fünf Wettbewerbe (Herreneinzel, Dameneinzel,
Herrendoppel, Damendoppel, Mixed) mit gemeldeten Teilnehmern, ohne Abschnitte. Abschnitte und Ergebnisse legt danach
test/e2e/tests/tool_demo_badminton.spec.ts über die App an und exportiert das fertige Turnier in dieselbe Datei.

Aufruf: python3 site/data/make_demo_badminton.py [ausgabe.json]
Namen und Vereine sind erfunden (Wortspiele wie im Tischtennis-Demo). Zufallswerte mit festem Startwert, damit die
Datei reproduzierbar ist.
"""
import json
import random
import sys

random.seed(57)

CLUBS = [
    "BC Federball Freiburg", "SV Netzroller Neuss", "TuS Smash Solingen",
    "BV Drop Dortmund", "Shuttle Club Stuttgart", "1. BC Clear Kiel",
]

MEN = [
    ("Rainer", "Wahnsinn"), ("Claus", "Thaler"), ("Anton", "Tastisch"), ("Hein", "Blöd"),
    ("Kurt", "Schluss"), ("Max", "Imal"), ("Rolf", "Treppe"), ("Ingo", "Gnito"),
    ("Erich", "Tung"), ("Bodo", "Nebel"), ("Jens", "Seits"), ("Volker", "Wanderung"),
    ("Hugo", "Zwerg"), ("Moritz", "Feder"), ("Tim", "Bus"), ("Fritz", "Netz"),
]
WOMEN = [
    ("Ella", "Gant"), ("Clara", "Vier"), ("Erika", "Ner"), ("Mia", "Netz"),
    ("Lina", "Mente"), ("Vera", "Bändet"), ("Hella", "Wahn"), ("Rita", "Rallye"),
    ("Petra", "Feder"), ("Ute", "Ensilie"), ("Ida", "Lal"), ("Nora", "Mal"),
    ("Doris", "Teln"), ("Edda", "Fleck"), ("Gitta", "Saite"), ("Jutta", "Bein"),
]


def norm(name: str) -> str:
    """Normalisierter Vereinsname wie im Client (Wörter klein, sortiert)."""
    return " ".join(sorted(w.lower() for w in name.replace("&", " ").split()))


clubs = [{"id": i + 1, "name": n, "normalizedName": norm(n)} for i, n in enumerate(CLUBS)]

players = []
for sex, names in ((1, MEN), (2, WOMEN)):
    for first, last in names:
        pid = len(players) + 1
        players.append({
            "id": pid, "firstName": first, "lastName": last,
            "clubId": random.randint(1, len(clubs)),
            "birthYear": random.randint(1960, 2006),
            "sex": sex,
        })
by_id = {p["id"]: p for p in players}
club_name = {c["id"]: c["name"] for c in clubs}


def single(pid: int) -> dict:
    """Teilnehmer im Einzel."""
    p = by_id[pid]
    return {"id": f"[{pid}]", "name": f"{p['lastName']}, {p['firstName']}", "club": club_name[p["clubId"]],
            "birthYear": str(p["birthYear"]), "status": "PLAY", "active": True, "clubId": p["clubId"]}


def double(a: int, b: int) -> dict:
    """Teilnehmer im Doppel bzw. Mixed."""
    pa, pb = by_id[a], by_id[b]
    ca, cb = club_name[pa["clubId"]], club_name[pb["clubId"]]
    return {"id": f"[{a},{b}]", "name": f"{pa['lastName']} / {pb['lastName']}",
            "club": ca if ca == cb else f"{ca}, {cb}", "status": "PLAY", "active": True}


men = [p["id"] for p in players if p["sex"] == 1]
women = [p["id"] for p in players if p["sex"] == 2]


def comp(cid, name, typ, start, pants):
    """Wettbewerb mit Wertungssystem bd_001, noch ohne Abschnitte."""
    return {"id": cid, "name": name, "typ": typ, "category": "BD", "startDate": start, "status": "CFG",
            "version": 1, "scoring": "bd_001", "pants1Stage": pants}


competitions = [
    comp(1, "Herreneinzel", "SINGLE", "2030-09-14 10:00", [single(p) for p in men[:8]]),
    comp(2, "Dameneinzel", "SINGLE", "2030-09-14 10:00", [single(p) for p in women[:6]]),
    comp(3, "Herrendoppel", "DOUBLE", "2030-09-14 14:00",
         [double(men[8 + 2 * i], men[9 + 2 * i]) for i in range(4)] + [double(men[2 * i], men[2 * i + 1]) for i in range(2)]),
    comp(4, "Damendoppel", "DOUBLE", "2030-09-14 14:00",
         [double(women[6 + 2 * i], women[7 + 2 * i]) for i in range(5)]),
    comp(5, "Mixed", "MIXED", "2030-09-15 10:00", [double(men[i], women[i]) for i in range(8)]),
]

tourney = {
    "wpId": 999999, "name": "1. Badminton Open", "organizer": "Badminton Club Demo",
    "startDate": 20300914, "endDate": 20300915, "ident": "BD-DEMO", "category": "BD",
    "clubs": clubs, "players": players, "competitions": competitions, "stages": [],
}

out = sys.argv[1] if len(sys.argv) > 1 else "site/data/demo_tourney_bd.json"
with open(out, "w", encoding="utf-8") as f:
    json.dump({"tourney": {"version": 1, "tourney": tourney}}, f, ensure_ascii=False, indent=1)
print(f"{out}: {len(clubs)} Vereine, {len(players)} Spieler, {len(competitions)} Wettbewerbe")
