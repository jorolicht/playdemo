=== Tourney ===
Contributors: rolicht
Donate link: https://turnier-service.info
Tags: tournament, table tennis, sports, scalajs, playframework
Requires at least: 6.0
Tested up to: 6.7
Requires PHP: 8.0
Stable tag: 1.5.42
License: GPLv2 or later
License URI: https://www.gnu.org/licenses/gpl-2.0.html

Tourney WordPress Plugin zur Organisation und Durchführung von Tischtennisturnieren und Turniersportarten.

== Description ==

Das Tourney Plugin verbindet eine moderne reaktive Single-Page-Application (Scala.js) mit WordPress und dem Playframework Server. Es ermöglicht die vollständige Verwaltung von Turnieren, Konkurrenzen, Spielern, Vereinen und Spielplänen direkt in WordPress.

Hauptmerkmale:
* Nahtlose Integration als WordPress Custom Post Type (CPT `tourney`) und per Shortcode `[tourney]`.
* Schnelle reaktive Benutzeroberfläche powered by Scala.js und Bootstrap 5.
* Turniersysteme: Gruppenphase, KO-System, Schweizer System (SwissSys) und Round Robin.
* Automatische Auslosung und Setzung nach Ranglisten/TTR-Werten.
* Druck und Anzeige von Schiedsrichterzetteln, Spielberichten und Urkunden.
* Integrierter Schutz gegen Bots über Cloudflare Turnstile.
* Synchronisierte Mehrsprachigkeit (Deutsch und Englisch).

== Installation ==

1. Laden Sie das Plugin in das Verzeichnis `/wp-content/plugins/tourney` hoch.
2. Aktivieren Sie das Plugin über das Menü 'Plugins' in WordPress.
3. Konfigurieren Sie unter den Tourney-Einstellungen die Playframework-Server-URL und optional den Cloudflare Turnstile Sitekey.
4. Fügen Sie den Shortcode `[tourney]` in eine Seite ein oder erstellen Sie einen Beitrag vom Typ 'Turnier' (`tourney`).

== Frequently Asked Questions ==

= Wie wird das Plugin aktualisiert? =
Das Plugin verwendet Semantic Versioning (SemVer) `MAJOR.MINOR.PATCH`. Datenbankaktualisierungen und Schema-Migrationen werden automatisch über `tourney_db_version` beim Aktivieren oder nach einem Plugin-Update ausgeführt.

= Wie funktioniert das Cache-Busting für Scripts und Styles? =
Alle JavaScript- und CSS-Dateien werden dynamisch mit dem Änderungszeitstempel (`filemtime`) oder der aktuellen Plugin-Version versioniert, sodass Browser-Caches nach Updates sofort invalidiert werden.

== Changelog ==

= 1.5.42 =
* Fehlende Texte ergänzt.

= 1.5.41 =
* Registrierungsmail auch auf Englisch.

= 1.5.40 =
* Plugin-Seite zeigt die letzten Änderungen.

= 1.5.39 =
* Aufgeräumt: ungenutzte JWT-Anmeldung entfernt.

= 1.5.38 =
* Verschobene Turniere und Demos wieder bearbeitbar.

= 1.5.37 =
* Fehler beim Anzeigen werden verständlich gemeldet.

= 1.5.36 =
* Kontaktseite mit Foto des Ansprechpartners.

= 1.5.35 =
* Verwaltungsseite (Management) in der englischen Oberfläche auf Englisch.

= 1.5.34 =
* Englische Oberfläche: restliche Texte (Dialoge, Ergebniseingabe, Anmeldung, Turnierseite) übersetzt.
* REST-API: einheitliches Fehlerformat; Fehlermeldungen verständlich statt Fehlercode.

= 1.5.33 =
* Anmeldung: Menü „Teilnahme“ (alle bzw. keiner nimmt teil) für die Anwesenheit am Turniertag.
* click-TT-Update: Zuordnung berücksichtigt Jahrgang und Verein (gleichnamige Spieler).
* Demo-Turnier mit direktem Vergleich; Hinweise und Fehlermeldungen auch auf Englisch.

= 1.5.32 =
* Neu angelegte Turniere und Wettbewerbe erscheinen sofort unter „Meine Turniere“.

= 1.5.31 =
* Einstellungen: Funktionen je Turnier ein- und ausschalten (Messages, Hallenplan, InfoAnzeige, Durchsagen, click-TT, Aushang).

