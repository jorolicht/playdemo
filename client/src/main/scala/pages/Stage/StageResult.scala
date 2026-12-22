package pages
package Stage

import org.scalajs.dom
import base.*
import shared.model.*
import shared.format.SwissSys
import scala.scalajs.js

object StageResult extends BasePage with JsWrapper:
  def name = PageNameTyp("StageResult")

  /**
   * Spaltenüberschrift einer Ebene der Gruppentabelle. Bei Mannschaften stammt sie aus dem Wertungssystem
   * (0 = Begegnungen, 1 = Spiele, 2 = Sätze), sonst 0 = Spiele, 1 = Sätze, 2 = Bälle.
   *
   * @param g     Gruppe
   * @param depth Abstand zur obersten Ebene
   * @return Plural der Stufe aus dem Wertungssystem, leer wenn es die Stufe nicht gibt; bei Schach statt "Halbpunkte"
   *         die Überschrift "Punkte"
   */
  def levelHeader(g: shared.format.Group, depth: Int): String =
    import shared.sport.{ Sports, localized }
    if depth == 1 && Sports.current.isChess then gM("results.thPoints")
    else Sports.current.forFormat(g.format).levelBelowMatch(depth).map(_.name.localized(Global.lang).plural).getOrElse("")

  /**
   * Zelle der Satzebene in der Gruppentabelle.
   *
   * @param sts gewonnene und verlorene Einheiten
   * @return "a:b"; bei Schach die Punkte mit ½ (Halbpunkte / 2), z. B. "2½"
   */
  def setsCell(sts: (Int, Int)): String =
    val cfg = shared.sport.Sports.current
    if cfg.isChess then cfg.pointsText(sts._1) else s"${sts._1}:${sts._2}"
  val NextStageBtn:   HtmlId = genId(name)
  /** Download der TRF-Datei (Schach, Paarungs-Engine) */
  val TrfBtn:         HtmlId = genId(name)
  /**
   * Name des Wettbewerbs eines Wettbewerbsabschnitts (Überschrift der Druckausgabe).
   *
   * @param stage Wettbewerbsabschnitt
   * @return Name, leer wenn der Wettbewerb fehlt
   */
  def compName(stage: Stage): String =
    services.TourneyDB.tourney.competitions.find(c => c != null && c.id == stage.coId).map(_.name).getOrElse("")

  /**
   * Wurden im Wettbewerbsabschnitt schon Ergebnisse eingegeben? Freilose (fest gesetzte Sieger) zählen nicht.
   * Davon hängt ab, ob "START nachfolgender Abschnitt" aktiv ist.
   *
   * @param stage Wettbewerbsabschnitt
   * @return true, wenn mindestens ein Spiel ein eingegebenes Ergebnis hat
   */
  def hasResults(stage: Stage): Boolean =
    stage.matches.exists(m => m.finished && m.status != MEntry.MS_FIX)

  /**
   * Legt nach dem Dialog "Neuen Wettbewerbsabschnitt starten" einen nachfolgenden Abschnitt an (Vorgänger
   * vorbelegt) und öffnet dessen Administration. Aufruf aus StageResult und CompetitionInfo ("Nachfolger").
   *
   * @param comp  Wettbewerb
   * @param stage Wettbewerbsabschnitt, der Vorgänger wird
   */
  def prepareSuccessor(comp: Competition, stage: Stage): Unit =
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    val existingStages = services.TourneyDB.tourney.stages.toSeq.filter(s => s != null && s.coId == comp.id && !s.deleted)
    // Phasenplan aus einer Turniervorlage: Name, Spielsystem und Gewinnsätze vorbelegen
    val plan = TourneyTemplate.nextPlan(comp, existingStages)
    dialogs.DlgStageStart.show(existingStages, Some(stage.id), plan.map(_.name).getOrElse("")).map {
      case Right(res) =>
        val usedPlan = plan.filter(_.name.equalsIgnoreCase(res.name))
        val initialNoPlayers = if (existingStages.isEmpty) comp.pants1Stage.count(_.active) else 0
        services.TourneyDB.tourney.addStage(
          coId = comp.id,
          prefId = res.prefId,
          name = res.name,
          stageConfig = StageConfig.CFG,
          size = 8,
          noPlayers = initialNoPlayers
        ) match {
          case Right(created) =>
            val newStage = usedPlan.fold(created) { p =>
              TourneyTemplate.applyPlan(created, p)
              services.TourneyDB.tourney.updateStage(created).getOrElse(created)
            }
            val updatedCompOpt = services.TourneyDB.tourney.competitions.find(c => c != null && c.id == comp.id)
            Global.currentSelection = Global.currentSelection.copy(stage = Some(newStage), competition = updatedCompOpt)
            comps.ContextHeader.render()
            loadPage(PageNameTyp("StageAdmin"), "")
          case Left(err) =>
            error(s"Failed to start stage: ${err.msgCode}")
        }
      case _ => debug("Start stage cancelled")
    }

  /** Button "Wettbewerb finalisieren" (Jeder-gegen-Jeden, KO-Runde, Schweizer System). */
  val FinalizeCompBtn: HtmlId = genId(name)

  /**
   * Darf der ausgewählte Wettbewerb finalisiert werden? Nur laufende Wettbewerbe mit Schreibrecht.
   *
   * @return true, wenn der Button aktiv ist
   */
  def canFinalize: Boolean =
    Global.currentSelection.competition.exists(_.status == CompStatus.RUN) &&
      base.Global.hasTourneyAccess(services.TourneyDB.tourney)

  /** Umschalter der Rückrunde einer Doppelten Runde: Gesamttabelle bzw. nur Rückrunde. */
  val BtnDrrTotal:  HtmlId = genId(name)
  val BtnDrrSecond: HtmlId = genId(name)

  /** Ansicht der Rückrunde einer Doppelten Runde: true = Gesamttabelle (Standard), false = nur Rückrunde. */
  var drrTotal: Boolean = true
  private var drrStageId: Option[StageId] = None

  /**
   * Gruppen der Ergebnisansicht eines Jeder-gegen-Jeden-Abschnitts. Bei der Rückrunde einer Doppelten Runde
   * je nach Umschalter die Gesamttabelle aus Hin- und Rückrunde oder nur die Rückrunde.
   *
   * @param stage Abschnitt
   * @param rr    Gruppe des Abschnitts
   * @return anzuzeigende Gruppen
   */
  def rrGroups(stage: Stage, rr: shared.format.Group): Seq[shared.format.Group] =
    if (stage.isPartner && drrTotal) StageAdmin.getStageGroups(stage) else Seq(rr)

  private var currentStartIndex: Int = 0
  private var resizeListener: Option[js.Function1[dom.Event, Unit]] = None
  private var keydownListener: Option[js.Function1[dom.KeyboardEvent, Unit]] = None

  def render(param: String = ""): Boolean = 
    Global.currentSelection.stage match
      case Some(stage) => 
        comps.ContextHeader.render()
        stage.data match
          case StageData.GroupsStage(groups) => 
            setMain(cviews.comps.html.StageLayout(stage, "RES")(cviews.pages.Stage.Result.html.PrintArea(stage)(cviews.pages.Stage.Result.html.Groups(stage, groups.toSeq))))
            true
          case StageData.KnockoutStage(_) if stage.stageConfig == StageConfig.DEL =>
            // Verliererrunde eines Doppelten K.-o.: Platzierung und Spiele der Verliererrunde
            setMain(cviews.comps.html.StageLayout(stage, "RES")(cviews.pages.Stage.Result.html.PrintArea(stage)(cviews.pages.Stage.Result.html.DoubleElimination(stage))))
            true
          case StageData.KnockoutStage(ko) => 
            setMain(cviews.comps.html.StageLayout(stage, "RES")(cviews.pages.Stage.Result.html.PrintArea(stage)(cviews.pages.Stage.Result.html.SingleElimination(stage))))
            initSlidingWindow()
            true
          case StageData.SwissStage(sw) => 
            setMain(cviews.comps.html.StageLayout(stage, "RES")(cviews.pages.Stage.Result.html.PrintArea(stage)(cviews.pages.Stage.Result.html.SwissSystem(stage, sw))))
            true
          case StageData.RoundRobinStage(rr) => 
            if (!drrStageId.contains(stage.id)) { drrTotal = true; drrStageId = Some(stage.id) }
            setMain(cviews.comps.html.StageLayout(stage, "RES")(cviews.pages.Stage.Result.html.PrintArea(stage)(cviews.pages.Stage.Result.html.RoundRobin(stage, rrGroups(stage, rr)))))
            true
      case None => 
        debug("StageResult: No stage selected, redirecting to Competition Info")
        loadPage(CompetitionInfo.name, "")
        false

  def initSlidingWindow(): Unit =
    currentStartIndex = 0
    val wrapper = dom.document.getElementById("tournamentWrapper").asInstanceOf[dom.html.Div]
    val container = dom.document.getElementById("tournamentContainer").asInstanceOf[dom.html.Div]
    
    if (wrapper == null || container == null) return

    val rounds = dom.document.querySelectorAll(".bracket-column")
    val totalRounds = rounds.length
    if (totalRounds == 0) return

    def parseFloat(s: String): Double =
      val clean = s.replaceAll("[^0-9.]", "")
      if (clean.isEmpty) 0.0 else clean.toDouble

    def getRoundWidth(): Double =
      val roundElem = rounds.item(0).asInstanceOf[dom.html.Div]
      if (roundElem == null) return 320.0
      val containerStyle = dom.window.getComputedStyle(wrapper)
      val gapStr = containerStyle.getPropertyValue("gap")
      val gap = if (gapStr != null && gapStr.nonEmpty) parseFloat(gapStr) else 40.0
      roundElem.offsetWidth.toDouble + gap

    def getVisibleRoundsCount(): Int =
      val containerWidth = container.offsetWidth.toDouble
      val roundWidth = getRoundWidth()
      val count = scala.math.floor(containerWidth / roundWidth).toInt
      if (count < 1) 1 else count

    def updateView(): Unit =
      val visibleRounds = getVisibleRoundsCount()
      val roundWidth = getRoundWidth()
      
      if (currentStartIndex + visibleRounds > totalRounds) {
        currentStartIndex = scala.math.max(0, totalRounds - visibleRounds)
      }
      
      val offset = -(currentStartIndex * roundWidth)
      wrapper.style.transform = s"translateX(${offset}px)"
      
      val firstMatchElem = dom.document.querySelector(".bracket-match").asInstanceOf[dom.html.Div]
      val H = if (firstMatchElem != null) firstMatchElem.offsetHeight.toDouble else 130.0
      
      val firstContent = dom.document.querySelector(".bracket-round-content").asInstanceOf[dom.html.Div]
      val G_0 = if (firstContent != null) {
        val computedStyle = dom.window.getComputedStyle(firstContent)
        val gapStr = computedStyle.getPropertyValue("gap")
        if (gapStr != null && gapStr.nonEmpty) parseFloat(gapStr) else 16.0
      } else 16.0

      for (i <- 0 until totalRounds) {
        val col = rounds.item(i).asInstanceOf[dom.html.Div]
        val content = col.querySelector(".bracket-round-content").asInstanceOf[dom.html.Div]
        if (content != null) {
          val r = scala.math.max(0, i - currentStartIndex)
          
          val gap = if (r == 0) G_0 else (scala.math.pow(2.0, r.toDouble) * (H + G_0) - H)
          val marginTop = if (r == 0) 0.0 else ((scala.math.pow(2.0, r.toDouble) - 1.0) / 2.0 * (H + G_0))
          
          content.style.setProperty("justify-content", "flex-start")
          content.style.setProperty("gap", s"${gap}px")
          
          val children = content.children
          for (j <- 0 until children.length) {
            val child = children.item(j).asInstanceOf[dom.html.Element]
            if (child != null) {
              if (j == 0) {
                child.style.setProperty("margin-top", s"${marginTop}px")
              } else {
                child.style.removeProperty("margin-top")
              }
            }
          }
          
          val matches = content.querySelectorAll(".bracket-match")
          val isFirstColumn = i == 0

          for (j <- 0 until matches.length) {
            val matchElem = matches.item(j).asInstanceOf[dom.html.Div]
            if (matchElem != null) {
              val isThirdPlaceCard = matchElem.classList.contains("third-place-card")
              
              if (r > 0 && !isFirstColumn && !isThirdPlaceCard) {
                val D = scala.math.pow(2.0, (r - 1).toDouble) * (H + G_0) / 2.0
                matchElem.classList.add("has-connector")
                matchElem.style.setProperty("--parent-distance", s"${D}px")
              } else {
                matchElem.classList.remove("has-connector")
                matchElem.style.removeProperty("--parent-distance")
              }
            }
          }
        }
      }
      
      val prevBtn = dom.document.getElementById("prevBtn").asInstanceOf[dom.html.Button]
      val nextBtn = dom.document.getElementById("nextBtn").asInstanceOf[dom.html.Button]
      
      if (prevBtn != null) {
        prevBtn.disabled = currentStartIndex == 0
      }
      if (nextBtn != null) {
        nextBtn.disabled = currentStartIndex + visibleRounds >= totalRounds
      }

    val prevBtn = dom.document.getElementById("prevBtn").asInstanceOf[dom.html.Button]
    val nextBtn = dom.document.getElementById("nextBtn").asInstanceOf[dom.html.Button]

    if (prevBtn != null) {
      prevBtn.addEventListener("click", (_: dom.Event) => {
        if (currentStartIndex > 0) {
          currentStartIndex -= 1
          updateView()
        }
      })
    }
    if (nextBtn != null) {
      nextBtn.addEventListener("click", (_: dom.Event) => {
        val visibleRounds = getVisibleRoundsCount()
        if (currentStartIndex + visibleRounds < totalRounds) {
          currentStartIndex += 1
          updateView()
        }
      })
    }

    resizeListener.foreach(l => dom.window.removeEventListener("resize", l))
    keydownListener.foreach(l => dom.document.removeEventListener("keydown", l))

    val rListener: js.Function1[dom.Event, Unit] = (_: dom.Event) => updateView()
    val kListener: js.Function1[dom.KeyboardEvent, Unit] = (event: dom.KeyboardEvent) => {
      if (event.key == "ArrowLeft" && currentStartIndex > 0) {
        currentStartIndex -= 1
        updateView()
      } else if (event.key == "ArrowRight") {
        val visibleRounds = getVisibleRoundsCount()
        if (currentStartIndex + visibleRounds < totalRounds) {
          currentStartIndex += 1
          updateView()
        }
      }
    }

    resizeListener = Some(rListener)
    keydownListener = Some(kListener)

    dom.window.addEventListener("resize", rListener)
    dom.document.addEventListener("keydown", kListener)

    dom.window.setTimeout(() => updateView(), 100)

  override def handleEvent(elem: org.scalajs.dom.raw.HTMLElement, event: org.scalajs.dom.Event): Unit =
    HtmlId(elem.id) match
      case `NextStageBtn` =>
        import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
        val currentStage = Global.currentSelection.stage.get
        val comp = Global.currentSelection.competition.get
        
        if (currentStage.stageConfig.format == StageFormat.SW) {
          startNextSwissRound(currentStage)
        } else if (currentStage.mFinished < currentStage.mTotal) {
          // nicht alle Ergebnisse eingegeben: nur Hinweis, kein neuer Abschnitt
          dialogs.DlgMsgbox.show(gMP("next_incomplete", currentStage.mFinished.toString, currentStage.mTotal.toString),
            gMP("btn_next"), List(shared.BoxButton.Ok))
        } else {
          prepareSuccessor(comp, currentStage)
        }
      case `FinalizeCompBtn` => finalizeCompetition()
      case `TrfBtn`          => exportTrf()
      case `BtnDrrTotal`     => drrTotal = true;  render()
      case `BtnDrrSecond`    => drrTotal = false; render()
      case _ =>

  /**
   * Lädt den ausgewählten Abschnitt (Schweizer System mit Paarungs-Engine) als TRF-Datei für die
   * Auswertung (FIDE/DSB) herunter: `<Turnier>_<Wettbewerb>.trf`. Partien ohne Ergebnis fehlen
   * (laufende Runde).
   */
  def exportTrf(): Unit =
    for
      stage <- Global.currentSelection.stage
      comp  <- Global.currentSelection.competition
    do
      val tourney = services.TourneyDB.tourney
      shared.format.ChessPairing.report(stage, comp, tourney, shared.sport.Sports.get(stage.scoring)) match
        case Left(err) => dialogs.DlgMsgbox.showError(err, gMP("btn_trf"))
        case Right(t)  =>
          def part(s: String) = s.trim.replaceAll("[^A-Za-z0-9ÄÖÜäöüß]+", "-").stripPrefix("-").stripSuffix("-")
          val name = Seq(part(tourney.name), part(comp.name)).filter(_.nonEmpty).mkString("_") match
            case "" => "turnier.trf"
            case n  => s"$n.trf"
          val blob = new dom.Blob(js.Array(shared.format.Trf.write(t)), dom.BlobPropertyBag("text/plain;charset=utf-8"))
          val url  = dom.URL.createObjectURL(blob)
          val a    = dom.document.createElement("a").asInstanceOf[dom.html.Anchor]
          a.href = url
          a.setAttribute("download", name)
          dom.document.body.appendChild(a)
          a.click()
          dom.document.body.removeChild(a)
          dom.window.setTimeout(() => dom.URL.revokeObjectURL(url), 1000)

  /**
   * Finalisiert nach Rückfrage den ausgewählten Wettbewerb (Status FIN, wie "Finalisieren" in der
   * Wettbewerbsübersicht). Der aktuelle Wettbewerbsabschnitt wird vorher als Urkunden-Abschnitt markiert;
   * anschließend wird die Wettbewerbsübersicht (CompetitionInfo) angezeigt.
   */
  def finalizeCompetition(): Unit =
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    import shared.BoxButton
    Global.currentSelection.competition.filter(_ => canFinalize).foreach { comp =>
      dialogs.DlgMsgbox.show(gMP("finalize_confirm", comp.name), gMP("btn_finalize"), List(BoxButton.Yes, BoxButton.No)).map {
        case BoxButton.Yes =>
          // vor dem Finalisieren: danach lassen sich die Abschnitte nicht mehr ändern
          Global.currentSelection.stage.foreach(st => CompetitionInfo.setCertificateStage(st.id))
          services.TourneyDB.tourney.updateCompetition(comp.copy(status = CompStatus.FIN, version = comp.version + 1)) match
            case Right(c) =>
              Global.currentSelection = Global.currentSelection.copy(competition = Some(c))
              comps.ContextHeader.render()
              loadPage(CompetitionInfo.name, "")
            case Left(err) => error(s"Failed to finalize competition: ${err.msgCode}")
        case _ => debug("StageResult: finalize cancelled")
      }
    }

  /**
   * Startet die nachfolgende Runde für das Schweizer System (Swiss Stage) aus der Ergebnisansicht.
   * Ermittelt die nächste Runden-Nummer, ruft stage.initMatches auf, setzt den Status
   * auf EIN, aktualisiert die DB und navigiert zur Ergebniseingabe (StageInput).
   */
  private def startNextSwissRound(stage: Stage): Unit =
    Global.currentSelection.competition.foreach { comp =>
      val isFin = comp.status == CompStatus.FIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)
      if (isFin) {
        debug("StageResult: Cannot start next Swiss round because competition is finalized or no write access.")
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
