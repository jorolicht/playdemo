package shared.utils

import shared.model.CttPerson

/**
 * Tests für die Bewertung der click-TT-Zuordnung ([[CttMatch]]): Tippfehler, gleichnamige Personen (Jahrgang,
 * Verein), fehlende Angaben, Schwellen.
 */
class CttMatchSuite extends munit.FunSuite:

  private def person(first: String, last: String, year: String, club: String, lic: String) =
    CttPerson(first, last, year, s"NU$lic", lic, 1, clubName = Some(club))

  private val vater = person("Hans", "Müller", "1960", "TSV Altdorf", "1")
  private val sohn  = person("Hans", "Müller", "1990", "TSV Altdorf", "2")
  private val other = person("Hans", "Müller", "1975", "TTC Neustadt", "3")
  private val all   = Seq(vater, sohn, other)

  test("Ähnlichkeit: gleich 1.0, Tippfehler hoch, anderer Name niedrig, ohne Groß-/Kleinschreibung") {
    assertEquals(CttMatch.similarity("Robert Lichtenegger", "robert lichtenegger"), 1.0)
    assert(CttMatch.similarity("Robert Lichteneger", "Robert Lichtenegger") > 0.9)
    assert(CttMatch.similarity("Anna Huber", "Robert Lichtenegger") < 0.4)
  }

  test("Gleichnamige: der Jahrgang entscheidet") {
    assertEquals(CttMatch.best("Hans Müller", Some(1990), "", all), Some(sohn))
    assertEquals(CttMatch.best("Hans Müller", Some(1960), "", all), Some(vater))
    assertEquals(CttMatch.candidates("Hans Müller", Some(1990), "", all).map(_._1).head, sohn)
  }

  test("Gleichnamige ohne Jahrgang: der Verein entscheidet") {
    assertEquals(CttMatch.best("Hans Müller", None, "TTC Neustdt", all), Some(other))
  }

  test("Tippfehler in Name und Verein: richtige Person unter Gleichnamigen (Nachmeldungen)") {
    val p = Seq(person("Robert", "Lichtenegger", "1963", "TTC Freising", "9"), person("Josef", "Lichtenegger", "1969", "TTC Freising", "8"))
    assertEquals(CttMatch.best("Robert Lichteneger", Some(1963), "TTC Freisng", p).map(_.licenceNr), Some("9"))
    assertEquals(CttMatch.best("Josef Lichtennegger", None, "TTC Freising", p).map(_.licenceNr), Some("8"))
  }

  test("Fehlende bzw. ungültige Jahrgänge zählen nicht; Anzeige 0–100 %") {
    val noYear = person("Hans", "Müller", "0", "", "4")
    assertEquals(CttMatch.score("Hans Müller", Some(1990), "", noYear), 1.0)
    assertEquals(CttMatch.percent(CttMatch.score("Hans Müller", Some(1990), "TSV Altdorf", sohn)), 100)
    assertEquals(CttMatch.percent(-0.3), 0)
  }

  test("Keine Vorbelegung unter der Schwelle") {
    assertEquals(CttMatch.best("Anna Huber", None, "", all), None)
  }
