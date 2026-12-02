package shared.format

import shared.model.*
import shared.sport.Sports

/**
 * Tests für die festen Gruppenergebnisse [[HeadToHeadDemo]]: vollständige Gruppe, erwartete Plätze mit direktem
 * Vergleich (tt_003) und abweichende Plätze ohne ihn (tt_002), Satzeingabe.
 */
class HeadToHeadDemoSuite extends munit.FunSuite:

  /** Gruppe mit den Ergebnissen des Szenarios (Bälle je Satz 11:5 bzw. 5:11). */
  private def filled(n: Int): Group =
    val g = Group(1, n, HeadToHeadDemo.WinSets, "A", 3)
    g.pants = Array.tabulate(n)(i => Pant(SNO.single(PlayerId(i + 1)), s"Spieler ${i + 1}"))
    HeadToHeadDemo.games(n).get.foreach { gm =>
      val balls = (gm.setsA * 11 + gm.setsB * 5, gm.setsA * 5 + gm.setsB * 11)
      val e     = GroupEntry(true, if gm.setsA > gm.setsB then (1, 0) else (0, 1), (gm.setsA, gm.setsB), balls, Array[String]())
      g.results(gm.a - 1)(gm.b - 1) = e
      g.results(gm.b - 1)(gm.a - 1) = e.invert
    }
    g

  private def places(g: Group, key: String): Seq[Int] =
    Sports.using(key)(g.calc())
    g.pants.map(_.place._1).toSeq

  for n <- 3 to 5 do
    test(s"${n}er-Gruppe: jedes Paar genau einmal, ein Sieger je Spiel") {
      val games = HeadToHeadDemo.games(n).get
      val pairs = games.map(gm => Set(gm.a, gm.b))
      assertEquals(pairs.toSet.size, n * (n - 1) / 2)
      assertEquals(pairs.size, n * (n - 1) / 2)
      games.foreach(gm => assert(math.max(gm.setsA, gm.setsB) == HeadToHeadDemo.WinSets && math.min(gm.setsA, gm.setsB) < HeadToHeadDemo.WinSets))
    }

    test(s"${n}er-Gruppe: direkter Vergleich ergibt die erwarteten Plätze, ohne ihn andere") {
      assertEquals(places(filled(n), "tt_003"), HeadToHeadDemo.expectedPlaces(n).get)
      assertNotEquals(places(filled(n), "tt_002"), HeadToHeadDemo.expectedPlaces(n).get)
    }

  test("Andere Gruppengrößen: kein Szenario") {
    assertEquals(HeadToHeadDemo.games(6), None)
    assertEquals(HeadToHeadDemo.expectedPlaces(2), None)
  }

  test("Satzeingabe: Sätze des Siegers am Ende") {
    assertEquals(HeadToHeadDemo.setInput(3, 2), "-5·-5·5·5·5")
    assertEquals(HeadToHeadDemo.setInput(0, 3), "-5·-5·-5")
    assertEquals(HeadToHeadDemo.setInput(1, 3), "5·-5·-5·-5")
  }
