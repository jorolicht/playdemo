package shared.model

import shared.basic.Pickle.*

/**
 * Tests für die zusätzlichen Name-Wert-Paare eines Spiels ([[MEntry.props]]): eigenes JSON-Feld "props" neben
 * "content", ohne Einträge unverändertes Format, ältere Daten lesbar, unbekannte Felder werden ignoriert.
 */
class MatchPropsSuite extends munit.FunSuite:

  private val (a, b) = (SNO.single(PlayerId(1)), SNO.single(PlayerId(2)))

  private def gr: MEntry = MEntryGr.init(CompId(1), CompTyp.SINGLE, StageId(3), StageFormat.RR, 7, a, b, 1, 1, (1, 2), 3)
  private def ko: MEntry = MEntryKo.init(CompId(1), CompTyp.SINGLE, StageId(4), StageFormat.KO, a, b, 1, 3, 1, "", "", 0, (0, 0), 3)
  private def sw: MEntry = MEntrySw.init(CompId(1), CompTyp.SINGLE, StageId(5), StageFormat.SW, a, b, 1, 1, 1, 0, (0, 0), 3)

  private def roundTrip(m: MEntry): MEntry = read[MEntry](write(m))

  test("ohne Einträge: kein Feld \"props\" im JSON, content unverändert") {
    for m <- Seq(gr, ko, sw) do
      val json = write(m)
      assert(!json.contains("props"), json)
      assert(m.toTx.content.endsWith("^_"), m.toTx.content)
      assertEquals(roundTrip(m).props, Map.empty[String, String])
  }

  test("Einträge bleiben beim Speichern und Laden erhalten (Gruppe, K.-o., Schweizer System)") {
    for m <- Seq(gr, ko, sw) do
      val before = m.toTx.content
      m.scheduled = "2027-03-14T10:30"
      m.setProp("note", "Halle 2 ^ Tisch·3 = a&b")
      assertEquals(m.toTx.content, before)                       // content bleibt unberührt
      val back = roundTrip(m)
      assertEquals(back.scheduled, "2027-03-14T10:30")
      assertEquals(back.getProp("note"), "Halle 2 ^ Tisch·3 = a&b")
      assertEquals(back.props, m.props)
  }

  test("leerer Wert entfernt den Eintrag") {
    val m = gr
    m.scheduled = "2027-03-14T10:30"
    m.scheduled = "  "
    assertEquals(m.props, Map.empty[String, String])
    assertEquals(m.getProp("unbekannt"), "")
  }

  test("ältere Daten ohne \"props\" werden gelesen") {
    val old = write(MEntryTx(CompId(1), CompTyp.SINGLE, StageId(3), StageFormat.RR,
                             "1^[14]^[39]^1^1^1^10^^8·9^1^^20261015110511^20261015110511^2^3^1^3^-5·3·6·8^_"))(using MEntry.rwTx)
    assert(!old.contains("props"), old)
    val m = read[MEntry](old)
    assertEquals(m.props, Map.empty[String, String])
    assertEquals(m.sets, (3, 1))
  }

  test("unbekannte Felder (neuere Versionen) werden ignoriert") {
    val m = ko
    m.scheduled = "2027-03-14T10:30"
    val json = write(m).stripSuffix("}") + ""","future":{"x":1}}"""
    assertEquals(read[MEntry](json).scheduled, "2027-03-14T10:30")
  }

  test("Zurücksetzen eines Spiels behält die Ansetzung") {
    val m = sw
    m.scheduled = "2027-03-14T10:30"
    m.reset()
    assertEquals(m.scheduled, "2027-03-14T10:30")
  }

  test("Ansetzung wird bereinigt: Format JJJJ-MM-TTTHH:MM, Sekunden abgeschnitten, sonst leer") {
    assertEquals(MEntry.cleanScheduled(" 2027-03-14T10:30 "), "2027-03-14T10:30")
    assertEquals(MEntry.cleanScheduled("2027-03-14T10:30:45"), "2027-03-14T10:30")
    assertEquals(MEntry.cleanScheduled("14.03.2027 10:30"), "")
    assertEquals(MEntry.cleanScheduled(""), "")
    assertEquals(MEntry.cleanScheduled(null), "")
  }
