# TODO Liste

Stand: 04.12.2026 (rolicht.de und turnier-service.info 1.5.42)

Verweise auf `doc/…` (AccountMgmt.md, AddonCommands.md, API.md, Competitor.md, Einstellungen.md, HallPlan.md, OfflineSwitching.md) sind lokale Notizen und nicht im Repository.

## Features

- [x] Schiri
- [x] Schweizer System
- [x] Test Ko nach Gruppe
- [x] Urkunden
- [x] ClickTT Update 
- [x] ClickTT XML erzeugen mit Matches
- [x] Life View aktuelle Spiele
- [x] Spieler Ergebnis Selbsteingabe
- [x] Turnierhomepage mit Zusatzinfo (Checkbox in TurnierInfo)
- [x] Schweizer-System mit WASM
- [ ] Master/Slave Konzept
- [x] Mannschaftswettbewerbe
- [x] Password Reset ersetzen durch eigenes Reset (1.5.12)
- [x] Social Media (Instagramm/Facebook)
- [x] Google Login/Registration (1.5.13, Website)
- [x] News, History
- [x] Private Tourney
- [x] PWA Standalone WebApp
- [x] Web Page Counter
- [x] SEO Search Engine Optimization
- [x] TreeView für Stage/SubReiter
- [ ] Allgemeines App Gerüst
- [x] Keine Drittanbieter beim Seitenaufruf (Bootstrap, Icons, Schrift lokal; Payhip als Link) (1.5.13)
- [x] Account Management: Vereine, Vereins-Admin („Mein Verein“), gemeinsames Kontingent/Lizenz, Registrierung als Turnier-Admin mit Kontingent 0, Kurzname als neutraler Code (1.5.15–1.5.17, siehe doc/AccountMgmt.md)
- [x] Payhip-Webhook mit Signaturprüfung, kein kostenloses Testturnier mehr (1.5.15/1.5.16)
- [x] Payhip: Anzahl aus der Produktliste `items` (5er-Paket = 5), Kontingent nach Kauf ohne Neuladen, Verwaltung und WordPress-Profil überschreiben keinen Kauf (1.5.25–1.5.27, E2E TC-AM-03/14/15/16)
- [x] Demo-Turnier in der Cloud ohne Kontingent, eingeschränkt (1.5.16)
- [x] Aufgabe und w.o. nach den WO-Regeln (1.5.18)
- [x] click-TT-Export: Prüfung, Kennzeichnungsliste, Kurzanleitung, Konkurrenz-/Doppel-Zuordnung (1.5.18)

### click-TT / DTTB-Schnittstelle (siehe doc/Competitor.md, Punkt 1)
- [ ] Nachweis: Testturnier mit echtem Ergebnis-Importer in click-TT einspielen
- [ ] Referenzdatei (MKTT-Export) beschaffen und vergleichen (Golden-File-Test)
- [ ] Export-Dateiname = Name der eingelesenen Teilnehmer-XML
- [ ] Rundennamen im Export fest auf Deutsch
- [ ] Export mit Doppel-Ergebnissen testen (Demo hat keine Doppel-Spiele)
- [ ] optional: Datei „Ergebnisse löschen“
- [ ] DTTB-Ausschreibung Schnittstelle Turnierwelt (Anfang 2027) verfolgen, Zertifizierung
- [x] Update: Zuordnung nach Name, Jahrgang und Verein (gleichnamige Spieler; 1.5.33, CttMatchSuite)

### Wettbewerb (siehe doc/Competitor.md)
- [ ] Halle ohne Internet: mehrere Geräte lokal, Abgleich bei Netz (Skizze: doc/OfflineSwitching.md)
  - [x] Stufe 0: Hilfe „Internet in der Halle“ (mobiler Router/Hotspot)
- [ ] Tischplan der Halle und Hallenmonitor (Anzeigemodus mit Bildwechsel; Konzept Hallenplan: doc/HallPlan.md)
  - [x] Stufe 1: Hallenplan mit Bild bzw. Raster, Tische setzen/verschieben/nummerieren, Anzeige auf der Turnierseite (nur Cloud-Turniere der Website, 1.5.30, E2E TC-HALL-01..06)
  - [ ] Stufe 2: „Mein Turnier“: „Wo ist Tisch n?“ mit Hervorhebung
  - [ ] Stufe 3: Aufruf-Dialog mit freien Tischen, Übernahme des Plans beim Kopieren eines Turniers
  - [ ] Stufe 4: Hallenmonitor mit Belegung
