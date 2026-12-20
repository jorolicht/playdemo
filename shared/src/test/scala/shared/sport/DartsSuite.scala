package shared.sport

import shared.format.{ StageHelper, Walkover }

/**
 * Tests für das Wertungssystem Darts (`shared/sports/dt_001.json`): Laden, Bezeichnungen, Legs direkt unter dem Spiel
 * (direkte Eingabe des Stands), Varianten Best of 3 bis Best of 11, Schnelleingabe, kampflos und Aufgabe, Spielort
 * Board, Kategorie DT.
 */
class DartsSuite extends munit.FunSuite:

  private val dt = Sports.get("dt_001")

  test("Konfiguration ist eingebettet und als neueste Darts-Version bekannt") {
    assert(Sports.isKnown("dt_001"))
    assertEquals(Sports.keys("DT"), Seq("dt_001"))
    assertEquals(Sports.latestKey("DT"), "dt_001")
    assertEquals(Sports.DefaultId, "TT")
  }

  test("Sportart, Stufen und Formate je Sprache") {
    assertEquals(dt.sportName("de"), "Darts")
    assertEquals(dt.levelName("leg", "de"), Some(Name("Leg", "Legs", "L")))
    assertEquals(dt.matchLevel.id, "match")
    assertEquals(dt.levelBelowMatch(1).map(_.kind), Some(Level.Atomic))
    assertEquals(dt.levelBelowMatch(2), None)
    assertEquals(dt.formatName("single", "de"), Some("Einzel"))
    assertEquals(dt.formatName("double", "en"), Some("Doubles"))
  }

  test("Best of 5 als Standard, Varianten 2 bis 6 Gewinn-Legs") {
    assertEquals(dt.matchLevel.toWin, 3)
    assertEquals(dt.winVariants.map(_._1), Seq(2, 3, 4, 5, 6))
    assert(dt.matchLevel.isValid((3, 1)) && dt.matchLevel.isValid((0, 3)))
    assert(!dt.matchLevel.isValid((3, 3)) && !dt.matchLevel.isValid((2, 1)))
  }

  test("Direkte Eingabe nur bei atomarer Stufe unter dem Spiel") {
    Sports.using("dt_001") { assert(StageHelper.directScore) }
    Sports.using("sq_001") { assert(!StageHelper.directScore) }
    Sports.using("tt_003") { assert(!StageHelper.directScore) }
  }

  test("parseDirect: a:b und Schnelleingabe mit dem Wert des Verlierers") {
    Sports.using("dt_001") {
      assertEquals(StageHelper.parseDirect("3:1", 3), Some((3, 1)))
      assertEquals(StageHelper.parseDirect(" 2 : 3 ", 3), Some((2, 3)))
      assertEquals(StageHelper.parseDirect("1", 3), Some((3, 1)))
      assertEquals(StageHelper.parseDirect("0", 3), Some((3, 0)))
      assertEquals(StageHelper.parseDirect("-2", 3), Some((2, 3)))
      assertEquals(StageHelper.parseDirect("-0", 4), Some((0, 4)))
      assertEquals(StageHelper.parseDirect("3", 3), None)        // 4:3 ist kein Endstand bei 3 Gewinn-Legs
      assertEquals(StageHelper.parseDirect("2:1", 3), None)      // noch nicht entschieden
      assertEquals(StageHelper.parseDirect("4:1", 3), None)
      assertEquals(StageHelper.parseDirect("", 3), None)
      assertEquals(StageHelper.parseDirect("x:1", 3), None)
    }
  }

  test("parsePartial: Zwischenstand bei Aufgabe") {
    assertEquals(StageHelper.parsePartial("", 3), Some((0, 0)))
    assertEquals(StageHelper.parsePartial("1:2", 3), Some((1, 2)))
    assertEquals(StageHelper.parsePartial("3:1", 3), None)
    assertEquals(StageHelper.parsePartial("1", 3), None)
  }

  test("Kampflos und Aufgabe ohne Einzelergebnisse") {
    Sports.using("dt_001") {
      assertEquals(Walkover.walkoverResult(loserA = true, 3), ((0, 3), ""))
      assertEquals(Walkover.walkoverResult(loserA = false, 4), ((4, 0), ""))
    }
    Sports.using("sq_001") {
      assertEquals(Walkover.walkoverResult(loserA = true, 2), ((0, 2), "-0·-0"))
    }
    assertEquals(Walkover.retireDirect((1, 2), loserA = true, 3), Right((1, 3)))
    assertEquals(Walkover.retireDirect((2, 0), loserA = false, 3), Right((3, 0)))
    assertEquals(Walkover.retireDirect((3, 1), loserA = true, 3), Left("wo.decided"))
  }

  test("Tabelle nach Spiel- und Leg-Differenz, Spielort Board, keine Spielstärke") {
    assertEquals(dt.standings.tieBreakers, Seq("diff:match", "headToHead", "diff:leg"))
    assertEquals(dt.depthBelowMatch("leg"), Some(1))
    assert(!dt.rating.available)
    assertEquals(dt.place("de"), Name("Board", "Boards"))
    assertEquals(dt.features.get("clicktt").map(_.available), Some(false))
  }

  test("Kategorie DT: Sportart, neue Wettbewerbe mit dt_001") {
    import shared.model.{ CompCategory, CompTyp, Feature, Tourney }
    assertEquals(CompCategory.DT.sportId, "DT")
    assertEquals(CompCategory.fromString("DT"), CompCategory.DT)
    assertEquals(Sports.sportIdOf("dt_001"), "DT")
    assert(!Feature.sportAllows(Feature.ClickTT, CompCategory.DT))
    val c = Tourney.default.addCompetition("Herren Einzel", CompTyp.SINGLE, CompCategory.DT, "", doSync = false).toOption.get
    assertEquals(c.scoring, "dt_001")
  }
