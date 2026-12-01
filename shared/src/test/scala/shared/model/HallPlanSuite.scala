package shared.model

import shared.basic.Pickle.*

/**
 * Tests für den Hallenplan ([[HallPlan]]): Raster, nächste freie Nummer, Setzen/Verschieben, Umbenennen/Löschen und
 * Speicherung im ACI (ältere ACI ohne Hallenplan lesbar).
 */
class HallPlanSuite extends munit.FunSuite:

  test("Raster: zeilenweise nummeriert, Mitte der Zellen") {
    val t = HallPlan.gridTables(2, 3)
    assertEquals(t.map(_.no), Seq("1", "2", "3", "4", "5", "6"))
    assertEquals(t.head, HallTable("1", 1.0 / 6, 0.25))
    assertEquals(t(5), HallTable("6", 5.0 / 6, 0.75))
    assertEquals(HallPlan.gridTables(0, 50).size, 20)   // auf 1..20 begrenzt
  }

  test("Nächste freie Nummer füllt Lücken") {
    assertEquals(HallPlan().nextNo, "1")
    assertEquals(HallPlan(Seq(HallTable("1", 0, 0), HallTable("3", 0, 0), HallTable("A", 0, 0))).nextNo, "2")
  }

  test("Setzen fügt hinzu bzw. verschiebt, Position auf 0..1 begrenzt") {
    val p = HallPlan().place("1", 0.2, 0.3).place("2", 1.4, -0.1)
    assertEquals(p.tables, Seq(HallTable("1", 0.2, 0.3), HallTable("2", 1.0, 0.0)))
    assertEquals(p.place("1", 0.5, 0.5).tables.head, HallTable("1", 0.5, 0.5))
    assertEquals(p.place("1", 0.5, 0.5).tables.size, 2)
  }

  test("Umbenennen, doppelte Nummer abgelehnt, leere Nummer löscht") {
    val p = HallPlan(Seq(HallTable("1", 0.1, 0.1), HallTable("2", 0.2, 0.2)))
    assertEquals(p.rename("1", " 7 ").map(_.tables.map(_.no)), Right(Seq("7", "2")))
    assertEquals(p.rename("1", "2"), Left("duplicate"))
    assertEquals(p.rename("1", "").map(_.tables.map(_.no)), Right(Seq("2")))
  }

  test("Seitenverhältnis ohne Bild: Raster bzw. Standard") {
    assertEquals(HallPlan().blankAspect, 0.6)
    assertEquals(HallPlan(grid = Some(HallGrid(2, 4))).blankAspect, 0.375)
    assertEquals(HallPlan(grid = Some(HallGrid(10, 1))).blankAspect, 1.5)
  }

  test("ACI mit Hallenplan: hin und zurück; älteres ACI ohne Feld bleibt lesbar") {
    val aci = ACI(hallPlan = Some(HallPlan(Seq(HallTable("12", 0.42, 0.18)), Some(HallGrid(3, 4)))))
    assertEquals(read[ACI](write(aci)), aci)
    assertEquals(read[ACI]("""{"homepageInfo":"x"}""").hallPlan, None)
    assertEquals(read[ACI]("""{"hallPlan":{"tables":[],"imageUrl":"https://h/p.jpg"}}""").hallPlan.map(_.imageUrl), Some("https://h/p.jpg"))
  }