- [x] Bezahlstatus („bezahlt“/„anwesend“) vor der Auslosung: „anwesend“ = Spalte „Teilnahme“ der Spieleranmeldung (nur aktive Teilnehmer werden ausgelost; click-TT-Import anfangs aus, Online-Anmeldung an)
- [x] Anwesenheit: Menü „Teilnahme“ in der Anmeldung (alle bzw. keiner nimmt teil; 1.5.33, E2E TC-PL-08/09)
- [ ] Optional: Haken „bezahlt“ mit Kassenliste (Startgeld je Wettbewerb, `cttInfo.entryFee`)
- [ ] Turnierserien (Wertung über mehrere Turniere)
- [x] Hallenaushang zum Ausdrucken: Turniername, QR-Code, Hinweis auf „Mein Turnier“ (nur Cloud-Turniere, 1.5.24, E2E TC-MT-07/08)
- [ ] Funktionen je Turnier ein-/ausschalten (Einstellungen, Karte „Funktionen“: Messages, Hallenplan, InfoAnzeige, Durchsagen, click-TT, Aushang; Vorbereitung andere Sportarten; doc/Einstellungen.md)
  - [x] Umsetzung mit Block `features` in der Sport-Konfiguration (1.5.31, E2E TC-FEAT-01..06, FeatureSuite)
  - [ ] Standardwerte pro Verein für neue Turniere

### Architektur / Play-Server (siehe doc/API.md)
- [x] Schnittstellen Client ↔ WordPress-API beschrieben, inkl. Messung und Einschätzung Cache im Play-Server (doc/API.md, Abschnitte 12/13)
- [x] Tote Client-Aufrufe entfernt (addon TestWp `get-meta`/`set-meta`, Beispiel `tourney/v1/player`)
- [ ] Turnierdaten über den Play-Server (TourneyActor mit Cache, Einzeländerungen, Write-behind nach WordPress, Rechte per JWT)
- [ ] Einheitliches Fehler- und Antwortformat der REST-API (Konzept und Risikobewertung: doc/API.md Abschnitt 14)
  - [x] Meldungstexte für 29 Server-Fehlercodes (deutsch/englisch; 1.5.33)
  - [x] Stufe 1: Fehlerformat vereinheitlicht (Filter `tourney_rest_unify_error`, `Messages.errText`; 1.5.34, E2E TC-API-ERR-01..05, ParseErrorSuite)
  - [ ] Stufe 2: Erfolgsantworten (`status: 'success'` → `success: true`), erst Client tolerant machen (zwei Releases)
  - [ ] Stufe 3 (optional): Fehlerformat des Play-Servers
- [x] Hinweise und Fehlerdialoge im Client über Meldungstexte statt fest auf Deutsch (21_Notices; 1.5.33, E2E TC-AU-05)
- [x] Typfehler in test/e2e/pages/MainViewPage.ts behoben (doppelte Felder btnOption1/btnOption2/btnSearch; `tsc --noEmit` fehlerfrei)
- [x] Feste deutsche Texte in Templates übersetzt (rund 110 Texte in 22_Templates, 20 Templates; 1.5.34, E2E TC-I18N-01)
- [x] Verwaltungsseite `Management` übersetzt (23_Management, auch in Scala erzeugte Texte), totes Template `ViewTourney` entfernt (1.5.35, E2E TC-I18N-02)
- [x] Kontaktseite mit Foto (`wp-plugin/img/contact.gif`, deutsch/englisch; 1.5.36)
- [x] Fehler beim Zeichnen: Hinweis statt „unknwon“, Ausnahme mit Stack in der Browser-Konsole (`JsWrapper.renderFailure`; 1.5.37, E2E TC-ADDON-06)
- [x] Demo-Daten im Git (`site/data`, Build kopiert nach `wp-plugin/data`)
- [x] Schreibrecht vom Server (`read-aci` `canEdit`) statt aus dem Veranstalter: in die Cloud verschobene lokale Turniere bzw. Demos zeigen „Administration“ und lassen sich wieder öffnen (1.5.38, E2E TC-AM-19/20)
- [x] Demo: Wettbewerbe ohne abgeschlossenen Abschnitt mit direktem Vergleich (tt_003; 1.5.33, TC-H2H-02/03)
- [x] Debug-Ausgaben `console.log` in ClickTTPanel auf `Logging.debug` (1.5.33)
- [x] Diagnose-Konsole: Befehle dokumentiert (doc/AddonCommands.md), tote Tests `auth` 3–9 und Seite `pages.Console` entfernt (1.5.25)
- [x] Seite `pages.Auth` samt `basicLogin`/`logout` und Export `handleGoogleCredential` entfernt (Play-Routen gab es nicht mehr; 1.5.29)
- [x] Konsole `test --group auth --number 1` (sha256) repariert: Web Crypto über `base.CryptoUtils`
- [x] Konsole: Demo-Spieler anmelden (`competition 8`), Gruppenergebnisse mit direktem Vergleich für 3er/4er/5er-Gruppen (`result 2`), click-TT-Nachmeldungen aus `CTTTestUpdate.xml` mit Tippfehlern (`competition 9`) (E2E TC-ADDON-01..05, HeadToHeadDemoSuite)
- [x] Unbenutzte Server-Routen geprüft: `rounds`/`rounds-sync` entfernt (Admin-Skripte auf `stages` umgestellt); `convert-to-page`, `convert-to-cpt` und `GET meta-data` bleiben als Admin-Werkzeuge (1.5.29)

