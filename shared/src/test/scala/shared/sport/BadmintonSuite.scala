package shared.sport

/**
 * Tests für das Wertungssystem Badminton (`shared/sports/bd_001.json`): Laden, Bezeichnungen, Gültigkeit der
 * Endstände eines Satzes (bis 21, 2 Punkte Vorsprung, Obergrenze 30), Schnelleingabe mit Obergrenze, Best of 3 als
 * einzige Variante, Spielstärke ausgeblendet, Spielort und Funktionen.
 */
class BadmintonSuite extends munit.FunSuite:

  private val bd = Sports.get("bd_001")

  test("Konfiguration ist eingebettet und als neueste Badminton-Version bekannt") {
    assert(Sports.isKnown("bd_001"))
    assertEquals(Sports.keys("BD"), Seq("bd_001"))
    assertEquals(Sports.latestKey("BD"), "bd_001")
    assertEquals(Sports.keyOf(bd), "bd_001")
    assertEquals(Sports.DefaultId, "TT")                 // Tischtennis bleibt Standard
  }

  test("Sportart, Stufen und Formate je Sprache") {
    assertEquals(bd.sportName("de"), "Badminton")
    assertEquals(Sports.sportName("BD", "en"), Some("Badminton"))
    assertEquals(bd.levelName("game", "de"), Some(Name("Satz", "Sätze", "S")))
    assertEquals(bd.levelName("game", "en").map(_.one), Some("Game"))
    assertEquals(bd.levelName("point", "de").map(_.plural), Some("Punkte"))
    assertEquals(bd.matchLevel.id, "match")
    assertEquals(bd.levelBelowMatch(1).map(_.id), Some("game"))
    assertEquals(bd.formatName("mixed", "de"), Some("Mixed"))
    assertEquals(bd.formatName("team2", "de"), None)
  }

  test("Satz bis 21 mit 2 Punkten Vorsprung, Obergrenze 30") {
    val game = bd.level("game").get
    assert(game.isValid((21, 19)))
    assert(game.isValid((21, 0)))
    assert(game.isValid((22, 20)))
    assert(game.isValid((29, 27)))
    assert(game.isValid((30, 28)))
    assert(game.isValid((30, 29)))      // bei 29:29 entscheidet der nächste Punkt
    assert(game.isValid((29, 30)))
    assert(!game.isValid((21, 20)))     // nur 1 Punkt Vorsprung
    assert(!game.isValid((20, 18)))     // Ziel nicht erreicht
    assert(!game.isValid((31, 29)))     // über der Obergrenze
    assert(!game.isValid((30, 27)))     // nach 21 nicht weiter als bis 2 Vorsprung
    assert(!game.isValid((23, 20)))
    assertEquals(game.outcome((30, 29)), 1)
  }

  test("Schnelleingabe mit Obergrenze: Wert des Verlierers") {
    val game = bd.level("game").get
    assertEquals(game.parseShort("19"), Some((21, 19)))
    assertEquals(game.parseShort("20"), Some((22, 20)))
    assertEquals(game.parseShort("27"), Some((29, 27)))
    assertEquals(game.parseShort("28"), Some((30, 28)))
    assertEquals(game.parseShort("29"), Some((30, 29)))   // nicht 31:29
    assertEquals(game.parseShort("-29"), Some((29, 30)))
    assertEquals(game.parseShort("30"), None)              // Verlierer kann nicht 30 haben
    assertEquals(game.parseShort("0"), Some((21, 0)))
    assertEquals(game.parseShort("-0"), Some((0, 21)))
    for s <- Seq("0", "19", "20", "28", "29", "-5", "-29") do
      val sc = game.parseShort(s).get
      assert(game.isValid(sc), s"$s -> $sc")
      assertEquals(game.parseShort(game.formatShort(sc)), Some(sc))
  }

  test("Tischtennis und Pickleball (ohne Obergrenze) in der Schnelleingabe unverändert") {
    val tt = Sports.get(Sports.latestKey("TT")).levelBelowMatch(1).get
    assertEquals(tt.parseShort("10"), Some((12, 10)))
    assertEquals(tt.parseShort("25"), Some((27, 25)))
    val pb = Sports.get("pb_001").level("game").get
    assertEquals(pb.parseShort("30"), Some((32, 30)))
  }

  test("Nur Best of 3: entschieden nach 2 gewonnenen Sätzen, eine Variante") {
    val m = bd.matchLevel
    assertEquals(m.toWin, 2)
    assert(m.isValid((2, 0)) && m.isValid((2, 1)) && m.isValid((1, 2)))
    assert(!m.isValid((1, 1)) && !m.isValid((3, 1)))
    assertEquals(bd.winVariants.map(_._1), Seq(2))
    assertEquals(bd.winVariants.head._2("de").one, "2 Gewinnsätze (Best of 3)")
  }

  test("Spielstärke ausgeblendet, Spielort Feld/Court, Tabelle, click-TT nicht verfügbar") {
    assert(!bd.rating.available)
    assert(Sports.rating("TT").available)                // Standard: vorhanden
    assert(Sports.rating("PB").available)
    assertEquals(bd.place("de"), Name("Feld", "Felder"))
    assertEquals(bd.place("en").one, "Court")
    assertEquals(bd.standings.tieBreakers, Seq("diff:match", "headToHead", "diff:game", "diff:point"))
    assertEquals(bd.features.get("clicktt").map(_.available), Some(false))
    assert(!bd.features.contains("hallPlan"))
  }

  test("Kampflos: 0:21 je Satz bis zum Sieg") {
    import shared.format.Walkover
    val game = bd.level("game").get
    val wo = Walkover.walkoverBalls(loserA = true, winSets = bd.matchLevel.toWin)
    assertEquals(wo.flatMap(game.parseShort), Seq((0, 21), (0, 21)))
  }

  test("Kategorie BD: Sportart, neue Wettbewerbe mit bd_001, click-TT nicht verfügbar") {
    import shared.model.{ CompCategory, CompTyp, Feature, Tourney }
    assertEquals(CompCategory.BD.sportId, "BD")
    assertEquals(CompCategory.fromString("BD"), CompCategory.BD)
    assert(Sports.sportIds.contains("BD"))
    assertEquals(Sports.sportIdOf("bd_001"), "BD")
    assert(!Feature.sportAllows(Feature.ClickTT, CompCategory.BD))
    val c = Tourney.default.addCompetition("Herren Einzel", CompTyp.SINGLE, CompCategory.BD, "", doSync = false).toOption.get
    assertEquals(c.scoring, "bd_001")
  }
