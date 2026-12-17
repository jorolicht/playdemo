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

  // --- Schritt 2: Sportart des Turniers und neuer Wettbewerbe ---

  test("Kategorie PB: Sportart, Name, Umwandlung aus der Kennung") {
    import shared.model.CompCategory
    assertEquals(CompCategory.PB.sportId, "PB")
    assertEquals(CompCategory.TT.sportId, "TT")
    assertEquals(CompCategory.UNKNOWN.sportId, "TT")            // unbekannt: Tischtennis wie bisher
    assertEquals(CompCategory.fromString("PB"), CompCategory.PB)
    assertEquals(CompCategory.fromString(" xyz "), CompCategory.UNKNOWN)
    assertEquals(Sports.sportIds.head, "TT")                     // Standard-Sportart zuerst
    assert(Sports.sportIds.contains("PB"))
    assertEquals(Sports.sportIdOf("pb_001"), "PB")
    assertEquals(Sports.sportIdOf(""), "TT")
  }

  test("Funktionen: click-TT bei Pickleball nicht verfügbar, sonst wie Standard") {
    import shared.model.{ CompCategory, Feature }
    assertEquals(Feature.sportId(CompCategory.PB), Some("PB"))
    assert(!Feature.sportAllows(Feature.ClickTT, CompCategory.PB))
    assert(Feature.sportAllows(Feature.HallPlan, CompCategory.PB))
    assert(Feature.sportAllows(Feature.ClickTT, CompCategory.TT))
    assertEquals(Feature.sportId(CompCategory.UNKNOWN), None)
  }

  test("Neuer Wettbewerb bekommt das neueste Wertungssystem seiner Sportart") {
    import shared.model.{ CompCategory, CompTyp, Tourney }
    val t = Tourney.default
    val pbComp = t.addCompetition("Mixed offen", CompTyp.MIXED, CompCategory.PB, "", doSync = false).toOption.get
    assertEquals(pbComp.scoring, "pb_001")
    val ttComp = t.addCompetition("Herren A", CompTyp.SINGLE, CompCategory.TT, "", doSync = false).toOption.get
    assertEquals(ttComp.scoring, Sports.latestKey("TT"))
    val unk = t.addCompetition("Sonstiges", CompTyp.SINGLE, CompCategory.UNKNOWN, "", doSync = false).toOption.get
    assertEquals(unk.scoring, Sports.latestKey("TT"))
  }

  // --- Schritt 3: Spielstärke DUPR ---

  test("Spielstärke: Pickleball DUPR mit 3 Nachkommastellen, gespeichert in Tausendsteln") {
    val r = pb.rating
    assertEquals(r.name("de").one, "DUPR")
    assertEquals(r.decimals, 3)
    assert(!r.estimate)
    assertEquals(r.parse("4,235"), Some(4235))
    assertEquals(r.parse("4.235"), Some(4235))
    assertEquals(r.parse(" 3.5 "), Some(3500))
    assertEquals(r.parse("4,2356"), Some(4236))         // gerundet
    assertEquals(r.parse(""), None)
    assertEquals(r.parse("abc"), None)
    assertEquals(r.format(4235, ","), "4,235")
    assertEquals(r.format(3050), "3.050")
    assertEquals(r.format(0), "0.000")
    assert(r.isValid(0))                                // keine Wertung
    assert(r.isValid(2000) && r.isValid(8000) && r.isValid(4235))
    assert(!r.isValid(1999) && !r.isValid(8001))
    assertEquals(Sports.rating("PB"), r)
  }

  test("Spielstärke: Tischtennis ohne Block rating bleibt TTR, ganzzahlig, 0–3500") {
    val r = Sports.rating("TT")
    assertEquals(r.name("de").one, "TTR")
    assertEquals(r.decimals, 0)
    assert(r.estimate)
    assertEquals(r.parse("1450"), Some(1450))
    assertEquals(r.format(1450, ","), "1450")
    assert(r.isValid(3500) && !r.isValid(3501))
    assertEquals(Sports.rating("XX"), r)                // unbekannte Sportart: Standard
  }

  // --- Schritt 4: Begriffe, Gewinn-Games, kampflos ---

  test("Spielort: Pickleball Court, Tischtennis ohne Block place weiter Tisch/Table") {
    assertEquals(pb.place("de"), Name("Court", "Courts"))
    assertEquals(pb.place("en").one, "Court")
    val tt = Sports.get(Sports.latestKey("TT"))
    assertEquals(tt.place("de"), Name("Tisch", "Tische"))
    assertEquals(tt.place("en").one, "Table")
  }

  test("Stufen unter dem Spiel: Game und Punkt (für die Begriffe der Ergebniseingabe)") {
    assertEquals(pb.levelBelowMatch(1).map(_.id), Some("game"))
    assertEquals(pb.levelBelowMatch(2).map(_.id), Some("point"))
    assertEquals(pb.levelBelowMatch(1).map(_.name("de").plural), Some("Games"))
  }

  test("Kampflos und Aufgabe: 0:11 je Game bis zum Sieg (Best of 3)") {
    import shared.format.Walkover
    val game = pb.level("game").get
    val wo = Walkover.walkoverBalls(loserA = true, winSets = pb.matchLevel.toWin)
    assertEquals(wo.flatMap(game.parseShort), Seq((0, 11), (0, 11)))
    // A gibt im zweiten Game bei 9:x auf, nachdem er das erste 11:7 gewonnen hat
    val ret = Walkover.retireBalls(Seq((11, 7)), loserA = true, curPoints = 9, winSets = 2).toOption.get
    assertEquals(ret.flatMap(game.parseShort), Seq((11, 7), (9, 11), (0, 11)))
    assert(pb.matchLevel.isValid((1, 2)))
  }
