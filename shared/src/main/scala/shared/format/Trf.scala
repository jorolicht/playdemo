package shared.format

import shared.basic.AppError

/**
 * FIDE Tournament Report File (TRF) für die Paarungs-Engine bbpPairings (Schweizer System Schach, FIDE Dutch).
 *
 * Eigenes, vom Turniermodell unabhängiges Abbild eines Einzelturniers: Spieler mit Startnummer und Partien je Runde.
 * [[Trf.write]] erzeugt den Text für die Engine (Spielerzeilen 001 im festen Spaltenformat, Kopfzeilen nach TRF-2026:
 * 142 Rundenzahl, 152 Anfangsfarbe, 192 Paarungssystem, 240 abwesende Spieler); [[Trf.parse]] liest ihn zurück
 * (auch die von der Engine erzeugten Dateien mit CR und den älteren Kopfzeilen XXR/XXC). Paarungen der Engine
 * ([[BbpPairingsOutput]]) werden mit [[Trf.withPairings]] als neue Runde übernommen, Ergebnisse mit [[Trf.withResult]].
 *
 * Spalten der Spielerzeile (1-basiert): 1–3 „001“, 5–8 Startnummer, 10 Geschlecht, 11–13 Titel, 15–47 Name,
 * 49–52 Wertungszahl, 54–56 Verband, 58–68 FIDE-ID, 70–79 Geburtsdatum, 81–84 Punkte, 86–89 Rang, ab 92 je Runde
 * 10 Zeichen: Gegner (4), Leerzeichen, Farbe, Leerzeichen, Ergebnis.
 */
