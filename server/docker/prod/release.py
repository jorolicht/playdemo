#!/usr/bin/env python3
"""
Bereitet ein Plugin-Release vor: Version an allen Stellen setzen, Historie und News-Zeile pflegen, PATCH/APP_DATE in
den .env-Dateien setzen, bauen und das ZIP prüfen. Committen und Deployen bleiben bewusst eigene Schritte (das Skript
gibt die Befehle am Ende aus).

Aufruf (im Projektverzeichnis):

    server/docker/prod/release.py 1.5.37 --de "Kurzfassung." --en "Summary." \
        [--detail-de "<strong>Thema:</strong> Text"]... [--detail-en "..."]... \
        [--date 2026-12-03] [--no-build] [--dry-run] [--root <Projektverzeichnis>]

- --de/--en: Kurzfassung für Historie (data-summary), News-Zeile der Startseite (nur --de) und readme.txt (--en, WordPress.org verlangt Englisch).
- --detail-de/--detail-en: Punkte der Historie (HTML erlaubt, je Aufruf ein <li>); ohne Angabe die Kurzfassung.
- --date: Datum des Releases (Standard: heute).
- --dry-run: nur anzeigen, was sich ändern würde (unified diff), nichts schreiben, nicht bauen.
- --no-build: Dateien ändern, aber nicht bauen.

Geänderte Dateien (siehe doc/build.md bzw. Release-Rezept):
build.sbt, wp-plugin/tourney.php, server/conf/messages/{de,en}/00_info.*, wp-plugin/readme.txt,
site/content/history{,_en}.html, site/content/plugin{,_en}.html (Version, Datum, „Letzte Änderungen“ aus der Historie),
client/src/main/twirl/cviews/pages/MainView/Base.scala.html und (nicht im Git) server/docker/dev/.env,
server/docker/prod/.env_rolicht.de, server/docker/prod/.env_turnier-service.info, server/docker/prod/.env_joroli.de.
"""

import argparse
import datetime
import difflib
import html
import re
import subprocess
import sys
import zipfile
from pathlib import Path

ENV_FILES = ["server/docker/dev/.env", "server/docker/prod/.env_rolicht.de", "server/docker/prod/.env_turnier-service.info",
             "server/docker/prod/.env_joroli.de"]
GIT_FILES = ["build.sbt", "wp-plugin/tourney.php", "server/conf/messages/de/00_info.de", "server/conf/messages/en/00_info.en",
             "wp-plugin/readme.txt", "site/content/history.html", "site/content/history_en.html",
             "site/content/plugin.html", "site/content/plugin_en.html",
             "client/src/main/twirl/cviews/pages/MainView/Base.scala.html"]


def fail(msg: str) -> None:
    """Bricht mit einer Fehlermeldung ab."""
    print(f"FEHLER: {msg}", file=sys.stderr)
    sys.exit(1)


def vtuple(v: str) -> tuple:
    """Version "1.5.36" als Tupel zum Vergleichen."""
    if not re.fullmatch(r"\d+\.\d+\.\d+", v):
        fail(f"Version '{v}' hat nicht die Form MAJOR.MINOR.PATCH")
    return tuple(int(x) for x in v.split("."))


def sub_once(text: str, pattern: str, repl: str, what: str, count: int = 1) -> str:
    """Ersetzt per regulärem Ausdruck; ohne Treffer Abbruch (das Format einer Datei hat sich geändert)."""
    new, n = re.subn(pattern, repl, text, count=count)
    if n == 0:
        fail(f"{what}: Muster nicht gefunden ({pattern})")
    return new


def history_entry(indent: str, version: str, date_de: str, summary: str, details: list) -> str:
    """Neuer Eintrag der Historie (Aufbau wie die bestehenden Einträge)."""
    items = "\n".join(f"{indent}        <li>{d}</li>" for d in details)
    attr = html.escape(summary, quote=True)
    return (f'{indent}<div class="history-entry" data-version="{version}" data-date="{date_de}" data-summary="{attr}">\n'
            f'{indent}    <div class="history-entry-header">\n'
            f'{indent}        <span class="history-version"><i class="bi bi-tag-fill"></i> Version {version}</span>\n'
            f'{indent}        <span class="history-date"><i class="bi bi-calendar3 me-1"></i>{date_de}</span>\n'
            f'{indent}    </div>\n'
            f'{indent}    <div class="history-summary">\n'
            f'{indent}        {summary}\n'
            f'{indent}    </div>\n'
            f'{indent}    <ul class="history-details">\n'
            f'{items}\n'
            f'{indent}    </ul>\n'
            f'{indent}</div>\n\n')


