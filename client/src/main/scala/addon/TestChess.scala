package addon

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import shared.basic.AppError
import services.BbpPairings

/**
 * Konsole: Tests der Paarungs-Engine bbpPairings (WebAssembly im Web Worker, services.BbpPairings).
 *
 *   test --group chess --number 1             Runde 2 eines Turniers mit 8 Spielern paaren
 *   test --group chess --number 2 --param 100 Zufallsturnier (Spieler, 9 Runden) erzeugen und prüfen
 *   test --group chess --number 3             ungültige Eingabe (Punkte passen nicht): Fehlermeldung err0271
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
    number match
      case 1 => pairSample(group, number, sampleTrf(1.0))
      case 2 => randomTourney(group, number, param.toIntOption.getOrElse(100))
      case 3 => pairSample(group, number, sampleTrf(2.0))
      case _ =>
        addOutput(s"FAILED: ${group}-Test:${number} param:${param} unknown test number")
        Future(Left(AppError("unknown test number")))

  /**
   * Spielerzeile (001) im festen Spaltenformat von TRF; Runden ab Spalte 92, je 10 Zeichen.
   *
   * @param sno    Startnummer
   * @param name   Name
   * @param rating Wertungszahl
   * @param points Punkte
   * @param round1 Runde 1 als (Gegner, Farbe w/b, Ergebnis 1/0/=)
   */
  private def playerLine(sno: Int, name: String, rating: Int, points: Double, round1: (Int, Char, Char)): String =
    val head = Array.fill(91)(' ')
    def put(col: Int, s: String) = s.zipWithIndex.foreach((c, i) => head(col - 1 + i) = c)
    put(1, "001"); put(5, f"$sno%4d"); put(15, name.padTo(33, ' ').take(33)); put(49, f"$rating%4d")
    put(81, f"$points%4.1f".replace(',', '.')); put(86, f"$sno%4d")
    head.mkString + f"${round1._1}%4d ${round1._2} ${round1._3}"

  /**
   * Turnier mit 8 Spielern nach Runde 1 (1-5 1:0, 6-2 0:1, 3-7 remis, 8-4 1:0), 5 Runden.
   *
   * @param pointsPlayer1 Punkte von Startnummer 1 (1.0 richtig, sonst ungültig)
   */
  private def sampleTrf(pointsPlayer1: Double): String =
    Seq("012 Konsole", "XXR 5",
      playerLine(1, "Alpha, Anna", 2200, pointsPlayer1, (5, 'w', '1')),
      playerLine(2, "Bravo, Ben", 2150, 1.0, (6, 'w', '1')),
      playerLine(3, "Charlie, Clara", 2100, 0.5, (7, 'w', '=')),
      playerLine(4, "Delta, David", 2050, 0.0, (8, 'w', '0')),
      playerLine(5, "Echo, Emma", 2000, 0.0, (1, 'b', '0')),
      playerLine(6, "Foxtrot, Finn", 1950, 0.0, (2, 'b', '0')),
      playerLine(7, "Golf, Greta", 1900, 0.5, (3, 'b', '=')),
      playerLine(8, "Hotel, Hanna", 1850, 1.0, (4, 'b', '1'))).mkString("", "\n", "\n")

  /** Paart die Beispiel-Runde und gibt Paarungen oder Fehler aus. */
  private def pairSample(group: String, number: Int, trf: String): Future[Either[AppError, String]] =
    val t0 = scala.scalajs.js.Date.now()
    BbpPairings.pair(trf).map {
      case Right(pairs) =>
        addOutput(s"pairings: ${pairs.map(p => s"${p.white}-${p.black}").mkString(" ")} (${(scala.scalajs.js.Date.now() - t0).toInt} ms)")
        Right(s"FINISHED: ${group}-Test:${number}")
      case Left(err) =>
        addOutput(s"error: ${err.msgCode} ${err.in1} ${err.in2}".trim)
        Right(s"FINISHED: ${group}-Test:${number}")
    }

  /** Erzeugt ein Zufallsturnier (jede Runde von der Engine gepaart) und prüft es mit dem Checker. */
  private def randomTourney(group: String, number: Int, players: Int): Future[Either[AppError, String]] =
    val cfg = s"PlayersNumber=$players\nRoundsNumber=9\nDrawPercentage=30\n"
    for
      gen <- BbpPairings.run(Seq("--dutch", "-g", "/cfg.txt", "-o", "/gen.trf", "-s", "42"), cfg = Some(cfg), files = Seq("/gen.trf"))
      chk <- gen.files.get("/gen.trf").map(BbpPairings.check).getOrElse(Future.successful(Left(AppError("no output"))))
    yield
      addOutput(s"generated: $players players, 9 rounds, exit ${gen.code}, ${gen.ms.toInt} ms")
      addOutput(chk.fold(e => s"check error: ${e.msgCode} ${e.in1} ${e.in2}", log => s"check ok: ${log.length} rounds"))
      Right(s"FINISHED: ${group}-Test:${number} param:$players")
