package shared.format

import shared.model.*

/**
 * Aufgabe und kampflose Spiele nach den WO-Regeln (Wettspielordnung, siehe Verbandsanleitungen zum click-TT-Turniermodul).
 *
 * - **Aufgabe während eines Spiels** (`ret`): Das Spiel gilt als gespielt; die erreichten Punkte werden bis zum Sieg des
 *   Gegners aufgefüllt (laufender Satz, danach 11:0 bzw. 0:11). Das Spiel ist TTR-relevant.
 * - **Kampflos** (`wo`): Der Spieler ist nicht angetreten; das Spiel wird mit 0:11 in jedem Satz für den Gegner
 *   eingetragen und ist nicht TTR-relevant.
 * - **Automatisch kampflos** (`awo`): Nach einer Aufgabe bzw. einem kampflosen Spiel scheidet der Spieler aus; seine
 *   noch offenen Spiele im Wettbewerb werden kampflos für den Gegner gewertet. Er wird weiter ausgelost (Gruppen,
 *   Schweizer System), damit niemand durch fehlende Ergebnisse unberechtigte Siege erhält.
 *
 * Kennzeichnung am Spiel ([[MEntry.wo]]): "<Art>:<A|B>" mit dem aufgebenden bzw. nicht angetretenen Spieler, z. B.
 * "ret:A" = Spieler A gibt auf (Sieg für B), "wo:B" = Spieler B nicht angetreten (Sieg für A).
 *
 * In click-TT werden aufgegebene bzw. kampflose Spiele nach dem Ergebnisimport von Hand in der Ergebnisübersicht
 * gekennzeichnet (retA/retB bzw. woA/woB, je nach Verband); der Export liefert dafür die Liste ([[walkoverMatches]]).
 */