def edit_history(text: str, old: str, new: str, date_de: str, summary: str, details: list, name: str) -> str:
    """Neuen Eintrag vor den bisherigen setzen; der bisherige verliert die Markierung als neuester (bi-tag-fill)."""
    if f'data-version="{new}"' in text:
        fail(f"{name}: Eintrag {new} existiert schon")
    text = sub_once(text, rf'<i class="bi bi-tag-fill"></i> Version {re.escape(old)}</span>',
                    f'<i class="bi bi-tag"></i> Version {old}</span>', name)
    m = re.search(rf'( *)<div class="history-entry" data-version="{re.escape(old)}"', text)
    if not m:
        fail(f"{name}: Eintrag {old} nicht gefunden")
    return text[:m.start()] + history_entry(m.group(1), new, date_de, summary, details) + text[m.start():]


WHATSNEW_START = "<!-- release:whatsnew"
WHATSNEW_END = "<!-- /release:whatsnew -->"


def whatsnew_list(history: str, count: int = 5) -> str:
    """Liste der letzten Einträge der Historie (Version, Datum, Kurzfassung) für die Plugin-Seite."""
    entries = re.findall(r'<div class="history-entry" data-version="([^"]+)" data-date="([^"]+)" data-summary="([^"]*)"', history)
    if not entries:
        fail("Historie: keine Einträge gefunden")
    items = "\n".join(f'            <li><strong>{v}</strong> ({d}): {s}</li>' for v, d, s in entries[:count])
    return ('<ul style="margin: 0 0 16px 0; padding-left: 20px; color: var(--bs-secondary-color, #475569); font-size: 0.95rem;">\n'
            f'{items}\n        </ul>\n        ')


def edit_whatsnew(text: str, history: str, name: str) -> str:
    """Ersetzt den Bereich zwischen den Markierungen release:whatsnew durch die letzten Einträge der Historie."""
    i, j = text.find(WHATSNEW_START), text.find(WHATSNEW_END)
    if i < 0 or j < 0:
        fail(f"{name}: Markierungen {WHATSNEW_START} … {WHATSNEW_END} fehlen")
    start = text.index("-->", i) + 3
    return text[:start] + "\n        " + whatsnew_list(history) + text[j:]


def edit_plugin_page(text: str, old: str, new: str, date_de: str) -> str:
    """Version ersetzen, das Datum direkt hinter der Version (z. B. "1.5.36</strong> (02.12.2026)") nachziehen."""
    text = text.replace(old, new)
    return re.sub(rf"({re.escape(new)}(?:</strong>)?\s*\()\d\d\.\d\d\.\d{{4}}\)", rf"\g<1>{date_de})", text)


