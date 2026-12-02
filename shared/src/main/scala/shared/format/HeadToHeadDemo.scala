package shared.format

/**
 * Feste Gruppenergebnisse, bei denen der direkte Vergleich (Kriterium `headToHead`, ab Wertungssystem tt_003) die
 * Reihenfolge entscheidet und die Satzdifferenz aller Spiele das Gegenteil ergäbe. Für Tests und Vorführungen
 * (Addon-Konsole `test --group result --number 2`).
 *
 * Positionen 1 … n wie in der Gruppe (MEntryGr.wgw); gespielt mit 3 Gewinnsätzen, jeder Satz 11:5.
 */
object HeadToHeadDemo:

  /** Spiel: Positionen und gewonnene Sätze aus Sicht von a. */
  case class Game(a: Int, b: Int, setsA: Int, setsB: Int)

  /** Gewinnsätze der Szenarien. */
  val WinSets = 3

  /**
   * 3er-Gruppe: alle je 1 Sieg (Kreis). Die Teiltabelle (Sätze) setzt Spieler 2 auf Platz 3; für 1 und 3 beginnt
   * der Vergleich neu, das direkte Spiel (3 schlägt 1) entscheidet. Plätze: 2, 3, 1.
   */
  private val group3 = Seq(Game(1, 2, 3, 0), Game(3, 1, 3, 1), Game(2, 3, 3, 2))

  /**
   * 4er-Gruppe: 1 und 2 je 2 Siege, 3 und 4 je 1 Sieg; die Satzdifferenz spricht jeweils für den Verlierer des
   * direkten Spiels. Plätze: 1, 2, 4, 3.
   */
  private val group4 = Seq(
    Game(1, 2, 3, 2), Game(1, 4, 3, 2), Game(3, 1, 3, 0),
    Game(2, 3, 3, 0), Game(2, 4, 3, 0), Game(4, 3, 3, 2))

  /**
   * 5er-Gruppe: 1 und 2 je 3 Siege (1 schlägt 2, Sätze 2 +8, 1 ±0), 3 und 4 je 2 Siege (4 schlägt 3, Sätze 3 +2,
   * 4 -2), 5 ohne Sieg. Plätze: 1, 2, 4, 3, 5.
   */
  private val group5 = Seq(
    Game(1, 2, 3, 2), Game(1, 4, 3, 2), Game(1, 5, 3, 2), Game(3, 1, 3, 0),
    Game(2, 3, 3, 0), Game(2, 4, 3, 0), Game(2, 5, 3, 0),
    Game(3, 5, 3, 0), Game(4, 3, 3, 2), Game(4, 5, 3, 2))

  /**
   * Spiele einer Gruppe.
   *
   * @param size Gruppengröße
   * @return alle Spiele der Gruppe, None für andere Größen als 3, 4, 5
   */
  def games(size: Int): Option[Seq[Game]] = size match
    case 3 => Some(group3)
    case 4 => Some(group4)
    case 5 => Some(group5)
    case _ => None

  /**
   * Erwartete Plätze nach Position (mit direktem Vergleich).
   *
   * @param size Gruppengröße
   * @return z. B. Seq(1, 2, 4, 3) für die 4er-Gruppe, None für andere Größen
   */
  def expectedPlaces(size: Int): Option[Seq[Int]] = size match
    case 3 => Some(Seq(2, 3, 1))
    case 4 => Some(Seq(1, 2, 4, 3))
    case 5 => Some(Seq(1, 2, 4, 3, 5))
    case _ => None

  /**
   * Sätze eines Spiels aus Sicht einer Seite, wie in der Ergebniseingabe (Kurzform: "5" = 11:5, "-5" = 5:11).
   *
   * @param setsA gewonnene Sätze der Seite
   * @param setsB gewonnene Sätze des Gegners
   * @return z. B. "-5·-5·5·5·5" für 3:2 (Sätze des Siegers am Ende)
   */
  def setInput(setsA: Int, setsB: Int): String =
    val lost = if setsA > setsB then Seq.fill(setsB)("-5") else Seq.fill(setsA)("5")
    val won  = if setsA > setsB then Seq.fill(setsA)("5") else Seq.fill(setsB)("-5")
    (lost ++ won).mkString("·")