object Trf:

  /** Farbe einer Partie: Weiß, Schwarz oder keine (Freilos, kampflos ohne Gegner). */
  enum Color(val code: Char):
    case White extends Color('w')
    case Black extends Color('b')
    case NoColor extends Color('-')

  /**
   * Ergebnis aus Sicht des Spielers (TRF-Code und Punkte bei Standardwertung 1 / ½ / 0).
   *
   * @param code   Zeichen in der Spielerzeile
   * @param points Punkte für den Spieler
   * @param played wurde die Partie gespielt (zählt für Farben und Gegner)?
   */
  enum Result(val code: Char, val points: Double, val played: Boolean):
    case Win          extends Result('1', 1.0, true)
    case Draw         extends Result('=', 0.5, true)
    case Loss         extends Result('0', 0.0, true)
    case ForfeitWin   extends Result('+', 1.0, false)
    case ForfeitLoss  extends Result('-', 0.0, false)
    /** Freilos durch die Paarung (kein Gegner, volle Punktzahl). */
    case PairingBye   extends Result('U', 1.0, false)
    /** Beantragtes Halbpunkt-Freilos. */
    case HalfBye      extends Result('H', 0.5, false)
    /** Freilos mit voller Punktzahl (nicht durch die Paarung). */
    case FullBye      extends Result('F', 1.0, false)
    /** Abwesend ohne Punkte. */
    case ZeroBye      extends Result('Z', 0.0, false)

  object Result:
    /** Ergebnis zu einem TRF-Code (Groß-/Kleinschreibung egal; W/D/L = gespielt, aber nicht gewertet). */
    def fromCode(c: Char): Option[Result] = c.toUpper match
      case '1' | 'W' => Some(Win)
      case '=' | 'D' => Some(Draw)
      case '0' | 'L' => Some(Loss)
      case other     => Result.values.find(_.code == other)

  /**
   * Partie eines Spielers in einer Runde.
   *
   * @param opponent Startnummer des Gegners, 0 = kein Gegner
   * @param color    Farbe (NoColor ohne Gegner und bei kampflos ohne gespielte Partie)
   * @param result   Ergebnis, None = noch offen (nur in der letzten Runde; wird nicht geschrieben)
   */
  case class Game(opponent: Int, color: Color, result: Option[Result])

  /**
   * Spieler.
   *
   * @param startNo Startnummer (1 …)
   * @param name    Name („Nachname, Vorname“)
   * @param rating  Wertungszahl (Elo/DWZ), 0 = keine
   * @param fed     Verband (z. B. GER)
   * @param fideId  FIDE-ID
   * @param sex     m, w oder leer
   * @param title   Titel (GM, IM, …)
   * @param birth   Geburtsdatum JJJJ/MM/TT
   * @param games   Partien je Runde (Index 0 = Runde 1)
   * @param rank    Platz (z. B. nach Feinwertung), 0 = nach Punkten und Startnummer
   */
  case class Player(startNo: Int, name: String, rating: Int = 0, fed: String = "", fideId: String = "",
                    sex: String = "", title: String = "", birth: String = "", games: Vector[Game] = Vector.empty,
                    rank: Int = 0):
    /** Punkte aus allen Partien mit Ergebnis. */
    def points: Double = games.flatMap(_.result).map(_.points).sum

  /**
   * Turnier.
   *
   * @param name         Turniername (012)
   * @param rounds       geplante Rundenzahl (142), Pflicht für die Engine
   * @param initialColor Farbe von Startnummer 1 in Runde 1 (152)
   * @param players      Spieler, Startnummern 1 … n
   * @param absent       Spieler, die in einer Runde fehlen (240): Runde → (Startnummer, HalfBye/FullBye/ZeroBye)
   * @param city         Ort (022)
   * @param fed          Verband (032)
   * @param startDate    Beginn JJJJ/MM/TT (042)
   * @param endDate      Ende JJJJ/MM/TT (052)
   */
  case class Tournament(name: String, rounds: Int, initialColor: Color = Color.White, players: Seq[Player] = Nil,
                        absent: Map[Int, Seq[(Int, Result)]] = Map.empty, city: String = "", fed: String = "",
                        startDate: String = "", endDate: String = ""):
    /** Anzahl der Runden mit mindestens einer Partie (mit oder ohne Ergebnis). */
    def playedRounds: Int = players.map(_.games.length).maxOption.getOrElse(0)

    /** Spieler zu einer Startnummer. */
    def player(startNo: Int): Option[Player] = players.find(_.startNo == startNo)

  /** Rang: angegebene Plätze, wenn alle Spieler einen haben, sonst nach Punkten (absteigend) und Startnummer. */
  private def ranks(t: Tournament): Map[Int, Int] =
    if t.players.nonEmpty && t.players.forall(_.rank > 0) then t.players.map(p => p.startNo -> p.rank).toMap
    else t.players.sortBy(p => (-p.points, p.startNo)).zipWithIndex.map((p, i) => p.startNo -> (i + 1)).toMap

  /** Punkte mit einer Nachkommastelle und Punkt (unabhängig vom Gebietsschema). */
  private def fmtPoints(p: Double): String =
    val tenths = math.round(p * 10)
    s"${tenths / 10}.${tenths % 10}"

  /**
   * Spielerzeile 001.
   *
   * @param p    Spieler
   * @param rank Rang
   */
  def playerLine(p: Player, rank: Int): String =
    val head = Array.fill(91)(' ')
    def put(col: Int, width: Int, s: String, right: Boolean = false): Unit =
      val v = s.take(width)
      val padded = if right then " " * (width - v.length) + v else v.padTo(width, ' ')
      padded.zipWithIndex.foreach((c, i) => head(col - 1 + i) = c)
    put(1, 3, "001"); put(5, 4, p.startNo.toString, right = true); put(10, 1, p.sex); put(11, 3, p.title)
    put(15, 33, p.name); if p.rating > 0 then put(49, 4, p.rating.toString, right = true)
    put(54, 3, p.fed); put(58, 11, p.fideId, right = true); put(70, 10, p.birth)
    put(81, 4, fmtPoints(p.points), right = true); put(86, 4, rank.toString, right = true)
    val games = p.games.takeWhile(_.result.isDefined).map { g =>
      val opp = if g.opponent == 0 then "0000" else f"${g.opponent}%4d"
      s"$opp ${g.color.code} ${g.result.get.code}"
    }
    (head.mkString + games.mkString("  ")).stripTrailing   // je Runde 10 Zeichen: 8 + 2 Leerzeichen

  /**
   * TRF-Text für die Engine. Partien ohne Ergebnis (laufende Runde) werden nicht geschrieben.
   *
   * @param t Turnier
   * @return Text mit LF als Zeilenende
   */
  def write(t: Tournament): String =
    val rank = ranks(t)
    val header = Seq(
      Some(s"012 ${t.name}"),
      Option.when(t.city.nonEmpty)(s"022 ${t.city}"),
      Option.when(t.fed.nonEmpty)(s"032 ${t.fed}"),
      Option.when(t.startDate.nonEmpty)(s"042 ${t.startDate}"),
      Option.when(t.endDate.nonEmpty)(s"052 ${t.endDate}"),
      Some(s"062 ${t.players.length}"),
      Some(s"142 ${t.rounds}"),
      Some(s"152 ${if t.initialColor == Color.Black then "B" else "W"}"),
      Some("192 FIDE_DUTCH_2025")).flatten
    // 240: Typ (Spalte 5), Runde (7–9), Startnummern ab Spalte 11 je 5 Zeichen
    val absent = t.absent.toSeq.sortBy(_._1).flatMap { (round, list) =>
      list.groupBy(_._2).toSeq.sortBy(_._1.code).map { (res, ps) =>
        f"240 ${res.code} $round%3d " + ps.map(p => f"${p._1}%4d").sorted.mkString(" ")
      }
    }
    (header ++ t.players.sortBy(_.startNo).map(p => playerLine(p, rank(p.startNo))) ++ absent).mkString("", "\n", "\n")

  /**
   * Liest TRF (Zeilenende CR, LF oder CRLF; Kopfzeilen 142/XXR und 152/XXC).
   *
   * @param text TRF-Text
   * @return Turnier oder err0271 bei ungültigen Spielerzeilen
   */
  def parse(text: String): Either[AppError, Tournament] =
    val lines = text.split("\r\n|\r|\n").toSeq
    def header(codes: String*): Option[String] =
      lines.find(l => codes.exists(c => l.startsWith(c + " ") || l == c)).map(_.drop(4).trim)
    val rounds = header("142", "XXR").flatMap(_.toIntOption)
    val initialColor =
      if header("152").contains("B") || header("XXC").exists(_.split("\\s+").contains("black1")) then Color.Black else Color.White
    val parsed = lines.filter(_.startsWith("001")).map(parsePlayer)
    parsed.collectFirst { case Left(e) => e } match
      case Some(e) => Left(e)
      case None =>
        val players = parsed.collect { case Right(p) => p }
        val absent = lines.filter(_.startsWith("240")).flatMap { l =>
          for
            res   <- Result.fromCode(l.lift(4).getOrElse(' '))
            round <- l.slice(6, 9).trim.toIntOption
          yield round -> l.drop(10).trim.split("\\s+").toSeq.flatMap(_.toIntOption).map(_ -> res)
        }.groupMapReduce(_._1)(_._2)(_ ++ _)
        Right(Tournament(header("012").getOrElse(""), rounds.getOrElse(players.map(_.games.length).maxOption.getOrElse(0)),
          initialColor, players, absent, header("022").getOrElse(""), header("032").getOrElse(""),
          header("042").getOrElse(""), header("052").getOrElse("")))

  /** Eine Spielerzeile 001 lesen. */
  private def parsePlayer(line: String): Either[AppError, Player] =
    def col(from: Int, to: Int) = line.slice(from - 1, to).trim
    def fail(why: String) = Left(AppError("err0271.chess.pairing.input", s"$why: '${line.take(60)}'"))
    col(5, 8).toIntOption match
      case None => fail("start number")
      case Some(sno) =>
        val entries = line.drop(91).grouped(10).toVector.map(_.padTo(8, ' '))
        val games = entries.map { e =>
          val oppStr = e.take(4)
          val opp = if oppStr.trim.isEmpty then Some(0) else oppStr.trim.toIntOption
          val color = e(5) match
            case 'w' => Some(Color.White)
            case 'b' => Some(Color.Black)
            case '-' | ' ' => Some(Color.NoColor)
            case _ => None
          for o <- opp; c <- color; r <- Result.fromCode(e(7)) yield Game(o, c, Some(r))
        }
        if games.exists(_.isEmpty) then fail("round entry")
        else Right(Player(sno, col(15, 47), col(49, 52).toIntOption.getOrElse(0), col(54, 56), col(58, 68),
          col(10, 10), col(11, 13), col(70, 79), games.flatten))

  /**
   * Übernimmt die Paarungen der Engine als nächste Runde (Ergebnisse offen, Freilos durch die Paarung sofort mit
   * Ergebnis „U“). Abwesende Spieler (240) erhalten ihr Freilos-Ergebnis.
   *
   * @param t        Turnier, alle bisherigen Runden mit Ergebnis
   * @param pairings Paarungen aus [[BbpPairingsOutput.parse]]
   * @return Turnier mit einer Runde mehr
   */
  def withPairings(t: Tournament, pairings: Seq[BbpPairingsOutput.Pairing]): Tournament =
    val round = t.playedRounds + 1
    val games: Map[Int, Game] = pairings.flatMap { p =>
      if p.isBye then Seq(p.white -> Game(0, Color.NoColor, Some(Result.PairingBye)))
      else Seq(p.white -> Game(p.black, Color.White, None), p.black -> Game(p.white, Color.Black, None))
    }.toMap ++ t.absent.getOrElse(round, Nil).map((sno, res) => sno -> Game(0, Color.NoColor, Some(res)))
    t.copy(players = t.players.map { p =>
      p.copy(games = p.games :+ games.getOrElse(p.startNo, Game(0, Color.NoColor, Some(Result.ZeroBye))))
    })

  /**
   * Setzt das Ergebnis einer Partie für beide Spieler.
   *
   * @param t      Turnier
   * @param round  Runde (1 …)
   * @param white  Startnummer des Spielers mit Weiß
   * @param result Ergebnis aus Sicht von Weiß (Win, Draw, Loss, ForfeitWin, ForfeitLoss)
   * @return Turnier mit Ergebnis; unverändert, wenn es die Partie nicht gibt
   */
  def withResult(t: Tournament, round: Int, white: Int, result: Result): Tournament =
    val black = t.player(white).flatMap(_.games.lift(round - 1)).filter(_.color == Color.White).map(_.opponent)
    black match
      case None => t
      case Some(b) =>
        val forfeit = result == Result.ForfeitWin || result == Result.ForfeitLoss
        val other = result match
          case Result.Win         => Result.Loss
          case Result.Loss        => Result.Win
          case Result.ForfeitWin  => Result.ForfeitLoss
          case Result.ForfeitLoss => Result.ForfeitWin
          case r                  => r
        // kampflos: keine gespielte Partie, also ohne Farbe (Gegner bleibt eingetragen)
        def set(p: Player, res: Result) = p.copy(games = p.games.updated(round - 1,
          p.games(round - 1).copy(color = if forfeit then Color.NoColor else p.games(round - 1).color, result = Some(res))))
        t.copy(players = t.players.map { p =>
          if p.startNo == white then set(p, result) else if p.startNo == b then set(p, other) else p
        })