def main() -> None:
    ap = argparse.ArgumentParser(description="Plugin-Release vorbereiten (Version, Historie, Build, ZIP-Prüfung)")
    ap.add_argument("version")
    ap.add_argument("--de", required=True, help="Kurzfassung deutsch")
    ap.add_argument("--en", required=True, help="Kurzfassung englisch")
    ap.add_argument("--detail-de", action="append", default=[])
    ap.add_argument("--detail-en", action="append", default=[])
    ap.add_argument("--date", default=datetime.date.today().isoformat(), help="JJJJ-MM-TT (Standard: heute)")
    ap.add_argument("--no-build", action="store_true")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--root", default=".", help="Projektverzeichnis (Standard: aktuelles Verzeichnis)")
    a = ap.parse_args()

    root = Path(a.root).resolve()
    if not (root / "wp-plugin/tourney.php").exists():
        fail(f"{root} ist kein Projektverzeichnis (wp-plugin/tourney.php fehlt)")
    try:
        date = datetime.date.fromisoformat(a.date)
    except ValueError:
        fail(f"Datum '{a.date}' hat nicht die Form JJJJ-MM-TT")
    date_iso, date_de = date.isoformat(), date.strftime("%d.%m.%Y")

    php = (root / "wp-plugin/tourney.php").read_text()
    m = re.search(r"define\('TOURNEY_VERSION', '([\d.]+)'\)", php)
    if not m:
        fail("aktuelle Version in wp-plugin/tourney.php nicht gefunden")
    old, new = m.group(1), a.version
    if vtuple(new) <= vtuple(old):
        fail(f"neue Version {new} ist nicht größer als die aktuelle {old}")
    major, minor, patch = new.split(".")
    details_de = a.detail_de or [a.de]
    details_en = a.detail_en or [a.en]

    def ed_build(t):
        return sub_once(t, rf'"APP_VERSION", "{re.escape(old)}"', f'"APP_VERSION", "{new}"', "build.sbt")

    def ed_php(t):
        t = sub_once(t, rf"\* Version: {re.escape(old)}", f"* Version: {new}", "tourney.php (Header)")
        return sub_once(t, rf"define\('TOURNEY_VERSION', '{re.escape(old)}'\)", f"define('TOURNEY_VERSION', '{new}')", "tourney.php")

    def ed_info(t):
        t = sub_once(t, r"(app\.version\s*=\s*)[\d.]+", rf"\g<1>{new}", "00_info (app.version)")
        return sub_once(t, r"(app\.date\s*=\s*)[\d-]+", rf"\g<1>{date_iso}", "00_info (app.date)")

    def ed_readme(t):
        t = sub_once(t, rf"Stable tag: {re.escape(old)}", f"Stable tag: {new}", "readme.txt (Stable tag)")
        return sub_once(t, r"== Changelog ==\n\n", f"== Changelog ==\n\n= {new} =\n* {a.en}\n\n", "readme.txt (Changelog)")

    def ed_base(t):
        t = sub_once(t, rf">v{re.escape(old)}<", f">v{new}<", "Base.scala.html (Version)")
        t = sub_once(t, r'(id="MainView_NewsDate">\()[\d.]+(\))', rf"\g<1>{date_de}\g<2>", "Base.scala.html (Datum)")
        return sub_once(t, r'(id="MainView_NewsSummary">)[^<]*(</a>)', lambda mm: mm.group(1) + html.escape(a.de, quote=False) + mm.group(2),
                        "Base.scala.html (Kurzfassung)")

    def ed_env(t):
        t = sub_once(t, r"(?m)^MAJOR=\d+$", f"MAJOR={major}", ".env (MAJOR)")
        t = sub_once(t, r"(?m)^MINOR=\d+$", f"MINOR={minor}", ".env (MINOR)")
        t = sub_once(t, r"(?m)^PATCH=\d+$", f"PATCH={patch}", ".env (PATCH)")
        return sub_once(t, r'(?m)^APP_DATE="[\d-]+"$', f'APP_DATE="{date_iso}"', ".env (APP_DATE)")

    # Historie zuerst: die Plugin-Seiten übernehmen daraus die letzten Einträge („Letzte Änderungen“)
    hist_de = edit_history((root / "site/content/history.html").read_text(), old, new, date_de, a.de, details_de, "history.html")
    hist_en = edit_history((root / "site/content/history_en.html").read_text(), old, new, date_de, a.en, details_en, "history_en.html")

    plan = [
        ("build.sbt", ed_build),
        ("wp-plugin/tourney.php", ed_php),
        ("server/conf/messages/de/00_info.de", ed_info),
        ("server/conf/messages/en/00_info.en", ed_info),
        ("wp-plugin/readme.txt", ed_readme),
        ("site/content/history.html", lambda t: hist_de),
        ("site/content/history_en.html", lambda t: hist_en),
        ("site/content/plugin.html", lambda t: edit_whatsnew(edit_plugin_page(t, old, new, date_de), hist_de, "plugin.html")),
        ("site/content/plugin_en.html", lambda t: edit_whatsnew(edit_plugin_page(t, old, new, date_de), hist_en, "plugin_en.html")),
        ("client/src/main/twirl/cviews/pages/MainView/Base.scala.html", ed_base),
    ] + [(f, ed_env) for f in ENV_FILES]

    # Alle Änderungen erst berechnen, dann schreiben (bei einem Fehler bleibt alles unverändert)
    results = []
    for rel, fn in plan:
        p = root / rel
        if not p.exists():
            if rel in ENV_FILES:
                print(f"Hinweis: {rel} fehlt, übersprungen")
                continue
            fail(f"{rel} fehlt")
        before = p.read_text()
        results.append((rel, p, before, fn(before)))

    print(f"Release {old} → {new} ({date_de})")
    for rel, p, before, after in results:
        if a.dry_run:
            sys.stdout.writelines(difflib.unified_diff(before.splitlines(True), after.splitlines(True), f"a/{rel}", f"b/{rel}", n=1))
        elif after != before:
            p.write_text(after)
    if a.dry_run:
        print("\n(dry-run: nichts geschrieben)")
        return
    print(f"{len(results)} Dateien aktualisiert")

    if a.no_build:
        print("Build übersprungen (--no-build)")
    else:
        cmds = ["APP_ENV=dev sbt -batch buildMsg compile", "python3 test/check_gmp_keys.py .",
                "sbt -batch buildMsg packageWp", "APP_FWS=false sbt -batch publishWp"]
        for c in cmds:
            print(f"$ {c}")
            if subprocess.run(c, shell=True, cwd=root).returncode != 0:
                fail(f"Build fehlgeschlagen: {c}")
        check_zip(root, new)

    print("\nNächste Schritte:")
    print(f"  git add {' '.join(GIT_FILES)}")
    print(f'  git commit -m "chore(release): Version {new}"')
    print(f"  server/docker/prod/deploy_plugin.sh robert@rolicht {new}")
    print(f"  server/docker/prod/deploy_plugin.sh turnier {new}")


