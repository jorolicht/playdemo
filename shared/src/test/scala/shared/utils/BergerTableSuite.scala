package shared.utils

import scala.collection.mutable.ArrayBuffer
import shared.model.*
import shared.format.{ Group, Groups }
import shared.sport.Sports

/**
 * Tests für die Berger-Tabelle ([[BergerTable]]) im Rundenturnier bei Schach: FIDE-Tabellen für 4, 6 und 8 Plätze,
 * jede Paarung genau einmal, ausgeglichene Farben, Freilos bei ungerader Zahl, Einsatz in `Groups.initGrMatches`.
 */
class BergerTableSuite extends munit.FunSuite:

  private def rounds(n: Int): Seq[Seq[(Int, Int)]] = BergerTable.generate(n).map(_.map(m => (m.home, m.away)))

  test("FIDE-Tabellen für 4, 6 und 8 Plätze") {
    assertEquals(rounds(4), Seq(Seq(1 -> 4, 2 -> 3), Seq(4 -> 3, 1 -> 2), Seq(2 -> 4, 3 -> 1)))
    assertEquals(rounds(6), Seq(
      Seq(1 -> 6, 2 -> 5, 3 -> 4), Seq(6 -> 4, 5 -> 3, 1 -> 2), Seq(2 -> 6, 3 -> 1, 4 -> 5),
      Seq(6 -> 5, 1 -> 4, 2 -> 3), Seq(3 -> 6, 4 -> 2, 5 -> 1)))
    assertEquals(rounds(8).take(2), Seq(Seq(1 -> 8, 2 -> 7, 3 -> 6, 4 -> 5), Seq(8 -> 5, 6 -> 4, 7 -> 3, 1 -> 2)))
  }

  test("3 bis 16 Plätze: jede Paarung einmal, je Runde höchstens ein Spiel, Farben ausgeglichen") {
    for n <- 3 to 16 do
      val rs = rounds(n)
      val even = n + n % 2
      assertEquals(rs.length, even - 1, s"n=$n Runden")
      rs.foreach { r =>
        val ps = r.flatMap(p => Seq(p._1, p._2))
        assertEquals(ps.distinct.length, ps.length, s"n=$n doppelt in einer Runde")
        assertEquals(r.length, n / 2, s"n=$n Spiele je Runde")
      }
      val pairs = rs.flatten.map(p => Set(p._1, p._2))
      assertEquals(pairs.distinct.length, pairs.length, s"n=$n Paarung wiederholt")
      assertEquals(pairs.length, n * (n - 1) / 2, s"n=$n Anzahl Paarungen")
      (1 to n).foreach { p =>
        val whites = rs.flatten.count(_._1 == p)
        val blacks = rs.flatten.count(_._2 == p)
        assert((whites - blacks).abs <= 2, s"n=$n Platz $p: $whites Weiß, $blacks Schwarz")
        if n % 2 == 0 then assert((whites - blacks).abs <= 1, s"n=$n Platz $p: $whites Weiß, $blacks Schwarz")
      }
  }

  test("Ungerade Zahl: je Runde hat genau ein Platz spielfrei, jeder einmal") {
    val rs = rounds(5)
    val free = rs.map(r => ((1 to 5).toSet -- r.flatMap(p => Seq(p._1, p._2))).toSeq)
    assert(free.forall(_.length == 1))
    assertEquals(free.flatten.sorted, (1 to 5))
  }

  test("Groups.initGrMatches: Schach nach Berger-Tabelle (A = Weiß), andere Sportarten unverändert") {
    val g = Group(1, 4, 1, "RR", 2)
    (1 to 4).foreach(i => g.pants(i - 1) = Pant(SNO.single(PlayerId(i)), s"Spieler $i"))
    def plan(scoring: String) = Sports.using(scoring) {
      Groups.initGrMatches(CompId(1), CompTyp.SINGLE, StageId(1), StageFormat.RR, 2, ArrayBuffer(g)).toOption.get
        .collect { case m: MEntryGr => (m.round, m.wgw) }
    }
    assertEquals(plan("ch_001"), Seq((1, 1 -> 4), (1, 2 -> 3), (2, 4 -> 3), (2, 1 -> 2), (3, 2 -> 4), (3, 3 -> 1)))
    val tt = plan(Sports.DefaultId)
    assertEquals(tt, GroupPlan.get(4).rounds.toSeq.zipWithIndex.flatMap((r, i) => r.toSeq.map(w => (i + 1, w))))
  }