= 1.5.30 =
* Hallenplan: Bild der Halle oder Raster mit Tischnummern, auf der Turnierseite sichtbar (nur Cloud-Turniere).

= 1.5.29 =
* Aufgeräumt: nicht mehr genutzte Programmteile und REST-Altnamen (rounds, rounds-sync) entfernt.

= 1.5.28 =
* Sicherheit: XML-RPC auf der Website abgeschaltet (xmlrpc.php antwortet mit 403).

= 1.5.27 =
* Verwaltung: Speichern von Benutzer- und Vereinskontingent überschreibt keinen zwischenzeitlichen Kauf mehr.

= 1.5.26 =
* Nach einem Kauf in einem anderen Tab gilt das neue Kontingent ohne Neuladen der Seite.
* WordPress-Profil: Speichern überschreibt keinen zwischenzeitlichen Kauf mehr.

= 1.5.25 =
* Payhip: Pakete (z. B. 5er-Paket) werden mit der richtigen Anzahl Turniere gutgeschrieben.

= 1.5.24 =
* Turnierübersicht: Hallenaushang mit QR-Code auf „Mein Turnier“ zum Ausdrucken (nur Cloud-Turniere).

= 1.5.23 =
* Hilfe: Abschnitt „Internet in der Halle“ (mobiler Router bzw. Hotspot).

= 1.5.22 =
* Layout: Buttons im Untermenü und im Kopf der Turnierübersicht bleiben bei schmalem Fenster vollständig sichtbar.

= 1.5.21 =
* Layout: einheitlicher Abstand zwischen Inhalt und Seitenende auf allen Seiten.

= 1.5.20 =
* Turnierübersicht: Durchsagen-Karte auf- und zuklappbar; Abstand zum Footer.

= 1.5.19 =
* Website-Variante: Durchsagen im Demo-Turnier ausprobieren; bei lokalen Turnieren Hinweis auf Durchsagen in der Cloud.

= 1.5.18 =
* Ergebniseingabe: Aufgabe und kampflose Spiele nach den WO-Regeln (Auffüllen bis zum Sieg, 0:11 je Satz, offene Spiele Ausgeschiedener automatisch kampflos).
* click-TT-Export: Prüfung vor dem Export, Liste der in click-TT zu kennzeichnenden Spiele, Kurzanleitung; Zuordnung der Konkurrenz und der Doppel korrigiert.

= 1.5.17 =
* Konten: Kurzname (Adresse der Turniere ohne Verein) wird automatisch als neutraler Code vergeben; keine Abfrage mehr bei Registrierung und Google-Login.

= 1.5.16 =
* Website-Variante: Demo-Turnier in der Cloud ohne Kontingent (eingeschränkt, nach 7 Tagen gelöscht); Hinweis auf fehlendes Kontingent gleich beim Start.

= 1.5.15 =
* Konten: Jedes neue Konto kann Turniere verwalten (Kontingent 0, Hinweis statt Fehler); Kurzname als Adresse der Turniere ohne Verein.
* Website-Variante: Vereine mit gemeinsamem Kontingent und Lizenz, Vereins-Admins nehmen Mitglieder auf („Mein Verein“); Payhip-Webhook mit Signaturprüfung.
* Sicherheit: Turnier-Admins ohne Recht zum Hochladen in die Mediathek (Logo-Upload weiterhin möglich).

= 1.5.14 =
* Sicherheit: Organizer/Verein eines Benutzers nur durch den Administrator änderbar; alte Endpunkte save-json/get-json entfernt; Website: wp-admin und schreibende Aufrufe der WordPress-API nur für Administrator und Redakteur.

= 1.5.13 =
* Datenschutz: Bootstrap, Bootstrap Icons und QR-Code-Bibliothek werden lokal aus dem Plugin geladen statt von jsDelivr; Cloudflare Turnstile erst bei Bedarf.
* Website-Variante: Anmeldung mit Google (optional), Kauf-Buttons ohne payhip.js.

= 1.5.12 =
* Eigener Passwort-Reset in der App: Anforderung, eigene Mail (de/en) und neues Passwort in einheitlicher Oberfläche statt der WordPress-Standardseiten; Schutz gegen Missbrauch (Grenzen je Konto und IP).

