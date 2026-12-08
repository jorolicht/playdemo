package shared.sport

/**
 * Tests für das Wertungssystem Pickleball (`shared/sports/pb_001.json`): Laden, Bezeichnungen, Gültigkeit der Endstände
 * eines Games (bis 11, 2 Punkte Vorsprung, ohne Obergrenze), Best of 3 als Standard, Varianten und Funktionen.
 */
class PickleballSuite extends munit.FunSuite:

  private val pb = Sports.get("pb_001")

  test("Konfiguration ist eingebettet und als neueste Pickleball-Version bekannt") {
    assert(Sports.isKnown("pb_001"))
    assertEquals(Sports.keys("PB"), Seq("pb_001"))
    assertEquals(Sports.latestKey("PB"), "pb_001")
    assertEquals(Sports.keyOf(pb), "pb_001")
    // Tischtennis bleibt Standard-Sportart
    assertEquals(Sports.DefaultId, "TT")
    assert(Sports.latestKey().startsWith("tt_"))
  }

  test("Sportart, Stufen und Formate je Sprache") {
    assertEquals(pb.sportName("de"), "Pickleball")
    assertEquals(Sports.sportName("PB", "en"), Some("Pickleball"))
    assertEquals(pb.levelName("game", "de"), Some(Name("Game", "Games", "G")))
    assertEquals(pb.levelName("point", "de").map(_.plural), Some("Punkte"))
    assertEquals(pb.matchLevel.id, "match")
    assertEquals(pb.formatName("mixed", "de"), Some("Mixed"))
    assertEquals(pb.formatName("team2", "de"), None)
  }

  test("Game bis 11 mit 2 Punkten Vorsprung, ohne Obergrenze") {
    val game = pb.level("game").get
    assert(game.isValid((11, 9)))
    assert(game.isValid((11, 0)))
    assert(game.isValid((12, 10)))
    assert(game.isValid((25, 23)))      // keine Obergrenze
    assert(game.isValid((7, 11)))
    assert(!game.isValid((11, 10)))     // nur 1 Punkt Vorsprung
    assert(!game.isValid((10, 8)))      // Ziel nicht erreicht
    assert(!game.isValid((13, 10)))     // nach 11 nicht weiter als bis 2 Vorsprung
    assertEquals(game.outcome((11, 9)), 1)
    assertEquals(game.outcome((9, 11)), -1)
  }

  test("Standard Best of 3: entschieden nach 2 gewonnenen Games") {
    val m = pb.matchLevel
    assertEquals(m.toWin, 2)
    assert(m.isValid((2, 0)))
    assert(m.isValid((2, 1)))
    assert(m.isValid((1, 2)))
    assert(!m.isValid((1, 1)))
    assert(!m.isValid((3, 1)))
    assertEquals(m.outcome((2, 1)), 1)
  }

  test("Varianten: 1 Game, Best of 3, Best of 5 (aufsteigend, für die Auswahl der Gewinn-Games)") {
    assertEquals(pb.winVariants.map(_._1), Seq(1, 2, 3))
    assertEquals(pb.withVariant("bo5").matchLevel.toWin, 3)
    assertEquals(pb.withVariant("bo1").matchLevel.toWin, 1)
    assert(pb.withVariant("bo1").matchLevel.isValid((1, 0)))
  }

  test("Tabelle wie Tischtennis, Kriterien über die Pickleball-Stufen; click-TT nicht verfügbar") {
    assertEquals(pb.standings.tieBreakers, Seq("diff:match", "headToHead", "diff:game", "diff:point"))
    assertEquals(pb.standings.points.win, 2)
    assertEquals(pb.features.get("clicktt").map(_.available), Some(false))
    assert(!pb.features.contains("hallPlan"))   // übrige Funktionen wie Standard
  }
