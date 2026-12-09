# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Projekt

- Scala 3 (3.3.7) Playframework Cross Project mit Scala.js Client (Twirl-Templates auch clientseitig) und WordPress-Plugin, in dem der Scala.js Client verwendet wird (Turnier-Service: Turniere, Wettbewerbe, Spieler, Vereine, Stages).
- Kommentiere alle Methoden und Objekte entsprechend den Dokumentierungsrichtlinien für Scala (Scaladoc) und WordPress (PHPDoc).
- `server/` – Playframework Server (JVM)
- `client/` – Scala.js Client mit optionalem `addon`; `addon` bietet eine Console zum Testen in der JavaScript-Console des Browsers (`startConsole()`)
- `shared/` – Code, der sowohl für Server als auch Client übersetzt wird (crossProject, `CrossType.Pure`)
- `wp-plugin/` – WordPress-Plugin `tourney` (auf WordPress.org „Joroli Tournament Organizer“, Slug `joroli-tournament-organizer`); Präfix `tourney_` für Funktionen, Optionen, Transients und Meta (Meta-Namen über `tourney_meta_key()`, Migration in `tourney_migrate_meta_prefix()`); Inhalt wird beim Übersetzen nach `server/docker/<env>/wp_data/wp-content/plugins/tourney` kopiert
- `server/docker/dev` – Docker-Setup der Development-Umgebung, `server/docker/prod` – Produktiv-Umgebung, `server/docker/embed` – einfache WordPress-Testinstallation ohne Traefik/Play-Server für das Embed-Plugin (`deploy.sh <ssh-ziel>`, dort `start.sh` + `setup.sh`)
- `test/` – Shell-/curl-Testskripte für die WordPress-API (`test/API`, `test/tourney`, `test/admin`, `test/misc`, `test/payhip`) sowie Playwright E2E-Tests (`test/e2e`)
- `site/content` – statische Seiten, werden nach `wp-plugin/pages` kopiert
- `site/wporg` – WordPress.org-Veröffentlichung: Grafiken (`assets/`, erzeugt von `make_assets.cjs`) und SVN-Skript `svn_deploy.sh <version> [--commit]`
- `site/data` – Demo-Daten (`demo_tourney.json`, `demo_competition.json`), werden nach `wp-plugin/data` kopiert (`copyDemoFiles` in build.sbt)
- `TODO.md` – offene Punkte und Stand der Releases (im Git)
- `doc/` – lokale Notizen (nicht im Git, per `.gitignore` ausgeschlossen; u. a. `doc/build.md`: ausführliche Beschreibung aller sbt-Tasks); die Projektdoku steht in `README.md`

## Build & Befehle

sbt startet automatisch im Projekt `server` (`Global / onLoad`).

- `sbt compile` – kompiliert Server **und** löst `scalaJSPipeline` + `syncClientWpFiles` aus (fastLinkJS + fullLinkJS, Kopie von JS/CSS/PHP/pages/data nach `wp-plugin/` und ins Docker-Plugin-Verzeichnis)
- `sbt run` – Play Dev-Server
- `sbt buildMsg` – Nachrichtendateien neu erzeugen (`genMsgFiles` → `convertMessagesToJson`)
- `sbt packageWpPlugin` (Alias `packageWp`) – installierbares ZIP `target/wordpress/tourney-<version>.zip`
- `sbt publishWpPlugin` (Alias `publishWp`, nur mit `APP_FWS=false`) – Plugin-ZIP zusätzlich in den öffentlichen Download-Bereich `server/docker/<env>/downloads/` (`tourney-embed-<version>.zip` + `tourney-embed-latest.zip`), ausgeliefert vom Service `downloads` (nginx) unter `/downloads/`
- `server/docker/prod/release.py <version> --de "…" --en "…" [--detail-de …] [--detail-en …] [--dry-run] [--no-build]` – Release vorbereiten: Version in allen Dateien (build.sbt, tourney.php, 00_info, readme.txt, Historie, News-Zeile, Plugin-Seiten, PATCH/APP_DATE der `.env`-Dateien), Build und ZIP-Prüfung; Commit und Deploy danach von Hand
- `server/docker/prod/deploy_plugin.sh <ssh-ziel> <version>` – Plugin-Release auf einen Server (Sicherung, Upload mit Prüfsumme, Installation, Embed-ZIP, `.env`-Version, abschließende Prüfung auf dem Server: Version, Historie, Embed-ZIP, REST, PHP-Fehler; Exit-Code 2 bei Fehler)
- `sbt stage` / `sbt dist` – Play-Distribution, wird nach `server/docker/<env>/playsrv/` kopiert
- `sbt dockerBuildImages` / `dockerPushImages` – Images `jorolich/{playsrv,wp-cli,wp-gmp}-image` (linux/amd64)

