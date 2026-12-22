package shared.format

import scala.collection.mutable.ArrayBuffer
import shared.basic.AppError
import shared.model.*

/**
 * Schweizer System über die Paarungs-Engine (Schach, [[shared.sport.SportConfig.enginePairing]]): Abbildung einer
 * Spielphase auf ein TRF-Turnier ([[Trf.Tournament]]) und der Paarungen der Engine zurück auf die Paarungen der
 * Spielphase ([[SwissPair]]).
 *
 * Startnummern sind die Plätze der Setzliste (`SwissSys.swPants` ohne Freilos und Platzhalter, nach Wertung sortiert),
 * Seite A eines Spiels hat Weiß. Ergebnisse: Halbpunkte 2:0 / 1:1 / 0:2 = 1-0 / ½-½ / 0-1, Freilos = `U`, nicht
 * angetreten (kampflos) = `+`/`-` ohne Farbe, Aufgabe = normale Niederlage.
 */
object ChessPairing:

  /**
   * Vorgeschlagene Rundenzahl: ⌈log2 n⌉ + 2, höchstens n - 1 (z. B. 8 Spieler 5, 30 Spieler 7, 100 Spieler 9).
   *
   * @param players Anzahl der Spieler
   * @return Rundenzahl (mindestens 1)
   */
  def defaultRounds(players: Int): Int =
    val log2 = Iterator.iterate(1)(_ * 2).indexWhere(_ >= math.max(1, players))
    math.max(1, math.min(players - 1, log2 + 2))

  /** Spieler der Setzliste (ohne Freilos und Platzhalter) in der Reihenfolge der Startnummern. */
  def seeded(state: SwissSys): Seq[SwissPlayer] =
    state.swPants.toSeq.filter(p => p != null && !p.sno.isBye && !p.sno.isNN)

  /**
   * Rundenzahl der Spielphase.
   *
   * @param state Schweizer System
   * @return eingestellte Rundenzahl, sonst [[defaultRounds]]
   */
  def rounds(state: SwissSys): Int = if state.rounds > 0 then state.rounds else defaultRounds(seeded(state).size)

  /**
   * Turnier mit allen gespielten Runden der Spielphase.
   *
   * @param stage Spielphase im Schweizer System
   * @param pants Teilnehmer des Wettbewerbs (Name, Wertung)
   * @return Turnier; Fehler `err0274.chess.pairing.open`, wenn eine Partie noch kein Ergebnis hat
   */
  def tournament(stage: Stage, pants: Seq[Pant]): Either[AppError, Trf.Tournament] = stage.data match
    case StageData.SwissStage(state) =>
      val players = seeded(state)
      val startNo = players.zipWithIndex.map((p, i) => p.sno -> (i + 1)).toMap
      val matches = stage.matches.toSeq.collect { case m: MEntrySw => m }
      val played  = matches.map(_.round).maxOption.getOrElse(0)
      matches.find(m => !m.finished).map(m => AppError("err0274.chess.pairing.open", m.round.toString)) match
        case Some(err) => Left(err)
        case None =>
          def game(sno: SNO, round: Int): Trf.Game =
            matches.find(m => m.round == round && (m.stNoA == sno || m.stNoB == sno)) match
              case None    => Trf.Game(0, Trf.Color.NoColor, Some(Trf.Result.ZeroBye))
              case Some(m) =>
                val isA = m.stNoA == sno
                val opp = if isA then m.stNoB else m.stNoA
                if opp.isBye then Trf.Game(0, Trf.Color.NoColor, Some(Trf.Result.PairingBye))
                else
                  val oppNo = startNo.getOrElse(opp, 0)
                  Walkover.parse(m.wo).filter(_._1 != Walkover.Retired) match
                    case Some((_, loserA)) =>
                      val won = loserA != isA
                      Trf.Game(oppNo, Trf.Color.NoColor, Some(if won then Trf.Result.ForfeitWin else Trf.Result.ForfeitLoss))
                    case None =>
                      val (own, other) = if isA then m.sets else m.sets.swap
                      val res = if own > other then Trf.Result.Win else if own < other then Trf.Result.Loss else Trf.Result.Draw
                      Trf.Game(oppNo, if isA then Trf.Color.White else Trf.Color.Black, Some(res))
          val trfPlayers = players.zipWithIndex.map { (p, i) =>
            val pant = pants.find(_.id == p.sno)
            Trf.Player(i + 1, pant.map(_.name).getOrElse(p.sno.toString), pant.map(_.rating).getOrElse(p.rating),
                       games = (1 to played).map(game(p.sno, _)).toVector)
          }
          Right(Trf.Tournament(stage.name, rounds(state),
                               if state.initialColor == "b" then Trf.Color.Black else Trf.Color.White, trfPlayers))
    case _ => Left(AppError("error.not_swiss_stage"))

  /**
   * Paarungen der Engine als Paarungen der Spielphase (Weiß = Seite A, Freilos = (id, -1)).
   *
   * @param state    Schweizer System
   * @param pairings Paarungen nach Startnummern ([[BbpPairingsOutput.parse]])
   * @return Paarungen mit den Kennungen aus `swPants`
   */
  def toSwissPairs(state: SwissSys, pairings: Seq[BbpPairingsOutput.Pairing]): ArrayBuffer[SwissPair] =
    val ids = seeded(state).map(_.id)
    def id(startNo: Int) = ids(startNo - 1)
    ArrayBuffer.from(pairings.map { p =>
      SwissPair(if p.isBye then (id(p.white), -1) else (id(p.white), id(p.black)), (0, 0), (0, 0))
    })

  /**
   * Nächste Runde der Spielphase (1 ohne Spiele).
   *
   * @param stage Spielphase
   * @return Rundennummer
   */
  def nextRound(stage: Stage): Int =
    stage.matches.toSeq.collect { case m: MEntrySw => m.round }.maxOption.getOrElse(0) + 1

  /**
   * Übernimmt die Paarungen der Engine als Auslosung einer Runde; die Spielphase steht danach auf "ausgelost" (AUS).
   *
   * @param stage    Spielphase im Schweizer System
   * @param round    Runde
   * @param pairings Paarungen nach Startnummern
   */
  def applyPairings(stage: Stage, round: Int, pairings: Seq[BbpPairingsOutput.Pairing]): Unit = stage.data match
    case StageData.SwissStage(state) =>
      while state.pairing.length < round do state.pairing += ArrayBuffer.empty[SwissPair]
      state.pairing(round - 1) = toSwissPairs(state, pairings)
      stage.status = StageStatus.AUS
    case _ => ()
