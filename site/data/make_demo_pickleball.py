#!/usr/bin/env python3
"""
Grunddaten des Pickleball-Demo-Turniers (site/data/demo_tourney_pb.json).

Erzeugt Vereine, Spieler (DUPR in Tausendsteln im Feld meta.ttr) und vier Wettbewerbe mit gemeldeten Teilnehmern,
ohne Abschnitte. Abschnitte und Ergebnisse legt danach test/e2e/tools/demo_pickleball.spec.ts über die App an und
exportiert das fertige Turnier in dieselbe Datei.

Aufruf: python3 site/data/make_demo_pickleball.py [ausgabe.json]
Namen und Vereine sind erfunden (Wortspiele wie im Tischtennis-Demo). Zufallswerte mit festem Startwert, damit die
Datei reproduzierbar ist.
"""
import json
import random
import sys

random.seed(56)

CLUBS = [
    "PC Küchenzone Köln", "Dink Dynamos Düren", "SV Third Shot Trier",
    "Paddle Power Passau", "TSV Lob & Drop Leipzig", "Smash Gang Schwerin",
]

MEN = [
    ("Rainer", "Zufall"), ("Peter", "Silie"), ("Axel", "Schweiß"), ("Frank", "Reich"),
    ("Ernst", "Haft"), ("Theo", "Retisch"), ("Bernd", "Brot"), ("Udo", "Pie"),
    ("Kai", "Mauer"), ("Hans", "Wurst"), ("Otto", "Mobil"), ("Rudi", "Ment"),
    ("Willi", "Wacker"), ("Jo", "Ghurt"), ("Lars", "Plan"), ("Mark", "Ierung"),
]
WOMEN = [
    ("Klara", "Fall"), ("Anna", "Nass"), ("Rosa", "Rot"), ("Ella", "Stisch"),
    ("Mira", "Belle"), ("Lisa", "Bon"), ("Paula", "Dink"), ("Ina", "Zone"),
    ("Ilse", "Bill"), ("Grete", "Lob"), ("Hanna", "Ball"), ("Wanda", "Lust"),
    ("Susi", "Sorglos"), ("Toni", "Kum"), ("Lotte", "Rie"), ("Uta", "Pie"),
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
            "birthYear": random.randint(1955, 2004),
            "sex": sex,
            "meta": {"ttr": random.randint(28, 55) * 100 + random.choice([0, 50, 125, 250, 375, 500, 625, 750])},
        })
by_id = {p["id"]: p for p in players}
club_name = {c["id"]: c["name"] for c in clubs}


def single(pid: int) -> dict:
    p = by_id[pid]
    return {"id": f"[{pid}]", "name": f"{p['lastName']}, {p['firstName']}", "club": club_name[p["clubId"]],
            "rating": p["meta"]["ttr"], "birthYear": str(p["birthYear"]), "status": "PLAY", "active": True,
            "clubId": p["clubId"]}


def double(a: int, b: int) -> dict:
    pa, pb = by_id[a], by_id[b]
    ca, cb = club_name[pa["clubId"]], club_name[pb["clubId"]]
    return {"id": f"[{a},{b}]", "name": f"{pa['lastName']} / {pb['lastName']}",
            "club": ca if ca == cb else f"{ca}, {cb}",
            "rating": (pa["meta"]["ttr"] + pb["meta"]["ttr"]) // 2, "status": "PLAY", "active": True}


men = [p["id"] for p in players if p["sex"] == 1]
women = [p["id"] for p in players if p["sex"] == 2]


def comp(cid, name, typ, start, pants, low=None, up=None):
    c = {"id": cid, "name": name, "typ": typ, "category": "PB", "startDate": start, "status": "CFG",
         "version": 1, "scoring": "pb_001", "pants1Stage": pants}
    if low is not None:
        c["lowLevel"] = low
    if up is not None:
        c["upperLevel"] = up
    return c


competitions = [
    comp(1, "Mixed offen", "MIXED", "2030-06-01 10:00", [double(men[i], women[i]) for i in range(8)]),
    comp(2, "Herren Doppel 4.0+", "DOUBLE", "2030-06-01 13:00",
         [double(men[8 + 2 * i], men[9 + 2 * i]) for i in range(4)] + [double(men[2 * i], men[2 * i + 1]) for i in range(2)],
         low=4000),
    comp(3, "Damen Doppel", "DOUBLE", "2030-06-01 13:00",
         [double(women[8 + 2 * i], women[9 + 2 * i]) for i in range(4)] + [double(women[2 * i], women[2 * i + 1]) for i in range(2)]),
    comp(4, "Einzel offen", "SINGLE", "2030-06-02 10:00", [single(p) for p in men[:6] + women[:6]]),
]

tourney = {
    "wpId": 999999, "name": "1. Pickleball Open", "organizer": "Pickleball Club Demo",
    "startDate": 20300601, "endDate": 20300602, "ident": "PB-DEMO", "category": "PB",
    "clubs": clubs, "players": players, "competitions": competitions, "stages": [],
}

out = sys.argv[1] if len(sys.argv) > 1 else "site/data/demo_tourney_pb.json"
with open(out, "w", encoding="utf-8") as f:
    json.dump({"tourney": {"version": 1, "tourney": tourney}}, f, ensure_ascii=False, indent=1)
print(f"{out}: {len(clubs)} Vereine, {len(players)} Spieler, {len(competitions)} Wettbewerbe")
