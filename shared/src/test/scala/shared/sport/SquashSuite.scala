package shared.sport

/**
 * Tests für das Wertungssystem Squash (`shared/sports/sq_001.json`): Laden, Bezeichnungen, Gültigkeit der Endstände
 * eines Satzes (bis 11, 2 Punkte Vorsprung, ohne Obergrenze), Schnelleingabe, Best of 5 mit Variante Best of 3,
 * Einzel und Doppel, Spielstärke ausgeblendet, Spielort Court, Kategorie SQ.
 */
class SquashSuite extends munit.FunSuite:

  private val sq = Sports.get("sq_001")

  test("Konfiguration ist eingebettet und als neueste Squash-Version bekannt") {
    assert(Sports.isKnown("sq_001"))
    assertEquals(Sports.keys("SQ"), Seq("sq_001"))
    assertEquals(Sports.latestKey("SQ"), "sq_001")
    assertEquals(Sports.keyOf(sq), "sq_001")
    assertEquals(Sports.DefaultId, "TT")                 // Tischtennis bleibt Standard
  }

  test("Sportart, Stufen und Formate je Sprache") {
    assertEquals(sq.sportName("de"), "Squash")
    assertEquals(Sports.sportName("SQ", "en"), Some("Squash"))
    assertEquals(sq.levelName("game", "de"), Some(Name("Satz", "Sätze", "S")))
    assertEquals(sq.levelName("game", "en").map(_.one), Some("Game"))
    assertEquals(sq.levelName("point", "de").map(_.plural), Some("Punkte"))
    assertEquals(sq.matchLevel.id, "match")
    assertEquals(sq.levelBelowMatch(1).map(_.id), Some("game"))
    assertEquals(sq.formatName("single", "de"), Some("Einzel"))
    assertEquals(sq.formatName("double", "de"), Some("Doppel"))   // gleiche Zählweise wie Einzel (bis 11)
    assertEquals(sq.formatName("mixed", "de"), None)
  }

  test("Satz bis 11 mit 2 Punkten Vorsprung, ohne Obergrenze") {
    val game = sq.level("game").get
    assert(game.isValid((11, 9)))
    assert(game.isValid((11, 0)))
    assert(game.isValid((12, 10)))
    assert(game.isValid((18, 16)))
    assert(game.isValid((9, 11)))
    assert(!game.isValid((11, 10)))     // nur 1 Punkt Vorsprung
    assert(!game.isValid((10, 8)))      // Ziel nicht erreicht
    assert(!game.isValid((13, 10)))     // nach 11 nicht weiter als bis 2 Vorsprung
    assertEquals(game.outcome((12, 10)), 1)
  }

  test("Schnelleingabe: Wert des Verlierers") {
    val game = sq.level("game").get
    assertEquals(game.parseShort("9"), Some((11, 9)))
    assertEquals(game.parseShort("10"), Some((12, 10)))
    assertEquals(game.parseShort("15"), Some((17, 15)))
    assertEquals(game.parseShort("-7"), Some((7, 11)))
    assertEquals(game.parseShort("0"), Some((11, 0)))
    assertEquals(game.parseShort("-0"), Some((0, 11)))
    for s <- Seq("0", "9", "10", "15", "-7") do
      val sc = game.parseShort(s).get
      assert(game.isValid(sc), s"$s -> $sc")
      assertEquals(game.parseShort(game.formatShort(sc)), Some(sc))
  }

  test("Best of 5 als Standard, Variante Best of 3") {
    val m = sq.matchLevel
    assertEquals(m.toWin, 3)
    assert(m.isValid((3, 0)) && m.isValid((3, 2)) && m.isValid((2, 3)))
    assert(!m.isValid((2, 2)) && !m.isValid((4, 1)))
    assertEquals(sq.winVariants.map(_._1), Seq(2, 3))     // aufsteigend sortiert
    assertEquals(sq.winVariants.last._2("de").one, "3 Gewinnsätze (Best of 5)")
  }

  test("Spielstärke ausgeblendet, Spielort Court, Tabelle, click-TT nicht verfügbar") {
    assert(!sq.rating.available)
    assertEquals(sq.place("de"), Name("Court", "Courts"))
    assertEquals(sq.place("en").one, "Court")
    assertEquals(sq.standings.tieBreakers, Seq("diff:match", "headToHead", "diff:game", "diff:point"))
    assertEquals(sq.features.get("clicktt").map(_.available), Some(false))
  }

  test("Kampflos: 0:11 je Satz bis zum Sieg") {
    import shared.format.Walkover
    val game = sq.level("game").get
    val wo = Walkover.walkoverBalls(loserA = true, winSets = sq.matchLevel.toWin)
    assertEquals(wo.flatMap(game.parseShort), Seq((0, 11), (0, 11), (0, 11)))
  }

  test("Kategorie SQ: Sportart, neue Wettbewerbe mit sq_001, click-TT nicht verfügbar") {
    import shared.model.{ CompCategory, CompTyp, Feature, Tourney }
    assertEquals(CompCategory.SQ.sportId, "SQ")
    assertEquals(CompCategory.fromString("SQ"), CompCategory.SQ)
    assert(Sports.sportIds.contains("SQ"))
    assertEquals(Sports.sportIdOf("sq_001"), "SQ")
    assert(!Feature.sportAllows(Feature.ClickTT, CompCategory.SQ))
    val c = Tourney.default.addCompetition("Herren Einzel", CompTyp.SINGLE, CompCategory.SQ, "", doSync = false).toOption.get
    assertEquals(c.scoring, "sq_001")
  }
