package shared.format

import shared.basic.AppError
import shared.model.*

/**
 * Fortschrittstabelle einer Schach-Spielphase im Schweizer System (Reiter „Ergebnisse“, zum Drucken): je Spieler eine
 * Zeile in der Reihenfolge der Tabelle, je Runde Gegner (als Platz in dieser Tabelle), Farbe und Ergebnis.
 *
 * Grundlage ist der TRF-Report ([[ChessPairing.report]]): Er enthält alle gespielten Runden mit Farben, kampflosen
 * Partien, Freilosen und Abwesenheiten sowie die Plätze nach den Feinwertungen ([[SwissStandings]]).
 */
object ChessCrosstable:

  /**
   * Partie eines Spielers in einer Runde.
   *
   * @param opponentRank Platz des Gegners in der Tabelle, 0 = kein Gegner (Freilos, abwesend)
   * @param color        Farbe (NoColor ohne Gegner und bei kampfloser Partie)
   * @param result       Ergebnis aus Sicht des Spielers, None = Partie noch offen
   */
  case class Cell(opponentRank: Int, color: Trf.Color, result: Option[Trf.Result])

  /**
   * Zeile der Fortschrittstabelle.
   *
   * @param sno     Teilnehmer
   * @param rank    Platz in der Tabelle
   * @param startNo Startnummer (Setzliste der Paarung)
   * @param title   FIDE-Titel, leer ohne Titel
   * @param cells   Partien je Runde (Index 0 = Runde 1)
   */
  case class Row(sno: SNO, rank: Int, startNo: Int, title: String, cells: Vector[Cell])

  /**
   * Zeilen der Fortschrittstabelle.
   *
   * @param stage   Spielphase im Schweizer System
   * @param comp    Wettbewerb
   * @param tourney Turnier (Spieler mit Titel)
   * @param cfg     Wertungssystem (Feinwertungen für die Plätze)
   * @return Zeilen nach Platz; leer, wenn die Spielphase kein Schweizer System ist
   */
  def rows(stage: Stage, comp: Competition, tourney: Tourney, cfg: shared.sport.SportConfig): Either[AppError, Seq[Row]] =
    stage.data match
      case StageData.SwissStage(state) =>
        val snos = ChessPairing.seeded(state).map(_.sno)
        ChessPairing.report(stage, comp, tourney, cfg).map { t =>
          val rankOf = t.players.map(p => p.startNo -> p.rank).toMap
          t.players.sortBy(p => (p.rank, p.startNo)).map { p =>
            Row(snos(p.startNo - 1), p.rank, p.startNo, p.title,
                p.games.map(g => Cell(if g.opponent > 0 then rankOf.getOrElse(g.opponent, 0) else 0, g.color, g.result)))
          }
        }
      case _ => Right(Seq())

  /**
   * Ergebnis als Zeichen: 1, ½, 0; kampflos + bzw. -; Freilos + (spielfrei), ½ (Halbpunkt-Freilos), 0 (abwesend).
   *
   * @param r Ergebnis
   * @return Zeichen
   */
  def resultText(r: Trf.Result): String = r match
    case Trf.Result.Win | Trf.Result.ForfeitWin | Trf.Result.PairingBye | Trf.Result.FullBye => if r.played then "1" else "+"
    case Trf.Result.Draw | Trf.Result.HalfBye                                              => "½"
    case Trf.Result.Loss | Trf.Result.ZeroBye                                              => "0"
    case Trf.Result.ForfeitLoss                                                            => "-"

  /**
   * Text einer Zelle: Platz des Gegners, Farbe und Ergebnis, z. B. „12w1“, „3s½“; kampflos „5+“ bzw. „5-“;
   * ohne Gegner „– +“ (spielfrei), „– ½“ (Halbpunkt-Freilos), „– 0“ (abwesend); offene Partie ohne Ergebnis „12w“.
   *
   * @param c     Zelle
   * @param white Kürzel für Weiß (z. B. "w")
   * @param black Kürzel für Schwarz (z. B. "s")
   * @return Text der Zelle
   */
  def cellText(c: Cell, white: String, black: String): String =
    val res = c.result.map(resultText).getOrElse("")
    if c.opponentRank <= 0 then s"– $res".trim
    else
      val col = c.color match
        case Trf.Color.White   => white
        case Trf.Color.Black   => black
        case Trf.Color.NoColor => ""
      s"${c.opponentRank}$col$res"
