package services

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import shared.basic.AppError
import shared.format.{ ChessPairing, Trf }
import shared.model.*
import base.Logging

/**
 * Auslosung im Schweizer System über die Paarungs-Engine (Schach, `SportConfig.enginePairing`): schreibt die
 * Spielphase als TRF ([[ChessPairing.tournament]]), lässt die Engine im Worker paaren ([[BbpPairings.pair]]) und
 * übernimmt die Paarungen als Auslosung der nächsten Runde ([[ChessPairing.applyPairings]]). Die Spielphase wird nicht
 * gespeichert; das übernimmt der Aufrufer.
 */
object ChessDraw:

  /**
   * Wird die Spielphase über die Engine ausgelost?
   *
   * @param stage Spielphase
   * @return true bei Schweizer System und Wertungssystem mit Paarungs-Engine
   */
  def uses(stage: Stage): Boolean =
    stage.stageConfig.format == StageFormat.SW && shared.sport.Sports.get(stage.scoring).enginePairing

  /**
   * Lost die nächste Runde aus (Runde 1, solange es keine Spiele gibt).
   *
   * @param stage Spielphase im Schweizer System
   * @param comp  Wettbewerb (Namen und Wertungen der Teilnehmer)
   * @return Spielphase mit der Auslosung (Status AUS) oder Fehler (`err0270`–`err0275`)
   */
  def pairNext(stage: Stage, comp: Competition): Future[Either[AppError, Stage]] =
    val round = ChessPairing.nextRound(stage)
    ChessPairing.tournament(stage, comp.pants1Stage.toSeq) match
      case Left(err) => Future.successful(Left(err))
      case Right(t) if round > t.rounds => Future.successful(Left(AppError("err0275.chess.rounds.done", t.rounds.toString)))
      case Right(t) =>
        BbpPairings.pair(Trf.write(t)).map(_.map { pairings =>
          Logging.info(s"ChessDraw: Runde $round, ${pairings.size} Paarungen")
          ChessPairing.applyPairings(stage, round, pairings)
          stage
        })
