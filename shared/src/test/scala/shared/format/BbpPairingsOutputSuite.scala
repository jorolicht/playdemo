package shared.format

import BbpPairingsOutput.Pairing

/**
 * Tests für [[BbpPairingsOutput]]: Ausgabe von bbpPairings `-p` (Beispiele aus wasm/bbppairings/test.mjs) und
 * Abbildung der Exit-Codes.
 */
class BbpPairingsOutputSuite extends munit.FunSuite:

  test("Paarungen mit LF, Reihenfolge der Engine") {
    assertEquals(BbpPairingsOutput.parse("4\n8 1\n7 2\n5 3\n6 4\n"),
      Right(Seq(Pairing(8, 1), Pairing(7, 2), Pairing(5, 3), Pairing(6, 4))))
  }

  test("Freilos als Startnummer 0, Zeilenende CR") {
    val r = BbpPairingsOutput.parse("4\r1 4\r5 2\r3 6\r7 0\r")
    assertEquals(r.map(_.last), Right(Pairing(7, 0)))
    assertEquals(r.map(_.count(_.isBye)), Right(1))
  }

  test("Ungültige Ausgabe: err0273") {
    for text <- Seq("", "x", "3\n1 2\n", "2\n1 2\n3\n", "2\n1 2\n2 3\n", "2\n1 0\n2 0\n", "1\n-1 2\n") do
      assertEquals(BbpPairingsOutput.parse(text).left.map(_.msgCode), Left("err0273.chess.pairing.output"), text)
  }

  test("Exit-Codes") {
    assertEquals(BbpPairingsOutput.error(1, Nil).msgCode, "err0270.chess.pairing.none")
    val e = BbpPairingsOutput.error(3, Seq("Error parsing file /in.trf: The score for player 1 does not match the game results."))
    assertEquals((e.msgCode, e.in1), ("err0271.chess.pairing.input", "Error parsing file /in.trf: The score for player 1 does not match the game results."))
    val e4 = BbpPairingsOutput.error(4, Seq(" too large ", ""))
    assertEquals((e4.msgCode, e4.in1, e4.in2), ("err0272.chess.pairing.failed", "4", "too large"))
  }
