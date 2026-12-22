package addon

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import shared.basic.AppError
import shared.format.Trf
import shared.format.Trf.{ Player, Result, Tournament }
import shared.format.BbpPairingsOutput.Pairing
import services.BbpPairings

/**
 * Konsole: Tests der Paarungs-Engine bbpPairings (WebAssembly im Web Worker, services.BbpPairings) mit TRF aus
 * shared.format.Trf.
 *
 *   test --group chess --number 1             Runde 2 eines Turniers mit 8 Spielern paaren
 *   test --group chess --number 2 --param 100 Zufallsturnier der Engine (Spieler, 9 Runden) erzeugen und prüfen
 *   test --group chess --number 3             ungültige Eingabe (Punkte passen nicht): Fehlermeldung err0271
 *   test --group chess --number 4 --param 30  Turnier mit Trf simulieren (Spieler, 7 Runden, Remis, Halbpunkt-
 *                                             Freilos, kampflos) und am Ende mit dem Checker prüfen
 *   test --group chess --number 5 --param 60  Zufallsturnier der Engine mit Trf einlesen, neu schreiben und prüfen
 *
 * Kein geladenes Turnier nötig.
 */
object TestChess:

  /**
   * Führt einen Test aus.
   *
   * @param group  Testgruppe (chess)
   * @param number Testnummer
   * @param param  Parameter des Tests
   */
  def exec(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val done = Right(s"FINISHED: ${group}-Test:${number} param:${param}")
    number match
      case 1 => pairSample(Trf.write(afterRound1)).map(_ => done)
      case 2 => randomTourney(param.toIntOption.getOrElse(100)).map(_ => done)
      case 3 => pairSample(wrongPoints(Trf.write(afterRound1))).map(_ => done)
      case 4 => simulate(param.toIntOption.getOrElse(30), 7).map(_ => done)
      case 5 => roundTrip(param.toIntOption.getOrElse(60)).map(_ => done)
      case _ =>
        addOutput(s"FAILED: ${group}-Test:${number} param:${param} unknown test number")
        Future(Left(AppError("unknown test number")))

  /** Turnier mit 8 Spielern nach Runde 1 (1-5 1:0, 6-2 0:1, 3-7 remis, 8-4 1:0), 5 Runden. */
  private def afterRound1: Tournament =
    val names = Seq("Alpha, Anna", "Bravo, Ben", "Charlie, Clara", "Delta, David", "Echo, Emma", "Foxtrot, Finn", "Golf, Greta", "Hotel, Hanna")
    val start = Tournament("Konsole", rounds = 5, players = names.zipWithIndex.map((n, i) => Player(i + 1, n, 2200 - i * 50)))
    val paired = Trf.withPairings(start, Seq(Pairing(1, 5), Pairing(6, 2), Pairing(3, 7), Pairing(8, 4)))
    Seq((1, Result.Win), (6, Result.Loss), (3, Result.Draw), (8, Result.Win)).foldLeft(paired)((t, r) => Trf.withResult(t, 1, r._1, r._2))

  /** Setzt die Punkte (Spalten 81–84) von Startnummer 1 auf 2.0: passen nicht mehr zu den Ergebnissen. */
  private def wrongPoints(trf: String): String =
    trf.split("\n").map(l => if l.startsWith("001    1 ") then l.take(80) + " 2.0" + l.drop(84) else l).mkString("", "\n", "\n")

  /** Paart die Beispiel-Runde und gibt Paarungen oder Fehler aus. */
  private def pairSample(trf: String): Future[Unit] =
    val t0 = js.Date.now()
    BbpPairings.pair(trf).map {
      case Right(pairs) => addOutput(s"pairings: ${pairs.map(p => s"${p.white}-${p.black}").mkString(" ")} (${(js.Date.now() - t0).toInt} ms)")
      case Left(err)    => addOutput(s"error: ${err.msgCode} ${err.in1} ${err.in2}".trim)
    }

  /** Ergebnis des Checkers als Ausgabezeile. */
  private def checkLine(chk: Either[AppError, Seq[String]]): String =
    chk.fold(e => s"check error: ${e.msgCode} ${e.in1} ${e.in2}", log =>
      val (rounds, other) = log.filter(_.trim.nonEmpty).partition(_.contains("Round #"))
      s"check ok: ${rounds.length} rounds" + other.map(" | " + _).mkString)

  /** Gibt das Ergebnis des Checkers aus. */
  private def report(chk: Either[AppError, Seq[String]]): Unit = addOutput(checkLine(chk))

  /** Erzeugt ein Zufallsturnier (jede Runde von der Engine gepaart) und prüft es mit dem Checker. */
  private def randomTourney(players: Int): Future[Unit] =
    val cfg = s"PlayersNumber=$players\nRoundsNumber=9\nDrawPercentage=30\n"
    for
      gen <- BbpPairings.run(Seq("--dutch", "-g", "/cfg.txt", "-o", "/gen.trf", "-s", "42"), cfg = Some(cfg), files = Seq("/gen.trf"))
      chk <- gen.files.get("/gen.trf").map(BbpPairings.check).getOrElse(Future.successful(Left(AppError("no output"))))
    yield
      addOutput(s"generated: $players players, 9 rounds, exit ${gen.code}, ${gen.ms.toInt} ms")
      report(chk)

  /**
   * Simuliert ein Turnier: je Runde TRF schreiben, von der Engine paaren lassen, Paarungen übernehmen und Ergebnisse
   * setzen (feste Pseudozufallsfolge: Stärkere gewinnen eher, etwa ein Drittel Remis, ab und zu kampflos; in Runde 3
   * nimmt ein Spieler ein Halbpunkt-Freilos). Am Ende prüft der Checker alle Runden.
   *
   * @param players Anzahl Spieler
   * @param rounds  Anzahl Runden
   */
  private def simulate(players: Int, rounds: Int): Future[Unit] =
    var seed = 12345L
    def rnd(): Double = { seed = (seed * 6364136223846793005L + 1442695040888963407L); ((seed >>> 33) % 1000).toDouble / 1000 }
    val start = Tournament("Simulation", rounds,
      players = (1 to players).map(i => Player(i, f"Spieler $i%03d, Test", 2400 - i * 10)),
      absent = Map(3 -> Seq(players -> Result.HalfBye)))
    val t0 = js.Date.now()
    def round(t: Tournament, r: Int): Future[Either[AppError, Tournament]] =
      if r > rounds then Future.successful(Right(t))
      else BbpPairings.pair(Trf.write(t)).flatMap {
        case Left(err) => Future.successful(Left(err))
        case Right(pairs) =>
          val paired = Trf.withPairings(t, pairs)
          val played = pairs.filterNot(_.isBye).foldLeft(paired) { (acc, p) =>
            val x = rnd()
            val res =
              if x < 0.03 then Result.ForfeitWin
              else if x < 0.33 then Result.Draw
              else if (x < 0.66) == (p.white < p.black) then Result.Win else Result.Loss
            Trf.withResult(acc, r, p.white, res)
          }
          round(played, r + 1)
      }
    round(start, 1).flatMap {
      case Left(err) =>
        addOutput(s"simulate error: ${err.msgCode} ${err.in1} ${err.in2}")
        Future.successful(())
      case Right(t) =>
        val top = t.players.sortBy(p => (-p.points, p.startNo)).take(3).map(p => s"${p.startNo}:${p.points}").mkString(" ")
        val line = s"simulated: $players players, $rounds rounds, ${(js.Date.now() - t0).toInt} ms, top $top"
        // beide Zeilen zusammen ausgeben: die Konsole öffnet sich nach dem Kommando neu
        BbpPairings.check(Trf.write(t)).map(chk => { addOutput(line); addOutput(checkLine(chk)) })
    }

  /**
   * Rückweg: Zufallsturnier der Engine mit Trf einlesen und neu schreiben; Spieler, Punkte und Partien müssen gleich
   * bleiben und der Checker muss das neu geschriebene Turnier annehmen.
   *
   * @param players Anzahl Spieler
   */
  private def roundTrip(players: Int): Future[Unit] =
    val cfg = s"PlayersNumber=$players\nRoundsNumber=9\nDrawPercentage=30\nForfeitRate=20\n"
    BbpPairings.run(Seq("--dutch", "-g", "/cfg.txt", "-o", "/gen.trf", "-s", "7"), cfg = Some(cfg), files = Seq("/gen.trf")).flatMap { gen =>
      gen.files.get("/gen.trf").map(Trf.parse) match
        case Some(Right(t)) =>
          val again = Trf.parse(Trf.write(t))
          val line = s"roundtrip: ${t.players.length} players, ${t.playedRounds} rounds, " +
            s"equal ${again == Right(t)}, points ${t.players.map(_.points).sum}"
          BbpPairings.check(Trf.write(t)).map(chk => { addOutput(line); addOutput(checkLine(chk)) })
        case other =>
          addOutput(s"roundtrip error: exit ${gen.code} $other")
          Future.successful(())
    }
