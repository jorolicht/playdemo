package shared.format

import Trf.*
import BbpPairingsOutput.Pairing

/**
 * Tests für [[Trf]]: Spaltenformat der Spielerzeile, Kopfzeilen, Punkte, Rückweg parse(write(t)), Übernahme von
 * Paarungen und Ergebnissen. Die Prüfung gegen die Engine selbst läuft im Browser (Konsole test --group chess 4/5,
 * chess_pairing.spec.ts).
 */
class TrfSuite extends munit.FunSuite:

  /** Turnier mit 8 Spielern nach Runde 1: 1-5 1:0, 6-2 0:1, 3-7 remis, 8-4 1:0. */
  private val afterRound1: Tournament =
    val names = Seq("Alpha, Anna", "Bravo, Ben", "Charlie, Clara", "Delta, David", "Echo, Emma", "Foxtrot, Finn", "Golf, Greta", "Hotel, Hanna")
    val start = Tournament("Probeturnier", rounds = 5, players = names.zipWithIndex.map((n, i) => Player(i + 1, n, 2200 - i * 50)))
    val paired = withPairings(start, Seq(Pairing(1, 5), Pairing(6, 2), Pairing(3, 7), Pairing(8, 4)))
    Seq((1, Result.Win), (6, Result.Loss), (3, Result.Draw), (8, Result.Win)).foldLeft(paired)((t, r) => withResult(t, 1, r._1, r._2))

  test("Spielerzeile: Spalten nach TRF") {
    val line = playerLine(afterRound1.player(1).get.copy(sex = "w", title = "WFM", fed = "GER", fideId = "1234567", birth = "1990/01/02"), 2)
    assertEquals(line.slice(0, 3), "001")
    assertEquals(line.slice(4, 8), "   1")
    assertEquals(line.slice(9, 13), "wWFM")
    assertEquals(line.slice(14, 47).trim, "Alpha, Anna")
    assertEquals(line.slice(48, 52), "2200")
    assertEquals(line.slice(53, 56), "GER")
    assertEquals(line.slice(57, 68), "    1234567")
    assertEquals(line.slice(69, 79), "1990/01/02")
    assertEquals(line.slice(80, 84), " 1.0")
    assertEquals(line.slice(85, 89), "   2")
    assertEquals(line.drop(91), "   5 w 1")
  }

  test("Kopfzeilen nach TRF-2026, Ränge nach Punkten") {
    val text = write(afterRound1.copy(initialColor = Color.Black))
    val lines = text.split("\n").toSeq
    assertEquals(lines.take(1), Seq("012 Probeturnier"))
    assert(lines.contains("062 8"))
    assert(lines.contains("142 5"))
    assert(lines.contains("152 B"))
    assert(lines.contains("192 FIDE_DUTCH_2025"))
    // Ränge: 1, 2, 8 mit 1 Punkt (nach Startnummer), dann 3, 7 mit ½
    val rank = lines.filter(_.startsWith("001")).map(l => l.slice(4, 8).trim.toInt -> l.slice(85, 89).trim.toInt).toMap
    assertEquals(Seq(1, 2, 8, 3, 7).map(rank), Seq(1, 2, 3, 4, 5))
  }

  test("Punkte und Ergebnisse beider Seiten") {
    val p = afterRound1.players.map(p => p.startNo -> p.points).toMap
    assertEquals(Seq(1, 2, 3, 4, 5, 6, 7, 8).map(p), Seq(1.0, 1.0, 0.5, 0.0, 0.0, 0.0, 0.5, 1.0))
    assertEquals(afterRound1.player(5).get.games, Vector(Game(1, Color.Black, Some(Result.Loss))))
    assertEquals(afterRound1.player(2).get.games, Vector(Game(6, Color.Black, Some(Result.Win))))
  }

  test("Rückweg: parse(write(t)) == t") {
    val t = afterRound1.copy(city = "Musterstadt", fed = "GER", startDate = "2027/01/09", endDate = "2027/01/10",
      absent = Map(2 -> Seq(4 -> Result.HalfBye, 6 -> Result.ZeroBye)))
    assertEquals(parse(write(t)), Right(t))
  }

  test("Lesen: Zeilenende CR und alte Kopfzeilen XXR/XXC") {
    val text = write(afterRound1).replace("142 5", "XXR 5").replace("152 W", "XXC black1").replace("\n", "\r")
    val t = parse(text).toOption.get
    assertEquals((t.rounds, t.initialColor, t.players.length), (5, Color.Black, 8))
  }

  test("Offene Runde wird nicht geschrieben, Freilos und Abwesende sofort mit Ergebnis") {
    // Nachzügler 9: in Runde 1 abwesend ohne Punkte
    val late = Player(9, "India, Ida", games = Vector(Game(0, Color.NoColor, Some(Result.ZeroBye))))
    val t = afterRound1.copy(players = afterRound1.players :+ late, absent = Map(2 -> Seq(4 -> Result.HalfBye)))
    val r2 = withPairings(t, Seq(Pairing(8, 1), Pairing(7, 2), Pairing(5, 3), Pairing(9, 0)))
    assertEquals(r2.playedRounds, 2)
    assertEquals(r2.player(9).get.games.last, Game(0, Color.NoColor, Some(Result.PairingBye)))
    assertEquals(r2.player(4).get.games.last, Game(0, Color.NoColor, Some(Result.HalfBye)))
    assertEquals(r2.player(8).get.games.last, Game(1, Color.White, None))
    val lines = write(r2).split("\n")
    assert(lines.exists(_.startsWith("240 H   2    4")), lines.mkString("\n"))
    assertEquals(lines.find(_.startsWith("001    8")).get.drop(91), "   4 w 1")       // Runde 2 offen
    assertEquals(lines.find(_.startsWith("001    9")).get.drop(91), "0000 - Z  0000 - U")
  }

  test("Kampflos: ohne Farbe, Punkte für den Anwesenden") {
    val r2 = withPairings(afterRound1, Seq(Pairing(8, 1), Pairing(7, 2), Pairing(5, 3), Pairing(6, 4)))
    val t = withResult(r2, 2, 8, Result.ForfeitLoss)
    assertEquals(t.player(8).get.games(1), Game(1, Color.NoColor, Some(Result.ForfeitLoss)))
    assertEquals(t.player(1).get.games(1), Game(8, Color.NoColor, Some(Result.ForfeitWin)))
    assertEquals(t.player(1).get.points, 2.0)
    val line = playerLine(t.player(1).get, 1)
    assertEquals(line.drop(91), "   5 w 1     8 - +")
    assertEquals(line.slice(101, 109), "   8 - +")                                          // Runde 2 ab Spalte 102
  }
