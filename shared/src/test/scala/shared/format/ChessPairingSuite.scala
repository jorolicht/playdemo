package shared.format

import scala.collection.mutable.ArrayBuffer
import shared.model.*

/**
 * Tests für die Abbildung einer Spielphase im Schweizer System auf ein TRF-Turnier und zurück ([[ChessPairing]]):
 * Startnummern aus der Setzliste, Farben (Seite A = Weiß), Ergebnisse, Freilos, kampflos, Aufgabe, offene Partien,
 * Rundenzahl, Paarungen der Engine.
 */
class ChessPairingSuite extends munit.FunSuite:

  private def sno(i: Int) = SNO.single(PlayerId(i))

  /** Fünf Spieler (Wertung 2000, 1900 … 1600) und ein Freilos. */
  private val pants = (1 to 5).map(i => Pant(sno(i), s"Spieler $i", rating = 2100 - i * 100)) :+ Pant(SNO.bye(6))

  /** Spielphase nach der Auslosung (Setzliste nach Wertung), noch ohne Spiele. */
  private def stage(): Stage =
    val s = Stage(StageId(1), CompId(1), "Open", StageConfig.SW, StageStatus.AUS, false, 0, 2,
                  StageData.SwissStage(SwissSys(1L, "Open", 1, 2)))
    s.data = SwissSys.draw(s, CompTyp.SINGLE, StageConfig.SW, pants.reverse, DrawOption.SwUpperLower)
    s

  private def game(no: Int, a: Int, b: SNO, round: Int, status: Int, sets: (Int, Int), wo: String = ""): MEntrySw =
    val m = MEntrySw.init(CompId(1), CompTyp.SINGLE, StageId(1), StageFormat.SW, sno(a), b, no, round, no, status, sets, -102)
    m.wo = wo
    m

  test("Rundenzahl: ⌈log2 n⌉ + 2, höchstens n - 1") {
    assertEquals(Seq(2, 3, 5, 8, 9, 30, 100, 200).map(ChessPairing.defaultRounds), Seq(1, 2, 4, 5, 6, 7, 9, 10))
    val st = stage()
    val sw = st.data.asInstanceOf[StageData.SwissStage].state
    assertEquals(ChessPairing.rounds(sw), 4)
    sw.rounds = 7
    assertEquals(ChessPairing.rounds(sw), 7)
  }

  test("Runde 1: Startnummern nach Wertung, Anfangsfarbe, keine Partien") {
    val st = stage()
    st.data.asInstanceOf[StageData.SwissStage].state.initialColor = "b"
    val t = ChessPairing.tournament(st, pants).toOption.get
    assertEquals(t.players.map(p => (p.startNo, p.name, p.rating)),
                 (1 to 5).map(i => (i, s"Spieler $i", 2100 - i * 100)))
    assertEquals(t.initialColor, Trf.Color.Black)
    assertEquals(t.rounds, 4)
    assertEquals(t.playedRounds, 0)
    assert(Trf.write(t).contains("XXC black1") || Trf.write(t).contains("152 B"), Trf.write(t))
  }

  test("Ergebnisse: Sieg, Remis, kampflos ohne Farbe, Aufgabe als Niederlage, Freilos U") {
    val st = stage()
    st.matches ++= Seq(
      game(1, 1, sno(4), 1, MEntry.MS_DRAW, (1, 1)),                // 1 ½-½ 4
      game(2, 5, sno(2), 1, MEntry.MS_FIN, (0, 2)),                 // 5 0-1 2
      game(3, 3, SNO.bye(6), 1, MEntry.MS_FIX, (2, 0)),             // 3 Freilos
      game(4, 2, sno(1), 2, MEntry.MS_FIN, (2, 0), wo = "wo:B"),    // 2 +:- 1 (nicht angetreten)
      game(5, 4, sno(3), 2, MEntry.MS_FIN, (0, 2), wo = "ret:A"),   // 4 gibt auf gegen 3
      game(6, 5, SNO.bye(6), 2, MEntry.MS_FIX, (2, 0)))
    val t = ChessPairing.tournament(st, pants).toOption.get
    import Trf.{ Color, Game, Result }
    assertEquals(t.player(1).get.games, Vector(Game(4, Color.White, Some(Result.Draw)), Game(2, Color.NoColor, Some(Result.ForfeitLoss))))
    assertEquals(t.player(2).get.games, Vector(Game(5, Color.Black, Some(Result.Win)), Game(1, Color.NoColor, Some(Result.ForfeitWin))))
    assertEquals(t.player(3).get.games, Vector(Game(0, Color.NoColor, Some(Result.PairingBye)), Game(4, Color.Black, Some(Result.Win))))
    assertEquals(t.player(4).get.games, Vector(Game(1, Color.Black, Some(Result.Draw)), Game(3, Color.White, Some(Result.Loss))))
    assertEquals(t.players.map(_.points), Seq(0.5, 2.0, 2.0, 0.5, 1.0))
    // Rückweg über TRF unverändert
    assertEquals(Trf.parse(Trf.write(t)).map(_.players.map(_.games)), Right(t.players.map(_.games)))
  }

  test("offene Partie: keine Auslosung") {
    val st = stage()
    st.matches += game(1, 1, sno(2), 1, MEntry.MS_READY, (0, 0))
    assertEquals(ChessPairing.tournament(st, pants).left.map(e => (e.msgCode, e.in1)), Left(("err0274.chess.pairing.open", "1")))
  }

  test("Paarungen der Engine: Weiß = Seite A, Freilos (id, -1), Runde auf AUS") {
    val st = stage()
    st.status = StageStatus.EIN
    val sw = st.data.asInstanceOf[StageData.SwissStage].state
    val ids = ChessPairing.seeded(sw).map(_.id)
    import BbpPairingsOutput.Pairing
    ChessPairing.applyPairings(st, 2, Seq(Pairing(4, 1), Pairing(2, 5), Pairing(3, 0)))
    assertEquals(sw.pairing.length, 2)
    assertEquals(sw.pairing(1).map(_.id).toSeq, Seq((ids(3), ids(0)), (ids(1), ids(4)), (ids(2), -1)))
    assertEquals(st.status, StageStatus.AUS)
    assertEquals(ChessPairing.nextRound(st), 1)
  }

  test("gespeicherte Spielphasen ohne Anfangsfarbe und Rundenzahl bleiben lesbar") {
    import shared.basic.Pickle.*
    val json = ujson.read(write(SwissSys(1L, "Open", 1, 3, size = 2)))
    json.obj.remove("initialColor"); json.obj.remove("rounds")
    val sw = read[SwissSys](json)
    assertEquals((sw.initialColor, sw.rounds), ("w", 0))
    val changed = SwissSys(1L, "Open", 1, 3, initialColor = "b", rounds = 7)
    assertEquals(read[SwissSys](write(changed)).initialColor, "b")
    assertEquals(read[SwissSys](write(changed)).rounds, 7)
  }

  test("TRF-Export: Spielerangaben, Turnierdaten, Plätze nach Feinwertung, offene Partien nicht geschrieben") {
    val st = stage()
    st.matches ++= Seq(
      game(1, 1, sno(4), 1, MEntry.MS_FIN, (0, 2)),                 // 4 schlägt 1
      game(2, 5, sno(2), 1, MEntry.MS_DRAW, (1, 1)),
      game(3, 3, SNO.bye(6), 1, MEntry.MS_FIX, (2, 0)),
      game(4, 4, sno(3), 2, MEntry.MS_READY, (0, 0)))               // Runde 2 offen
    val tourney = Tourney.default.copy(name = "Vereinsturnier", startDate = 20270105, endDate = 20270107,
                                       address = Some(Address("Saal", "DE", "12345", "Musterstadt", "")))
    tourney.players ++= (1 to 5).map { i =>
      Player(PlayerId(i), s"Vorname$i", s"Nachname$i", birthYear = Some(1980 + i), sex = if i == 1 then Sex.Female else Sex.Male,
             meta = PlayerMeta(fideId = if i == 1 then Some("24601") else None, nationality = Some(if i == 1 then "ger" else "Deutschland"),
                               title = if i == 1 then Some("wim") else None, elo = if i == 1 then Some(2234) else None))
    }
    val comp = Competition(CompId(1), "Open", CompTyp.SINGLE, CompCategory.CH, "", CompStatus.RUN, pants1Stage = scala.collection.mutable.ArrayBuffer.from(pants))
    val t = ChessPairing.report(st, comp, tourney, shared.sport.Sports.get("ch_001")).toOption.get
    assertEquals((t.name, t.city, t.startDate, t.endDate), ("Vereinsturnier - Open", "Musterstadt", "2027/01/05", "2027/01/07"))
    val p1 = t.player(1).get
    assertEquals((p1.fideId, p1.fed, p1.sex, p1.birth), ("24601", "GER", "w", "1981/00/00"))
    assertEquals((t.player(2).get.fed, t.player(2).get.sex), ("", "m"))       // „Deutschland“ ist kein Verbandskürzel
    // Titel normiert; Elo getrennt gespeichert hat Vorrang vor der Spielstärke der Anmeldung, sonst bleibt diese
    assertEquals((p1.title, p1.rating), ("WIM", 2234))
    assertEquals((t.player(2).get.title, t.player(2).get.rating), ("", pants.find(_.id == sno(2)).get.rating))
    // Plätze wie in der Tabelle (SwissStandings mit Feinwertungen), nicht nur nach Punkten
    val order = SwissStandings.compute(st, shared.sport.Sports.get("ch_001")).map(_.startNo)
    assertEquals(t.players.sortBy(_.rank).map(_.startNo), order)
    val text = Trf.write(t)
    assert(text.contains("022 Musterstadt") && text.contains("042 2027/01/05"), text)
    val line4 = text.split("\n").find(_.startsWith("001    4")).get
    assertEquals(line4.slice(91, 99), "   1 b 1")                       // Runde 1 geschrieben
    assertEquals(line4.length, 99)                                      // offene Runde 2 nicht
    assert(line4.slice(57, 68).trim.isEmpty)                           // ohne FIDE-ID
    assert(text.split("\n").exists(l => l.startsWith("001    1") && l.slice(57, 68).trim == "24601"), text)
  }

  test("Fortschrittstabelle: Zeilen nach Platz, Gegner als Platz, Farbe, Ergebnis, Freilos und offene Partie") {
    val st = stage()
    st.matches ++= Seq(
      game(1, 1, sno(4), 1, MEntry.MS_FIN, (0, 2)),                 // 4 (Schwarz) schlägt 1
      game(2, 5, sno(2), 1, MEntry.MS_DRAW, (1, 1)),
      game(3, 3, SNO.bye(6), 1, MEntry.MS_FIX, (2, 0)),             // 3 spielfrei
      game(4, 4, sno(3), 2, MEntry.MS_READY, (0, 0)))               // Runde 2 offen
    val tourney = Tourney.default.copy(name = "Vereinsturnier")
    tourney.players ++= (1 to 5).map(i => Player(PlayerId(i), s"V$i", s"N$i", meta = PlayerMeta(title = if i == 4 then Some("FM") else None)))
    val comp = Competition(CompId(1), "Open", CompTyp.SINGLE, CompCategory.CH, "", CompStatus.RUN, pants1Stage = scala.collection.mutable.ArrayBuffer.from(pants))
    val cfg  = shared.sport.Sports.get("ch_001")
    val rows = ChessCrosstable.rows(st, comp, tourney, cfg).toOption.get
    // Reihenfolge und Plätze wie in der Tabelle
    assertEquals(rows.map(_.sno), SwissStandings.compute(st, cfg).map(_.sno))
    assertEquals(rows.map(_.rank), (1 to 5))
    val rank = rows.map(r => r.sno -> r.rank).toMap
    def row(i: Int) = rows.find(_.sno == sno(i)).get
    def text(i: Int, round: Int) = ChessCrosstable.cellText(row(i).cells(round - 1), "w", "s")
    assertEquals(row(4).title, "FM")
    assertEquals(text(4, 1), s"${rank(sno(1))}s1")                   // Gegner 1 als Platz, Schwarz, Sieg
    assertEquals(text(1, 1), s"${rank(sno(4))}w0")
    assertEquals(text(5, 1), s"${rank(sno(2))}w½")
    assertEquals(text(3, 1), "– +")                                  // spielfrei
    assertEquals(text(4, 2), s"${rank(sno(3))}w")                    // offen: ohne Ergebnis
  }

  test("Fortschrittstabelle: Zellentexte für kampflos, Halbpunkt-Freilos und Abwesenheit") {
    import ChessCrosstable.{ Cell, cellText }
    assertEquals(cellText(Cell(5, Trf.Color.NoColor, Some(Trf.Result.ForfeitWin)), "w", "s"), "5+")
    assertEquals(cellText(Cell(5, Trf.Color.NoColor, Some(Trf.Result.ForfeitLoss)), "w", "s"), "5-")
    assertEquals(cellText(Cell(0, Trf.Color.NoColor, Some(Trf.Result.HalfBye)), "w", "s"), "– ½")
    assertEquals(cellText(Cell(0, Trf.Color.NoColor, Some(Trf.Result.ZeroBye)), "w", "s"), "– 0")
    assertEquals(cellText(Cell(2, Trf.Color.Black, Some(Trf.Result.Draw)), "w", "b"), "2b½")
  }

  test("Abwesenheit: 240 für die nächste Runde, Freilos H/Z in gespielten Runden, Rückzug, Punkte in der Tabelle") {
    val st = stage()
    val sw = st.data.asInstanceOf[StageData.SwissStage].state
    // Runde 1: 1-2 1-0, 3-4 ½-½, 5 Halbpunkt-Freilos (beantragt, nicht gepaart)
    sw.absent = Map(1 -> Map(sno(5) -> ChessPairing.HalfBye), 2 -> Map(sno(2) -> ChessPairing.ZeroBye))
    sw.withdrawn = Map(sno(4) -> 2)
    st.matches ++= Seq(game(1, 1, sno(2), 1, MEntry.MS_FIN, (2, 0)), game(2, 3, sno(4), 1, MEntry.MS_DRAW, (1, 1)))
    val t = ChessPairing.tournament(st, pants).toOption.get
    assertEquals(t.player(5).get.games, Vector(Trf.Game(0, Trf.Color.NoColor, Some(Trf.Result.HalfBye))))
    assertEquals(t.player(5).get.points, 0.5)
    // Runde 2: 2 abwesend ohne Punkte, 4 zurückgezogen (auch in Runde 3 und 4)
    assertEquals(t.absent(2).toSet, Set(2 -> Trf.Result.ZeroBye, 4 -> Trf.Result.ZeroBye))
    assertEquals(t.absent(3), Seq(4 -> Trf.Result.ZeroBye))
    val lines = Trf.write(t).split("\n")
    assert(lines.exists(_.startsWith("240 Z   2    2    4")), lines.mkString("\n"))
    assertEquals(lines.find(_.startsWith("001    5")).get.drop(91), "0000 - H")
    // Tabelle: Halbpunkt-Freilos = Remis-Punkte, aber kein Spiel und keine Wertung für Gegner
    val rows = SwissStandings.compute(st, shared.sport.Sports.get("ch_001")).map(r => r.sno -> r).toMap
    assertEquals(rows(sno(5)).points, 1)
    assertEquals((rows(sno(5)).wins, rows(sno(5)).draws, rows(sno(5)).buchholz), (0, 0, 0))
    assertEquals(rows(sno(1)).buchholz, 0)
  }

  test("Abwesenheit: alte Daten ohne absent/withdrawn lesbar") {
    import shared.basic.Pickle.*
    val json = write(SwissSys(1L, "Open", 1, 2))
    val old  = json.replaceAll(""",?"absent":\{\}""", "").replaceAll(""",?"withdrawn":\{\}""", "")
    val sw = read[SwissSys](old)
    assertEquals((sw.absent, sw.withdrawn), (Map.empty[Int, Map[SNO, String]], Map.empty[SNO, Int]))
  }

