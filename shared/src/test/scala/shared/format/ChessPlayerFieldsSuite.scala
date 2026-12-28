package shared.format

import munit.FunSuite
import shared.model.Sex

/** Tests für [[ChessPlayerFields]]: Schach-Spalten des CSV-Imports. */
class ChessPlayerFieldsSuite extends FunSuite:

  test("Titel: FIDE-Titel in Großbuchstaben, sonst None") {
    assertEquals(ChessPlayerFields.title(" gm "), Some("GM"))
    assertEquals(ChessPlayerFields.title("WIM"), Some("WIM"))
    assertEquals(ChessPlayerFields.title("Dr."), None)
    assertEquals(ChessPlayerFields.title(""), None)
  }

  test("FIDE-ID: nur Ziffern, höchstens 11 Stellen") {
    assertEquals(ChessPlayerFields.fideId(" 4611111 "), Some("4611111"))
    assertEquals(ChessPlayerFields.fideId("46x"), None)
    assertEquals(ChessPlayerFields.fideId("123456789012"), None)
  }

  test("Verband: drei Buchstaben, Großschreibung") {
    assertEquals(ChessPlayerFields.federation("ger"), Some("GER"))
    assertEquals(ChessPlayerFields.federation("Deutschland"), None)
  }

  test("Geschlecht: deutsche und englische Angaben") {
    assertEquals(Seq("m", "M", "männlich", "male").map(ChessPlayerFields.sex), Seq.fill(4)(Some(Sex.Male)))
    assertEquals(Seq("w", "F", "weiblich", "Female").map(ChessPlayerFields.sex), Seq.fill(4)(Some(Sex.Female)))
    assertEquals(ChessPlayerFields.sex("d"), None)
  }