object Walkover:

  /** Art: Aufgabe während des Spiels (TTR-relevant). */
  val Retired = "ret"
  /** Art: nicht angetreten (nicht TTR-relevant). */
  val NoShow = "wo"
  /** Art: automatisch kampflos nach Ausscheiden (nicht TTR-relevant). */
  val Auto = "awo"

  /**
   * Kennzeichnung zusammensetzen.
   *
   * @param kind    [[Retired]], [[NoShow]] oder [[Auto]]
   * @param loserA  true = Spieler A gibt auf bzw. ist nicht angetreten
   * @return z. B. "ret:A"
   */
  def code(kind: String, loserA: Boolean): String = s"$kind:${if loserA then "A" else "B"}"

  /**
   * Art und Verlierer-Seite einer Kennzeichnung.
   *
   * @param wo Kennzeichnung (siehe [[MEntry.wo]])
   * @return (Art, loserA) oder None ohne bzw. bei ungültiger Kennzeichnung
   */
  def parse(wo: String): Option[(String, Boolean)] =
    Option(wo).getOrElse("").trim.split(":") match
      case Array(k, side) if Set(Retired, NoShow, Auto).contains(k) && (side == "A" || side == "B") => Some((k, side == "A"))
      case _ => None

  /**
   * Spieler, der aufgegeben hat bzw. nicht angetreten ist.
   *
   * @param m Spiel
   * @return Startnummer oder None
   */
  def loser(m: MEntry): Option[SNO] = parse(m.wo).map((_, loserA) => if loserA then m.stNoA else m.stNoB)

  /**
   * Ist das Spiel kampflos (nicht angetreten bzw. automatisch), also nicht TTR-relevant?
   *
   * @param m Spiel
   * @return true bei [[NoShow]] und [[Auto]]
   */
  def isWalkover(m: MEntry): Boolean = parse(m.wo).exists((k, _) => k == NoShow || k == Auto)

  /**
   * Ergebnis (Kurzschreibweise je Satz, siehe `Level.parseShort`) für ein kampfloses Spiel: 0:11 in jedem Satz für
   * den Gegner, bis er die Gewinnsätze erreicht hat.
   *
   * @param loserA  true = Spieler A ist nicht angetreten
   * @param winSets Gewinnsätze
   * @return z. B. Seq("-0", "-0", "-0") bei 3 Gewinnsätzen und loserA
   */
  def walkoverBalls(loserA: Boolean, winSets: Int): Seq[String] =
    Seq.fill(math.max(1, winSets))(if loserA then "-0" else "0")

  /**
   * Stand und Ergebnis eines kampflosen Spiels. Bei direkter Eingabe ([[StageHelper.directScore]], Darts) gibt es
   * keine Einzelergebnisse.
   *
   * @param loserA  true = Spieler A ist nicht angetreten
   * @param winSets Gewinnsätze
   * @return (Stand, Ergebnis), z. B. ((0, 3), "-0·-0·-0") bzw. ((0, 3), "")
   */
  def walkoverResult(loserA: Boolean, winSets: Int): ((Int, Int), String) =
    val n    = math.max(1, winSets)
    val sets = if loserA then (0, n) else (n, 0)
    (sets, if StageHelper.directScore then "" else walkoverBalls(loserA, winSets).mkString("·"))

  /**
   * Stand bei Aufgabe während des Spiels mit direkter Eingabe (Darts): Der Aufgebende behält seine gewonnenen
   * Einheiten, der Gegner erhält die Gewinneinheiten.
   *
   * @param cur     Zwischenstand (A, B) bei der Aufgabe
   * @param loserA  true = Spieler A gibt auf
   * @param winSets Gewinneinheiten
   * @return Endstand oder Left("wo.decided"), wenn das Spiel bereits entschieden ist
   */
  def retireDirect(cur: (Int, Int), loserA: Boolean, winSets: Int): Either[String, (Int, Int)] =
    val n = math.max(1, winSets)
    if cur._1 >= n || cur._2 >= n then Left("wo.decided")
    else Right(if loserA then (cur._1, n) else (n, cur._2))

  /**
   * Ergebnis bei Aufgabe während des Spiels: gespielte Sätze unverändert, im laufenden Satz behält der Aufgebende
   * seine Punkte und der Gegner gewinnt (11 bzw. 2 Punkte Vorsprung), weitere Sätze 11:0 bzw. 0:11 bis zum Sieg.
   *
   * @param played    gespielte Sätze (Bälle A, B), nur vollständige Sätze
   * @param loserA    true = Spieler A gibt auf
   * @param curPoints Punkte des Aufgebenden im laufenden Satz (0, wenn zwischen zwei Sätzen aufgegeben)
   * @param winSets   Gewinnsätze
   * @return Sätze in Kurzschreibweise oder Left mit Fehlercode (Spiel bereits entschieden, ungültige Eingabe)
   */
  def retireBalls(played: Seq[(Int, Int)], loserA: Boolean, curPoints: Int, winSets: Int): Either[String, Seq[String]] =
    val n = math.max(1, winSets)
    if curPoints < 0 || curPoints > 99 then return Left("wo.points")
    val winsA = played.count((a, b) => a > b)
    val winsB = played.count((a, b) => b > a)
    if winsA >= n || winsB >= n then return Left("wo.decided")
    val short = played.map((a, b) => if a > b then s"$b" else s"-$a")
    val cur   = if loserA then s"-$curPoints" else s"$curPoints"
    val rest  = math.max(0, n - (if loserA then winsB else winsA) - 1)
    Right(short ++ Seq(cur) ++ Seq.fill(rest)(if loserA then "-0" else "0"))

  /**
   * Spieler, die in den gegebenen Spielen aufgegeben haben bzw. nicht angetreten sind (also ausgeschieden).
   *
   * @param matches Spiele eines Wettbewerbs (alle Stages)
   * @return Startnummern
   */
  def outPlayers(matches: Iterable[MEntry]): Set[SNO] =
    matches.filter(m => m.finished && Set(Retired, NoShow).exists(k => parse(m.wo).exists(_._1 == k))).flatMap(loser).toSet

  /**
   * Wertet offene Spiele ausgeschiedener Spieler kampflos (Kennzeichnung [[Auto]]) und nimmt automatische Wertungen
   * zurück, deren Spieler nicht mehr ausgeschieden ist (z. B. nach dem Löschen der Aufgabe).
   *
   * Spiele, in denen beide Spieler ausgeschieden sind, bleiben offen.
   *
   * @param stage Stage (wird verändert)
   * @param out   ausgeschiedene Spieler (siehe [[outPlayers]])
   * @return Nummern der geänderten Spiele
   */
  def applyAuto(stage: Stage, out: Set[SNO]): List[Int] =
    val changed = scala.collection.mutable.ListBuffer[Int]()
    // zurücknehmen
    stage.matches.filter(m => parse(m.wo).exists(_._1 == Auto)).foreach { m =>
      if !loser(m).exists(out.contains) then
        m.setSets((0, 0)); m.setResult(""); m.wo = ""
        m.setStatus(stage.depFinished(m.gameNo, m.stageFormat))
        changed += m.gameNo
    }
    // kampflos werten
    stage.matches.filter(m => !m.finished && m.wo.isEmpty && real(m.stNoA) && real(m.stNoB)).foreach { m =>
      val aOut = out.contains(m.stNoA)
      val bOut = out.contains(m.stNoB)
      if aOut != bOut then
        val (sets, result) = walkoverResult(aOut, stage.noWinSets)
        stage.inputMatch(m.gameNo, sets, result, m.info, m.playfield) match
          case Right(_) =>
            stage.matches.find(_.gameNo == m.gameNo).foreach(_.wo = code(Auto, aOut))
            changed += m.gameNo
          case Left(_) => ()
    }
    changed.toList

  /**
   * Gespielte Spiele mit Aufgabe bzw. kampflos (für die Kennzeichnung in click-TT nach dem Import).
   *
   * @param stage Stage
   * @return Spiele mit Kennzeichnung
   */
  def walkoverMatches(stage: Stage): Seq[MEntry] = stage.matches.toSeq.filter(m => m.finished && parse(m.wo).isDefined)

  private def real(s: SNO): Boolean = !s.isBye && !s.isNN