**Umgebung:** Ziel-Docker-Verzeichnis wird über `APP_ENV` bzw. `-Dapp.env` gewählt; **Default ist `prod`**. Für Entwicklung: `APP_ENV=dev sbt compile`. `APP_VERSION`, `APP_DATE` etc. kommen aus `server/docker/<env>/.env`.

**Plugin-Variante:** `APP_FWS=true|false` (Default `true`). Daraus wird `includes/config.php` mit `TOURNEY_FWS` erzeugt. Bei `false` gibt es keine Plugin-Header/-Footer und kein `pages/`, das ZIP heißt `tourney-embed-<version>.zip`. Die Startseite wird aus `fws`, Homepage (`data-ishome`) und Schreibrecht auf die Seite (`data-canedit`, PHP `tourney_user_can_edit_post`) bestimmt (`Main.runDefaultRouting`). Das Shortcode-Attribut `mode` gibt es nicht mehr; `[tourney page="login|register|verify"]` öffnet auf der Website eine bestimmte Seite. Das Embed-Plugin kennt keine Attribute, keine eigenen Konten (Anmeldung über `wp-login.php`, Link per `data-loginurl`), keine Rollen/Kontingent/Vereine (Schreibrecht = WordPress-`edit_post` auf die Seite, Turniere nur in der Seite mit dem Shortcode; die Seite behält Typ und Titel, das Turnier steht in ihren Metadaten, `tourney_has_tourney()`; das CPT `tourney` wird nicht registriert) und keine Play-Server-Dienste.

**Voraussetzung:** für `packageWp`/`publishWp` Node.js mit `npx` (Minimierung von `main.js` mit terser, abschaltbar mit `APP_MINIFY=false`) und `composer` (stellt `wp-plugin/vendor` nach `wp-plugin/composer.lock` her; `composer.json`/`composer.lock` sind im Git, `vendor` nicht). `vendor` enthält nur `lbuchs/webauthn` (Passkeys, nur Website) und fehlt im Embed-ZIP; Web Push ist ohne Bibliothek umgesetzt (`includes/webpush.php`, VAPID und aes128gcm mit PHP-OpenSSL).

**Diagnose-Konsole (`addon`):** wird nur mit `APP_ADDON=true` eingebunden; Default an bei `APP_ENV=dev`, sonst aus (Release-ZIP ohne Konsole).

**Dev-Umgebung starten:** `server/docker/dev/start.sh` (bzw. `stop.sh`) – WordPress, Play-Server (`playsrv`, Port 9500), MySQL via docker compose.

### Tests

Scala-Unit-Tests (munit) für den gemeinsamen Code liegen in `shared/src/test/scala` und laufen mit `sbt sharedJVM/test` (u. a. Blossom-Matching und Auslosung im Schweizer System). E2E-Tests (Playwright) in `test/e2e` (Konfiguration über `test/e2e/.env`, siehe `.env.example`; Basis-URL `WP_URL`):

```
cd test/e2e
npx playwright test                                  # alle
npx playwright test tests/main_search.spec.ts        # eine Datei
npx playwright test -g "<Testname>" --project=chromium
```

Testkatalog: `test/TestCaseCatalog.md`, Konzept: `test/TestInfo.md`.

## Architektur

