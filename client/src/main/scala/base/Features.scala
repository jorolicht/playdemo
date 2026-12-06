package base

import shared.model.{ Feature, Tourney }

/**
 * Prüft die abschaltbaren Funktionen eines Turniers ([[shared.model.Feature]], doc/Einstellungen.md) an einer Stelle:
 * Sportart, Umgebung (Cloud/lokal, Website/Embed) und Schalter des Turnierleiters (ACI).
 */
object Features:

  /**
   * Cloud-Turnier (in WordPress gespeichert), nicht lokal bzw. Demo im Browser.
   *
   * @param t Turnier
   */
  def cloud(t: Tourney): Boolean =
    !Global.isDemoMode && !Global.isLocalMode && t.wpId > 0 && t.wpId != 999999

  /**
   * Gibt es die Funktion bei der Sportart des Turniers? Sonst erscheint sie nirgends, auch nicht als Schalter.
   *
   * @param f Funktion
   * @param t Turnier
   */
  def visible(f: Feature, t: Tourney): Boolean = Feature.sportAllows(f, t.category)

  /**
   * Grund, warum die Funktion in dieser Umgebung nicht möglich ist (Schalter grau mit Hinweis).
   *
   * @param f Funktion
   * @param t Turnier
   * @return Schlüssel des Hinweistexts, None wenn möglich
   */
  def blockedBy(f: Feature, t: Tourney): Option[String] =
    import Feature.*
    f match
      case HallPlan | Poster | Matchboard if !Global.fws => Some("features.onlyWebsite")   // Matchboard: Play-Server
      case HallPlan | Poster | Announcements if !cloud(t) => Some("features.onlyCloud")
      case HallPlan | ClickTT if t.ident == "SIMPLE" => Some("features.notSimple")
      case _ => None

  /**
   * Funktion möglich und vom Turnierleiter nicht abgeschaltet.
   *
   * @param f Funktion
   * @param t Turnier
   */
  def enabled(f: Feature, t: Tourney): Boolean =
    t != null && visible(f, t) && blockedBy(f, t).isEmpty && Feature.switchedOn(f, Global.currentAci, t.category)
