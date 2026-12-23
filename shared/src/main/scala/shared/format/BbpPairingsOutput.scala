package shared.format

import shared.basic.AppError

/**
 * Auswertung der Paarungs-Engine bbpPairings (Schweizer System Schach, FIDE Dutch). Die Engine läuft im Client als
 * WebAssembly-Modul in einem Web Worker (services.BbpPairings, wp-plugin/lib/bbppairings); hier liegt der reine Teil:
 * Ausgabe von `-p` einlesen und Exit-Codes auf Fehlermeldungen abbilden.
 */
object BbpPairingsOutput:

  /** Exit-Codes der Engine (README von bbpPairings). */
  val ExitOk           = 0
  val ExitNoPairing    = 1
  val ExitUnexpected   = 2
  val ExitInvalidInput = 3
  val ExitTooLarge     = 4
  val ExitFileAccess   = 5

  /**
   * Eine Paarung der nächsten Runde.
   *
   * @param white Startnummer mit Weiß
   * @param black Startnummer mit Schwarz, 0 = Freilos für `white`
   */
  case class Pairing(white: Int, black: Int):
    /** Ist es ein Freilos (kein Gegner)? */
    def isBye: Boolean = black == 0

  /**
   * Liest die Ausgabe von `-p`: erste Zeile Anzahl der Paarungen, dann je Zeile „Weiß Schwarz“ (Startnummern,
   * Schwarz 0 = Freilos). Zeilenenden CR, LF oder CRLF.
   *
   * @param text Inhalt der Ausgabedatei
   * @return Paarungen in der Reihenfolge der Engine (Brettreihenfolge) oder err0273 bei ungültiger Ausgabe
   */
  def parse(text: String): Either[AppError, Seq[Pairing]] =
    val lines = text.split("\r\n|\r|\n").map(_.trim).filter(_.nonEmpty).toSeq
    def fail(why: String) = Left(AppError("err0273.chess.pairing.output", why))
    lines.headOption.flatMap(_.toIntOption) match
      case None => fail(s"count missing: '${lines.headOption.getOrElse("")}'")
      case Some(n) if n != lines.length - 1 => fail(s"count $n, lines ${lines.length - 1}")
      case Some(_) =>
        val pairs = lines.tail.map(_.split("\\s+").toSeq.map(_.toIntOption))
        pairs.zipWithIndex.collectFirst { case (p, i) if p.length != 2 || p.exists(_.isEmpty) => i } match
          case Some(i) => fail(s"line ${i + 2}: '${lines(i + 1)}'")
          case None =>
            val result = pairs.map(p => Pairing(p(0).get, p(1).get))
            val numbers = result.flatMap(p => if p.isBye then Seq(p.white) else Seq(p.white, p.black))
            if result.exists(p => p.white <= 0 || p.black < 0) then fail("invalid start number")
            else if numbers.distinct.length != numbers.length then fail("start number paired twice")
            else if result.count(_.isBye) > 1 then fail("more than one bye")
            else Right(result)

  /**
   * Fehler zu einem Exit-Code der Engine.
   *
   * @param code Exit-Code (≠ 0); -1 = Worker oder Modul nicht ladbar
   * @param log  Meldungen der Engine (stdout/stderr)
   * @return err0270 (keine Paarung), err0271 (ungültige Eingabe, mit Meldung) oder err0272 (sonstige, mit Code)
   */
  def error(code: Int, log: Seq[String]): AppError =
    val msg = log.map(_.trim).filter(_.nonEmpty).mkString(" ")
    code match
      case ExitNoPairing    => AppError("err0270.chess.pairing.none")
      case ExitInvalidInput => AppError("err0271.chess.pairing.input", msg)
      case _                => AppError("err0272.chess.pairing.failed", code.toString, msg)
