package shared.basic

/**
 * Tests für [[parseError]] mit den Fehlerformaten der REST-API (doc/API.md Abschnitt 14): msgCode-Format
 * (ApiHelper::error), WordPress-Format (WP_Error) und das kombinierte Format nach Stufe 1.
 */
class ParseErrorSuite extends munit.FunSuite:

  test("msgCode-Format: Felder übernommen, ohne CallStack die aufrufende Funktion") {
    val e = parseError("""{"msgCode":"missing_param","in1":"Post ID or Slug missing","in2":"","callStack":""}""", "read")
    assertEquals((e.msgCode, e.in1, e.callStack), ("missing_param", "Post ID or Slug missing", "read:"))
    val e2 = parseError("""{"msgCode":"version_mismatch","in1":"a","in2":"b","callStack":"tourney_sync_players"}""", "sync")
    assertEquals(e2.callStack, "tourney_sync_players")
  }

  test("WordPress-Format: code → msgCode, message → in1") {
    val e = parseError("""{"code":"login_failed","message":"E-Mail-Adresse oder Passwort ungültig.","data":{"status":403}}""", "login")
    assertEquals((e.msgCode, e.in1), ("login_failed", "E-Mail-Adresse oder Passwort ungültig."))
  }

  test("Kombiniertes Format (Stufe 1): msgCode-Felder gewinnen, WordPress-Felder werden überlesen") {
    val e = parseError("""{"msgCode":"rest_forbidden","in1":"Sorry, you are not allowed to do that.","in2":"","callStack":"",
                         |"code":"rest_forbidden","message":"Sorry, you are not allowed to do that.","data":{"status":401}}""".stripMargin, "save-aci")
    assertEquals((e.msgCode, e.in1, e.callStack), ("rest_forbidden", "Sorry, you are not allowed to do that.", "save-aci:"))
  }

  test("Unbekanntes Format bzw. kein JSON") {
    assertEquals(parseError("""{"error":"x"}""", "f").msgCode, "err00006.parseJson")
    assertEquals(parseError("<html>502</html>", "f").msgCode, "err00006.parseJson")
  }
