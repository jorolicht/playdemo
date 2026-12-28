package shared.format

import shared.model.Sex

/**
 * Prüft und normiert Spielerangaben für Schach aus Importdateien (CSV-Upload der Anmeldung): FIDE-ID, Verband,
 * FIDE-Titel und Geschlecht. Die Werte landen in `PlayerMeta` bzw. `Player.sex` und im TRF-Export (`ChessPairing.report`).
 */
object ChessPlayerFields:

  /** FIDE-Titel, wie sie im TRF (Spalten 11–13 der 001-Zeile) stehen. */
  val Titles: Seq[String] = Seq("GM", "IM", "FM", "CM", "WGM", "WIM", "WFM", "WCM")

  /**
   * FIDE-Titel.
   *
   * @param s Eingabe, z. B. "gm" oder " WIM "
   * @return Titel in Großbuchstaben oder None, wenn es kein FIDE-Titel ist
   */
  def title(s: String): Option[String] = Some(s.trim.toUpperCase).filter(Titles.contains)

  /**
   * FIDE-ID.
   *
   * @param s Eingabe
   * @return Ziffernfolge (1 bis 11 Stellen) oder None
   */
  def fideId(s: String): Option[String] = Some(s.trim).filter(_.matches("[0-9]{1,11}"))

  /**
   * Verband (FIDE-Kürzel mit drei Buchstaben).
   *
   * @param s Eingabe, z. B. "ger"
   * @return Kürzel in Großbuchstaben (GER) oder None
   */
  def federation(s: String): Option[String] = Some(s.trim.toUpperCase).filter(_.matches("[A-Z]{3}"))

  /**
   * Geschlecht.
   *
   * @param s Eingabe: m, männlich, male bzw. w, f, weiblich, female (Groß-/Kleinschreibung egal)
   * @return Geschlecht oder None, wenn die Angabe fehlt oder unbekannt ist
   */
  def sex(s: String): Option[Sex] = s.trim.toLowerCase match
    case "m" | "männlich" | "maennlich" | "male"     => Some(Sex.Male)
    case "w" | "f" | "weiblich" | "female"          => Some(Sex.Female)
    case _                                          => None
