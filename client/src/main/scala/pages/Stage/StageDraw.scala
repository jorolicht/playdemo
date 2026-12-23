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

/**
 * Page handling the draw view for a stage.
 * Displays groups or elimination tree and allows swapping players before starting matches.
 */
object StageDraw extends BasePage with JsWrapper:
  def name = PageNameTyp("StageDraw")

  /** Button to start playing the stage. */
  val BtnStartPlaying: HtmlId = genId(name)
  /** Button to start Swiss round. */
  val BtnStartSwiss:   HtmlId = genId(name)
  /** Button to apply custom seeding permutation. */
  val BtnSetzen:       HtmlId = genId(name)
  /** HTML ID prefix for interactive player items (allows drag/click swap). */
  val PlayerItem:      HtmlId = genId(name)
  /** Select menu for Swiss System draw pairing option. */
  val SelectSwissDrawOption: HtmlId = genId(name)
  /** Schach (Paarungs-Engine): Anfangsfarbe und Rundenzahl in Runde 1. */
  val SelectChessColor:  HtmlId = genId(name)
  val SelectChessRounds: HtmlId = genId(name)
  /** Schach (Paarungs-Engine): Abwesenheit in der ausgelosten Runde (Spieler, Art, Eintragen, Entfernen je Spieler). */
  val SelectAbsPlayer:   HtmlId = genId(name)
  val SelectAbsType:     HtmlId = genId(name)
  val BtnAbsAdd:         HtmlId = genId(name)
  val BtnAbsDel:         HtmlId = genId(name)

  private var selectedPlayer: Option[(Int, SNO, HTMLElement)] = None
  private var rrResizeListener: Option[scala.scalajs.js.Function1[dom.Event, Unit]] = None
  private var lastSwissDrawOption: DrawOption = DrawOption.SwUpperLower

  /**
   * Darf die Auslosung der Stage noch geändert werden (Spieler tauschen, Setzen, Paarungsmodus, Start)?
   * Nur im Status Auslosung (AUS); beim Schweizer System zusätzlich im Status FIN, wenn die nächste
   * Runde ausgelost wird. Sobald Spiele laufen (EIN), sind keine Änderungen mehr möglich.
   * Außerdem nur mit Schreibrecht und wenn der Wettbewerb nicht finalisiert ist. Die Rückrunde einer
   * Doppelten Runde ist nie änderbar, sie übernimmt die Auslosung der Hinrunde.
   *
   * @param stage Stage
   * @return true, wenn die Auslosung änderbar ist
   */
  /**
   * Legt beim Start der Spielphase die gekoppelte Partner-Stage an und benennt die erste Stage um:
   * Doppelte Runde → Rückrunde, Doppeltes K.-o. → Verliererrunde mit Finale. Andere Stages und bereits
   * gekoppelte Stages bleiben unverändert.
   *
   * @param stage gerade gestartete Stage
   * @return die (ggf. umbenannte) Stage oder ein Fehler beim Anlegen der Partner-Stage
   */
  def linkSecondLeg(stage: Stage): Either[shared.basic.AppError, Stage] =
    if (stage.isLinked) Right(stage)
    else stage.stageConfig match
      case StageConfig.DRR =>
        services.TourneyDB.tourney.addLinkedStage(stage, LinkKind.DRR, gMP("drr_first", stage.name), gMP("drr_second", stage.name)).map(_._1)
      case StageConfig.DE =>
        services.TourneyDB.tourney.addLinkedStage(stage, LinkKind.DE, gMP("de_first", stage.name), gMP("de_second", stage.name)).map(_._1)
      case _ => Right(stage)

  def canEditDraw(stage: Stage): Boolean =
    val compFin = services.TourneyDB.tourney.competitions.exists(c => c != null && c.id == stage.coId && c.status == CompStatus.FIN)
    val statusOk = stage.status == StageStatus.AUS || (stage.stageConfig.format == StageFormat.SW && stage.status == StageStatus.FIN)
    // die Rückrunde einer Doppelten Runde übernimmt die Auslosung der Hinrunde
    statusOk && !compFin && !stage.isPartner && base.Global.hasTourneyAccess(services.TourneyDB.tourney)

  def render(param: String = ""): Boolean = 
    selectedPlayer = None
    rrResizeListener.foreach(l => dom.window.removeEventListener("resize", l))
    rrResizeListener = None
    Global.currentSelection.stage match
      case Some(r) => 
        comps.ContextHeader.render()
        if (r.status == StageStatus.CFG) {
          setMain(cviews.comps.html.StageLayout(r, "DRW")(cviews.pages.Stage.Draw.html.TBD(r)))
          true
        } else {
          r.data match
            case StageData.GroupsStage(groups) =>
              setMain(cviews.comps.html.StageLayout(r, "DRW")(cviews.pages.Stage.Draw.html.Groups(r, groups.toSeq)))
              true
            case StageData.RoundRobinStage(rrGroup) =>
              setMain(cviews.comps.html.StageLayout(r, "DRW")(cviews.pages.Stage.Draw.html.RoundRobin(r, Seq(rrGroup))))
              initRoundRobinConnections(rrGroup.size)
              true
            case StageData.SwissStage(swGroup) =>
              setMain(cviews.comps.html.StageLayout(r, "DRW")(cviews.pages.Stage.Draw.html.SwissSystem(r, swGroup, lastSwissDrawOption)))
              true
            case StageData.KnockoutStage(_) if r.stageConfig == StageConfig.DEL =>
              // Verliererrunde: keine eigene Auslosung, sie wird aus den Ergebnissen der Gewinnerrunde befüllt
              setMain(cviews.comps.html.StageLayout(r, "DRW")(play.twirl.api.Html(
                s"""<div class="alert alert-info py-2 small"><i class="bi bi-link-45deg me-1"></i>${gMP("de_partner")}</div>""")))
              true
            case StageData.KnockoutStage(state) =>
              val g = Group(1, state.size, 1, "KO-Baum (Setzung)", r.noWinSets)
              state.pants.zipWithIndex.foreach { case (p, i) => if (i < g.pants.length) g.pants(i) = p }
              setMain(cviews.comps.html.StageLayout(r, "DRW")(cviews.pages.Stage.Draw.html.SingleElimination(r, Seq(g))))
              true
        }

      case None => 
        debug("StageDraw: No stage selected, redirecting to Competition Info")
        loadPage(CompetitionInfo.name, "")
        false

  override def handleEvent(elem: HTMLElement, event: Event): Unit = 
    if Global.currentSelection.stage.exists(st => !canEditDraw(st)) then
      debug("StageDraw: draw is locked (matches running, competition finalized or no write access)")
    else HtmlId(elem.id) match
      case `SelectSwissDrawOption` =>
        val select = elem.asInstanceOf[dom.html.Select]
        val optName = select.value
        val stage = Global.currentSelection.stage.get
        stage.data match {
          case StageData.SwissStage(g) =>
            val opt = try DrawOption.valueOf(optName) catch { case _: Exception => DrawOption.Unknown }
            if (opt != DrawOption.Unknown) {
              lastSwissDrawOption = opt
              g.pairing(0) = SwissSys.initPairing(g.swPants, opt)
              services.TourneyDB.tourney.updateStage(stage) match {
                case Right(updatedStage) =>
                  Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                  render()
                case Left(err) =>
                  dialogs.DlgMsgbox.showError(err, gM("error.ctx.savePairing"))
              }
            }
          case _ =>
        }
      case `SelectChessColor` =>
        val value = elem.asInstanceOf[dom.html.Select].value
        // „zufällig“: einmal gelost und als Weiß/Schwarz gespeichert
        val color = if (value == "random") (if (scala.util.Random.nextBoolean()) "w" else "b") else value
        repairChessRound(_.initialColor = color)
      case `SelectChessRounds` =>
        val n = elem.asInstanceOf[dom.html.Select].value.toIntOption.getOrElse(0)
        repairChessRound(_.rounds = n)
      case `BtnAbsAdd` =>
        val player = SNO.fromString(gE(SelectAbsPlayer).asInstanceOf[dom.html.Select].value)
        val kind   = gE(SelectAbsType).asInstanceOf[dom.html.Select].value
        if (player.isSingle || player.isDouble) repairChessRound { g =>
          val r = g.pairing.length
          if (kind == "W") g.withdrawn = g.withdrawn.updated(player, r)
          else g.absent = g.absent.updated(r, g.absent.getOrElse(r, Map.empty).updated(player, kind))
        }
      case id if id.id.startsWith(BtnAbsDel.id + "-") =>
        val player = SNO.fromString(elem.id.substring(BtnAbsDel.id.length + 1))
        repairChessRound { g =>
          val r = g.pairing.length
          g.absent = g.absent.updated(r, g.absent.getOrElse(r, Map.empty) - player).filter(_._2.nonEmpty)
          g.withdrawn = g.withdrawn - player
        }
      case `BtnSetzen` =>
        applySeeding()
      case `BtnStartPlaying` =>
        val stage = Global.currentSelection.stage.get
        val comp = Global.currentSelection.competition.get
        val isFin = comp.status == CompStatus.FIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)
        if (isFin) {
          debug("Cannot start playing: competition is finalized or no write access.")
        } else {
          stage.initMatches(comp.typ) match {
            case Right(_) =>
              stage.status = StageStatus.EIN
              services.TourneyDB.tourney.updateStage(stage).flatMap(linkSecondLeg) match {
                case Right(updatedStage) =>
                  Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                  loadPage(StageInput.name, "")
                case Left(err) =>
                  error(s"Failed to update stage status: ${err.msgCode}")
              }
            case Left(err) =>
              error(s"Failed to initialize matches: ${err.msgCode}")
          }
        }

      case `BtnStartSwiss` =>
        val rnd   = getData(elem, "rnd", 0)
        val stage = Global.currentSelection.stage.get
        val comp = Global.currentSelection.competition.get
        val isFin = comp.status == CompStatus.FIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)
        if (isFin) {
          debug("Cannot start Swiss round: competition is finalized or no write access.")
        } else {
          val startResult = stage.initMatches(comp.typ, rnd).map(_ => {
            stage.status = StageStatus.EIN
          })
          startResult match {
            case Right(_) =>
              services.TourneyDB.tourney.updateStage(stage) match {
                case Right(updatedStage) =>
                  Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                  loadPage(StageInput.name, "")
                case Left(err) =>
                  error(s"Failed to update stage status: ${err.msgCode}")
              }
            case Left(err) =>
              error(s"Failed to initialize matches: ${err.msgCode}")
          }
        }

      case id if id.id.startsWith(PlayerItem.id) =>
        val comp = Global.currentSelection.competition.get
        if (comp.status == CompStatus.FIN || !base.Global.hasTourneyAccess(services.TourneyDB.tourney)) {
          debug("Cannot swap players: competition is finalized or no write access.")
        } else {
          val suffix = elem.id.substring(PlayerItem.id.length + 1)
          val dashIdx = suffix.indexOf('-')
          val grId = suffix.substring(0, dashIdx).toInt
          val sno = SNO.fromString(suffix.substring(dashIdx + 1))
          val li = elem.asInstanceOf[HTMLElement]

          selectedPlayer match {
            case None =>
              selectedPlayer = Some((grId, sno, li))
              li.classList.add("bg-warning")
              li.classList.add("text-dark")
            case Some((oldGrId, oldSno, oldLi)) =>
              if (oldGrId == grId && oldSno == sno) {
                // Deselect
                li.classList.remove("bg-warning")
                li.classList.remove("text-dark")
                selectedPlayer = None
              } else {
                // Highlight the second player too!
                li.classList.add("bg-warning")
                li.classList.add("text-dark")

                // Swap confirmation
                val p1Name = if (oldSno.isBye) "Freilos" else comp.pants1Stage.find(_.id == oldSno).map(_.name).getOrElse("Freilos")
                val p2Name = if (sno.isBye) "Freilos" else comp.pants1Stage.find(_.id == sno).map(_.name).getOrElse("Freilos")
                val stage = Global.currentSelection.stage.get

                dialogs.DlgMsgbox.show(
                  s"Möchten Sie Spieler ${p1Name} und Spieler ${p2Name} vertauschen?",
                  "Spieler tauschen",
                  List(shared.BoxButton.Yes, shared.BoxButton.No)
                ).map {
                  case shared.BoxButton.Yes =>
                    if (stage.isKoStage) {
                      SingleElimination.swapPlayers(stage, oldSno, sno)
                    } else if (stage.stageConfig.format == StageFormat.SW) {
                      lastSwissDrawOption = DrawOption.SwManual
                      val maxRound = if (stage.matches.isEmpty) 0 else stage.matches.collect { case m: MEntrySw => m.round }.maxOption.getOrElse(0)
                      val sw = stage.data.asInstanceOf[StageData.SwissStage].state
                      val numTabs = sw.pairing.length.max(1)
                      val activeDrawRound = if (maxRound < numTabs) maxRound + 1 else 0
                      
                      // Schach: auch in Runde 1 innerhalb der Paarung tauschen (Startnummern bleiben, Farbtausch)
                      if (activeDrawRound > 1 || services.ChessDraw.uses(stage)) {
                        SwissSys.swapPairing(stage, activeDrawRound.max(1), oldSno, sno)
                      } else {
                        SwissSys.swapPlayers(stage, oldSno, sno)
                      }
                    } else {
                      Groups.swapPlayers(stage, oldGrId, oldSno, grId, sno)
                    }
                    services.TourneyDB.tourney.updateStage(stage) match {
                      case Right(updatedStage) =>
                        Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                      case _ =>
                    }
                    selectedPlayer = None
                    render()
                  case _ =>
                    oldLi.classList.remove("bg-warning")
                    oldLi.classList.remove("text-dark")
                    li.classList.remove("bg-warning")
                    li.classList.remove("text-dark")
                    selectedPlayer = None
                }
              }
          }
        }
      case _ =>

  /**
   * Schach: ändert eine Einstellung der Spielphase (Anfangsfarbe, Rundenzahl, Abwesenheit, Rückzug) und lost die
   * ausgeloste, noch nicht gestartete Runde neu aus; sonst wird nur die Einstellung gespeichert. Lehnt die Engine
   * ab (z. B. zu wenige Spieler), bleibt die bisherige Einstellung.
   *
   * @param change Änderung am Zustand des Schweizer Systems
   */
  private def repairChessRound(change: SwissSys => Unit): Unit =
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    for
      stage <- Global.currentSelection.stage
      comp  <- Global.currentSelection.competition
    do stage.data match
      case StageData.SwissStage(g) =>
        val before = (g.initialColor, g.rounds, g.absent, g.withdrawn)
        change(g)
        def save(): Unit =
          services.TourneyDB.tourney.updateStage(stage) match
            case Right(updated) =>
              Global.currentSelection = Global.currentSelection.copy(stage = Some(updated))
              render()
            case Left(err) => dialogs.DlgMsgbox.showError(err, gM("error.ctx.savePairing"))
        if (shared.format.ChessPairing.nextRound(stage) == g.pairing.length)
          // bis zum Ergebnis der Engine gesperrt (render() gibt frei): sonst könnte die Runde mit der alten
          // Auslosung starten und die Engine sie danach überschreiben
          Seq(BtnStartSwiss, SelectChessColor, SelectChessRounds, SelectAbsPlayer, SelectAbsType, BtnAbsAdd).foreach { id =>
            Option(dom.document.getElementById(id.id)).foreach(_.setAttribute("disabled", "disabled"))
          }
          services.ChessDraw.pairNext(stage, comp).foreach {
            case Right(_)  => save()
            case Left(err) =>
              g.initialColor = before._1; g.rounds = before._2; g.absent = before._3; g.withdrawn = before._4
              dialogs.DlgMsgbox.showError(err, gM("error.ctx.chessPairing")); save()
          }
        else save()
      case _ => ()

  private def applySeeding(): Unit =
    Global.currentSelection.stage.foreach { stage =>
      stage.data match {
        case StageData.KnockoutStage(state) =>
          val inputs = dom.document.getElementsByClassName("draw-pos-input")
          val size = state.size
          
          val parsed = (0 until inputs.length).flatMap { i =>
            val input = inputs.item(i).asInstanceOf[dom.html.Input]
            val origPos = input.getAttribute("data-orig-pos").toIntOption
            val newPos = input.value.toIntOption
            for {
              op <- origPos
              np <- newPos
            } yield (op, np)
          }
          
          if (parsed.length != size) {
            dom.window.alert(gM("notice.seedReadError"))
          } else {
            val newPositions = parsed.map(_._2)
            val uniquePos = newPositions.distinct
            
            val isValidPermutation = newPositions.forall(p => p >= 1 && p <= size) && uniquePos.length == size
            
            if (!isValidPermutation) {
              dom.window.alert(gM("notice.seedInvalid", size.toString))
            } else {
              val newPants = scala.collection.mutable.ArrayBuffer.fill(size)(Pant(SNO.nn, name = ""))
              parsed.foreach { case (origPos, newPos) =>
                newPants(newPos - 1) = state.pants(origPos - 1)
              }
              
              state.pants.clear()
              state.pants ++= newPants
              
              state.sno2pos = scala.collection.mutable.Map[String, Int]()
              for (i <- 0 until size) state.sno2pos += (state.pants(i).id.toString -> i)
              
              services.TourneyDB.tourney.updateStage(stage) match {
                case Right(updatedStage) =>
                  Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                  render()
                case Left(err) =>
                  dialogs.DlgMsgbox.showError(err, gM("error.ctx.saveSeeding"))
              }
            }
          }
        case _ =>
      }
    }

  /**
   * Initializes the connection lines representing the first round pairings in a Round Robin stage.
   * Draws straight, rectangular elbow lines outside the group card, updated dynamically on resize.
   *
   * @param size The number of players/positions in the group.
   */
  private def initRoundRobinConnections(size: Int): Unit =
    def updateConnections(): Unit =
      val svg = dom.document.querySelector(".rr-draw-connections").asInstanceOf[dom.html.Element]
      val ul = dom.document.querySelector(".list-group").asInstanceOf[dom.html.UList]
      val card = dom.document.querySelector(".draw-wrapper .card").asInstanceOf[dom.html.Element]
      if (svg == null || ul == null || card == null) return
      
      // Clear SVG children
      while (svg.lastChild != null) {
        svg.removeChild(svg.lastChild)
      }
      
      val listItems = ul.querySelectorAll(".player-draw-item")
      if (listItems.length < size) return
      
      import shared.utils.GroupPlan
      val plan = GroupPlan.forSport(size, Global.currentSelection.stage.exists(st => shared.sport.Sports.get(st.scoring).isChess))
      if (plan.rounds.length == 0) return
      val round1Matches = plan.rounds(0)
      
      val cardRect = card.getBoundingClientRect()
      val svgRect = svg.getBoundingClientRect()
      val xStart = cardRect.right - svgRect.left
      val xStartAdjusted = xStart - 2.0
      val colors = Array("#0d6efd", "#198754", "#0dcaf0", "#e67e22")
      
      round1Matches.zipWithIndex.foreach { case (wgw, idx) =>
        val p1 = wgw._1
        val p2 = wgw._2
        
        // Only draw connection if both players are valid (not BYEs)
        if (p1 <= size && p2 <= size) {
          val idx1 = p1 - 1
          val idx2 = p2 - 1
          val li1 = listItems.item(idx1).asInstanceOf[dom.html.LI]
          val li2 = listItems.item(idx2).asInstanceOf[dom.html.LI]
          
          if (li1 != null && li2 != null) {
            val li1Rect = li1.getBoundingClientRect()
            val li2Rect = li2.getBoundingClientRect()
            
            val y1 = li1Rect.top - svgRect.top + li1Rect.height / 2.0
            val y2 = li2Rect.top - svgRect.top + li2Rect.height / 2.0
            
            val span = scala.math.abs(idx2 - idx1)
            val xOffset = xStart + 15.0 + (span * 8.0)
            
            val path = dom.document.createElementNS("http://www.w3.org/2000/svg", "path").asInstanceOf[dom.Element]
            // Straight, rectangular elbow line
            path.setAttribute("d", s"M ${xStartAdjusted} ${y1} L ${xOffset} ${y1} L ${xOffset} ${y2} L ${xStartAdjusted} ${y2}")
            
            val color = colors(idx % colors.length)
            path.setAttribute("style", s"stroke: ${color}; stroke-width: 2px; stroke-opacity: 0.7; fill: none; stroke-dasharray: 4 2;")
            svg.appendChild(path)
          }
        }
      }

    val rListener: scala.scalajs.js.Function1[dom.Event, Unit] = (_: dom.Event) => updateConnections()
    rrResizeListener = Some(rListener)
    dom.window.addEventListener("resize", rListener)
    
    dom.window.setTimeout(() => updateConnections(), 100)
