package shared.format

import shared.model.*
import shared.sport.SportConfig

/**
 * Tabelle einer Spielphase im Schweizer System aus den beendeten Spielen, für alle Sportarten.
 *
 * Punkte sind die Tabellenpunkte des Wertungssystems (`standings.points`, bei Schach 2/1/0 = Halbpunkte). Ein Freilos
 * zählt wie ein Sieg, geht aber nicht in die Wertungen der Gegner (Buchholz, Sonneborn-Berger) ein. Die Reihenfolge
 * bestimmen die Kriterien `standings.swiss` (siehe [[shared.sport.Standings]]); bei Gleichstand in allen Kriterien
 * entscheidet die Startnummer (Platz in der Setzliste). Ein beantragtes Halbpunkt-Freilos (Schach,
 * [[SwissSys.absent]]) zählt in gestarteten Runden die Punkte eines Unentschiedens, ist aber kein Spiel.
 */
object SwissStandings:

  /** Kriterien ohne Angabe im Wertungssystem (bisherige Reihenfolge: Siege, Buchholz, Satzdifferenz, Wertung). */
  val DefaultCriteria: Seq[String] = Seq("points", "buchholz", "setDiff", "rating")

  /**
   * Zeile der Tabelle.
   *
   * @param sno             Teilnehmer
   * @param startNo         Platz in der Setzliste (1 …)
   * @param rating          Wertung
   * @param points          Tabellenpunkte
   * @param wins            Siege (mit Freilos)
   * @param draws           Unentschieden
   * @param losses          Niederlagen
   * @param setsWon         gewonnene Einheiten unter dem Spiel (Sätze, Legs, Halbpunkte)
   * @param setsLost        verlorene Einheiten unter dem Spiel
   * @param buchholz        Summe der Punkte der Gegner
   * @param buchholzCut1    Buchholz ohne den Gegner mit den wenigsten Punkten
   * @param sonnebornBerger Summe über die Spiele: eigene Punkte im Spiel × Punkte des Gegners
   * @param black           Spiele als Seite B (Schach: mit Schwarz), ohne Freilos
   */
  case class Row(sno: SNO, startNo: Int, rating: Int, points: Int, wins: Int, draws: Int, losses: Int,
                 setsWon: Int, setsLost: Int, buchholz: Int, buchholzCut1: Int, sonnebornBerger: Int, black: Int)

  /** Spiel aus Sicht eines Teilnehmers: Gegner (None = Freilos), eigene Tabellenpunkte, Stand, Seite B. */
  private case class Game(opp: Option[SNO], points: Int, sets: (Int, Int), sideB: Boolean)

  /**
   * Berechnet die Tabelle.
   *
   * @param stage Spielphase im Schweizer System
   * @param cfg   Wertungssystem des Wettbewerbs
   * @return Zeilen in der Reihenfolge der Plätze (Platz = Index + 1); leer bei anderen Spielphasen
   */
  def compute(stage: Stage, cfg: SportConfig): Seq[Row] = stage.data match
    case StageData.SwissStage(state) =>
      val players = state.swPants.toSeq.filter(p => p != null && !p.sno.isBye && !p.sno.isNN)
      val finished = stage.matches.toSeq.filter(_.finished)
      def gamesOf(sno: SNO): Seq[Game] = finished.flatMap { m =>
        if m.stNoA != sno && m.stNoB != sno then None
        else
          val isA   = m.stNoA == sno
          val opp   = if isA then m.stNoB else m.stNoA
          val sets  = if isA then m.sets else m.sets.swap
          val pts   = cfg.standings.tablePoints(sets, Integer.signum(sets._1 - sets._2))._1
          Some(Game(Option(opp).filterNot(o => o.isBye || o.isNN), pts, sets, !isA))
      }
      val games  = players.map(p => p.sno -> gamesOf(p.sno)).toMap
      val started = stage.matches.toSeq.map(_.round).distinct
      def halfByes(sno: SNO): Int =
        started.count(r => ChessPairing.absence(state, sno, r).contains(Trf.Result.HalfBye) &&
                           !stage.matches.exists(m => m.round == r && (m.stNoA == sno || m.stNoB == sno)))
      val points = games.map((sno, gs) => sno -> (gs.map(_.points).sum + halfByes(sno) * cfg.standings.points.draw))
      val rows = players.zipWithIndex.map { (p, i) =>
        val gs      = games(p.sno)
        val oppPts  = gs.flatMap(_.opp).map(o => points.getOrElse(o, 0))
        Row(p.sno, i + 1, p.rating, points(p.sno),
            wins   = gs.count(g => g.sets._1 > g.sets._2),
            draws  = gs.count(g => g.sets._1 == g.sets._2),
            losses = gs.count(g => g.sets._1 < g.sets._2),
            setsWon = gs.map(_.sets._1).sum, setsLost = gs.map(_.sets._2).sum,
            buchholz = oppPts.sum,
            buchholzCut1 = if oppPts.isEmpty then 0 else oppPts.sum - oppPts.min,
            sonnebornBerger = gs.flatMap(g => g.opp.map(o => g.points * points.getOrElse(o, 0))).sum,
            black = gs.count(g => g.sideB && g.opp.isDefined))
      }
      val criteria = if cfg.standings.swiss.nonEmpty then cfg.standings.swiss.toList else DefaultCriteria.toList

      // Punkte untereinander, wenn alle Gleichstehenden gegeneinander gespielt haben (sonst kein Unterschied)
      def headToHead(members: Seq[Row]): Row => Int =
        val among = members.map(_.sno).toSet
        val complete = members.forall(r => (among - r.sno).forall(o => games(r.sno).exists(_.opp.contains(o))))
        r => if complete then games(r.sno).filter(_.opp.exists(among.contains)).map(_.points).sum else 0

      def key(c: String, members: Seq[Row]): Row => Int = c match
        case "points"          => _.points
        case "buchholz"        => _.buchholz
        case "buchholzCut1"    => _.buchholzCut1
        case "sonnebornBerger" => _.sonnebornBerger
        case "wins"            => _.wins
        case "black"           => _.black
        case "setDiff"         => r => r.setsWon - r.setsLost
        case "rating"          => _.rating
        case "headToHead"      => headToHead(members)
        case _                 => _ => 0

      // Blöcke Gleichstehender nach den Kriterien, bester Block zuerst
      def rank(members: Seq[Row], cs: List[String]): Seq[Row] =
        if members.size <= 1 then members
        else cs match
          case Nil => members.sortBy(_.startNo)
          case c :: rest =>
            val k = key(c, members)
            members.groupBy(k).toSeq.sortBy(-_._1).flatMap((_, block) => rank(block, rest))
      rank(rows, criteria)
    case _ => Seq()

  /**
   * Punkte bzw. Wertung als Text in der Einheit eines Siegs.
   *
   * @param value Tabellenpunkte (bzw. Summe davon)
   * @param cfg   Wertungssystem
   * @return Schach: Punkte mit ½ (z. B. "3½"); sonst Anzahl Siege, z. B. Buchholz 7 (bei ungeraden Werten "3.5")
   */
  def scoreText(value: Int, cfg: SportConfig): String =
    val win = math.max(1, cfg.standings.points.win)
    if cfg.isChess then cfg.pointsText(value) else decimal(value.toDouble / win)

  /**
   * Sonneborn-Berger als Text in der Einheit eines Siegs (Produkt zweier Punktzahlen, daher auch Viertel).
   *
   * @param value [[Row.sonnebornBerger]]
   * @param cfg   Wertungssystem
   * @return z. B. "6.75"
   */
  def sbText(value: Int, cfg: SportConfig): String =
    val win = math.max(1, cfg.standings.points.win)
    decimal(value.toDouble / (win * win))

  /** Zahl mit höchstens zwei Nachkommastellen und Punkt, ohne Nullen am Ende (7, 3.5, 6.75). */
  private def decimal(d: Double): String =
    val hundredths = math.round(d * 100)
    val whole = s"${hundredths / 100}"
    val frac  = f"${math.abs(hundredths % 100)}%02d".reverse.dropWhile(_ == '0').reverse
    if frac.isEmpty then whole else s"$whole.$frac"
