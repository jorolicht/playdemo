package shared.sport

import shared.format.StageHelper

/**
 * Tests für das Wertungssystem Schach (`shared/sports/ch_001.json`): Laden, Bezeichnungen, Partie aus 2 Halbpunkten
 * (1-0 = 2:0, remis = 1:1, 0-1 = 0:2), Freilos 2:0, Schachschreibweise bei Anzeige und Eingabe, Spielstärke "Elo/DWZ"
 * ohne Schätzung, Spielort Brett, Kategorie CH.
 */
class ChessSuite extends munit.FunSuite:

  private val ch = Sports.get("ch_001")

  test("Konfiguration ist eingebettet und als neueste Schach-Version bekannt") {
    assert(Sports.isKnown("ch_001"))
    assertEquals(Sports.keys("CH"), Seq("ch_001"))
    assertEquals(Sports.latestKey("CH"), "ch_001")
    assertEquals(Sports.DefaultId, "TT")
  }

  test("Sportart, Stufen und Formate je Sprache") {
    assertEquals(ch.sportName("de"), "Schach")
    assertEquals(ch.sportName("en"), "Chess")
    assertEquals(ch.levelName("halfpoint", "de"), Some(Name("Halbpunkt", "Halbpunkte", "HP")))
    assertEquals(ch.levelName("match", "de"), Some(Name("Partie", "Partien", "P")))
    assertEquals(ch.levelBelowMatch(1).map(_.kind), Some(Level.Atomic))
    assertEquals(ch.levelBelowMatch(2), None)
    assertEquals(ch.formatName("single", "de"), Some("Einzel"))
    assertEquals(ch.formatName("double", "de"), None)
  }

  test("Partie = 2 Halbpunkte: Sieg, Remis, Niederlage gültig, sonst nicht") {
    val m = ch.matchLevel
    assertEquals(m.kind, Level.Fixed)
    assertEquals(m.count, 2)
    assert(m.isValid((2, 0)) && m.isValid((1, 1)) && m.isValid((0, 2)))
    assert(!m.isValid((0, 0)) && !m.isValid((2, 1)) && !m.isValid((1, 0)))
    assert(ch.winVariants.isEmpty)
  }

  test("Direkte Eingabe der Halbpunkte, Freilos gewinnt 2:0") {
    Sports.using("ch_001") {
      assert(StageHelper.directScore)
      assertEquals(StageHelper.byeSets(0, aIsBye = true), (0, 2))
      assertEquals(StageHelper.byeSets(2, aIsBye = false), (2, 0))
      assert(StageHelper.validSets((1, 1), 0))
    }
    // andere Sportarten unverändert: Gewinneinheiten bzw. Kennzahl der Mannschaften
    Sports.using("dt_001") { assertEquals(StageHelper.byeSets(4, aIsBye = false), (4, 0)) }
    assertEquals(StageHelper.byeSets(3, aIsBye = true), (0, 3))
    assertEquals(StageHelper.byeSets(-104, aIsBye = false), (4, 0))
  }

  test("Tabellenpunkte 2/1/0, Spielstärke Elo/DWZ ohne Schätzung, Spielort Brett") {
    assertEquals(ch.standings.points, TablePoints(2, 1, 0))
    assertEquals(ch.standings.tieBreakers.head, "points")
    assert(ch.rating.available && !ch.rating.estimate)
    assertEquals(ch.rating.name.localized("de").one, "Elo/DWZ")
    assertEquals(ch.rating.decimals, 0)
    assertEquals(ch.place("de"), Name("Brett", "Bretter"))
    assertEquals(ch.place("en"), Name("Board", "Boards"))
    assertEquals(ch.features.get("clicktt").map(_.available), Some(false))
  }

  test("Kategorie CH: Sportart, neue Wettbewerbe mit ch_001") {
    import shared.model.{ CompCategory, CompTyp, Feature, Tourney }
    assertEquals(CompCategory.CH.sportId, "CH")
    assertEquals(CompCategory.fromString("CH"), CompCategory.CH)
    assertEquals(Sports.sportIdOf("ch_001"), "CH")
    assert(!Feature.sportAllows(Feature.ClickTT, CompCategory.CH))
    val c = Tourney.default.addCompetition("Open", CompTyp.SINGLE, CompCategory.CH, "", doSync = false).toOption.get
    assertEquals(c.scoring, "ch_001")
  }

  test("Anzeige: 1-0 / ½-½ / 0-1, Punkte mit ½; andere Sportarten unverändert") {
    assert(ch.isChess)
    assertEquals(ch.scoreText((2, 0)), "1-0")
    assertEquals(ch.scoreText((1, 1)), "½-½")
    assertEquals(ch.scoreText((0, 2)), "0-1")
    assertEquals(ch.scoreText((0, 0)), "0:0")
    assertEquals(Seq(0, 1, 2, 3, 4, 5, 18).map(ch.pointsText), Seq("0", "½", "1", "1½", "2", "2½", "9"))
    assertEquals(ch.pointsScore((1, 1)), "½:½")
    assertEquals(ch.pointsScore((0, 2)), "0:1")
    val dt = Sports.get("dt_001")
    assert(!dt.isChess)
    assertEquals(dt.scoreText((3, 1)), "3:1")
    assertEquals(dt.pointsText(5), "5")
    assertEquals(dt.pointsScore((1, 3)), "1:3")
  }

  test("Eingabe: Schachschreibweise und Halbpunkte") {
    Sports.using("ch_001") {
      for in <- Seq("1-0", "1:0", "1", " 1 - 0 ", "2:0") do assertEquals(StageHelper.parseDirect(in, 0), Some((2, 0)), in)
      for in <- Seq("½-½", "½", "=", "r", "Remis", "draw", "0,5", "0.5", "1/2", "1/2-1/2", "1:1") do
        assertEquals(StageHelper.parseDirect(in, 0), Some((1, 1)), in)
      for in <- Seq("0-1", "0:1", "0", "0:2") do assertEquals(StageHelper.parseDirect(in, 2), Some((0, 2)), in)
      for in <- Seq("", "2:1", "1:2", "x", "3") do assertEquals(StageHelper.parseDirect(in, 0), None, in)
    }
    // ohne Schach gilt die Schnelleingabe mit dem Wert des Verlierers
    Sports.using("dt_001") { assertEquals(StageHelper.parseDirect("1", 3), Some((3, 1))) }
  }
