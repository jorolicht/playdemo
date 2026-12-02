package shared.utils

import shared.model.CttPerson

/**
 * Bewertung, wie gut ein Spieler des Turniers zu einer Person aus der click-TT-Datei passt (ClickTT → Update,
 * Vorbelegung und Kandidatenliste der Zuordnung).
 *
 * Grundlage ist die Ähnlichkeit von „Vorname Nachname“ (Levenshtein). Jahrgang und Verein trennen gleichnamige
 * Personen (z. B. Vater und Sohn): gleicher Jahrgang +0,1, abweichender Jahrgang −0,2, ähnlicher Verein +0,05.
 * Fehlt eine Angabe auf einer Seite, zählt sie nicht.
 */
object CttMatch:

  /** Mindestwert für die Kandidatenliste. */
  val CandidateMin = 0.25

  /** Mindestwert für die automatische Vorbelegung. */
  val PreselectMin = 0.4

  /** Zu- und Abschläge. */
  val SameYear  = 0.1
  val OtherYear = -0.2
  val SameClub  = 0.05

  /** Mindestähnlichkeit zweier Vereinsnamen für den Zuschlag. */
  val ClubMin = 0.8

  /**
   * Ähnlichkeit zweier Texte ohne Groß-/Kleinschreibung.
   *
   * @return 1 − Levenshtein-Abstand / Länge des längeren Texts, 1.0 bei Gleichheit
   */
  def similarity(s1: String, s2: String): Double =
    val a = s1.trim.toLowerCase
    val b = s2.trim.toLowerCase
    val maxLen = math.max(a.length, b.length)
    if a == b || maxLen == 0 then 1.0 else 1.0 - levenshtein(a, b).toDouble / maxLen

  /** Levenshtein-Abstand. */
  private def levenshtein(a: String, b: String): Int =
    var prev = Array.tabulate(b.length + 1)(identity)
    for i <- 1 to a.length do
      val cur = new Array[Int](b.length + 1)
      cur(0) = i
      for j <- 1 to b.length do
        cur(j) = if a(i - 1) == b(j - 1) then prev(j - 1) else 1 + math.min(prev(j - 1), math.min(prev(j), cur(j - 1)))
      prev = cur
    prev(b.length)

  /**
   * Bewertung einer Person für einen Spieler.
   *
   * @param fullName  „Vorname Nachname“ des Spielers
   * @param birthYear Jahrgang des Spielers
   * @param clubName  Verein des Spielers ("" = unbekannt)
   * @param xp        Person aus der click-TT-Datei
   * @return Bewertung, kann über 1 liegen (für die Reihenfolge); zur Anzeige [[percent]]
   */
  def score(fullName: String, birthYear: Option[Int], clubName: String, xp: CttPerson): Double =
    val name = similarity(fullName, s"${xp.firstname} ${xp.lastname}")
    val year = (birthYear.filter(_ > 0), xp.birthyear.trim.toIntOption.filter(_ > 0)) match
      case (Some(a), Some(b)) => if a == b then SameYear else OtherYear
      case _                  => 0.0
    val club = if clubName.trim.nonEmpty && xp.clubName.exists(c => similarity(clubName, c) >= ClubMin) then SameClub else 0.0
    name + year + club

  /** Bewertung als Prozent 0–100 für die Anzeige. */
  def percent(score: Double): Int = (score.max(0.0).min(1.0) * 100).toInt

  /**
   * Kandidaten für einen Spieler, beste zuerst.
   *
   * @return höchstens `max` Personen mit Bewertung über [[CandidateMin]]
   */
  def candidates(fullName: String, birthYear: Option[Int], clubName: String, persons: Seq[CttPerson], max: Int = 5): Seq[(CttPerson, Double)] =
    persons.map(xp => (xp, score(fullName, birthYear, clubName, xp))).filter(_._2 > CandidateMin).sortBy(-_._2).take(max)

  /**
   * Person für die automatische Vorbelegung.
   *
   * @return beste Person mit Bewertung über [[PreselectMin]]
   */
  def best(fullName: String, birthYear: Option[Int], clubName: String, persons: Seq[CttPerson]): Option[CttPerson] =
    candidates(fullName, birthYear, clubName, persons, 1).headOption.filter(_._2 > PreselectMin).map(_._1)