- **Einstieg Client:** WordPress-Shortcode `[tourney]` (`wp-plugin/tourney.php`) lädt `js/main.js` als ES-Modul und ruft `startApp(version, mode, logLevel, tourney)` (`client/src/main/scala/Main.scala`). Konfiguration (dataurl, playurl, homeurl, nonce, pageid, slug …) wird aus data-Attributen des Param-Elements gelesen und in `base.Global` abgelegt.
- **UI-Struktur Client:** `pages/`, `comps/`, `dialogs/` mit Twirl-Templates unter `client/src/main/twirl/cviews/`. Pages/Comps/Dialogs sind in Maps registriert (`pages.pagesMap`, `comps.compsMap`, `dialogs.dlgMap`). HTML-Events laufen über die globale Funktion `appEvent`; die Element-ID hat das Format `<Name>_<key>` und wird an `handleEvent` der zugehörigen Komponente weitergeleitet. Seitenwechsel über `appLoadPage(pageName, param)`.
- **Datenhaltung Client:** `services/*DB` (TourneyDB, CompetitionDB, PlayerDB, ClubDB, StageDB) halten den Zustand, synchronisieren debounced über `ComWrapper` (ajax) und schreiben bei `beforeunload` per `flushSync()`. Daten liegen primär in WordPress (REST-Namespace `tourney/v1`, `wp-plugin/includes/api/*.php`, Auth per WordPress-Cookie und `X-WP-Nonce`); der Play-Server (`Global.playUrl`) liefert Hilfsdienste. Schreibende Aufrufe (`*-sync`, `save-aci`, `meta-data` …) verlangen Schreibrecht auf den Post (`tourney_api_can_edit_request_post`); die einzige anonyme Schreiboperation ist die öffentliche Anmeldung `public-register` (`includes/api/player.php`, serverseitig geprüft).
- **Play-Server** (`server/conf/routes`): Maps/Geocoding-Proxy, Messages, ClickTT-Konvertierung, Referee-Eingabe, Matchboard, WebSockets/SSE (Pekko-Actors), WordPress-Proxy (`/wp/post`).
- **Shared:** Domänenmodell (`shared/model`), Turnierformate (`shared/format`: RoundRobin, SingleElimination, SwissSys, Groups), uPickle-Serialisierung. `shared.AppVersion` wird aus `APP_VERSION` generiert.
- **i18n:** Nur die Teildateien `server/conf/messages/{de,en}/*.{de,en}` bearbeiten. Texte über `gM("schlüssel")` (allgemein, `base.Messages` bzw. jede Seite/Komponente) und `gMP("schlüssel")` (Schlüssel der Seite: `<name>.<schlüssel>`, nur in Seiten/Komponenten `comps.BaseComp` bzw. in Templates über den Import des Seiten-Objekts, z. B. `@import pages.Stage.StageAdmin.*`). Die frühere Schreibweise `gM("+…")` gibt es nicht mehr (`Messages.gM` warnt). `test/check_gmp_keys.py` prüft, dass jeder `gMP`-Schlüssel in `msgs_{de,en}.json` existiert (läuft in `release.py`). `server/conf/messages.{de,en}`, `00_info.*` und `msgs_{de,en}.json` (in `server/public/data`, `wp-plugin/data`, Docker-Plugin-Verzeichnis) sind generiert. PHP-Texte des Plugins: englische Quelltexte mit `__( '…', 'joroli-tournament-organizer' )` (Text-Domain = WordPress.org-Slug), deutsche Übersetzung in `wp-plugin/languages/joroli-tournament-organizer-de_DE.po`, danach `wp-plugin/languages/update.sh` (erzeugt `.pot`/`.mo`); nur die Website liefert `languages/` mit und lädt sie, das Embed-Plugin bekommt Übersetzungen von translate.wordpress.org; Mails wählen die Sprache nach dem Client-Parameter `lang`.
- **Generierte/kopierte Dateien nicht direkt bearbeiten:** `wp-plugin/css/*.scoped.css` (Embed-Plugin: Bootstrap und main.css auf `:where(.tourney-spa-root,.tourney-bs)` beschränkt, `scopeCss` in build.sbt; Container in `<body>` brauchen die Klasse `tourney-bs`, z. B. über `JsWrapper.getOrCreateDiv`), `wp-plugin/js`, `wp-plugin/pages` (aus `site/content`), `wp-plugin/data` (Demo-Daten aus `site/data`, Wertungssysteme aus `shared/sports`, Meldungen generiert), alles unter `server/docker/*/wp_data/.../plugins/tourney`.
- **WordPress-Slug-Struktur:** `<club>/jjjj-mm-dd/<id>-tourney`, `<id>-<number>-competition`, `<id>-<number>-round`, `<id>-clubs`, `<id>-players`.

## Arbeitsweise

- Think before coding. State your assumptions out loud. If the request is ambiguous, ask. If a simpler approach exists, push back. Stop when you are confused, name what is unclear, do not just pick one interpretation and run.
- Simplicity first. Write the minimum code that solves the problem. No speculative abstractions. No flexibility nobody asked for. The test: would a senior engineer call this overcomplicated.
- Surgical changes. Touch only what the task requires. Do not improve neighboring code. Do not refactor what is not broken. Every changed line should trace back to the request.
- Goal-driven execution. Turn vague instructions into verifiable targets before writing a line. “Add validation” becomes “write tests for invalid inputs, then make them pass.”
