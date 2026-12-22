package pages
package Stage

import org.scalajs.dom
import org.scalajs.dom.raw.HTMLElement
import org.scalajs.dom.Event
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import base.*
import shared.model.*
import shared.format.*
import dialogs.DlgMsgbox
import scala.collection.mutable.ArrayBuffer
import shared.sport.localized

/**
 * Usecase/Page for entering results of group matches in a stage.
 * Organizes matches by round, validates short-entry set results,
 * updates match statuses according to dependencies, and manages printing.
 */
object StageInput extends BasePage with JsWrapper with services.ComWrapper:
  def name = PageNameTyp("StageInput")

  // HtmlId definitions for Twirl-bindable actions
  val PrintSrzBtn:    HtmlId = genId(name)
  val SaveMatchBtn:   HtmlId = genId(name)
  val DeleteMatchBtn: HtmlId = genId(name)
  val InfoMatchBtn:   HtmlId = genId(name)
  val SchiriBtn:      HtmlId = genId(name)
  val BtnStartNextRound: HtmlId = genId(name)
  val BtnDemoScores:     HtmlId = genId(name)
  /** Schach: Ergebnisknopf 1-0 / ½-½ / 0-1 (Suffix gameNo_w, gameNo_d, gameNo_b). */
  val ChessBtn:          HtmlId = genId(name)

  // Mannschaften: Aufstellung (Suffix gameNo_side), Auf-/Zuklappen und Start (gameNo),
  // Spiel speichern/löschen/Info (gameNo_no)
  val LineupBtn:    HtmlId = genId(name)
  val TngBtn:       HtmlId = genId(name)
  val TeamStartBtn: HtmlId = genId(name)
  val TeamSaveBtn:  HtmlId = genId(name)
  val TeamDelBtn:   HtmlId = genId(name)
  val TeamInfoBtn:  HtmlId = genId(name)
  val TeamSchiriBtn: HtmlId = genId(name)

  /** Aufgeklappte Begegnungen (Stage-Id, Spielnummer), bleibt beim Neuzeichnen erhalten. */
  var expanded: Set[(Int, Int)] = Set()

  def render(param: String = ""): Boolean = 
    Global.currentSelection.stage match
      case Some(r0) => 
        comps.ContextHeader.render()
        // Ausgeschiedene Spieler (Aufgabe/kampflos) in offenen Spielen kampflos werten (WO-Regeln)
        Global.currentSelection.competition.foreach(applyAutoWalkovers)
        val r = Global.currentSelection.stage.getOrElse(r0)
        val comp = Global.currentSelection.competition
        val pants = comp.map(_.pants1Stage.toSeq).getOrElse(Seq.empty)
        
        val matches = r.matches.toSeq.map { m =>
          (m, formatSnoName(m.stNoA, pants), formatSnoName(m.stNoB, pants))
        }

        setMain(cviews.comps.html.StageLayout(r, "INP")(cviews.pages.Stage.html.StageInput(r, matches)))
        
        // Setup initial validation states and input change listeners
        attachInputListeners(r)
        startRunningTimer()
        true
      case None => 
        stopRunningTimer()
        debug("StageInput: No stage selected, redirecting to Competition Info")
        loadPage(CompetitionInfo.name, "")
        false

  override def handleEvent(elem: HTMLElement, event: Event): Unit = 
    HtmlId(elem.id) match
      case id if id.id.startsWith(PrintSrzBtn.id) =>
        val roundNo = elem.id.substring(PrintSrzBtn.id.length + 1).toInt
        loadPage(PageNameTyp("StageScoreSheet"), s"round_$roundNo")
      case id if id.id.startsWith(SaveMatchBtn.id) =>
        val gameNo = elem.id.substring(SaveMatchBtn.id.length + 1).toInt
        saveMatchResult(gameNo)
      case id if id.id.startsWith(DeleteMatchBtn.id) =>
        val gameNo = elem.id.substring(DeleteMatchBtn.id.length + 1).toInt
        deleteMatchResult(gameNo)
      case id if id.id.startsWith(InfoMatchBtn.id) =>
        val gameNo = elem.id.substring(InfoMatchBtn.id.length + 1).toInt
        showMatchInfo(gameNo)
      case id if id.id.startsWith(ChessBtn.id + "-") =>
        id.id.substring(ChessBtn.id.length + 1).split('_') match
          case Array(g, r) => g.toIntOption.foreach(setChessResult(_, r))
          case _           => ()
      case id if id.id.startsWith(SchiriBtn.id) =>
        val gameNo = elem.id.substring(SchiriBtn.id.length + 1).toInt
        loadPage(PageNameTyp("StageScoreSheet"), gameNo.toString)
      case `BtnStartNextRound` =>
        startNextSwissRound()
      case `BtnDemoScores` =>
        setRandomScores()
      case id if id.id.startsWith(LineupBtn.id + "-") =>
        val Array(gameNo, side) = elem.id.substring(LineupBtn.id.length + 1).split('_').map(_.toInt)
        editLineup(gameNo, side)
      case id if id.id.startsWith(TngBtn.id + "-") =>
        toggleEncounter(elem.id.substring(TngBtn.id.length + 1).toInt)
      case id if id.id.startsWith(TeamStartBtn.id + "-") =>
        startEncounter(elem.id.substring(TeamStartBtn.id.length + 1).toInt)
      case id if id.id.startsWith(TeamSchiriBtn.id + "-") =>
        loadPage(PageNameTyp("StageScoreSheet"), s"team_${elem.id.substring(TeamSchiriBtn.id.length + 1)}")
      case id if id.id.startsWith(TeamInfoBtn.id + "-") =>
        val Array(gameNo, no) = elem.id.substring(TeamInfoBtn.id.length + 1).split('_').map(_.toInt)
        showSubGameInfo(gameNo, no)
      case id if id.id.startsWith(TeamSaveBtn.id + "-") =>
        val Array(gameNo, no) = elem.id.substring(TeamSaveBtn.id.length + 1).split('_').map(_.toInt)
        saveSubGame(gameNo, no)
      case id if id.id.startsWith(TeamDelBtn.id + "-") =>
        val Array(gameNo, no) = elem.id.substring(TeamDelBtn.id.length + 1).split('_').map(_.toInt)
        deleteSubGame(gameNo, no)
      case _ =>

  // --- Begriffe der (deutschsprachigen) Infoboxen aus dem Wertungssystem des Wettbewerbs ---

  /** Spielort, z. B. "Tisch" bzw. "Court". */
  private def placeDe: shared.sport.Name = shared.sport.Sports.current.place.localized("de")

  /** Stufe unter dem Spiel, z. B. "Satz/Sätze" bzw. "Game/Games". */
  private def setDe: shared.sport.Name =
    shared.sport.Sports.current.levelBelowMatch(1).map(_.name.localized("de")).getOrElse(shared.sport.Name("Satz", "Sätze"))

  /** Bezeichnung der Einzelergebnisse, z. B. "Satzstände" bzw. "Game-Stände". */
  private def setScoresDe: String = if setDe.one == "Satz" then "Satzstände" else s"${setDe.one}-Stände"

  /**
   * Bezeichnung einer Zeile der Infobox, auf 16 Zeichen aufgefüllt.
   *
   * @param label Bezeichnung
   * @return z. B. "Tisch:          "
   */
  private def infoLabel(label: String): String = s"${label}:".padTo(16, ' ')

  /**
   * Name eines Teilnehmers in der Ergebniseingabe.
   *
   * Einzel: „Nachname, Vorname“; länger als 20 Zeichen mit gekürztem Vornamen („Nachname, V.“, [[shared.utils.PlayerName.short]]).
   * Doppel: Vornamen „Vorname1/Vorname2“. Mannschaft: Name der Mannschaft.
   *
   * @param sno   Startnummer
   * @param pants Teilnehmer des Wettbewerbs
   * @return Name für die Anzeige
   */
  def formatSnoName(sno: SNO, pants: Seq[Pant]): String =
    if (sno.isNN) gMP("not_determined")
    else if (sno.isBye) gMP("bye")
    else
      pants.find(_.id == sno) match
        case Some(p) if sno.isTeam => p.name
        case Some(p) =>
          if (sno.isDouble) {
            val (id1, id2) = sno.doubleId
            val tourney = services.TourneyDB.tourney
            val p1Opt = tourney.players.find(_.id == id1)
            val p2Opt = tourney.players.find(_.id == id2)
            (p1Opt, p2Opt) match
              case (Some(pl1), Some(pl2)) =>
                s"${pl1.firstName}/${pl2.firstName}"
              case _ =>
                p.name.replace(" / ", "/")
          } else {
            services.TourneyDB.tourney.players.find(pl => pl != null && pl.id == sno.singleId) match
              case Some(pl) => shared.utils.PlayerName.short(pl.lastName, pl.firstName)
              case None     =>
                val parts = p.name.split(",", 2).map(_.trim)
                if (parts.length == 2) shared.utils.PlayerName.short(parts(0), parts(1)) else p.name
          }
        case None =>
          sno.toString

  /**
   * Voller Name eines Teilnehmers (Spielinfo-Dialog): Einzel „Nachname, Vorname“, Doppel „Nachname, Vorname /
   * Nachname, Vorname“, Mannschaft mit ihrem Namen.
   *
   * @param sno   Startnummer
   * @param pants Teilnehmer des Wettbewerbs
   * @return Name für die Anzeige
   */
  def fullSnoName(sno: SNO, pants: Seq[Pant]): String =
    val players = services.TourneyDB.tourney.players
    def full(id: PlayerId) = players.find(pl => pl != null && pl.id == id).map(pl => shared.utils.PlayerName.full(pl.lastName, pl.firstName))
    if (sno.isNN) gMP("not_determined")
    else if (sno.isBye) gMP("bye")
    else if (sno.isTeam) pants.find(_.id == sno).map(_.name).getOrElse(sno.toString)
    else if (sno.isDouble) {
      val (a, b) = sno.doubleId
      (full(a), full(b)) match
        case (Some(n1), Some(n2)) => s"$n1 / $n2"
        case _                    => pants.find(_.id == sno).map(_.name).getOrElse(sno.toString)
    }
    else full(sno.singleId).orElse(pants.find(_.id == sno).map(_.name)).getOrElse(sno.toString)

  /**
   * Name eines Spielers bzw. Doppels in einem Spiel einer Begegnung (Startnummer aus der Aufstellung).
   *
   * @param sno Startnummer: Einzel, Doppel oder `[0]` für eine nicht besetzte Position
   * @return Nachname, "Nachname/Nachname" oder Hinweis "fehlt"
   */
  def formatPlayerSno(sno: SNO): String =
    val players = services.TourneyDB.tourney.players
    def last(id: PlayerId) = players.find(_.id == id).map(_.lastName).getOrElse(s"[${id.value}]")
    if (sno.isNN) gMP("player_missing")
    else if (sno.isDouble) { val (a, b) = sno.doubleId; s"${last(a)}/${last(b)}" }
    else players.find(_.id == sno.singleId).map(_.displayName).getOrElse(sno.toString)

  /** Wettbewerb und Spielsystem, wenn die gewählte Stage zu einem Mannschaftswettbewerb gehört. */
  private def teamContext: Option[(Stage, Competition, shared.sport.EncounterCfg)] =
    for
      stage <- Global.currentSelection.stage
      comp  <- Global.currentSelection.competition
      cfg   <- TeamEncounter.configFor(comp, stage.encSystem)
    yield (stage, comp, cfg)

  /** true, wenn Ergebnisse der Stage geändert werden dürfen. */
  private def canEdit(stage: Stage, comp: Competition): Boolean =
    comp.status != CompStatus.FIN && stage.status == StageStatus.EIN && base.Global.hasTourneyAccess(services.TourneyDB.tourney)

  /**
   * true, wenn Ergebnisse der Stage gelöscht werden dürfen; anders als bei der Eingabe auch in einer beendeten Stage
   * (wie bei Einzelspielen, siehe [[deleteMatchResult]]).
   */
  private def canDelete(stage: Stage, comp: Competition): Boolean =
    comp.status != CompStatus.FIN && (stage.status == StageStatus.EIN || stage.status == StageStatus.FIN) &&
      base.Global.hasTourneyAccess(services.TourneyDB.tourney)

  /**
   * Speichert die Stage nach einer Änderung an einer Begegnung und zeichnet die Seite neu.
   *
   * @param stage Stage
   * @param res   Ergebnis der Änderung
   */
  private def saveTeamChange(stage: Stage, res: Either[AppError, List[Int]]): Unit =
    res match
      case Left(err) => DlgMsgbox.showError(err, gMP("team_error"))
      case Right(_) =>
        services.TourneyDB.tourney.updateStage(stage) match
          case Right(updated) =>
            Global.currentSelection = Global.currentSelection.copy(stage = Some(updated))
            render()
          case Left(err) => error(s"StageInput: Failed to save encounter: ${err.msgCode}")

  /**
   * Klappt die Spiele einer Begegnung auf oder zu.
   *
   * @param gameNo Spielnummer der Begegnung
   */
  def toggleEncounter(gameNo: Int): Unit =
    Global.currentSelection.stage.foreach { stage =>
      val key = (stage.id.value, gameNo)
      val open = !expanded.contains(key)
      expanded = if (open) expanded + key else expanded - key
      val rows = dom.document.querySelectorAll(s".enc-sub-$gameNo")
      val icon = dom.document.getElementById(s"tng-icon-$gameNo")
      for (i <- 0 until rows.length) {
        val row = rows.item(i).asInstanceOf[dom.Element]
        if (open) row.classList.remove("d-none") else row.classList.add("d-none")
      }
      if (icon != null) icon.setAttribute("class", if (open) "bi bi-caret-down-fill" else "bi bi-caret-right-fill")
    }

  /**
   * Öffnet die Aufstellung einer Mannschaft und erzeugt danach die Spiele der Begegnung neu.
   *
   * @param gameNo Spielnummer der Begegnung
   * @param side   0 = Mannschaft A, 1 = Mannschaft B
   */
  def editLineup(gameNo: Int, side: Int): Unit =
    teamContext.foreach { case (stage, comp, cfg) =>
      if (canEdit(stage, comp)) {
        val m    = stage.getMatch(gameNo)
        val sno  = if (side == 0) m.stNoA else m.stNoB
        val enc  = stage.encounters.find(_.gameNo == gameNo)
        comp.teams.find(_.id == sno.teamId).foreach { team =>
          dialogs.DlgLineup.show(cfg, side, team, services.TourneyDB.tourney.players.toSeq, enc.map(_.lineup(side)).getOrElse(Lineup()),
                                  readOnly = enc.exists(TeamEncounter.isStarted)).map {
            case Right(lineup) =>
              expanded = expanded + ((stage.id.value, gameNo))
              saveTeamChange(stage, TeamEncounter.setLineup(stage, comp, gameNo, side, lineup))
            case Left(_) => ()
          }
        }
      }
    }

  /**
   * Startet eine Begegnung (beide Aufstellungen abgegeben); danach sind die Eingaben der Einzel und Doppel möglich.
   *
   * @param gameNo Spielnummer der Begegnung
   */
  def startEncounter(gameNo: Int): Unit =
    teamContext.foreach { case (stage, comp, _) =>
      if (canEdit(stage, comp)) {
        val m = stage.getMatch(gameNo)
        if (m.startTime == null || m.startTime.trim.isEmpty) m.startTime = nowTimestamp()
        expanded = expanded + ((stage.id.value, gameNo))
        saveTeamChange(stage, TeamEncounter.start(stage, comp.typ, gameNo))
      }
    }

  /**
   * Zeigt die Informationen zu einem Spiel (Einzel/Doppel) einer Begegnung.
   *
   * @param gameNo Spielnummer der Begegnung
   * @param no     Nummer des Spiels in der Begegnung
   */
  def showSubGameInfo(gameNo: Int, no: Int): Unit =
    teamContext.foreach { case (stage, comp, cfg) =>
      stage.encounters.find(_.gameNo == gameNo).flatMap(_.games.find(_.no == no)).foreach { g =>
        val m     = stage.getMatch(gameNo)
        val pants = comp.pants1Stage.toSeq
        val pos   = cfg.games.lift(no - 1).map(c => s" (${c.home}–${c.away})").getOrElse("")
        val status = g.status match
          case MEntry.MS_BLOCK => gMP("game_blocked")
          case MEntry.MS_SKIP  => gMP("game_skipped")
          case MEntry.MS_FIX   => gMP("game_walkover")
          case MEntry.MS_FIN   => "Beendet"
          case _               => "Bereit"
        def orDash(s: String) = if (s == null || s.trim.isEmpty) "-" else s
        val body =
          s"""Spiel-Nr:       $gameNo.$no
             |Wettbewerb:     ${comp.name}
             |Begegnung:      ${formatSnoName(m.stNoA, pants)}  vs  ${formatSnoName(m.stNoB, pants)}
             |Spiel:          ${SportText.game(g.double)}$pos
             |Paarung:        ${formatPlayerSno(g.snoA)}  vs  ${formatPlayerSno(g.snoB)}
             |${infoLabel(placeDe.one)}${orDash(g.playfield)}
             |Status:         $status
             |${infoLabel(setDe.plural)}${g.sets._1}:${g.sets._2} (${setScoresDe}: ${orDash(g.result.replace("·", ", "))})""".stripMargin
        DlgMsgbox.show(body, gMP("sub_info_title", s"$gameNo.$no"), List(shared.BoxButton.Ok))
      }
    }

  /**
   * Speichert den Tisch eines Spiels einer Begegnung (ohne Neuzeichnen).
   *
   * @param gameNo Spielnummer der Begegnung
   * @param no     Nummer des Spiels
   * @param table  Tisch
   */
  private def updateSubGameTable(gameNo: Int, no: Int, table: String): Unit =
    teamContext.foreach { case (stage, comp, _) =>
      if (canEdit(stage, comp)) {
        stage.encounters.find(_.gameNo == gameNo).flatMap(_.games.find(_.no == no)).foreach { g =>
          g.playfield = table
          services.TourneyDB.tourney.updateStage(stage) match
            case Right(updated) => Global.currentSelection = Global.currentSelection.copy(stage = Some(updated))
            case Left(err)      => error(s"StageInput: Failed to save table: ${err.msgCode}")
        }
      }
    }

  /**
   * Liest die Satzeingaben eines Spiels einer Begegnung.
   *
   * @param gameNo Spielnummer der Begegnung
   * @param no     Nummer des Spiels in der Begegnung
   * @param winSets Gewinnsätze
   * @return (gültig und entschieden, Satzstand, Ergebnis in Schnelleingabe)
   */
  private def readSubInputs(gameNo: Int, no: Int, winSets: Int): (Boolean, (Int, Int), String) =
    val inputs = (1 to winSets * 2 - 1).map { setNo =>
      val el = dom.document.getElementById(s"tin_${gameNo}_${no}_$setNo").asInstanceOf[dom.html.Input]
      if (el != null) el.value.trim else ""
    }.filter(_.nonEmpty)
    val parsed = inputs.map(parseSetInput)
    var (a, b) = (0, 0)
    var decidedAt = -1
    parsed.zipWithIndex.foreach { case (r, i) =>
      r.foreach { case (x, y) => if (decidedAt < 0) { if (x > y) a += 1 else b += 1; if (a == winSets || b == winSets) decidedAt = i } }
    }
    val ok = parsed.forall(_.isDefined) && decidedAt == inputs.length - 1
    (ok, (a, b), inputs.mkString("·"))

  /**
   * Prüft die Eingaben eines Spiels einer Begegnung und schaltet den Speichern-Button.
   *
   * @param stage  Stage
   * @param gameNo Spielnummer der Begegnung
   * @param no     Nummer des Spiels
   */
  private def checkSubValidity(stage: Stage, gameNo: Int, no: Int): Unit =
    val (ok, (a, b), result) = readSubInputs(gameNo, no, stage.noWinSets)
    val stored  = stage.encounters.find(_.gameNo == gameNo).flatMap(_.games.find(_.no == no)).map(_.result).getOrElse("")
    val saveBtn = dom.document.getElementById(s"${TeamSaveBtn.id}-${gameNo}_$no").asInstanceOf[dom.html.Button]
    val badge   = dom.document.getElementById(s"tsets_${gameNo}_$no").asInstanceOf[dom.html.Element]
    if (saveBtn != null) saveBtn.disabled = !(ok && result != stored)
    if (badge != null) {
      badge.textContent = if (a + b > 0) s"$a:$b" else ""
      badge.className = if (ok) "badge bg-success text-white" else "badge bg-light text-dark border"
    }

  /**
   * Speichert das Ergebnis eines Spiels einer Begegnung.
   *
   * @param gameNo Spielnummer der Begegnung
   * @param no     Nummer des Spiels
   */
  def saveSubGame(gameNo: Int, no: Int): Unit =
    teamContext.foreach { case (stage, comp, _) =>
      if (canEdit(stage, comp)) {
        val (ok, sets, result) = readSubInputs(gameNo, no, stage.noWinSets)
        if (ok) {
          val m = stage.getMatch(gameNo)
          if (m.startTime == null || m.startTime.trim.isEmpty) m.startTime = nowTimestamp()
          val res = TeamEncounter.inputGame(stage, comp.typ, gameNo, no, sets, result)
          if (stage.getMatch(gameNo).finished) {
            stage.getMatch(gameNo).endTime = nowTimestamp()
            sendMatchboardUpdate("finish", m.playfield, m, stage)
          }
          saveTeamChange(stage, res)
        }
      }
    }

  /**
   * Löscht das Ergebnis eines Spiels einer Begegnung.
   *
   * @param gameNo Spielnummer der Begegnung
   * @param no     Nummer des Spiels
   */
  def deleteSubGame(gameNo: Int, no: Int): Unit =
    teamContext.foreach { case (stage, comp, _) =>
      if (canDelete(stage, comp)) saveTeamChange(stage, TeamEncounter.inputGame(stage, comp.typ, gameNo, no, (0, 0), ""))
      else debug(s"StageInput: delete of game $gameNo.$no not allowed (stage ${stage.status}, competition ${comp.status})")
    }

  /**
   * Standardaufstellung für Demo-Ergebnisse: Stammspieler der Reihe nach in die Einzel, in die Doppel jeweils die
   * nächsten zwei Spieler (D1 = Spieler 1+2, D2 = 3+4, …), damit jeder Spieler nur ein Doppel spielt. Reicht der Kader
   * nicht, wird von vorn weitergezählt.
   *
   * @param cfg  Spielsystem
   * @param side 0 = Heim, 1 = Gast
   * @param team Mannschaft
   */
  private def defaultLineup(cfg: shared.sport.EncounterCfg, side: Int, team: Team): Lineup =
    val singles = cfg.sidePositions(side).filterNot(cfg.isDoublePos(side, _))
    val doubles = cfg.sidePositions(side).filter(cfg.isDoublePos(side, _))
    val n       = team.players.length
    def pair(i: Int): Seq[PlayerId] = if n < 2 then team.players else Seq(team.players((2 * i) % n), team.players((2 * i + 1) % n))
    Lineup((singles.zip(team.players).map { case (pos, id) => pos -> Seq(id) } ++
            doubles.zipWithIndex.map { case (pos, i) => pos -> pair(i) }).toMap)

  /**
   * Trägt zufällige Ergebnisse in offene Begegnungen ein (Demo).
   *
   * @param stage Stage
   * @param comp  Wettbewerb
   * @param cfg   Spielsystem
   * @param roundOpt nur diese Runde
   * @return true, wenn mindestens eine Begegnung geändert wurde
   */
  private def setRandomTeamScores(stage: Stage, comp: Competition, cfg: shared.sport.EncounterCfg, roundOpt: Option[Int]): Boolean =
    var changed = false
    stage.matches.filter(m => m != null && !m.finished && m.stNoA.isTeam && m.stNoB.isTeam && roundOpt.forall(_ == m.round)).foreach { m =>
      for (side <- 0 to 1) {
        val done = stage.encounters.find(_.gameNo == m.gameNo).exists(_.lineup(side).done)
        if (!done) {
          val sno = if (side == 0) m.stNoA else m.stNoB
          comp.teams.find(_.id == sno.teamId).foreach { t =>
            TeamEncounter.setLineup(stage, comp, m.gameNo, side, defaultLineup(cfg, side, t))
          }
        }
      }
      if (stage.encounters.find(_.gameNo == m.gameNo).exists(e => !TeamEncounter.isStarted(e)))
        TeamEncounter.start(stage, comp.typ, m.gameNo)
      stage.encounters.find(_.gameNo == m.gameNo).foreach { e =>
        e.games.filter(_.status == MEntry.MS_READY).map(_.no).foreach { no =>
          if (e.games.find(_.no == no).exists(_.status == MEntry.MS_READY)) {
            val (sets, result) = generateRandomMatchResult(if (stage.noWinSets > 0) stage.noWinSets else shared.sport.Sports.current.matchLevel.toWin)
            TeamEncounter.inputGame(stage, comp.typ, m.gameNo, no, sets, result)
            changed = true
          }
        }
      }
      if (stage.getMatch(m.gameNo).finished) {
        val fm = stage.getMatch(m.gameNo)
        if (fm.startTime == null || fm.startTime.trim.isEmpty) fm.startTime = nowTimestamp()
        fm.endTime = nowTimestamp()
      }
    }
    changed

  /**
   * Prints the referee sheets (Schiedsrichterzettel) for the specified round.
   * Hides all unnecessary admin UI elements during printing.
   */
  def printRound(roundNo: Int): Unit =
    val body = dom.document.body
    val roundEl = dom.document.getElementById(s"round-section-$roundNo")
    if (roundEl != null) {
      body.classList.add("print-active")
      roundEl.classList.add("active-print")
      dom.window.print()
      dom.window.setTimeout(() => {
        body.classList.remove("print-active")
        roundEl.classList.remove("active-print")
      }, 500)
    }

  /**
   * Saves the entered match results. Parses set inputs, propagates status updates
   * through dependencies, and updates the stage in the backend.
   */
  def saveMatchResult(gameNo: Int): Unit =
    Global.currentSelection.stage.foreach { stage =>
      val comp = Global.currentSelection.competition.get
      val isFin = comp.status == CompStatus.FIN || stage.status != StageStatus.EIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)
      if (isFin) {
        debug("StageInput: Cannot save match result because stage is not in EIN status, competition is finalized, or user has no write access.")
      } else {
        val winSets = stage.noWinSets
        val inputs = (1 to (winSets * 2) - 1).map { setNo =>
          val el = dom.document.getElementById(s"input_${gameNo}_$setNo").asInstanceOf[dom.html.Input]
          if (el != null) el.value.trim else ""
        }.filter(_.nonEmpty)
        
        var aWins = 0
        var bWins = 0
        val parsedBalls = ArrayBuffer[String]()
        
        if (StageHelper.directScore) {
          // direkte Eingabe (Darts): nur der Stand, keine Einzelergebnisse
          directInput(gameNo, winSets).foreach { case (a, b) => aWins = a; bWins = b }
        } else inputs.foreach { inp =>
          parseSetInput(inp).foreach { case (aPoints, bPoints) =>
            if (aPoints > bPoints) aWins += 1 else bWins += 1
            parsedBalls += inp
          }
        }
        
        val playfieldInput = dom.document.getElementById(s"table_$gameNo").asInstanceOf[dom.html.Input]
        val playfieldVal = if (playfieldInput != null) playfieldInput.value.trim else ""
        stage.inputMatch(gameNo, (aWins, bWins), parsedBalls.mkString("·"), "", playfieldVal) match {
          case Left(err) => error(s"StageInput: inputMatch failed: ${err.msgCode}")
          case Right(triggered) =>
            stage.matches.find(_.gameNo == gameNo).foreach { m =>
              if (m.startTime == null || m.startTime.trim.isEmpty) {
                m.startTime = nowTimestamp()
              }
              m.endTime = nowTimestamp()
              sendMatchboardUpdate("finish", playfieldVal, m, stage)
            }
            services.TourneyDB.tourney.updateStage(stage) match {
              case Right(updatedStage) =>
                Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))

                // Reset the info button class in the DOM in case it was blinking
                val infoBtn = dom.document.getElementById(s"${InfoMatchBtn.id}-$gameNo").asInstanceOf[dom.html.Button]
                if (infoBtn != null) {
                  infoBtn.className = "btn btn-outline-info"
                }

                if (updatedStage.status == StageStatus.FIN) {
                  render()
                } else {
                  // Disable save button, stop running time, and update colors without full page re-render
                  val saveBtn = dom.document.getElementById(s"${SaveMatchBtn.id}-$gameNo").asInstanceOf[dom.html.Button]
                  if (saveBtn != null) saveBtn.disabled = true
                  val timeCell = dom.document.getElementById(s"running-time-$gameNo").asInstanceOf[dom.raw.HTMLElement]
                  if (timeCell != null) {
                    timeCell.setAttribute("data-status", MEntry.MS_FIN.toString)
                    timeCell.textContent = "-"
                  }
                  updateColors(updatedStage)
                }
              case Left(err) =>
                error(s"StageInput: Failed to save match result: ${err.msgCode}")
            }
        }
      }
    }

  /**
   * Doppeltes K.-o.: Hängen an einem Spiel der Gewinnerrunde bereits gespielte Spiele der Verliererrunde?
   * Dann werden diese beim Löschen des Ergebnisses ebenfalls zurückgesetzt (Hinweis in der Rückfrage).
   *
   * @param stage  Stage des Spiels
   * @param gameNo Spielnummer
   * @return true, wenn ein Spieler des Spiels in der Verliererrunde schon ein Ergebnis hat
   */
  private def lbAffected(stage: Stage, gameNo: Int): Boolean =
    stage.link.exists(l => l.primary && l.kind == LinkKind.DE) && stage.existsMatchNo(gameNo) && {
      val m = stage.getMatch(gameNo)
      services.TourneyDB.tourney.partnerOf(stage).exists(_.matches.exists(lm =>
        lm.status == MEntry.MS_FIN && Seq(lm.stNoA, lm.stNoB).exists(s => s == m.stNoA || s == m.stNoB)))
    }

  /**
   * Resets/deletes the match result and updates dependent block/playable statuses.
   */
  def deleteMatchResult(gameNo: Int): Unit =
    Global.currentSelection.stage.foreach { stage =>
      val comp = Global.currentSelection.competition.get
      val hasAccess = base.Global.hasTourneyAccess(services.TourneyDB.tourney)
      val allowedStatus = stage.status == StageStatus.EIN || stage.status == StageStatus.FIN
      val cannotDelete = comp.status == CompStatus.FIN || !allowedStatus || !hasAccess
      if (cannotDelete) {
        debug("StageInput: Cannot delete match result because stage status is not allowed, competition is finalized, or user has no write access.")
      } else {
        import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
        import dialogs.DlgMsgbox
        import shared.BoxButton

        val isTeam = TeamEncounter.isTeam(comp.typ)
        val lbHint = if (lbAffected(stage, gameNo)) " " + gMP("de_reset_warning") else ""
        DlgMsgbox.show(
          (if (isTeam) gMP("delete_team_confirm") else "Möchten Sie das Ergebnis dieses Spiels wirklich löschen?") + lbHint,
          if (isTeam) gMP("delete_team_title") else "Spielergebnis löschen",
          List(BoxButton.Yes, BoxButton.No)
        ).map {
          case BoxButton.Yes =>
            stage.matches.find(_.gameNo == gameNo).foreach { m =>
              sendMatchboardUpdate("finish", m.playfield, m, stage)
            }
            val reset =
              if (TeamEncounter.isTeam(comp.typ)) TeamEncounter.clearResults(stage, comp.typ, gameNo)
              else stage.resetMatch(gameNo)
            reset match {
              case Left(err) => error(s"StageInput: resetMatch failed: ${err.msgCode}")
              case Right(triggered) =>
                services.TourneyDB.tourney.updateStage(stage) match {
                  case Right(updatedStage) =>
                    Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                    render()
                  case Left(err) =>
                    error(s"StageInput: Failed to delete match result: ${err.msgCode}")
                }
            }
          case _ =>
            debug("StageInput: Match deletion cancelled by user.")
        }
      }
    }

  /**
   * Startet die nachfolgende Runde für das Schweizer System (Swiss Stage).
   * Ermittelt die nächste Runden-Nummer, ruft stage.initMatches auf, setzt den Status
   * auf EIN, aktualisiert die DB und lädt die Ansicht neu.
   */
  def startNextSwissRound(): Unit =
    Global.currentSelection.stage.foreach { stage =>
      val comp = Global.currentSelection.competition.get
      val isFin = comp.status == CompStatus.FIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)
      if (isFin) {
        debug("StageInput: Cannot start next Swiss round because competition is finalized or no write access.")
      } else if (services.ChessDraw.uses(stage)) {
        // Schach: Paarungs-Engine (asynchron)
        import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
        services.ChessDraw.pairNext(stage, comp).foreach {
          case Right(updatedStage) =>
            services.TourneyDB.tourney.updateStage(updatedStage) match {
              case Right(savedStage) =>
                Global.currentSelection = Global.currentSelection.copy(stage = Some(savedStage))
                loadPage(PageNameTyp("StageDraw"), "")
              case Left(err) => error(s"Failed to update stage status: ${err.msgCode}")
            }
          case Left(err) => dialogs.DlgMsgbox.showError(err, gM("error.ctx.chessPairing"))
        }
      } else {
        SwissSys.generateNextRoundPairing(stage) match {
          case Right(updatedStage) =>
            services.TourneyDB.tourney.updateStage(updatedStage) match {
              case Right(savedStage) =>
                Global.currentSelection = Global.currentSelection.copy(stage = Some(savedStage))
                loadPage(PageNameTyp("StageDraw"), "")
              case Left(err) =>
                error(s"Failed to update stage status: ${err.msgCode}")
            }
          case Left(err) =>
            error(s"Failed to generate next Swiss round pairings: ${err.msgCode}")
        }
      }
    }

  /**
   * Prüft, ob sich die Anwendung im Demo-Modus befindet oder ein Demo-Turnier geladen ist.
   *
   * @return True, falls Demo-Modus aktiv oder der Turniername auf eine Demo hinweist.
   */
  def isDemo: Boolean =
    base.Global.isDemoMode || (services.TourneyDB.tourney != null && (
      services.TourneyDB.tourney.name.startsWith("Demo:") ||
      services.TourneyDB.tourney.name.startsWith(base.Messages.gM("demo.namePrefix")) ||
      services.TourneyDB.tourney.name.toLowerCase.contains("demo")
    ))

  /**
   * Generiert ein zufälliges Satzergebnis für die Schnelleingabe nach dem Zielwert des Satzes im Wertungssystem
   * (Tischtennis und Pickleball 11, Badminton 21). Der Verlierer hat meist 0 bis Ziel - 2 Punkte, in 15 % der Fälle
   * geht der Satz in die Verlängerung (Ziel - 2 bis Ziel + 1).
   *
   * @param aWinsSet True wenn Spieler A den Satz gewinnt, False wenn Spieler B gewinnt.
   * @return String im Schnelleingabe-Format (z.B. "7" für 11:7 oder "-8" für 8:11).
   */
  def randomSetInput(aWinsSet: Boolean): String =
    val target = shared.sport.Sports.current.levelBelowMatch(1).map(_.target).filter(_ > 2).getOrElse(11)
    val loser =
      if (scala.util.Random.nextDouble() < 0.15) target - 2 + scala.util.Random.nextInt(4)
      else scala.util.Random.nextInt(target - 1)
    if (aWinsSet) s"$loser" else s"-$loser"

  /**
   * Erzeugt ein vollständiges zufälliges Match-Ergebnis basierend auf den Gewinnsätzen.
   *
   * @param winSets Anzahl der Gewinnsätze (z.B. 3 für Best-of-5).
   * @return Ein Tupel bestehend aus Satzverhältnis ((aWins, bWins)) und dem formatierten Ergebnisstring mit '·'.
   */
  def generateRandomMatchResult(winSets: Int): ((Int, Int), String) =
    if (shared.sport.Sports.current.isChess) {
      // Schach: Weiß gewinnt, remis oder Schwarz gewinnt
      return (Seq((2, 0), (1, 1), (0, 2))(scala.util.Random.nextInt(3)), "")
    }
    if (StageHelper.directScore) {
      // direkte Eingabe (Darts): nur der Stand
      val loser = scala.util.Random.nextInt(math.max(1, winSets))
      return (if (scala.util.Random.nextBoolean()) (winSets, loser) else (loser, winSets), "")
    }
    val setInputs = scala.collection.mutable.ArrayBuffer[String]()
    var aWins = 0
    var bWins = 0
    while (aWins < winSets && bWins < winSets) {
      val aWinsSet = scala.util.Random.nextBoolean()
      if (aWinsSet) aWins += 1 else bWins += 1
      setInputs += randomSetInput(aWinsSet)
    }
    ((aWins, bWins), setInputs.mkString("·"))

  /**
   * Trägt zufällige Spielergebnisse für noch ungespielte, spielbereite Begegnungen des aktuellen Abschnitts ein.
   * Propagiert Sieger bei K.o.-Systemen automatisch in Folgerunden und wiederholt die Vergabe,
   * bis alle determinierten Spiele abgeschlossen sind. Aktualisiert die Spieldatenbank und rendert die Seite neu.
   *
   * @param roundOpt Optional eine konkrete Runde; None für alle offenen Runden.
   */
  def setRandomScores(roundOpt: Option[Int] = None): Unit =
    Global.currentSelection.stage.foreach { stage =>
      val compOpt = Global.currentSelection.competition.orElse(
        services.TourneyDB.tourney.competitions.find(c => c != null && c.id == stage.coId)
      )
      val isFin = compOpt.exists(_.status == CompStatus.FIN) || stage.status != StageStatus.EIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)
      if (isFin) {
        debug("StageInput: Cannot generate demo scores because stage is not in EIN status, competition is finalized, or user has no write access.")
      } else {
        val winSets = if (stage.noWinSets > 0) stage.noWinSets else shared.sport.Sports.current.matchLevel.toWin
        val teamCfg = compOpt.flatMap(c => TeamEncounter.configFor(c, stage.encSystem).map(cfg => (c, cfg)))
        var changed = true
        var loopCount = 0
        while (changed && loopCount < 50) {
          changed = false
          loopCount += 1
          teamCfg.foreach { case (c, cfg) => changed = setRandomTeamScores(stage, c, cfg, roundOpt) }
          val unplayed = if (teamCfg.isDefined) ArrayBuffer.empty[MEntry] else stage.matches.filter(m =>
            m != null && !m.finished && m.result.trim.isEmpty &&
            m.status != MEntry.MS_FIX &&
            !m.stNoA.isNN && !m.stNoB.isNN &&
            !m.stNoA.isBye && !m.stNoB.isBye &&
            roundOpt.forall(_ == m.round)
          )
          if (unplayed.nonEmpty) {
            unplayed.foreach { m =>
              val ((aWins, bWins), resultStr) = generateRandomMatchResult(winSets)
              val playfield = if (m.playfield != null && m.playfield.trim.nonEmpty) m.playfield.trim else (1 + ((m.gameNo - 1) % 12)).toString
              stage.inputMatch(m.gameNo, (aWins, bWins), resultStr, "", playfield) match {
                case Right(_) =>
                  if (m.startTime == null || m.startTime.trim.isEmpty) {
                    m.startTime = nowTimestamp()
                  }
                  m.endTime = nowTimestamp()
                  sendMatchboardUpdate("finish", playfield, m, stage)
                  changed = true
                case Left(err) =>
                  error(s"StageInput: setRandomScores inputMatch failed for gameNo ${m.gameNo}: ${err.msgCode}")
              }
            }
          }
        }

        services.TourneyDB.tourney.updateStage(stage) match {
          case Right(updatedStage) =>
            Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
            render()
          case Left(err) =>
            error(s"StageInput: Failed to update stage in database: ${err.msgCode}")
        }
      }
    }

  /**
   * Attaches event listeners for input validation to all match rows.
   */
  private def attachInputListeners(stage: Stage): Unit =
    val inputs = dom.document.querySelectorAll(".match-set-input")
    for (i <- 0 until inputs.length) {
      val inputEl = inputs.item(i).asInstanceOf[dom.html.Input]
      val gameNo = inputEl.getAttribute("data-game").toInt
      
      inputEl.oninput = (e: dom.Event) => {
        checkMatchValidity(gameNo, stage.noWinSets)
      }
    }
    
    // Run validation on load for all matches
    stage.matches.foreach { m =>
      checkMatchValidity(m.gameNo, stage.noWinSets)
    }

    // Mannschaften: Satzeingaben der Spiele einer Begegnung
    val teamInputs = dom.document.querySelectorAll(".team-set-input")
    for (i <- 0 until teamInputs.length) {
      val inputEl = teamInputs.item(i).asInstanceOf[dom.html.Input]
      val gameNo  = inputEl.getAttribute("data-game").toInt
      val no      = inputEl.getAttribute("data-sub").toInt
      inputEl.oninput = (_: dom.Event) => checkSubValidity(stage, gameNo, no)
    }
    val teamTables = dom.document.querySelectorAll(".team-table-input")
    for (i <- 0 until teamTables.length) {
      val tInput = teamTables.item(i).asInstanceOf[dom.html.Input]
      val gameNo = tInput.getAttribute("data-game").toInt
      val no     = tInput.getAttribute("data-sub").toInt
      tInput.onchange = (_: dom.Event) => updateSubGameTable(gameNo, no, tInput.value.trim)
    }
    
    // Attach event listeners for table number input
    val tableInputs = dom.document.querySelectorAll(".match-table-input")
    for (i <- 0 until tableInputs.length) {
      val tInput = tableInputs.item(i).asInstanceOf[dom.html.Input]
      val gameNo = tInput.getAttribute("data-game").toInt
      tInput.onchange = (e: dom.Event) => {
        updateMatchTable(gameNo, tInput.value.trim, stage)
      }
    }
    
    // Set colors according to status
    updateColors(stage)

  /**
   * Performs validation on the set inputs of a specific match.
   * Activates the save button and shows sets score when valid and complete.
   */
  private def checkMatchValidity(gameNo: Int, winSets: Int): Boolean =
    if (StageHelper.directScore) checkDirectValidity(gameNo, winSets) else checkSetsValidity(gameNo, winSets)

  /**
   * Prüft die direkte Eingabe des Stands (Darts, siehe [[StageHelper.directScore]]) und gibt den Speichern-Knopf frei,
   * wenn der Stand gültig ist und sich vom gespeicherten unterscheidet.
   *
   * @param gameNo  Spielnummer
   * @param winSets Gewinneinheiten
   * @return true bei gültigem Stand
   */
  private def checkDirectValidity(gameNo: Int, winSets: Int): Boolean =
    val score   = directInput(gameNo, winSets)
    val saveBtn = dom.document.getElementById(s"${SaveMatchBtn.id}-$gameNo").asInstanceOf[dom.html.Button]
    val changed = Global.currentSelection.stage.flatMap(_.matches.find(_.gameNo == gameNo)).forall(m => score.exists(_ != m.sets))
    if (saveBtn != null) saveBtn.disabled = !(score.isDefined && changed)
    score.isDefined

  /**
   * Schach: trägt das Ergebnis eines Knopfs (1-0, ½-½, 0-1) in das Eingabefeld ein und prüft es; gespeichert wird wie
   * bei der Eingabe von Hand über den Speichern-Knopf.
   *
   * @param gameNo Spielnummer
   * @param code   "w" = Weiß gewinnt, "d" = remis, "b" = Schwarz gewinnt
   */
  private def setChessResult(gameNo: Int, code: String): Unit =
    val sets = code match
      case "w" => Some((2, 0))
      case "d" => Some((1, 1))
      case "b" => Some((0, 2))
      case _   => None
    for
      score <- sets
      el    <- Option(dom.document.getElementById(s"input_${gameNo}_1"))
      stage <- Global.currentSelection.stage
    do
      el.asInstanceOf[dom.html.Input].value = shared.sport.Sports.current.scoreText(score)
      checkMatchValidity(gameNo, stage.noWinSets)

  /**
   * Liest den Stand aus dem Eingabefeld bei direkter Eingabe.
   *
   * @param gameNo  Spielnummer
   * @param winSets Gewinneinheiten
   * @return gültiger Stand oder None
   */
  private def directInput(gameNo: Int, winSets: Int): Option[(Int, Int)] =
    Option(dom.document.getElementById(s"input_${gameNo}_1"))
      .flatMap(el => StageHelper.parseDirect(el.asInstanceOf[dom.html.Input].value, winSets))

  /**
   * Performs validation on the set inputs of a specific match.
   * Activates the save button and shows sets score when valid and complete.
   */
  private def checkSetsValidity(gameNo: Int, winSets: Int): Boolean =
    val inputs = (1 to (winSets * 2) - 1).map { setNo =>
      val el = dom.document.getElementById(s"input_${gameNo}_$setNo").asInstanceOf[dom.html.Input]
      if (el != null) el.value.trim else ""
    }
    
    var aWins = 0
    var bWins = 0
    var isValid = true
    var winnerReached = false
    
    val nonOptInputs = inputs.filter(_.nonEmpty)
    
    for (inp <- nonOptInputs if !winnerReached) {
      parseSetInput(inp) match
        case Some((aPoints, bPoints)) =>
          if (aPoints > bPoints) aWins += 1 else bWins += 1
          if (aWins == winSets || bWins == winSets) {
            winnerReached = true
          }
        case None =>
          isValid = false
    }
    
    val saveBtn = dom.document.getElementById(s"${SaveMatchBtn.id}-$gameNo").asInstanceOf[dom.html.Button]
    val setsDisplay = dom.document.getElementById(s"sets_$gameNo").asInstanceOf[dom.html.Element]
    val setsPlayed = aWins + bWins
    
    val isDifferent = Global.currentSelection.stage.flatMap(_.matches.find(_.gameNo == gameNo)).map { m =>
      val parsedBalls = scala.collection.mutable.ArrayBuffer[String]()
      inputs.filter(_.nonEmpty).foreach { inp =>
        parseSetInput(inp).foreach { _ =>
          parsedBalls += inp
        }
      }
      val currentResultStr = parsedBalls.mkString("·")
      currentResultStr != m.result
    }.getOrElse(true)

    val canSave = isValid && winnerReached && nonOptInputs.length == setsPlayed && isDifferent

    if (isValid && winnerReached && nonOptInputs.length == setsPlayed) {
      if (saveBtn != null) saveBtn.disabled = !canSave
      if (setsDisplay != null) {
        setsDisplay.textContent = s"$aWins:$bWins"
        setsDisplay.className = "badge bg-success text-white"
      }
      true
    } else {
      if (saveBtn != null) saveBtn.disabled = true
      if (setsDisplay != null) {
        setsDisplay.textContent = if (setsPlayed > 0) s"$aWins:$bWins" else ""
        setsDisplay.className = "badge bg-light text-dark border"
      }
      false
    }

  /**
   * Liest die Schnelleingabe eines Satzes laut Wertungssystem der Sportart.
   * Tischtennis: -5 steht für 5:11, 10 für 12:10.
   */
  private def parseSetInput(input: String): Option[(Int, Int)] = StageHelper.setLevel.parseShort(input)

  /**
   * Recalculates match status for all matches in the stage, setting them to
   * MS_READY if all their dependencies are finished, or MS_BLOCK otherwise.
   */
  private def updateStageMatchStatuses(stage: Stage): Unit =
    if (stage.isKoStage) updateKoMatchStatuses(stage)
    else updateGrMatchStatuses(stage)

  private def updateGrMatchStatuses(stage: Stage): Unit =
    val matches = stage.matches.collect { case m: MEntryGr => m }.toSeq
    var changed = true
    while (changed) {
      changed = false
      matches.foreach { m =>
        if (!m.finished && m.status != MEntry.MS_RUN) {
          val deps = m.getDepend()
          val allDepsFinished = deps.forall { depGameNo =>
            matches.find(_.gameNo == depGameNo).exists(_.finished)
          }
          val targetStatus = if (allDepsFinished) MEntry.MS_READY else MEntry.MS_BLOCK
          if (m.status != targetStatus) {
            m.status = targetStatus
            changed = true
          }
        }
      }
    }

  private def updateKoMatchStatuses(stage: Stage): Unit =
    var changed = true
    while (changed) {
      changed = false
      stage.matches.foreach {
        case m: MEntryKo =>
          if (m.stNoA.isNN || m.stNoB.isNN) {
            val targetStatus = MEntry.MS_BLOCK
            if (m.status != targetStatus || m.sets != (0, 0) || m.result != "") {
              m.status = targetStatus
              m.setSets((0, 0))
              m.setResult("")
              changed = true
            }
          } else if (!m.finished && m.status != MEntry.MS_RUN) {
            val aReady = m.stNoA != SNO.nn
            val bReady = m.stNoB != SNO.nn
            val targetStatus = if (aReady && bReady) {
              if (m.stNoA.isBye || m.stNoB.isBye) {
                val winnerSno = if (m.stNoA.isBye) m.stNoB else m.stNoA
                val (nextGameNo, nextPos) = m.getWinPos()
                if (nextGameNo > 0) {
                  stage.matches.find(_.gameNo == nextGameNo).foreach { nm =>
                    val currentSno = if (nextPos == 0) nm.stNoA else nm.stNoB
                    if (currentSno != winnerSno) {
                      nm.setPant(nextPos, winnerSno)
                      changed = true
                    }
                  }
                }
                val (setsA, setsB) = StageHelper.byeSets(m.winSets, m.stNoA.isBye)
                m.setSets((setsA, setsB))
                m.setResult("")
                MEntry.MS_FIX
              } else {
                MEntry.MS_READY
              }
            } else {
              MEntry.MS_BLOCK
            }
            if (m.status != targetStatus) {
              m.status = targetStatus
              changed = true
            }
          }
        case _ =>
      }
    }

  private def updateColors(stage: Stage): Unit =
    if (stage.isKoStage) updateKoColors(stage)
    else if (stage.stageConfig.format == StageFormat.SW) updateSwColors(stage)
    else updateGrColors(stage)

  /**
   * Aktualisiert die Farbcodierung für das Schweizer System (Swiss Stage).
   * Bereits abgeschlossene Spiele werden dunkel gefärbt, noch offene Spiele werden
   * grün markiert, da im Schweizer System alle Spiele einer Runde sofort spielbereit sind.
   */
  private def updateSwColors(stage: Stage): Unit =
    val matches = stage.matches.collect { case m: MEntrySw => m }.toSeq
    matches.foreach { m =>
      val nameAEl = dom.document.getElementById(s"nameA-${m.gameNo}").asInstanceOf[dom.html.Span]
      val nameBEl = dom.document.getElementById(s"nameB-${m.gameNo}").asInstanceOf[dom.html.Span]
      
      if (nameAEl != null && nameBEl != null) {
        nameAEl.classList.remove("text-success")
        nameAEl.classList.remove("text-danger")
        nameAEl.classList.remove("text-dark")
        
        nameBEl.classList.remove("text-success")
        nameBEl.classList.remove("text-danger")
        nameBEl.classList.remove("text-dark")
        
        if (m.finished) {
          nameAEl.classList.add("text-dark")
          nameBEl.classList.add("text-dark")
        } else {
          nameAEl.classList.add("text-success")
          nameBEl.classList.add("text-success")
        }
      }
    }

  private def updateGrColors(stage: Stage): Unit =
    val matches = stage.matches.collect { case m: MEntryGr => m }.toSeq
    matches.foreach { m =>
      val nameAEl = dom.document.getElementById(s"nameA-${m.gameNo}").asInstanceOf[dom.html.Span]
      val nameBEl = dom.document.getElementById(s"nameB-${m.gameNo}").asInstanceOf[dom.html.Span]
      
      if (nameAEl != null && nameBEl != null) {
        nameAEl.classList.remove("text-success")
        nameAEl.classList.remove("text-danger")
        nameAEl.classList.remove("text-dark")
        
        nameBEl.classList.remove("text-success")
        nameBEl.classList.remove("text-danger")
        nameBEl.classList.remove("text-dark")
        
        if (m.finished) {
          nameAEl.classList.add("text-dark")
          nameBEl.classList.add("text-dark")
        } else {
          val deps = m.getDepend()
          val allDepsFinished = deps.forall { depGameNo =>
            matches.find(_.gameNo == depGameNo).exists(_.finished)
          }
          if (allDepsFinished) {
            nameAEl.classList.add("text-success")
            nameBEl.classList.add("text-success")
          } else {
            nameAEl.classList.add("text-danger")
            nameBEl.classList.add("text-danger")
          }
        }
      }
    }

  private def updateKoColors(stage: Stage): Unit =
    val comp = Global.currentSelection.competition
    val pants = comp.map(_.pants1Stage.toSeq).getOrElse(Seq.empty)
    stage.matches.foreach {
      case m: MEntryKo =>
        val nameAEl = dom.document.getElementById(s"nameA-${m.gameNo}").asInstanceOf[dom.html.Span]
        val nameBEl = dom.document.getElementById(s"nameB-${m.gameNo}").asInstanceOf[dom.html.Span]
        
        if (nameAEl != null && nameBEl != null) {
          nameAEl.textContent = formatSnoName(m.stNoA, pants)
          nameBEl.textContent = formatSnoName(m.stNoB, pants)
          nameAEl.className = "fw-bold player-name-display"
          nameBEl.className = "fw-bold player-name-display"
          
          if (m.finished) {
            nameAEl.classList.add("text-dark")
            nameBEl.classList.add("text-dark")
          } else {
            if (m.status == MEntry.MS_READY || m.status == MEntry.MS_RUN) {
              nameAEl.classList.add("text-success")
              nameBEl.classList.add("text-success")
            } else {
              nameAEl.classList.add("text-danger")
              nameBEl.classList.add("text-danger")
            }
          }
        }

        // Enable/disable inputs and buttons based on access and player determination
        val isBlocked = m.stNoA.isNN || m.stNoB.isNN || m.stNoA.isBye || m.stNoB.isBye || m.status == MEntry.MS_FIX
        val hasNoAccess = !base.Global.hasTourneyAccess(services.TourneyDB.tourney) || 
                          comp.exists(_.status == CompStatus.FIN) || 
                          stage.status != StageStatus.EIN
        val rowDisabled = hasNoAccess || isBlocked

        val tableInput = dom.document.getElementById(s"table_${m.gameNo}").asInstanceOf[dom.html.Input]
        if (tableInput != null) tableInput.disabled = rowDisabled

        (1 to (stage.noWinSets * 2) - 1).foreach { setNo =>
          val el = dom.document.getElementById(s"input_${m.gameNo}_$setNo").asInstanceOf[dom.html.Input]
          if (el != null) el.disabled = rowDisabled
        }

        // Löschen ist auch in einer beendeten Stage erlaubt (wie in deleteMatchResult)
        val noTrashAccess = !base.Global.hasTourneyAccess(services.TourneyDB.tourney) ||
                            comp.exists(_.status == CompStatus.FIN) ||
                            (stage.status != StageStatus.EIN && stage.status != StageStatus.FIN)
        val deleteBtn = dom.document.getElementById(s"${DeleteMatchBtn.id}-${m.gameNo}").asInstanceOf[dom.html.Button]
        if (deleteBtn != null) deleteBtn.disabled = noTrashAccess || isBlocked

        val saveBtn = dom.document.getElementById(s"${SaveMatchBtn.id}-${m.gameNo}").asInstanceOf[dom.html.Button]
        if (saveBtn != null && rowDisabled) saveBtn.disabled = true
      case _ =>
    }

  private def nowTimestamp(): String =
    val d = new scala.scalajs.js.Date()
    val yyyy = d.getFullYear().toInt.toString
    val mm = f"${d.getMonth().toInt + 1}%02d"
    val dd = f"${d.getDate().toInt}%02d"
    val hh = f"${d.getHours().toInt}%02d"
    val min = f"${d.getMinutes().toInt}%02d"
    val ss = f"${d.getSeconds().toInt}%02d"
    s"$yyyy$mm$dd$hh$min$ss"

  private def formatTimestamp(ts: String): String =
    if (ts == null || ts.trim.isEmpty) "-"
    else {
      val t = ts.trim
      if (t.length == 14) {
        val hh = t.substring(8, 10)
        val mm = t.substring(10, 12)
        s"$hh:$mm Uhr"
      } else if (t.length == 8) {
        val yyyy = t.substring(0, 4)
        val mm = t.substring(4, 6)
        val dd = t.substring(6, 8)
        s"$dd.$mm.$yyyy"
      } else t
    }

  /** Spalte „Ansetzung“ anzeigen? Funktion Spielansetzung des Turniers eingeschaltet (siehe [[Feature.Schedule]]). */
  def showScheduled: Boolean = Features.enabled(Feature.Schedule, services.TourneyDB.tourney)

  /**
   * Spalte „Ansetzung“ so schmal wie möglich (Überschrift ohne Umbruch, Breite 1 % = kleinste Breite): Datum und
   * Uhrzeit passen nicht nebeneinander, die Uhrzeit bricht unter das Datum um.
   */
  val ScheduledHeadStyle = "width: 1%; white-space: nowrap;"
  val ScheduledColStyle  = "white-space: normal; word-break: keep-all; overflow-wrap: normal; line-height: 1.15;"

  /**
   * Text der Spalte „Ansetzung“: Datum im Datumsformat des Turniers und Uhrzeit, durch ein Leerzeichen getrennt
   * (bricht in der schmalen Spalte um).
   *
   * @param m Spiel
   * @return z. B. "14.03.2027 10:30", leer ohne Ansetzung
   */
  def scheduledText(m: MEntry): String = m.scheduled.split("T") match
    case Array(d, t) => s"${Global.formatDay(d)} $t"
    case _           => ""

  def getRunningTime(startTimeStr: String): String =
    if startTimeStr == null || startTimeStr.length != 14 then return "-"
    try
      val year = startTimeStr.substring(0, 4).toInt
      val month = startTimeStr.substring(4, 6).toInt - 1
      val day = startTimeStr.substring(6, 8).toInt
      val hour = startTimeStr.substring(8, 10).toInt
      val minute = startTimeStr.substring(10, 12).toInt
      val second = startTimeStr.substring(12, 14).toInt
      
      val startMs = new scala.scalajs.js.Date(year, month, day, hour, minute, second).getTime()
      val nowMs = new scala.scalajs.js.Date().getTime()
      val diffSeconds = ((nowMs - startMs) / 1000).toLong
      if diffSeconds < 0 then return "00:00"
      
      val m = diffSeconds / 60
      val s = diffSeconds % 60
      f"$m%02d:$s%02d"
    catch
      case _: Throwable => "-"

  import scala.scalajs.js.timers.*
  private var runningTimer: Option[SetIntervalHandle] = None

  def startRunningTimer(): Unit =
    stopRunningTimer()
    val intervalId = setInterval(1000) {
      val elements = dom.document.querySelectorAll("[id^='running-time-']")
      if elements.length == 0 then
        stopRunningTimer()
      else
        for i <- 0 until elements.length do
          val elem = elements.item(i).asInstanceOf[dom.raw.HTMLElement]
          val status = elem.getAttribute("data-status")
          val startTime = elem.getAttribute("data-start-time")
          if status == MEntry.MS_RUN.toString && startTime != null && startTime.nonEmpty then
            elem.textContent = getRunningTime(startTime)
    }
    runningTimer = Some(intervalId)

  def stopRunningTimer(): Unit =
    runningTimer.foreach(clearInterval)
    runningTimer = None

  def updateMatchTable(gameNo: Int, tableVal: String, stage: Stage): Unit =
    val comp = Global.currentSelection.competition.get
    val isFin = comp.status == CompStatus.FIN || stage.status != StageStatus.EIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)
    if (isFin) {
      debug("StageInput: Cannot update table number because stage is not in EIN status, competition is finalized, or user has no write access.")
    } else {
      stage.matches.find(_.gameNo == gameNo) match
        case Some(m) =>
          val oldCourtVal = m.playfield
          m.setPlayfield(tableVal)
          
          if (!m.finished) {
            if (tableVal.nonEmpty) {
              if (m.status != MEntry.MS_RUN) {
                m.setStatus(MEntry.MS_RUN)
                if (m.startTime == null || m.startTime.trim.isEmpty) {
                  m.startTime = nowTimestamp()
                }
              }
              sendMatchboardUpdate("start", tableVal, m, stage)
            } else {
              m.setStatus(MEntry.MS_READY)
              m.startTime = ""
              updateStageMatchStatuses(stage)
              sendMatchboardUpdate("start", "", m, stage)
            }
          }
          
          services.TourneyDB.tourney.updateStage(stage) match
            case Right(updatedStage) =>
              Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
              // Update time display attributes and colors without full render
              val timeCell = dom.document.getElementById(s"running-time-$gameNo").asInstanceOf[dom.raw.HTMLElement]
              if (timeCell != null) {
                timeCell.setAttribute("data-status", m.status.toString)
                timeCell.setAttribute("data-start-time", m.startTime)
                if (m.status == MEntry.MS_RUN) {
                  timeCell.textContent = getRunningTime(m.startTime)
                } else {
                  timeCell.textContent = "-"
                }
              }
              updateColors(updatedStage)
            case Left(err) =>
              error(s"StageInput: Failed to update table number: ${err.msgCode}")
        case _ =>
    }

  /**
   * Meldet ein Spiel an das Matchboard (Play-Server, /matchboard/set): "start" (Aufruf an einen Tisch), "finish"
   * (beendet bzw. zurückgesetzt) oder "schedule" (Spielansetzung für „Nächste Spiele“, text = "JJJJ-MM-TTTHH:MM",
   * leer = entfernen; nur mit eingeschalteter Funktion Spielansetzung). Nur für Cloud-Turniere mit InfoAnzeige.
   *
   * @param entryType "start", "finish" oder "schedule"
   * @param courtVal  Tisch (bei "schedule" leer)
   * @param m         Spiel
   * @param stage     Spielphase
   * @param text      Ansetzung bei "schedule"
   */
  private def sendMatchboardUpdate(entryType: String, courtVal: String, m: MEntry, stage: Stage, text: Option[String] = None): Unit =
    val t = services.TourneyDB.tourney
    if (t == null || base.Global.isDemoMode || base.Global.isLocalMode || t.wpId == 999999 || t.wpId <= 0) return
    if (!base.Features.enabled(shared.model.Feature.Matchboard, t)) return   // InfoAnzeige abgeschaltet
    if (entryType == "schedule" && !base.Features.enabled(shared.model.Feature.Schedule, t)) return

    val slugName = t.slug.split('/').lastOption.getOrElse(t.slug)
    val slugParam = s"${slugName.trim}-${t.wpId}"
    
    t.competitions.filter(_ != null).find(_.id == stage.coId).foreach { comp =>
      // Namen wie in der Ergebniseingabe (Einzel „Nachname, Vorname“, über 20 Zeichen mit gekürztem Vornamen)
      val pants = comp.pants1Stage.toSeq
      val nameA = formatSnoName(m.stNoA, pants)
      val nameB = formatSnoName(m.stNoB, pants)
      
      val entry = shared.model.MatchboardEntry(
        id = s"${if entryType == "schedule" then "sched" else "match"}_${stage.id.value}_${m.gameNo}",
        entryType = entryType,
        court = Some(courtVal.trim),
        nameA = Some(nameA),
        nameB = Some(nameB),
        compName = Some(comp.name),
        stageId = Some(stage.id),
        gameNo = Some(m.gameNo),
        text = text
      )
      
      val request = shared.model.MatchboardSetRequest(
        action = entryType,
        tourneyName = Some(t.name),
        entry = Some(entry)
      )
      
      ajaxPost[shared.model.MatchboardSetRequest, shared.model.MatchboardSetResponse]("/matchboard/set", List("slug" -> slugParam), request).map {
        case Right(res) if res.success =>
          debug(s"Matchboard update successfully sent: entryType=$entryType, court=$courtVal")
        case Right(_) =>
          debug(s"Matchboard update returned success=false: entryType=$entryType, court=$courtVal")
        case Left(err) =>
          debug(s"Failed to send matchboard update: ${err.msgCode}")
      }
    }

  def showMatchInfo(gameNo: Int): Unit =
    Global.currentSelection.stage.foreach { stage =>
      val comp = Global.currentSelection.competition.get
      stage.matches.find(_.gameNo == gameNo) match {
        case Some(m) =>
          val pants = comp.pants1Stage.toSeq
          val nameA = fullSnoName(m.stNoA, pants)
          val nameB = fullSnoName(m.stNoB, pants)
          
          val statusStr = m.status match {
            case MEntry.MS_RESET => "Nicht konfiguriert"
            case MEntry.MS_MISS  => "Spieler fehlt"
            case MEntry.MS_BLOCK => "Blockiert"
            case MEntry.MS_READY => "Bereit"
            case MEntry.MS_RUN   => "Laufend"
            case MEntry.MS_FIN   => "Beendet"
            case MEntry.MS_FIX   => "Beendet (Kampflos/Freilos)"
            case MEntry.MS_DRAW  => "Unentschieden"
            case _               => "Unbekannt"
          }

          val infoText = m.info.trim

          val startTimeDisplay = formatTimestamp(m.startTime)
          val endTimeDisplay = formatTimestamp(m.endTime)
          val playfieldDisplay = if (m.playfield == null || m.playfield.trim.isEmpty) "-" else m.playfield

          val resultDisplay = if (m.result == null || m.result.trim.isEmpty) "-" else m.result.replace("·", ", ")

          val body =
            s"""Spiel-Nr:       ${m.gameNo}
               |Wettbewerb:     ${comp.name}
               |Begegnung:     $nameA  vs  $nameB
               |${infoLabel(placeDe.one)}$playfieldDisplay
               |Status:         $statusStr
               |Startzeit:      $startTimeDisplay
               |Endzeit:        $endTimeDisplay
               |${infoLabel(setDe.plural)}${m.sets._1}:${m.sets._2} (${setScoresDe}: $resultDisplay)""".stripMargin +
            (if (infoText.nonEmpty) s"\nMeldung:        $infoText" else "")

          val hasResult = infoText.startsWith("Result")
          // Aufgabe / kampflos (WO-Regeln): eigener Dialog
          val woBtn = if (canEditWalkover(comp, stage, m)) List(shared.BoxButton.Walkover) else Nil
          val woStr = Walkover.parse(m.wo).map { (kind, loserA) =>
            val who = if loserA then nameA else nameB
            if kind == Walkover.Retired then gM("wo.infoRetired", who) else gM("wo.infoNoShow", who)
          }.getOrElse("")
          // Ansetzung und Bemerkung bearbeiten: Schreibrecht auf das Turnier, Wettbewerb nicht abgeschlossen
          val canEditRemark = base.Global.hasTourneyAccess(services.TourneyDB.tourney) && comp.status != CompStatus.FIN
          val title = s"Spiel-Information (Spiel ${m.gameNo})"
          val accept = if (hasResult) List(shared.BoxButton.AcceptResult) else Nil

          if (canEditRemark || m.remark.nonEmpty || m.scheduled.nonEmpty) {
            val inputs  = List(
              DlgMsgbox.InputField(gM("StageInput.scheduled"), m.scheduled, 16, readOnly = !canEditRemark,
                                   kind = "datetime-local", testId = "msgbox-scheduled"),
              DlgMsgbox.InputField(gM("StageInput.remark"), m.remark, MEntry.RemarkMaxLen, readOnly = !canEditRemark)
            )
            val buttons = (if (canEditRemark) List(shared.BoxButton.Cancel, shared.BoxButton.Ok) ++ accept else List(shared.BoxButton.Ok) ++ accept) ++ woBtn
            val labels  = (if (canEditRemark) Map(shared.BoxButton.Ok -> gM("StageInput.remarkSave")) else Map.empty[shared.BoxButton, String]) +
                          (shared.BoxButton.Walkover -> gM("wo.button"))
            def save(values: List[String]): Unit =
              if (canEditRemark) saveMatchInfo(stage, gameNo, values.headOption.getOrElse(""), values.lift(1).getOrElse(""))
            DlgMsgbox.showWithInputs(body + woInfo(woStr), title, buttons, inputs, labels).map {
              case (shared.BoxButton.Ok, values) if canEditRemark => save(values)
              case (shared.BoxButton.Walkover, values) =>
                save(values)
                org.scalajs.dom.window.setTimeout(() => editWalkover(gameNo), 400)   // nach dem Ausblenden des Dialogs
              case (shared.BoxButton.AcceptResult, values) =>
                save(values)
                acceptMatchResult(gameNo, infoText)
              case _ => ()
            }
          } else {
            DlgMsgbox.show(body + woInfo(woStr), title, List(shared.BoxButton.Ok) ++ accept ++ woBtn, labels = Map(shared.BoxButton.Walkover -> gM("wo.button"))).map {
              case shared.BoxButton.AcceptResult => acceptMatchResult(gameNo, infoText)
              case shared.BoxButton.Walkover     => org.scalajs.dom.window.setTimeout(() => editWalkover(gameNo), 400)
              case _                             => ()
            }
          }
        case None =>
          error(s"StageInput: Match not found for info: $gameNo")
      }
    }

  /**
   * Darf zu einem Spiel Aufgabe bzw. kampflos erfasst werden? Schreibrecht, Wettbewerb nicht abgeschlossen, Stage in
   * der Ergebniseingabe, Einzel bzw. Doppel (keine Mannschaften), beide Spieler bekannt.
   *
   * @param comp  Wettbewerb
   * @param stage Stage
   * @param m     Spiel
   * @return true, wenn der Button „Aufgabe / kampflos“ angeboten wird
   */
  private def canEditWalkover(comp: Competition, stage: Stage, m: MEntry): Boolean =
    base.Global.hasTourneyAccess(services.TourneyDB.tourney) && comp.status != CompStatus.FIN && stage.status == StageStatus.EIN &&
      !TeamEncounter.isTeam(comp.typ) && Seq(m.stNoA, m.stNoB).forall(s => !s.isBye && !s.isNN) && stage.noWinSets > 0

  /**
   * Öffnet den Dialog „Aufgabe / kampflos“ und übernimmt die Auswahl (siehe [[Walkover]]):
   * - Aufgabe: Ergebnis aus den eingetragenen vollständigen Sätzen und den Punkten im laufenden Satz bis zum Sieg des
   *   Gegners auffüllen (ist das Spiel schon eingetragen, bleibt das Ergebnis; der Gegner muss gewonnen haben),
   * - nicht angetreten: 0:11 je Satz für den Gegner,
   * - danach offene Spiele ausgeschiedener Spieler kampflos werten.
   *
   * @param gameNo Spielnummer
   */
  def editWalkover(gameNo: Int): Unit =
    for
      stage <- Global.currentSelection.stage
      comp  <- Global.currentSelection.competition
      m     <- stage.matches.find(_.gameNo == gameNo)
    do
      val pants   = comp.pants1Stage.toSeq
      val winSets = stage.noWinSets
      val direct  = StageHelper.directScore
      var balls: Seq[String] = Nil
      var directSets: Option[(Int, Int)] = None
      def played: Seq[(Int, Int)] =
        (1 to (winSets * 2) - 1).flatMap { setNo =>
          Option(dom.document.getElementById(s"input_${gameNo}_$setNo")).map(_.asInstanceOf[dom.html.Input].value.trim)
        }.filter(_.nonEmpty).flatMap(parseSetInput).filter(StageHelper.validBalls)
      def check(c: dialogs.DlgWalkover.Choice): Option[String] =
        Walkover.parse(c.wo) match
          case None => balls = Nil; directSets = None; None
          case Some((kind, loserA)) if kind == Walkover.Retired && m.finished =>
            val winnerOk = m.getWinner() == (if loserA then m.stNoB else m.stNoA)
            if winnerOk then { balls = Nil; directSets = None; None } else Some(gM("wo.winner"))
          case Some((kind, loserA)) if kind == Walkover.Retired && direct =>
            // direkte Eingabe: Zwischenstand aus dem Eingabefeld, z. B. "1:2"
            val cur = Option(dom.document.getElementById(s"input_${gameNo}_1")).map(_.asInstanceOf[dom.html.Input].value).getOrElse("")
            StageHelper.parsePartial(cur, winSets).toRight("wo.points").flatMap(Walkover.retireDirect(_, loserA, winSets)) match
              case Right(sc)  => directSets = Some(sc); None
              case Left(code) => Some(gM(code))
          case Some((_, loserA)) if direct =>
            directSets = Some(Walkover.walkoverResult(loserA, winSets)._1); None
          case Some((kind, loserA)) if kind == Walkover.Retired =>
            Walkover.retireBalls(played, loserA, c.points, winSets) match
              case Right(b)   => balls = b; None
              case Left(code) => Some(gM(code))
          case Some((_, loserA)) =>
            balls = Walkover.walkoverBalls(loserA, winSets); None
      dialogs.DlgWalkover.show(fullSnoName(m.stNoA, pants), fullSnoName(m.stNoB, pants), m.wo, !m.finished && !direct, check).foreach {
        case Some(choice) =>
          directSets.foreach { sets =>
            val playfieldVal = Option(dom.document.getElementById(s"table_$gameNo")).map(_.asInstanceOf[dom.html.Input].value.trim).getOrElse(m.playfield)
            stage.inputMatch(gameNo, sets, "", m.info, playfieldVal) match
              case Left(err) => error(s"StageInput: walkover inputMatch failed: ${err.msgCode}")
              case Right(_)  => ()
          }
          if (balls.nonEmpty) {
            val sets = balls.flatMap(parseSetInput).foldLeft((0, 0)) { case ((a, b), (x, y)) => if x > y then (a + 1, b) else (a, b + 1) }
            val playfieldVal = Option(dom.document.getElementById(s"table_$gameNo")).map(_.asInstanceOf[dom.html.Input].value.trim).getOrElse(m.playfield)
            stage.inputMatch(gameNo, sets, balls.mkString("·"), m.info, playfieldVal) match
              case Left(err) => error(s"StageInput: walkover inputMatch failed: ${err.msgCode}")
              case Right(_)  => ()
          }
          stage.matches.find(_.gameNo == gameNo).foreach { fm =>
            fm.wo = choice.wo
            if (fm.finished) {
              if (fm.startTime == null || fm.startTime.trim.isEmpty) fm.startTime = nowTimestamp()
              if (fm.endTime == null || fm.endTime.trim.isEmpty) fm.endTime = nowTimestamp()
            }
          }
          services.TourneyDB.tourney.updateStage(stage) match
            case Right(updatedStage) =>
              Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
              render()
            case Left(err) =>
              error(s"StageInput: Failed to save walkover: ${err.msgCode}")
        case None => ()
      }

  /**
   * Wertet offene Spiele ausgeschiedener Spieler (Aufgabe bzw. nicht angetreten) in den Stages des Wettbewerbs
   * kampflos und nimmt überholte automatische Wertungen zurück (siehe [[Walkover.applyAuto]]). Nur mit Schreibrecht
   * und für Einzel bzw. Doppel.
   *
   * @param comp Wettbewerb
   */
  private def applyAutoWalkovers(comp: Competition): Unit =
    if (base.Global.hasTourneyAccess(services.TourneyDB.tourney) && comp.status != CompStatus.FIN && !TeamEncounter.isTeam(comp.typ)) {
      val tourney    = services.TourneyDB.tourney
      val compStages = tourney.stages.filter(s => s != null && s.coId == comp.id).toSeq
      val out        = Walkover.outPlayers(compStages.flatMap(_.matches))
      compStages.filter(s => s.status == StageStatus.EIN && s.noWinSets > 0).foreach { st =>
        if (Walkover.applyAuto(st, out).nonEmpty) {
          tourney.updateStage(st) match
            case Right(updated) =>
              if (Global.currentSelection.stage.exists(_.id == updated.id))
                Global.currentSelection = Global.currentSelection.copy(stage = Some(updated))
            case Left(err) => error(s"StageInput: auto walkover failed: ${err.msgCode}")
        }
      }
    }

  /** Zeile „Aufgabe/kampflos“ für den Spielinfo-Dialog. */
  private def woInfo(text: String): String = if (text.isEmpty) "" else s"\nWO:             $text"

  /**
   * Speichert geplante Ansetzung (siehe [[MEntry.scheduled]]) und Bemerkung (bereinigt, siehe [[MEntry.cleanRemark]])
   * eines Spiels und zeigt die Eingabe neu an (Markierung „!“ bei Spielen mit Bemerkung). Gespeichert wird nur bei
   * einer Änderung; eine geänderte Ansetzung wird an das Matchboard gemeldet („Nächste Spiele“).
   *
   * @param stage     Spielphase
   * @param gameNo    Spielnummer
   * @param scheduled Ansetzung aus dem Feld datetime-local, "JJJJ-MM-TTTHH:MM" (leer bzw. ungültig = entfernen)
   * @param text      eingegebene Bemerkung (leer = entfernen)
   */
  def saveMatchInfo(stage: Stage, gameNo: Int, scheduled: String, text: String): Unit =
    stage.matches.find(_.gameNo == gameNo).foreach { m =>
      val remark = MEntry.cleanRemark(text)
      val sched  = MEntry.cleanScheduled(scheduled)
      if (remark != m.remark || sched != m.scheduled) {
        val schedChanged = sched != m.scheduled
        m.remark = remark
        m.scheduled = sched
        services.TourneyDB.tourney.updateStage(stage) match
          case Right(updatedStage) =>
            Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
            // „Nächste Spiele“ auf dem Matchboard: nur offene Spiele
            if (schedChanged) sendMatchboardUpdate("schedule", "", m, stage, Some(if m.finished then "" else sched))
            render()
          case Left(err) =>
            error(s"StageInput: Failed to save match info: ${err.msgCode}")
      }
    }

  def acceptMatchResult(gameNo: Int, infoText: String): Unit =
    Global.currentSelection.stage.foreach { stage =>
      val comp = Global.currentSelection.competition.get
      val isFin = comp.status == CompStatus.FIN || stage.status != StageStatus.EIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)
      if (isFin) {
        debug("StageInput: Cannot accept match result because stage is not in EIN status or user has no write access.")
      } else {
        val setsStr = infoText.stripPrefix("Result").trim
        val sets = setsStr.split(",").map(_.trim).filter(_.nonEmpty)
        
        val winSets = stage.noWinSets
        val maxSets = winSets * 2 - 1
        
        // 1. Fill the HTML input elements with the short format values (direkte Eingabe: Stand "a:b")
        if (StageHelper.directScore) {
          Option(dom.document.getElementById(s"input_${gameNo}_1")).foreach(_.asInstanceOf[dom.html.Input].value = sets.headOption.getOrElse(""))
        } else for (setIdx <- 1 to maxSets) {
          val el = dom.document.getElementById(s"input_${gameNo}_$setIdx").asInstanceOf[dom.html.Input]
          if (el != null) {
            if (setIdx <= sets.length) {
              val set = sets(setIdx - 1)
              val pts = set.split(":").map(_.trim.toInt)
              if (pts.length == 2) {
                val aPoints = pts(0)
                val bPoints = pts(1)
                el.value = StageHelper.setLevel.formatShort((aPoints, bPoints))
              } else {
                el.value = ""
              }
            } else {
              el.value = ""
            }
          }
        }
        
        // 2. Run the validation logic so that the Save button is enabled and sets badge is updated
        checkMatchValidity(gameNo, winSets)

        // 3. Reset the info button class in the DOM
        val infoBtn = dom.document.getElementById(s"${InfoMatchBtn.id}-$gameNo").asInstanceOf[dom.html.Button]
        if (infoBtn != null) {
          infoBtn.className = "btn btn-outline-info"
        }
        
        info(s"Ergebnis für Spiel $gameNo in Eingabefelder übertragen. Bitte mit dem grünen Haken-Button speichern.")
      }
    }

