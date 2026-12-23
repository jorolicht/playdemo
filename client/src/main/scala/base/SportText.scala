package base

import shared.model.{ CompCategory, CompTyp, Competition }
import shared.sport.{ Name, RatingCfg, SportConfig, Sports, localized }

/**
 * Bezeichnungen aus dem Wertungssystem (Sportart, Formate, Stufen, Gewinnsätze) in der Sprache der Oberfläche.
 *
 * Die Namen stehen in den Dateien `shared/sports/<sport>_<nnn>.json` und nicht in den Message-Dateien, damit andere
 * Sportarten ihre eigenen Begriffe mitbringen (z. B. "Satz" im Tischtennis, "Leg" im Darts). Ohne Angabe des
 * Wertungssystems gilt das des ausgewählten Wettbewerbs ([[Sports.current]]).
 */
object SportText:

  private def lang: String = Global.lang

  /**
   * Format eines Wettbewerbs (z. B. "Einzel", "2er-Mannschaft").
   *
   * @param comp Wettbewerb
   * @return Name aus seinem Wertungssystem
   */
  def compTyp(comp: Competition): String = Sports.formatName(comp.scoring, comp.typ.formatId, lang)

  /**
   * Format ohne Wettbewerb (z. B. Auswahl beim Anlegen), aus der neuesten Version.
   *
   * @param typ Wettbewerbstyp
   * @return Name; Typen ohne Format (z. B. UNKN) mit ihrer Kennung
   */
  def typ(typ: CompTyp): String = Sports.latest.formatName(typ.formatId, lang).getOrElse(typ.toString)

  /**
   * Sportart eines Turniers bzw. Wettbewerbs.
   *
   * @param cat Kategorie (Kennung der Sportart)
   * @return Name aus dem Wertungssystem; ohne Wertungssystem (z. B. UNKNOWN) der Text aus den Messages
   */
  def category(cat: CompCategory): String = Sports.sportName(cat.toString, lang).getOrElse(Messages.gM(cat.msgCode))

  /**
   * Name einer Stufe.
   *
   * Die Kennungen des Tischtennis ("match", "set", "ball") gelten auch für andere Sportarten: Fehlt die Stufe, wird
   * die Stufe 0, 1 bzw. 2 Ebenen unter dem Spiel genommen (Pickleball: "set" = Game, "ball" = Punkt).
   *
   * @param id  Kennung (z. B. "ball", "set", "match")
   * @param cfg Wertungssystem
   * @return Singular, Plural und Kurzform; ohne Eintrag die Kennung
   */
  def level(id: String, cfg: SportConfig = Sports.current): Name =
    cfg.levelName(id, lang)
      .orElse(LevelDepth.get(id).flatMap(cfg.levelBelowMatch).map(_.name.localized(lang)).filter(_.one.nonEmpty))
      .getOrElse(Name(id))

  /** Abstand der Tischtennis-Stufen zur Spielstufe (für [[level]]). */
  private val LevelDepth: Map[String, Int] = Map("match" -> 0, "set" -> 1, "ball" -> 2)

  /**
   * Oberste Stufe eines Formats: bei Mannschaften die Begegnung, sonst das Spiel.
   *
   * @param formatId Kennung des Formats
   * @param cfg      Wertungssystem
   * @return Name der Stufe
   */
  def matchLevel(formatId: String, cfg: SportConfig = Sports.current): Name =
    cfg.forFormat(formatId).matchLevel.name.localized(lang)

  /**
   * Art eines Spiels in einer Mannschaftsbegegnung ("Einzel" bzw. "Doppel").
   *
   * @param double true bei einem Doppel
   * @param cfg    Wertungssystem
   * @return Name des Formats
   */
  def game(double: Boolean, cfg: SportConfig = Sports.current): String =
    val id = if double then "double" else "single"
    cfg.formatName(id, lang).getOrElse(id)

  /**
   * Auswahl der Gewinneinheiten eines Spiels (z. B. "3 Gewinnsätze").
   *
   * @param cfg Wertungssystem
   * @return (Gewinneinheiten, Bezeichnung), aufsteigend; ohne passende Varianten 2 bis 4 mit der Zahl; bei fester
   *         Anzahl (Schach: eine Partie aus 2 Halbpunkten) nur diese Anzahl mit dem Namen des Spiels
   */
  def winOptions(cfg: SportConfig = Sports.current): Seq[(Int, String)] =
    val ml = cfg.matchLevel
    val vs = cfg.winVariants.map((n, names) => (n, names.localized(lang).one)).filter(_._2.nonEmpty)
    if ml.kind == shared.sport.Level.Fixed then Seq((ml.count, cfg.levelName(ml.id, lang).map(_.one).getOrElse(ml.id)))
    else if vs.nonEmpty then vs
    else (2 to 4).map(n => (n, n.toString))

  // --- Spielstärke (TTR, DUPR …) des geladenen Turniers --------------------------------------------------------

  /** Mit [[withSport]] gesetzte Sportart (Seiten ohne geladenes Turnier, z. B. CompetitionNew). */
  private var sportOverride: Option[String] = None

  /**
   * Führt einen Block mit einer bestimmten Sportart statt der des geladenen Turniers aus: Spielstärke (Name,
   * Schrittweite, Platzhalter, Einlesen), [[isChess]] und die Ersetzung von „TTR“ in den Texten ([[Messages]]).
   *
   * @param sportId Kennung der Sportart (z. B. "CH")
   * @param body    Block (z. B. Rendern eines Templates)
   * @return Ergebnis des Blocks
   */
  def withSport[T](sportId: String)(body: => T): T =
    val before = sportOverride
    sportOverride = Some(sportId)
    try body finally sportOverride = before

  /** Sportart: mit [[withSport]] gesetzt, sonst die des geladenen Turniers (ohne Turnier: Standard-Sportart). */
  private def sportId: String = sportOverride.getOrElse {
    val t = services.TourneyDB.tourney
    if t == null then Sports.DefaultId else t.category.sportId
  }

  /** Spielstärke der Sportart des geladenen Turniers (ohne Turnier: Standard-Sportart). */
  def ratingCfg: RatingCfg = Sports.rating(sportId)

  /** Ist das geladene Turnier ein Schachturnier (Ergebnisse in Schachschreibweise, FIDE-ID)? */
  def isChess: Boolean =
    val id = sportId
    Sports.keys(id).nonEmpty && Sports.get(Sports.latestKey(id)).isChess

  /**
   * Wettbewerbstypen, die das Wertungssystem der Sportart kennt (`formats`), z. B. bei Schach nur Einzel.
   *
   * @return Typen in der Reihenfolge von [[CompTyp]]; unbekannte Sportart wie die Standard-Sportart
   */
  def compTypes: Seq[CompTyp] =
    val id  = sportId
    val cfg = Sports.get(Sports.latestKey(if Sports.keys(id).nonEmpty then id else Sports.DefaultId))
    CompTyp.values.toSeq.filter(t => cfg.formats.contains(t.formatId))

  /** Gibt es bei der Sportart des geladenen Turniers eine Spielstärke? (Badminton: nein, Eingabe und Anzeige ausgeblendet) */
  def ratingShown: Boolean = ratingCfg.available

  /** Voraussichtliche Veränderung der Spielstärke anzeigen (TTR ±), nur bei vorhandener Spielstärke. */
  def ratingEstimate: Boolean = ratingCfg.available && ratingCfg.estimate

  /** Name der Spielstärke (z. B. "TTR", "DUPR"). */
  def ratingName: String = ratingCfg.name.localized(lang).one

  /**
   * Gespeicherte Spielstärke zur Anzeige, Dezimaltrennzeichen der Sprache.
   *
   * @param v gespeicherte Zahl
   * @return z. B. "1450" bzw. "4,235"
   */
  def rating(v: Int): String = ratingCfg.format(v, if lang == "de" then "," else ".")

  /**
   * Optionale Spielstärke zur Anzeige.
   *
   * @param v gespeicherte Zahl
   * @return Text, "-" ohne Wert
   */
  def rating(v: Option[Int]): String = v.map(rating).getOrElse("-")

  /**
   * Grenzen der Spielstärke eines Wettbewerbs zur Anzeige.
   *
   * @param from Untergrenze (ohne Angabe 0)
   * @param to   Obergrenze (ohne Angabe "∞")
   * @return z. B. "0 - 1500" bzw. "3,000 - 3,500"
   */
  def ratingRange(from: Option[Int], to: Option[Int]): String =
    s"${rating(from.getOrElse(0))} - ${to.map(rating).getOrElse("∞")}"

  /**
   * Gespeicherte Spielstärke als Wert eines Eingabefelds (Punkt als Dezimaltrennzeichen).
   *
   * @param v gespeicherte Zahl
   * @return Text, leer ohne Wert
   */
  def ratingInput(v: Option[Int]): String = v.map(ratingCfg.format(_)).getOrElse("")

  /**
   * Liest eine eingegebene Spielstärke.
   *
   * @param s Eingabe (Komma oder Punkt)
   * @return gespeicherte Zahl, None bei leerer oder unlesbarer Eingabe
   */
  def parseRating(s: String): Option[Int] = ratingCfg.parse(s)

  /**
   * Platzhalter eines Eingabefelds: bei ganzzahliger Spielstärke (TTR) der bisherige Text, sonst der gültige Bereich
   * bzw. die Grenze (z. B. "2,000 – 8,000").
   *
   * @param ttrText Platzhalter für ganzzahlige Spielstärke
   * @param upper   nur für Grenzen: true = Obergrenze, false = Untergrenze; ohne Angabe der Bereich
   * @return Platzhalter
   */
  def ratingPlaceholder(ttrText: String, upper: Option[Boolean] = None): String =
    val c = ratingCfg
    if c.decimals == 0 then ttrText
    else
      val lo = rating(math.round(c.min * c.factor).toInt)
      val hi = rating(math.round(c.max * c.factor).toInt)
      upper match { case None => s"$lo – $hi"; case Some(true) => hi; case Some(false) => lo }

  /** Schrittweite für Eingabefelder (`step`), z. B. "1" bzw. "0.001". */
  def ratingStep: String = if ratingCfg.decimals == 0 then "1" else "0." + "0" * (ratingCfg.decimals - 1) + "1"