= 1.5.11 =
* Ergebniseingabe: Bemerkung zu einem Spiel im Spielinfo-Dialog; Spiele mit Bemerkung sind mit „!“ gekennzeichnet.
* Matchboard: Spieler als „Nachname, Vorname“ wie in der Ergebniseingabe.

= 1.5.10 =
* Ergebniseingabe: Einzel als „Nachname, Vorname“ (über 20 Zeichen mit gekürztem Vornamen); Spielinfo mit vollen Namen.

= 1.5.9 =
* „Mein Turnier“: eigene Statistik (Spiele, Siege, Sätze, längstes Spiel, voraussichtliche TTR-Veränderung).

= 1.5.8 =
* Medaillenspiegel (Vereinswertung) und Spielerstatistik (Spiele, Siege, Sätze, längstes Spiel, voraussichtliche TTR-Veränderung) als Reiter auf „Platzierungen & Ergebnisse“.
* Export: Platzierungen, Spielergebnisse, Medaillenspiegel und Spielerstatistik als CSV für Excel; Druckansicht (PDF).
* Push-Benachrichtigungen für Durchsagen der Turnierleitung („Mein Turnier“).

= 1.5.7 =
* Seitenlayout: nur noch ein Scrollbalken, kein übergroßer Abstand zwischen Inhalt und Fußzeile.

= 1.5.6 =
* Durchsagen der Turnierleitung: Eingabe in der Turnierübersicht, Anzeige in „Mein Turnier“ und auf dem Matchboard.
* Matchboard: Kopfleiste mit Logo (Verein bzw. Turnierprogramm), Turniername und Uhr.

= 1.5.5 =
* Tabellen: Direkter Vergleich bei Punktgleichheit (Einzel und Doppel) – bei gleicher Spieldifferenz entscheiden zuerst die Spiele untereinander (Wertungssystem Version 3, gilt für neue Wettbewerbe).

= 1.5.4 =
* Mannschaften: K.-o.-Begegnung im Braunschweiger System wird bei 5:5 über Satz- und Balldifferenz entschieden (bisher blieb sie offen).
* Bezeichnungen für Sportart, Wettbewerbsformate, Spiel/Satz/Ball und Gewinnsätze kommen aus dem Wertungssystem; englische Begriffe jetzt auch in Tabellen und Eingabe.

= 1.5.3 =
* Neue Seite „Wertungssystem“: Satz- und Spielwertung, Kurzschreibweise, Tabellenkriterien, Schweizer System und alle Spielsysteme für Mannschaften; Verweis aus der Hilfe.

= 1.5.2 =
* Fußzeile der Website: Links zum TTC Freising Lerchenfeld und zum Bayerischen Tischtennis-Verband (BTTV).

= 1.5.1 =
* Online-Anmeldung mit Warteliste: Höchstzahl je Wettbewerb, weitere Anmeldungen kommen auf die Warteliste und rücken automatisch nach; Bestätigung per E-Mail, falls angegeben.

= 1.5.0 =
* Turnier kopieren: Vorlage für das nächste Turnier mit Wettbewerben, Spielphasen, Startzeiten, Ort, Kontakt und Homepage-Texten – ohne Spieler und Ergebnisse; alle Termine werden auf das neue Datum verschoben.

= 1.4.9 =
* Demo-Turnier: laufende Spiele zeigen eine realistische Spielzeit.

= 1.4.8 =
* Hilfe & Benutzerhandbuch jetzt auch auf Englisch (/en/help/) mit englischen Screenshots.
* Englische Oberfläche: Turnierseite (Begrüßung, Datum, Kartenhinweis) und Auslosung (Setzen, Feldgröße) übersetzt.

= 1.4.7 =
* Neue Seite „Hilfe“: Benutzerhandbuch mit Screenshots – vom Turnier anlegen über Auslosung und Ergebniseingabe bis zu Urkunden, Online-Anmeldung und „Mein Turnier“.

= 1.4.6 =
* Schweizer System: optimale Auslosung der Folgerunden (Blossom-Matching) – Punktgruppen, keine Wiederholungen, Vereinsschutz und Freilos für die unterste Punktgruppe.

= 1.4.5 =
* Seite „Funktionen“ aktualisiert: Doppeltes K.-o., Mannschaftswettbewerbe, Online-Anmeldung, „Mein Turnier“, mehrere Bearbeiter, Urkunden mit Logo, Offline-App.