### Embed-Plugin / WordPress.org
- [ ] Bootstrap auf `.tourney-spa-root` beschränken (eigener Build): Bootstrap Reboot ändert auf Seiten mit `[tourney]` noch Schrift und Linkfarben von Theme-Header/-Footer
- [ ] Web Push ohne `minishlink/web-push` (VAPID-Token ES256 und Verschlüsselung aes128gcm nach RFC 8291 mit PHP-OpenSSL, ca. 150–200 Zeilen): `vendor/` entfällt im Embed-Plugin (2,9 MB von 3,7 MB im ZIP, 18 Fremdpakete); Tests gegen Chrome, Firefox und Safari; dabei `vendor/autoload.php` in `includes/api/user.php` nur noch auf der Website laden

## Test
- [x] PassKey passwordlose Authentisierung und Registrierung
- [x] Nutzung ohne Anmeldung
- [ ] TTR-Veränderung Berechnung
- [x] Doppel-Spiele
- [x] 3 bzw. 7 Gewinnsätze
- [x] Limit bei pay per use
- [x] Pay 1 = 0, € 3 = 19,90€, 10 = 59,90€ (kostenloses Testturnier seit 1.5.16 entfallen)
- [x] Test Turnier/Wettbewerb Tage/Zeiten
- [x] Kontoverwaltung, Vereine, Demo (E2E TC-AM-01..13)
- [x] Neues Turnier bzw. neuer Wettbewerb sofort in „Meine Turniere“ (1.5.32, E2E TC-AM-17/18)
- [x] E2E-Testkonten räumen ihre Veranstalterseiten auf; 74 alte Testreste in der Dev-Datenbank gelöscht
- [x] Flackernde E2E-Tests im Parallellauf behoben: Administrator einmal je Lauf angemeldet (`storageState`, tests/auth.setup.ts; Ursache: Wettlauf um `session_tokens`), TC-WL-04 wartet auf den gespeicherten Wert; 3 volle Läufe grün (341/341)
- [x] Aufgabe/w.o., click-TT-Export (E2E TC-WO-01..04, WalkoverSuite)
- [x] Direkter Vergleich in 3er/4er/5er-Gruppen im echten Ablauf (E2E TC-ADDON-02..04)
- [x] click-TT-Update mit Nachmeldungen und Zuordnung bei Tippfehlern (E2E TC-ADDON-05)

## Manuelle Tests
- [x] PassKey passwordlose Authentisierung und Registrierung
- [x] Payhip - Testkauf mit Coupon auf turnier-service.info (2 × 5er-Paket, 01.12.2026; Webhook geht nur an turnier-service.info)
- [x] Google-Login auf turnier-service.info
- [ ] click-TT Ergebnisimport mit echtem Turniermodul
- [ ] Plugin-Test

## Deploy
- [x] 1.5.42 auf rolicht.de und turnier-service.info (04.12.2026)
- [x] Release-Skript `server/docker/prod/release.py` (Version, Historie, News, .env, Build, ZIP-Prüfung; erstmals 1.5.37)
- [x] Prüfung nach dem Deploy in `deploy_plugin.sh` (Version, Historie, Embed-ZIP, REST, PHP-Fehler; Exit-Code 2; erstmals 1.5.40)
- [x] Composer-Abhängigkeiten im Git (`wp-plugin/composer.json`/`composer.lock`); `packageWp` stellt `vendor` per `composer install` her und bricht ohne ab; Dev-Plugin erhält `vendor` per `syncVendor`
- [x] Plugin-Seite: „Letzte Änderungen“ aus der Historie (von release.py erzeugt), statt veralteter Liste (1.5.40)
- [x] Registrierungsmail in der Sprache der Oberfläche, Konto mit Sprache en_US bei Englisch (1.5.41, E2E TC-REG-06)
- [x] E2E auch in Firefox und WebKit (`npm run test:browsers`, eine Wiederholung, als flaky gemeldet; Chromium: `npm run test:chromium`)
- [ ] Klicks direkt nach dem Seitenaufbau gehen gelegentlich verloren (Seite wird kurz darauf erneut gezeichnet; v. a. WebKit/langsame Geräte)
- [x] gM/gMP: Seitenschlüssel über `gMP("…")` statt `gM("+…")`; Prüfskript `test/check_gmp_keys.py` (läuft in release.py); dabei fehlende Texte ergänzt (1.5.42)
- [x] Entfernen des JWT-Codes ausgeliefert (1.5.39; Routen 404, kein `firebase` mehr im Plugin)

## Sicherheit
- [x] `/wp-json/batch/v1` (auch `?rest_route=/batch/`) im Reverse-Proxy ohne Anmelde-Cookie gesperrt (Scanner lösten PHP-Fatal im WordPress-Kern 7.1.5 aus; Block-Editor angemeldet weiter möglich; docker-compose.yml, beide Server 02.12.2026)
- [x] Fremd-Plugin „JWT Authentication for WP-API“ auf beiden Servern (und Dev) gelöscht; ungenutzter JWT-Code entfernt (04.12.2026)
- [x] `xmlrpc.php` abschalten: 403 im Plugin, nur Website (1.5.28, E2E TC-ORG-04)
- [x] `xmlrpc.php` zusätzlich im Reverse-Proxy (Traefik) gesperrt, kein PHP-Start für Bot-Anfragen (docker-compose.yml, beide Server 01.12.2026)
