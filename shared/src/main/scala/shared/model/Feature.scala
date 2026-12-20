package shared.model

import shared.sport.{ FeatureCfg, Sports }

/**
 * Abschaltbare Funktionen eines Turniers (Administration, Reiter "Einstellungen", Karte "Funktionen"; siehe
 * doc/Einstellungen.md).
 *
 * Eine Funktion ist
 *  - von der Sportart erlaubt ([[Feature.sportAllows]]): sonst gibt es weder Schalter noch Funktion,
 *  - in der Umgebung möglich (Cloud/lokal, Website/Embed; prüft der Client, `base.Features`),
 *  - eingeschaltet ([[Feature.switchedOn]]): Schalter je Turnier im ACI, ohne Eintrag der Standard der Sportart.
 *
 * @param key       Schlüssel in [[ACI.features]] und im Block `features` der Sport-Konfiguration
 * @param defaultOn Standard, wenn die Sport-Konfiguration nichts angibt (bei neuen Turnieren eingeschaltet)
 */
enum Feature(val key: String, val defaultOn: Boolean = true):
  /** Reiter "Messages" der Turnier-Administration. */
  case Messages      extends Feature("messages")
  /** Hallenplan: Reiter "Hallenplan" und Plan auf der Turnierseite. */
  case HallPlan      extends Feature("hallPlan")
  /** InfoAnzeige: Reiter "InfoAnzeige" und Senden von Aufrufen, Ergebnissen und Durchsagen an das Matchboard. */
  case Matchboard    extends Feature("matchboard")
  /** Durchsagen: Karte in der Turnierübersicht, Kasten und Benachrichtigungen in "Mein Turnier". */
  case Announcements extends Feature("announcements")
  /** click-TT: Import, Update und Export in der Turnierübersicht. */
  case ClickTT       extends Feature("clicktt")
  /** Hallenaushang mit QR-Code (Button "Aushang" in der Turnierübersicht). */
  case Poster        extends Feature("poster")
  /** Spielansetzung: Spalte mit Datum und Uhrzeit in der Ergebniseingabe (Eingabe im Spielinfo-Dialog). */
  case Schedule      extends Feature("schedule", defaultOn = false)

object Feature:

  /**
   * Sportart eines Turniers als Kennung der Sport-Konfiguration.
   *
   * @param cat Kategorie des Turniers
   * @return z. B. Some("TT"), None bei unbekannter Sportart
   */
  def sportId(cat: CompCategory): Option[String] = cat match
    case CompCategory.UNKNOWN => None
    case c                    => Some(c.sportId)

  /**
   * Angaben der Sportart zu einer Funktion (neueste Version der Sport-Konfiguration).
   *
   * @param f   Funktion
   * @param cat Kategorie des Turniers
   * @return Angaben; ohne Eintrag verfügbar und eingeschaltet wie [[Feature.defaultOn]], bei unbekannter Sportart
   *         click-TT nicht verfügbar
   */
  def sportCfg(f: Feature, cat: CompCategory): FeatureCfg = sportId(cat) match
    case Some(id) if Sports.keys(id).nonEmpty => Sports.get(Sports.latestKey(id)).features.getOrElse(f.key, FeatureCfg(default = f.defaultOn))
    case _                                    => FeatureCfg(available = f != ClickTT, default = f.defaultOn)

  /**
   * Gibt es die Funktion bei der Sportart des Turniers?
   *
   * @param f   Funktion
   * @param cat Kategorie des Turniers
   */
  def sportAllows(f: Feature, cat: CompCategory): Boolean = sportCfg(f, cat).available

  /**
   * Hat der Turnierleiter die Funktion eingeschaltet (ohne Prüfung von Sportart und Umgebung)?
   *
   * @param f   Funktion
   * @param aci Zusatzinfos des Turniers
   * @param cat Kategorie des Turniers
   * @return Eintrag in [[ACI.features]]; ohne Eintrag bei Messages der alte Schalter showMessagesTab (sofern aus),
   *         sonst der Standard der Sportart
   */
  def switchedOn(f: Feature, aci: ACI, cat: CompCategory): Boolean =
    aci.features.get(f.key) match
      case Some(on)                                      => on
      case None if f == Messages && !aci.showMessagesTab => false
      case None                                          => sportCfg(f, cat).default

  /**
   * Schaltet eine Funktion ein bzw. aus. Gespeichert wird nur eine Abweichung vom Standard der Sportart; bei Messages
   * wird der alte Schalter showMessagesTab mitgeführt.
   *
   * @param f   Funktion
   * @param on  eingeschaltet
   * @param aci Zusatzinfos des Turniers
   * @param cat Kategorie des Turniers
   * @return geänderte Zusatzinfos
   */
  def switch(f: Feature, on: Boolean, aci: ACI, cat: CompCategory): ACI =
    val features = if on == sportCfg(f, cat).default then aci.features - f.key else aci.features + (f.key -> on)
    val a = aci.copy(features = features)
    if f == Messages then a.copy(showMessagesTab = on) else a
