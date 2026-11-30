package shared.format

import shared.basic.Pickle.*
import shared.model.*

/**
 * Tests für Aufgabe und kampflose Spiele nach den WO-Regeln ([[Walkover]]): Kennzeichnung am Spiel und Speicherung,
 * Ergebnis bei Aufgabe (Auffüllen bis zum Sieg des Gegners) und bei kampflosen Spielen (0:11 je Satz).
 */
class WalkoverSuite extends munit.FunSuite:

  private val (a, b) = (SNO.single(PlayerId(1)), SNO.single(PlayerId(2)))

  private def gr: MEntry = MEntryGr.init(CompId(1), CompTyp.SINGLE, StageId(3), StageFormat.RR, 7, a, b, 1, 1, (1, 2), 3)
  private def ko: MEntry = MEntryKo.init(CompId(1), CompTyp.SINGLE, StageId(4), StageFormat.KO, a, b, 1, 3, 1, "", "", 0, (0, 0), 3)
  private def sw: MEntry = MEntrySw.init(CompId(1), CompTyp.SINGLE, StageId(5), StageFormat.SW, a, b, 1, 1, 1, 0, (0, 0), 3)

  private def roundTrip(m: MEntry): MEntry = read[MEntry](write(m))

  test("Kennzeichnung bleibt beim Speichern und Laden erhalten, mit und ohne Bemerkung") {
    for m <- Seq(gr, ko, sw) do
      m.wo = "ret:A"
      assert(m.toTx.content.endsWith("^_^^ret:A"), m.toTx.content)
      assertEquals(roundTrip(m).wo, "ret:A")
      assertEquals(roundTrip(m).remark, "")
      m.remark = "Verletzung"
      assert(m.toTx.content.endsWith("^_^Verletzung^ret:A"), m.toTx.content)
      val back = roundTrip(m)
      assertEquals((back.remark, back.wo), ("Verletzung", "ret:A"))
  }

  test("ohne Kennzeichnung: Format wie bisher (nur Bemerkung)") {
    for m <- Seq(gr, ko, sw) do
      assert(m.toTx.content.endsWith("^_"), m.toTx.content)
      m.remark = "Hinweis"
      assert(m.toTx.content.endsWith("^_^Hinweis"), m.toTx.content)
      assertEquals(roundTrip(m).wo, "")
  }

  test("Zurücksetzen eines Spiels löscht die Kennzeichnung") {
    val m = gr
    m.wo = "wo:B"
    m.reset()
    assertEquals(m.wo, "")
  }

  test("Kennzeichnung lesen: Art, Verlierer, kampflos") {
    assertEquals(Walkover.parse("ret:A"), Some(("ret", true)))
    assertEquals(Walkover.parse("awo:B"), Some(("awo", false)))
    assertEquals(Walkover.parse(""), None)
    assertEquals(Walkover.parse("xx:A"), None)
    val m = gr
    m.wo = "wo:B"
    assertEquals(Walkover.loser(m), Some(b))
    assert(Walkover.isWalkover(m))
    m.wo = "ret:B"
    assert(!Walkover.isWalkover(m))
  }

  test("kampflos: 0:11 je Satz für den Gegner") {
    assertEquals(Walkover.walkoverBalls(loserA = true, 3), Seq("-0", "-0", "-0"))
    assertEquals(Walkover.walkoverBalls(loserA = false, 2), Seq("0", "0"))
  }

  test("Aufgabe im 3. Satz beim Stand 6 für den Aufgebenden: Satz für den Gegner, Rest 0:11") {
    // A führt 1:1 nach Sätzen (11:5, 7:11), gibt im 3. Satz bei 6 Punkten auf: 6:11, dann 0:11
    assertEquals(Walkover.retireBalls(Seq((11, 5), (7, 11)), loserA = true, 6, 3), Right(Seq("5", "-7", "-6", "-0")))
  }

  test("Aufgabe zwischen zwei Sätzen bzw. vor dem ersten Satz: 0 Punkte im laufenden Satz") {
    assertEquals(Walkover.retireBalls(Nil, loserA = false, 0, 3), Right(Seq("0", "0", "0")))
    assertEquals(Walkover.retireBalls(Seq((11, 3)), loserA = false, 0, 2), Right(Seq("3", "0")))
  }

  test("Aufgabe in der Verlängerung: Gegner gewinnt mit 2 Punkten Vorsprung") {
    // B gibt beim Stand 12 Punkten im laufenden Satz auf: A gewinnt 14:12 (Kurzschreibweise "12")
    assertEquals(Walkover.retireBalls(Nil, loserA = false, 12, 2), Right(Seq("12", "0")))
  }

  test("Aufgabe nach entschiedenem Spiel bzw. mit ungültigen Punkten wird abgelehnt") {
    assertEquals(Walkover.retireBalls(Seq((11, 1), (11, 2), (11, 3)), loserA = true, 0, 3), Left("wo.decided"))
    assertEquals(Walkover.retireBalls(Nil, loserA = true, -1, 3), Left("wo.points"))
  }