def check_zip(root: Path, version: str) -> None:
    """Prüft die Plugin-ZIPs: Push (includes/webpush.php), Passkeys (vendor/lbuchs, nur Website), Version, Historie,
    Demo-Daten, Meldungen; Embed-ZIP ohne vendor/ und mit den auf die App beschränkten Stylesheets."""
    z = root / f"target/wordpress/tourney-{version}.zip"
    embed = root / f"target/wordpress/tourney-embed-{version}.zip"
    if not z.exists():
        fail(f"{z} fehlt")
    if not embed.exists():
        fail(f"{embed} fehlt")
    with zipfile.ZipFile(z) as zf:
        names = zf.namelist()
        php = zf.read("tourney/tourney.php").decode()
        hist = zf.read("tourney/pages/history.html").decode()
    with zipfile.ZipFile(embed) as zf:
        enames = zf.namelist()
    checks = {
        "Push (includes/webpush.php)": "tourney/includes/webpush.php" in names and "joroli-tournament-organizer/includes/webpush.php" in enames,
        "Passkeys (vendor/lbuchs, Website)": any("vendor/lbuchs/" in n for n in names),
        "Embed im Ordner joroli-tournament-organizer/ (Slug)": all(n.startswith("joroli-tournament-organizer/") for n in enames),
        "Embed ohne vendor/ und languages/": not any(n.startswith(("joroli-tournament-organizer/vendor/", "joroli-tournament-organizer/languages/")) for n in enames),
        "Embed mit css/*.scoped.css": "joroli-tournament-organizer/css/bootstrap.scoped.css" in enames and "joroli-tournament-organizer/css/main.scoped.css" in enames,
        f"tourney.php Version {version}": f"define('TOURNEY_VERSION', '{version}')" in php and f"* Version: {version}" in php,
        f"Historie {version}": f'data-version="{version}"' in hist,
        "Demo-Daten": "tourney/data/demo_tourney.json" in names and "tourney/data/demo_competition.json" in names,
        "Meldungen": "tourney/data/msgs_de.json" in names and "tourney/data/msgs_en.json" in names,
    }
    for k, ok in checks.items():
        print(f"  {'OK ' if ok else 'FEHLT'} {k}")
    if not all(checks.values()):
        fail("ZIP-Prüfung fehlgeschlagen")
    print(f"ZIP geprüft: {z.name}, {embed.name}")


if __name__ == "__main__":
    main()
