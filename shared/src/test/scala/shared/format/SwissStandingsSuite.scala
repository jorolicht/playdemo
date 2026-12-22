package shared.format

import shared.model.*
import shared.sport.Sports

/**
 * Tests für die Tabelle im Schweizer System ([[SwissStandings]]): Punkte mit Remis, Buchholz, Buchholz −1,
 * Sonneborn-Berger, direkter Vergleich, Reihenfolge nach den Kriterien des Wertungssystems, Anzeige.
 */
class SwissStandingsSuite extends munit.FunSuite:

  private def sno(i: Int) = SNO.single(PlayerId(i))

  /** Spielphase mit n Spielern (Wertung 2000, 1900 …, Startnummer = i) und Partien (Runde, A, B, Halbpunkte A:B). */
  private def stage(n: Int, games: Seq[(Int, Int, Int, (Int, Int))]): Stage =
    val pants = (1 to n).map(i => Pant(sno(i), s"Spieler $i", rating = 2100 - i * 100))
    val s = Stage(StageId(1), CompId(1), "Open", StageConfig.SW, StageStatus.EIN, false, 0, 2,
                  StageData.SwissStage(SwissSys(1L, "Open", 1, 2)))
    s.data = SwissSys.draw(s, CompTyp.SINGLE, StageConfig.SW, pants, DrawOption.SwUpperLower)
    games.zipWithIndex.foreach { case ((r, a, b, sets), i) =>
      val status = if sets._1 == sets._2 then MEntry.MS_DRAW else MEntry.MS_FIN
      s.matches += MEntrySw.init(CompId(1), CompTyp.SINGLE, StageId(1), StageFormat.SW, sno(a), sno(b), i + 1, r, i + 1,
                                 status, sets, -102)
    }
    s

  /** 6 Spieler, 3 Runden (Halbpunkte): Punkte 1: 2½, 2: 1½, 3: 1, 4: 0, 5: 1½, 6: 2½. */
  private val sixPlayers = stage(6, Seq(
    (1, 1, 4, (2, 0)), (1, 5, 2, (1, 1)), (1, 3, 6, (0, 2)),
    (2, 6, 1, (1, 1)), (2, 2, 3, (2, 0)), (2, 4, 5, (0, 2)),
    (3, 1, 2, (2, 0)), (3, 5, 6, (0, 2)), (3, 3, 4, (2, 0))))

  private val ch = Sports.get("ch_001")

  test("Punkte, Buchholz, Buchholz −1, Sonneborn-Berger, Siege, Partien mit Schwarz") {
    val rows = SwissStandings.compute(sixPlayers, ch).map(r => r.sno -> r).toMap
    val r6 = rows(sno(6))
    assertEquals((r6.points, r6.buchholz, r6.buchholzCut1, r6.sonnebornBerger, r6.wins, r6.draws, r6.black), (5, 10, 8, 15, 2, 1, 2))
    val r1 = rows(sno(1))
    assertEquals((r1.points, r1.buchholz, r1.buchholzCut1, r1.sonnebornBerger, r1.black), (5, 8, 8, 11, 1))
    assertEquals(rows(sno(4)).points, 0)
  }

  test("Reihenfolge Schach: Punkte, Bh −1, Bh, SB …") {
    assertEquals(ch.standings.swiss.take(3), Seq("points", "buchholzCut1", "buchholz"))
    // 1 und 6 gleich in Punkten und Bh −1, 6 vorn nach Buchholz; 2 vor 5 nach Buchholz
    assertEquals(SwissStandings.compute(sixPlayers, ch).map(_.startNo), Seq(6, 1, 2, 5, 3, 4))
  }

  test("direkter Vergleich nur bei vollständigem Vergleich der Gleichstehenden") {
    // 2 schlägt 1, beide 1 Punkt; 3 hat 2, 4 keinen
    val st  = stage(4, Seq((1, 1, 2, (0, 2)), (1, 3, 4, (2, 0)), (2, 1, 4, (2, 0)), (2, 2, 3, (0, 2))))
    val cfg = ch.copy(standings = ch.standings.copy(swiss = Seq("points", "headToHead", "rating")))
    assertEquals(SwissStandings.compute(st, cfg).map(_.startNo), Seq(3, 2, 1, 4))
    // Gleichstehende ohne Partie untereinander: der direkte Vergleich trennt nicht, es entscheidet die Wertung
    val st2 = stage(4, Seq((1, 1, 3, (0, 2)), (1, 4, 2, (2, 0))))
    assertEquals(SwissStandings.compute(st2, cfg).map(_.startNo), Seq(3, 4, 1, 2))
  }

  test("ohne Kriterien im Wertungssystem: Punkte, Buchholz, Satzdifferenz, Wertung (wie bisher)") {
    val tt = Sports.get("tt_003")
    assert(tt.standings.swiss.isEmpty)
    // 4 Spieler, 2 Runden: 1 und 3 gewinnen beide (1 mit besserer Satzdifferenz), 2 und 4 verlieren beide
    // (gleiche Buchholz, 4 mit besserer Satzdifferenz -4 gegen -5)
    val st = stage(4, Seq((1, 1, 2, (3, 0)), (1, 3, 4, (3, 2)), (2, 1, 4, (3, 0)), (2, 3, 2, (3, 1))))
    val rows = SwissStandings.compute(st, tt)
    assertEquals(rows.map(_.startNo), Seq(1, 3, 4, 2))
    assertEquals(rows.map(r => SwissStandings.scoreText(r.points, tt)), Seq("2", "2", "0", "0"))
    assertEquals(SwissStandings.scoreText(rows.last.buchholz, tt), "4")   // Buchholz in Siegen: Gegner 1 und 3 mit je 2
  }

  test("Anzeige: Schach mit ½, Sonneborn-Berger in Vierteln") {
    assertEquals(SwissStandings.scoreText(5, ch), "2½")
    assertEquals(SwissStandings.scoreText(10, ch), "5")
    assertEquals(SwissStandings.sbText(15, ch), "3.75")   // 1 + 1.25 + 1.5
    assertEquals(SwissStandings.sbText(11, ch), "2.75")
    assertEquals(SwissStandings.sbText(8, ch), "2")
  }

  test("Gruppe (Jeder gegen Jeden, Schach): Gleichstand nach Punkten, Sonneborn-Berger entscheidet") {
    assertEquals(ch.standings.tieBreakers, Seq("points", "sonnebornBerger", "headToHead", "wins"))
    val g = Group(1, 4, 2, "A", 3)
    g.pants = Array.tabulate(4)(i => Pant(sno(i + 1), s"Spieler ${i + 1}"))
    def play(a: Int, b: Int, sets: (Int, Int)): Unit =
      val win = Integer.signum(sets._1 - sets._2) match { case 1 => (1, 0); case -1 => (0, 1); case _ => (0, 0) }
      val e = GroupEntry(true, win, sets, (0, 0), Array[String]())
      g.results(a - 1)(b - 1) = e
      g.results(b - 1)(a - 1) = e.invert
    play(1, 2, (2, 0)); play(1, 3, (1, 1)); play(1, 4, (2, 0))   // 1: 2½
    play(2, 3, (1, 1)); play(2, 4, (2, 0))                       // 2: 1½, SB 1·1½ + 2·½ = 2½
    play(3, 4, (1, 1))                                           // 3: 1½, SB 1·2½ + 1·1½ + 1·½ = 4½; 4: ½
    Sports.using("ch_001")(g.calc())
    assertEquals(g.pants.map(_.place._1).toSeq, Seq(1, 3, 2, 4))
  }