= 1.4.4 =
* Seite „Support/Kosten“: Einzelturnier und 5er-Paket direkt über Payhip kaufen.

= 1.4.3 =
* Neues Kostenmodell auf der Seite „Support/Kosten“: Testturnier, Einzelturnier, 5er-Paket, Vereins- und Verbandslizenz.
* Abrechnung: Anlegen reserviert ein Turnier, Löschen ohne Ergebnis gibt es zurück; gekaufte Turniere 2 Jahre gültig.
* Archiv: Cloud-Turniere sind 1 Jahr nach Turnierende schreibgeschützt und bleiben öffentlich sichtbar (nicht mit Lizenz).
* Vereins-/Verbandslizenz im Benutzerprofil und in der Management-Konsole.

= 1.4.2 =
* Eigenes Logo je Turnier: Upload in der Turnier-Administration (Reiter „Homepage“; PNG, JPG oder WebP bis 2 MB, Verkleinerung auf 400 px). Anzeige auf der Turnierseite und auf den Urkunden, in eigenen Urkundenvorlagen über den Platzhalter #Logo.

= 1.4.1 =
* „Mein Turnier“: Spieler wählen auf der Turnierseite ihren Namen (ohne Konto, im Browser gemerkt) und sehen ihre nächsten Spiele mit Gegner und Tisch, ihre Ergebnisse sowie Tabellenplatz bzw. Stand im K.-o.-Baum; Aktualisierung alle 30 Sekunden.

= 1.4.0 =
* Online-Anmeldung auf der Turnierseite: Spieler melden sich mit Name, Vorname, Verein, TTR (optional Jahrgang, E-Mail, WhatsApp) und Captcha zu einem Einzel-Wettbewerb an; Status „registriert“.
* Wettbewerb: Anmeldezeitraum (ab/bis) und „Anmeldung beendet“; Hinweis nach der Anmeldung im Reiter „Homepage“ einstellbar.
* Datenschutz: E-Mail und WhatsApp-Nummer der Spieler nur für Bearbeiter des Turniers abrufbar.
* Mehrbenutzer-Betrieb (Website): Live-Abgleich der Ergebnisse, Zusammenführen je Spiel, Änderungsprotokoll.
* DSGVO-konforme Karte auf der Turnierseite (Website); Export lokaler und Cloud-Turniere über „Meine Turniere“.

= 1.3.1 =
* Statistik: Jeden Morgen um 8 Uhr erhält der Administrator der Website die Nutzungszahlen (gestern, letzte 7 und 30 Tage, Vormonat) per E-Mail.

= 1.3.0 =
* Spielmodus „Doppelte Runde“: Hin- und Rückrunde mit gespiegelten Paarungen, Gesamttabelle aus beiden Runden.
* Spielmodus „Doppeltes K.-o.“: Gewinner- und Verliererrunde mit Finale, optional mit Rückspiel; Platzierung aller Teilnehmer.
* Gekoppelte Abschnitte werden gemeinsam angezeigt, umgeschaltet und gelöscht.

= 1.2.2 =
* ClickTT: Import, Update und Export über das Menü „ClickTT“ in der Turnierübersicht (bisher Administration bzw. „Lade ClickTT-Daten“).
* Start-Buttons (Turnier erstellen, Spielphase, Nachfolger, Runden im Schweizer System) einheitlich mit Start-Symbol.
* „Wettbewerb finalisieren“ auch in der Administration eines Abschnitts.
* Demo-Ergebnisse bei Mannschaften: jeder Spieler nur in einem Doppel.

= 1.2.1 =
* Mannschaftsaufstellung: Jeder Spieler kann nur in einem Doppel eingesetzt werden.
* Auslosung: Der Start-Button nennt die Spielphase („⤳ Start <Name>“).
* Offline-App: Der Sicherungshinweis verweist auf „Meine Turniere → Turnier exportieren in Datei“.

= 1.2.0 =
* Mannschaftswettbewerbe für 2er-, 3er-, 4er- und 6er-Mannschaften mit passenden Spielsystemen und Ergebniseingabe je Begegnung; Mannschaften auch per CSV-Import.
* Wertungssysteme je Sportart, versioniert und je Wettbewerb festgelegt.
* Wettbewerbsabschnitte: Nachfolger direkt aus der Abschnittsliste oder den Ergebnissen starten, Wettbewerb finalisieren mit Urkunden-Abschnitt.
* Auslosung nach dem Start der Spiele gesperrt; gestartete Wettbewerbe nur eingeschränkt bearbeitbar.
* Menü „Meine Turniere“, einheitliche Dialoge, CSV-Import mit Jahrgang, E-Mail und WhatsApp.
* Druck: alle Schiri-Zettel und Stage-Ergebnisse werden vollständig gedruckt.

= 1.1.0 =
* Website-Variante: neue Offline-App (Menü Tools → Offline-App, Seite /app/), als Progressive Web App installierbar; lokale Turniere ohne Internet, Sicherung per JSON-Export.
* Eingebettetes Plugin: keine funktionalen Änderungen.

= 1.0.8 =
* Startseite (Website-Variante): neue Farben für Symbole und Buttons, Fußzeile direkt unter dem Inhalt.
* Kontakt-Seite: E-Mail-Adresse info@turnier-service.org.

= 1.0.7 =
* Korrektur: Die MailCatcher-Umleitung (phpmailer_init) greift nur noch mit TOURNEY_MAILCATCHER (Dev-Umgebung). Seit 1.0.4 wurden alle WordPress-Mails an mailcatcher:1025 umgeleitet.

= 1.0.6 =
* Login-Fehler (z. B. falsches Passwort) und fehlgeschlagener Passkey-Login im Fehlerdialog: nur der Fehlertext, Code und CallStack über "Details".
* Website-Variante: Registrierungsseite (Slug "registrierung") auf noindex.

= 1.0.5 =
* Turnier-Info: Wettbewerbsliste als Baum mit Stages und direkt anklickbaren Stage-Reitern.
* Neuer Stage-Reiter „Urkunden“ (Ergebnisansicht mit Urkunden-Button pro Spieler).
* Fehlerdialog mit Details (Code, CallStack) statt Browser-Alert.
* Gültige REST-Nonces nach Login/Logout und Passkey-Registrierung.
* Website-Variante: Startseite und statische Seiten serverseitig im HTML, eigene URLs, englische Fassung unter /en/ (hreflang, Sprachumschalter), SEO-Head-Tags und Sitemap.
* Website-Variante: Social-Media-Links im Footer, anonyme Nutzungsstatistik mit Shortcode [tourney_stats].

= 1.0.4 =
* Zwei Varianten: Website-Version und einbettbares Plugin (tourney-embed) ohne Verwaltungs-, Konfigurator- und Payhip-Funktionen.
* Öffentlicher Download-Bereich für das Plugin unter /downloads/.
* Startansicht abhängig von Schreibrecht auf die Seite; alle schreibenden REST-Aufrufe verlangen Schreibrecht auf den Post.
* Einheitliche Neuanlage von Demo, Turnier und Wettbewerb mit Überschreib-Bestätigung.
* Keine Play-Server-Aufrufe im Plugin-, Lokal- und Demo-Modus.
* Warnung beim Verlassen der Seite, solange Änderungen noch nicht gespeichert sind.
* Ergebnisliste: Die gewählte Urkundenphase wird auch bei KO-Phasen ausgewertet.
* Ergänzte englische Übersetzungen.

= 1.0.3 =
* Einführung des Semantic Versioning (SemVer) MAJOR.MINOR.PATCH Schemas.
* Vollständige Versionssynchronisation zwischen Plugin-Header, readme.txt, tourney_db_version und Scala.js Client.
* Cache-Busting für alle Frontend-Assets (Scripts und Styles) via Filemtime und TOURNEY_VERSION.
* Automatisierte DB-Schema-Migration bei Plugin-Updates.
* Unterstützung für MailCatcher im Docker-Netzwerk und verbesserte E2E-Testunterstützung.

= 1.0.2 =
* Erweiterung um Cloudflare Turnstile CAPTCHA für Benutzerregistrierungen und Formulare.
* Korrektur von Twirl-Templates bei Stage-Layouts und Internationalisierung.

= 1.0.1 =
* Bereitstellung von Shortcode-Optionen für verschiedene Anzeigemodi (`pure`, `home`, `view`).
* Erweiterung der REST-API um WebAuthn/Passkey-Endpunkte.

= 1.0.0 =
* Initiale Veröffentlichung des Tourney WordPress Plugins mit Scala.js Client-Integration.
