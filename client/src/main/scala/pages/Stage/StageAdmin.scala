package pages
package Stage

import org.scalajs.dom
import org.scalajs.dom.raw.HTMLElement
import org.scalajs.dom.{MouseEvent, Event}
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.collection.mutable.ArrayBuffer

import base.*
import shared.MainIds.*
import shared.model.*
import shared.format.*
import shared.utils.DrawRules
import dialogs.*

/**
 * Page handling the configuration and administration of a game stage.
 * Allows drawing generation, selecting participants, resetting data, and deleting stages.
 */
object StageAdmin extends BasePage with JsWrapper:
  def name = PageNameTyp("StageAdmin")

  /** Button to generate/start the draw. */
  val BtnStartDrawing: HtmlId = genId(name)
  /** Button to add a dummy player to the stage. */
  val BtnAddDummy:     HtmlId = genId(name)
  /** Button to reset input results. */
  val BtnResetInp:     HtmlId = genId(name)
  /** Button to reset the draw. */
  val BtnResetDrw:     HtmlId = genId(name)
  /** Button to reset configuration. */
  val BtnResetCfg:     HtmlId = genId(name)
  /** Button to delete the entire stage. */
  val BtnDeleteFull:   HtmlId = genId(name)
  /** Button "Wettbewerb finalisieren" (wie in StageResult), unter den Lösch-Buttons. */
  val BtnFinalizeComp: HtmlId = genId(name)
  /** Checkbox prefix for selecting/deselecting individual players. */
  val ChkBoxPlayer:    HtmlId = genId(name)
  /** Selection dropdown for game draw mode. */
  val SelectDrawMode:  HtmlId = genId(name)
  /** Label displaying count of selected players. */
  val LabelDrawCnt:    HtmlId = genId(name)
  /** Hinweis in der Steuerung: erst Spielmodus/Format wählen (nur sichtbar, solange keiner gewählt ist). */
  val InfoSelectMode:  HtmlId = genId(name)

  val RadAll:          HtmlId = genId(name)
  val RadTop:          HtmlId = genId(name)
  val RadBottom:       HtmlId = genId(name)
  /** Auswahl des Wertungssystems (Version) des Wettbewerbs. */
  val SelScoring:      HtmlId = genId(name)
  /** Auswahl des Spielsystems der Begegnungen (Mannschaften). */
  val SelEncSystem:    HtmlId = genId(name)
  /** Info-Button zum gewählten Spielsystem (öffnet die Seite [[pages.SystemInfo]]). */
  val BtnSystemInfo:   HtmlId = genId(name)

  /**
   * Optionen (Spielweisen) eines Spielsystems als `<option>`-Elemente; Standard-Spielweise zuerst.
   *
   * @param cfg      Spielsystem
   * @param selected gewählte Spielweise (leer oder unbekannt = Standard)
   * @return HTML der Optionen
   */
  def variantOptionsHtml(cfg: shared.sport.EncounterCfg, selected: String): String =
    import shared.sport.localized
    val sel = if cfg.variants.contains(selected) then selected else cfg.defaultVariant
    cfg.variants.toSeq.sortBy(_._1 != cfg.defaultVariant).map { case (vId, v) =>
      val label = v.name.localized(Global.lang).one.replace("&", "&amp;").replace("<", "&lt;")
      s"""<option value="$vId"${if vId == sel then " selected" else ""}>$label</option>"""
    }.mkString

  /**
   * Darf das Wertungssystem eines Wettbewerbs noch geändert werden? Nur in der Konfiguration, solange keine Stage
   * ausgelost ist; danach bleibt die Version fest, damit sich bestehende Ergebnisse nicht ändern.
   *
   * @param comp Wettbewerb
   * @return true, wenn änderbar
   */
  def scoringChangeable(comp: Competition): Boolean =
    comp.status == CompStatus.CFG &&
      services.TourneyDB.tourney.stages.forall(s => s == null || s.coId != comp.id || s.status == StageStatus.CFG)
  val BtnSortSelected: HtmlId = genId(name)
  /** Doppeltes K.-o.: Checkbox "Finale mit Rückspiel" und ihr Container (nur bei Spielmodus DE sichtbar). */
  val ChkFinalReset:   HtmlId = genId(name)
  val BoxFinalReset:   HtmlId = genId(name)

  var currentFilterOption: String = "ALL"
  var sortBySelected: Boolean = false
  var activeCustomGroupCount: Option[Int] = None
  private var lastStageId: Option[StageId] = None

  def render(param: String = ""): Boolean = 
    // Selection logic
    if (param.nonEmpty) {
      val rId = StageId(param.toInt)
      services.TourneyDB.tourney.stages.find(r => r != null && r.id == rId).foreach { r =>
        Global.currentSelection = Global.currentSelection.copy(stage = Some(r))
        currentFilterOption = "ALL"
        sortBySelected = false
        lastStageId = Some(rId)
        comps.ContextHeader.render()
      }
    }

    Global.currentSelection.stage match
      case Some(r) => 
        comps.ContextHeader.render()
        val comp = Global.currentSelection.competition
        
        if (!lastStageId.contains(r.id)) {
          currentFilterOption = "ALL"
          sortBySelected = false
          lastStageId = Some(r.id)
        }

        val participants = comp.map { c =>
          val all = c.pants1Stage.toSeq.filter(_.active)
          if (sortBySelected) {
            all.sortBy(p => (p.status != PantStatus.PLAY, p.name.toLowerCase))
          } else {
            all
          }
        }.getOrElse(Seq.empty)

        // Dynamic detection of currentFilterOption from active selection
        val prevStageOpt = r.prefId.flatMap { pId =>
          services.TourneyDB.tourney.stages.find(s => s != null && s.id == pId)
        }
        currentFilterOption = prevStageOpt match {
          case Some(prevStage) =>
            val checkedPants = participants.filter(_.status == PantStatus.PLAY)
            val topHalfPants = participants.filter(p => isTopHalfPlayer(prevStage, p.id))
            val bottomHalfPants = participants.filter(p => isBottomHalfPlayer(prevStage, p.id))
            if (checkedPants.nonEmpty && checkedPants.toSet == topHalfPants.toSet) "TOP"
            else if (checkedPants.nonEmpty && checkedPants.toSet == bottomHalfPants.toSet) "BOTTOM"
            else if (checkedPants.length == participants.length) "ALL"
            else "CUSTOM"
          case None => "ALL"
        }
        
        // Active count for rules
        val activeCount = participants.count(_.status == PantStatus.PLAY)
        val modes = DrawRules.getAvailableModes(activeCount, base.Global.lang)

        setMain(cviews.comps.html.StageLayout(r, "CFG")(
          cviews.pages.Stage.html.StageAdmin(r, participants, modes)
        ))
        
        // Phasenplan einer Turniervorlage: Spielsystem vorwählen, solange noch keines festgelegt ist
        if (r.status == StageStatus.CFG && (r.stageConfig == StageConfig.CFG || r.stageConfig == StageConfig.UNKN)) {
          comp.flatMap(c => c.stagePlan.find(_.name.equalsIgnoreCase(TourneyTemplate.baseName(r.name)))).foreach { p =>
            val select = gE(SelectDrawMode).asInstanceOf[dom.html.Select]
            if (select != null && select.querySelector(s"option[value='${p.config}']") != null) select.value = p.config
          }
        }

        // Initial state update
        dom.window.setTimeout(() => updateModes(), 50)
        true
      case None => 
        debug("StageAdmin: No stage selected, redirecting to Competition Info")
        loadPage(CompetitionInfo.name, "")
        false

  override def handleEvent(elem: HTMLElement, event: Event): Unit = 
    val isFin = Global.currentSelection.competition.exists(_.status == CompStatus.FIN)
    if (isFin) {
      debug(s"StageAdmin handleEvent blocked for event ${elem.id} because competition is finalized.")
      return
    }
    HtmlId(elem.id) match
      case `BtnStartDrawing` => 
        generateDraw()

      case `BtnAddDummy` =>
        Global.currentSelection.competition.foreach { comp =>
          val dummyIndex = comp.pants1Stage.length + 1
          val newId = SNO.single(PlayerId(9000 + dummyIndex))
          val dummyRating = 1200 + scala.util.Random.nextInt(400)
          val newPant = Pant(
            id = newId,
            name = s"Dummy $dummyIndex",
            club = "TTC Dummy",
            rating = dummyRating,
            birthYear = "2000",
            status = PantStatus.PLAY,
            active = true
          )
          comp.pants1Stage += newPant
          debug(s"Added dummy player: ${newPant.name}")
          render()
        }

      case `BtnResetInp` => 
        import shared.BoxButton
        Global.currentSelection.stage.foreach { stage =>
          DlgMsgbox.show("Möchten Sie wirklich alle Ergebnisse dieser Stage löschen?", "Ergebnisse löschen", List(BoxButton.Yes, BoxButton.No)).map {
            case BoxButton.Yes =>
              stage.resetMatchesPropagate() match {
                case Left(err) => 
                  error(s"StageAdmin: resetMatchesPropagate failed: ${err.msgCode}")
                case Right(_) =>
                  services.TourneyDB.tourney.updateStage(stage) match {
                    case Right(updatedStage) =>
                      Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                      debug("StageAdmin: Results successfully reset.")
                      loadPage(StageInput.name, "")
                    case Left(err) =>
                      error(s"StageAdmin: Failed to update stage in database: ${err.msgCode}")
                  }
              }
            case _ => 
              debug("StageAdmin: Reset cancelled")
          }
        }

      case `BtnResetDrw` => 
        import shared.BoxButton
        Global.currentSelection.stage.foreach { stage =>
          DlgMsgbox.show("Möchten Sie wirklich die gesamte Auslosung löschen? Alle Ergebnisse werden gelöscht!", "Auslosung löschen", List(BoxButton.Yes, BoxButton.No)).map {
            case BoxButton.Yes =>
              activeCustomGroupCount = None
              unlinkFirstLeg(stage)
              stage.matches.clear()
              stage.status = StageStatus.CFG
              services.TourneyDB.tourney.updateStage(stage) match {
                case Right(updatedStage) =>
                  Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                  debug("StageAdmin: Draw successfully deleted.")
                  render()
                case Left(err) =>
                  error(s"StageAdmin: Failed to update stage in database: ${err.msgCode}")
              }
            case _ => 
              debug("StageAdmin: Reset draw cancelled")
          }
        }

      case `BtnResetCfg` => 
        import shared.BoxButton
        Global.currentSelection.stage.foreach { stage =>
          DlgMsgbox.show("Möchten Sie wirklich die gesamte Konfiguration dieser Stage löschen und zurücksetzen?", "Konfiguration löschen", List(BoxButton.Yes, BoxButton.No)).map {
            case BoxButton.Yes =>
              activeCustomGroupCount = None
              unlinkFirstLeg(stage)
              stage.stageConfig = StageConfig.CFG
              stage.status = StageStatus.CFG
              stage.size = 0
              stage.noPlayers = 0
              stage.noWinSets = shared.sport.Sports.current.matchLevel.toWin
              stage.encVariant = ""
              stage.encSystem = ""
              stage.data = StageData.GroupsStage(ArrayBuffer.empty)
              stage.matches.clear()
              stage.encounters.clear()
              
              services.TourneyDB.tourney.updateStage(stage) match {
                case Right(updatedStage) =>
                  Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                  debug("StageAdmin: Configuration successfully reset.")
                  render()
                case Left(err) =>
                  error(s"StageAdmin: Failed to reset stage config: ${err.msgCode}")
              }
            case _ => 
              debug("StageAdmin: Reset config cancelled")
          }
        }

      case `BtnDeleteFull` => 
        handleDeleteStage()

      case `BtnFinalizeComp` =>
        StageResult.finalizeCompetition()

      case `BtnSortSelected` =>
        sortBySelected = !sortBySelected
        render()

      case `RadAll` =>
        currentFilterOption = "ALL"
        Global.currentSelection.competition.foreach { comp =>
          comp.pants1Stage.foreach { p =>
            if (p.active) {
              p.status = PantStatus.PLAY
            }
          }
          services.TourneyDB.tourney.updateCompetition(comp) match {
            case Right(updatedComp) =>
              Global.currentSelection = Global.currentSelection.copy(competition = Some(updatedComp))
            case _ =>
          }
        }
        render()

      case `RadTop` =>
        currentFilterOption = "TOP"
        Global.currentSelection.stage.flatMap { stage =>
          stage.prefId.flatMap { pId =>
            services.TourneyDB.tourney.stages.find(s => s != null && s.id == pId)
          }
        }.foreach { prevStage =>
          Global.currentSelection.competition.foreach { comp =>
            comp.pants1Stage.foreach { p =>
              if (p.active) {
                val isTop = isTopHalfPlayer(prevStage, p.id)
                p.status = if (isTop) PantStatus.PLAY else PantStatus.REGI
              }
            }
            services.TourneyDB.tourney.updateCompetition(comp) match {
              case Right(updatedComp) =>
                Global.currentSelection = Global.currentSelection.copy(competition = Some(updatedComp))
              case _ =>
            }
          }
        }
        render()

      case `RadBottom` =>
        currentFilterOption = "BOTTOM"
        Global.currentSelection.stage.flatMap { stage =>
          stage.prefId.flatMap { pId =>
            services.TourneyDB.tourney.stages.find(s => s != null && s.id == pId)
          }
        }.foreach { prevStage =>
          Global.currentSelection.competition.foreach { comp =>
            comp.pants1Stage.foreach { p =>
              if (p.active) {
                val isBottom = isBottomHalfPlayer(prevStage, p.id)
                p.status = if (isBottom) PantStatus.PLAY else PantStatus.REGI
              }
            }
            services.TourneyDB.tourney.updateCompetition(comp) match {
              case Right(updatedComp) =>
                Global.currentSelection = Global.currentSelection.copy(competition = Some(updatedComp))
              case _ =>
            }
          }
        }
        render()

      case `SelEncSystem` =>
        // Optionen des neu gewählten Systems anzeigen; übernommen wird die Auswahl bei der Auslosung
        val sysId = elem.asInstanceOf[dom.html.Select].value
        for
          comp <- Global.currentSelection.competition
          cfg  <- TeamEncounter.configFor(comp, sysId)
          sel  <- Option(dom.document.getElementById("rnd-enc-variant"))
        do sel.innerHTML = variantOptionsHtml(cfg, "")

      case `BtnSystemInfo` =>
        for comp <- Global.currentSelection.competition do
          val sysId = Option(dom.document.getElementById("rnd-enc-system")).map(_.asInstanceOf[dom.html.Select].value).getOrElse("")
          loadPage(pages.SystemInfo.name, pages.SystemInfo.param(comp, sysId))

      case `SelScoring` =>
        val key = elem.asInstanceOf[dom.html.Select].value
        Global.currentSelection.competition
          .flatMap(c => services.TourneyDB.tourney.competitions.find(x => x != null && x.id == c.id))
          .filter(scoringChangeable)
          .foreach { comp =>
            comp.scoring = key
            services.TourneyDB.tourney.updateCompetition(comp)
            render()
          }

      case id if id.id.startsWith(ChkBoxPlayer.id) =>
        val sno = SNO.fromString(elem.id.substring(ChkBoxPlayer.id.length + 1))
        val checked = elem.asInstanceOf[dom.html.Input].checked
        Global.currentSelection.competition.foreach { comp =>
          comp.pants1Stage.find(_.id == sno).foreach { p =>
            p.status = if (checked) PantStatus.PLAY else PantStatus.REGI
          }
          services.TourneyDB.tourney.updateCompetition(comp) match {
            case Right(updatedComp) =>
              Global.currentSelection = Global.currentSelection.copy(competition = Some(updatedComp))
            case _ =>
          }
        }
        render()

      case `SelectDrawMode` =>
        val select = gE(SelectDrawMode).asInstanceOf[dom.html.Select]
        if (select != null) {
          val modeStr = select.value
          if (List("GRPS34", "GRPS45", "GRPS56").contains(modeStr)) {
            showGroupCountDialog(modeStr)
          } else {
            activeCustomGroupCount = None
            updateButtonState()
          }
        } else {
          updateButtonState()
        }

      case _ => 
        debug(s"StageAdmin handleEvent: ${elem.id}")

  /**
   * Updates the game mode dropdown and count info based on checkboxes.
   */
  private def updateModes(resetSelection: Boolean = false): Unit =
    val count = selectedSnos().length
    
    val modes = DrawRules.getAvailableModes(count, base.Global.lang)
    val select = gE(SelectDrawMode).asInstanceOf[dom.html.Select]
    
    if (select != null) {
      if (resetSelection) select.value = "UNKN"
      
      // Update options (skip the first "Please select" option at index 0)
      modes.zipWithIndex.foreach { case (m, i) =>
        val option = select.options.item(i + 1).asInstanceOf[dom.html.Option]
        if (option != null) {
          option.disabled = !m.isEnabled
          val suffix = if (!m.isEnabled) s" (${gMP("not_possible")})" else ""
          option.text = m.label + suffix
          if (!m.isEnabled) option.classList.add("text-muted")
          else option.classList.remove("text-muted")
        }
      }
    }

    // Update count label
    val label = gE(LabelDrawCnt)
    if (label != null) label.innerHTML = gM("StageAdmin.selected_players", count.toString)
    
    updateButtonState()

  private def updateButtonState(): Unit =
    val select = gE(SelectDrawMode).asInstanceOf[dom.html.Select]
    val btn = gE(BtnStartDrawing).asInstanceOf[dom.html.Button]
    val stageOpt = Global.currentSelection.stage
    if (select != null && btn != null && stageOpt.isDefined) {
      val stage = stageOpt.get
      val isDefault = select.value == "UNKN"
      val info = gE(InfoSelectMode)
      if (info != null) info.classList.toggle("d-none", !isDefault)
      // Doppeltes K.-o.: Option "Finale mit Rückspiel"
      val reset = gE(BoxFinalReset)
      if (reset != null) reset.classList.toggle("d-none", select.value != StageConfig.DE.productPrefix)
      val isAllowed = stage.status == StageStatus.CFG && base.Global.hasTourneyAccess(services.TourneyDB.tourney)
      
      btn.disabled = isDefault || !isAllowed
      if (isDefault || !isAllowed) {
        btn.classList.add("opacity-50")
      } else {
        btn.classList.remove("opacity-50")
      }
    }

  private def generateDraw(): Unit =
    Global.currentSelection.stage.foreach { r =>
      val select = gE(SelectDrawMode).asInstanceOf[dom.html.Select]
      val modeStr = select.value
      
      if (modeStr != "UNKN") {
        val cfg = try StageConfig.valueOf(modeStr) catch { case _: Exception => StageConfig.UNKN }

        // Read configuration from UI
        val setsSelect = dom.document.getElementById("rnd-sets").asInstanceOf[dom.html.Select]
        if (setsSelect != null) r.noWinSets = setsSelect.value.toInt
        val sysSelect = dom.document.getElementById("rnd-enc-system").asInstanceOf[dom.html.Select]
        if (sysSelect != null) r.encSystem = sysSelect.value
        val encSelect = dom.document.getElementById("rnd-enc-variant").asInstanceOf[dom.html.Select]
        if (encSelect != null) r.encVariant = encSelect.value
        val resetChk = gE(ChkFinalReset).asInstanceOf[dom.html.Input]
        r.finalReset = cfg == StageConfig.DE && resetChk != null && resetChk.checked
        
        // Get selected participants
        val selectedSnos = StageAdmin.this.selectedSnos()

        val comp = Global.currentSelection.competition.get
        val allPants = comp.pants1Stage.toSeq
        val selectedPants = allPants.filter(p => selectedSnos.contains(p.id.toString)).sortBy(-_.rating)

        if (selectedPants.length < 3) {
          dom.window.alert(gMP("err_min_players"))
        } else {
          // Generation Logic
          r.stageConfig = cfg
          r.noPlayers = selectedPants.length
          r.size = cfg.format match {
            case StageFormat.KO => shared.format.KoRound.getSize(selectedPants.length)
            case _ => selectedPants.length
          }
          
          cfg.format match
            case StageFormat.RR => // Round Robin
              r.data = RoundRobin.draw(r, comp.typ, cfg, selectedPants, DrawOption.Unknown)
     
            case StageFormat.KO => // Knockout, Single Elimination
              val prevStageOpt = r.prefId.flatMap { pId =>
                services.TourneyDB.tourney.stages.find(s => s != null && s.id == pId)
              }
              val hasPrevGrStage = prevStageOpt.exists(_.stageConfig.format == StageFormat.GR)
              val drawOption = if (hasPrevGrStage) DrawOption.KoAfterGrp else DrawOption.KoStart

              val preparedPants = if (hasPrevGrStage) {
                prevStageOpt.map(_.data) match {
                  case Some(StageData.GroupsStage(groups)) =>
                    selectedPants.map { p =>
                      val grpOpt = groups.find(_.pants.exists(gp => gp != null && gp.id == p.id))
                      grpOpt match {
                        case Some(g) =>
                          val pos = g.pants.find(gp => gp != null && gp.id == p.id).map(_.place._1).getOrElse(1)
                          val pCopy = p.copy()
                          pCopy.qInfo = s"${g.name};${g.grId};${pos};0"
                          pCopy.place = (pos, 0)
                          pCopy
                        case None => p
                      }
                    }
                  case _ => selectedPants
                }
              } else {
                selectedPants
              }
              r.data = SingleElimination.draw(r, comp.typ, cfg, preparedPants, drawOption)
              
            case StageFormat.SW => // Swiss System
              //TODO: read DrawOption from UI
              r.data = SwissSys.draw(r, comp.typ, cfg, selectedPants, DrawOption.SwUpperLower)
              
            case StageFormat.GR => // Group Stage
              // select draw option based on whether there is a previous group stage
              val hasPrevGrStage = r.prefId.flatMap { pId =>
                services.TourneyDB.tourney.stages.find(s => s != null && s.id == pId)
              }.exists(_.stageConfig.format == StageFormat.GR)
              
              val drawOption = if (hasPrevGrStage) DrawOption.GrpAfterGrp else DrawOption.GrpStart
              r.data = Groups.draw(r, comp.typ, cfg, selectedPants, drawOption, activeCustomGroupCount)
        
            case _ => debug(s"Unsupported generation for mode $cfg")

          r.status = StageStatus.AUS
          def save(): Unit =
            services.TourneyDB.tourney.updateStage(r) match {
              case Right(updatedStage) =>
                Global.currentSelection = Global.currentSelection.copy(stage = Some(updatedStage))
                loadPage(StageDraw.name, "")
              case Left(err) =>
                error(s"Failed to update stage: ${err.msgCode}")
            }
          // Schach: Runde 1 lost die Paarungs-Engine aus (asynchron); bei einem Fehler bleibt die Setzliste-Paarung
          if (services.ChessDraw.uses(r))
            services.ChessDraw.pairNext(r, comp).foreach {
              case Right(_)  => save()
              case Left(err) => DlgMsgbox.showError(err, gM("error.ctx.chessPairing")); save()
            }
          else save()
        }
      }
    }

  /**
   * Löst beim Zurücksetzen der Auslosung oder Konfiguration einer ersten Stage (Hinrunde bzw. Gewinnerrunde)
   * die Kopplung: Die Partner-Stage wird gelöscht und der Namenszusatz ("– Hinrunde", "– Gewinnerrunde") entfernt.
   *
   * @param stage zurückgesetzte Stage
   */
  private def unlinkFirstLeg(stage: Stage): Unit =
    if (stage.isPrimary)
      val suffix = if (stage.link.exists(_.kind == LinkKind.DE)) gM("StageDraw.de_first", "") else gM("StageDraw.drr_first", "")
      services.TourneyDB.tourney.unlinkStage(stage, stage.name.stripSuffix(suffix))

  private def handleDeleteStage(): Unit =
    import shared.BoxButton
    val r = Global.currentSelection.stage.get
    val msg = CompetitionInfo.deleteMessage(r)
    
    DlgMsgbox.show(msg, "Stage löschen", List(BoxButton.Yes, BoxButton.No)).map {
      case BoxButton.Yes => 
        services.TourneyDB.tourney.deleteStage(r.id) match {
          case Right(_) => 
            val updatedCompOpt = Global.currentSelection.competition.flatMap { comp =>
              services.TourneyDB.tourney.competitions.find(c => c != null && c.id == comp.id)
            }
            Global.currentSelection = Global.currentSelection.copy(stage = None, competition = updatedCompOpt)
            comps.ContextHeader.render()
            loadPage(CompetitionInfo.name, "")
          case Left(err) => 
            error(s"Failed to delete stage: ${err.msgCode}")
        }
      case _ => debug("Delete cancelled")
    }

  /**
   * Liefert alle Gruppen eines Abschnitts, sowohl für Gruppen-Abschnitte als auch für Rundenturniere (RoundRobin).
   * Für die Rückrunde einer Doppelten Runde ist das die Gesamttabelle aus Hin- und Rückrunde.
   *
   * @param stage Der Abschnitt, aus dem die Gruppen extrahiert werden sollen.
   * @return Eine Sequenz aller Gruppen des Abschnitts.
   */
  def getStageGroups(stage: Stage): Seq[Group] =
    stage.data match
      case StageData.GroupsStage(groups) => groups.toSeq
      // Rückrunde einer Doppelten Runde: Gesamttabelle aus Hin- und Rückrunde
      case StageData.RoundRobinStage(rrGroup) if stage.isPartner =>
        services.TourneyDB.tourney.partnerOf(stage).flatMap(first => RoundRobin.combinedTable(first, stage)).toSeq
      case StageData.RoundRobinStage(rrGroup) => Seq(rrGroup)
      case _ => Seq.empty

  /**
   * Stellt sicher, dass die Platzierungen (places) innerhalb einer Gruppe berechnet sind.
   * Falls noch keine Platzierungen ermittelt wurden (place._1 == 0), werden fertige Spiele
   * aus dem Abschnitt in die Gruppe eingetragen und die Gruppenberechnung (calc) ausgeführt.
   *
   * @param prevStage Der vorangegangene Abschnitt, der die Matches enthält.
   * @param g Die zu überprüfende und ggf. zu berechnende Gruppe.
   */
  def ensureGroupCalculated(prevStage: Stage, g: Group): Unit =
    val needsCalc = g.pants.exists(p => p != null && !p.id.isNN && !p.id.isBye && p.place._1 == 0)
    if (needsCalc) {
      prevStage.matches.foreach {
        case mgr: MEntryGr if mgr.grId == g.grId =>
          g.setMatch(mgr)
        case _ =>
      }
      g.calc()
    }

  /**
   * Ermittelt, ob ein Teilnehmer im vorangegangenen Abschnitt zur oberen Hälfte gehört.
   * Dies wird anhand der Platzierung in der Gruppe oder im Rundenturnier bestimmt.
   *
   * @param prevStage Der vorangegangene Abschnitt.
   * @param sno Die Startnummer (SNO) des Teilnehmers.
   * @return true, falls der Teilnehmer zur oberen Hälfte gehört, sonst false.
   */
  def isTopHalfPlayer(prevStage: Stage, sno: SNO): Boolean =
    val groups = getStageGroups(prevStage)
    if (groups.nonEmpty) {
      groups.find(_.pants.exists(gp => gp != null && gp.id == sno)).exists { g =>
        ensureGroupCalculated(prevStage, g)
        val place = g.pants.find(gp => gp != null && gp.id == sno).map(_.place._1).getOrElse(0)
        val maxPlace = g.pants.count(x => x != null && !x.id.isNN && !x.id.isBye)
        val threshold = (maxPlace + 1) / 2
        place > 0 && place <= threshold
      }
    } else false

  /**
   * Ermittelt, ob ein Teilnehmer im vorangegangenen Abschnitt zur unteren Hälfte gehört.
   * Dies wird anhand der Platzierung in der Gruppe oder im Rundenturnier bestimmt.
   *
   * @param prevStage Der vorangegangene Abschnitt.
   * @param sno Die Startnummer (SNO) des Teilnehmers.
   * @return true, falls der Teilnehmer zur unteren Hälfte gehört, sonst false.
   */
  def isBottomHalfPlayer(prevStage: Stage, sno: SNO): Boolean =
    val groups = getStageGroups(prevStage)
    if (groups.nonEmpty) {
      groups.find(_.pants.exists(gp => gp != null && gp.id == sno)).exists { g =>
        ensureGroupCalculated(prevStage, g)
        val place = g.pants.find(gp => gp != null && gp.id == sno).map(_.place._1).getOrElse(0)
        val maxPlace = g.pants.count(x => x != null && !x.id.isNN && !x.id.isBye)
        val threshold = (maxPlace + 1) / 2
        place > threshold
      }
    } else false

  /**
   * Erzeugt eine lesbare Beschreibung des Ergebnisses eines Teilnehmers im vorherigen Abschnitt
   * zur Anzeige in der Administrationstabelle (z. B. "Gruppe A, PLATZ 1" oder "Jeder gegen Jeden, PLATZ 1").
   *
   * @param stage Der aktuelle Abschnitt (zur Ermittlung des vorherigen Abschnitts).
   * @param sno Die Startnummer (SNO) des Teilnehmers.
   * @return Textuelle Beschreibung des Vorrunden-Ergebnisses oder "-" falls nicht verfügbar.
   */
  def getPredecessorResultDesc(stage: Stage, sno: SNO): String =
    stage.prefId.flatMap { pId =>
      services.TourneyDB.tourney.stages.find(s => s != null && s.id == pId)
    }.map { prevStage =>
      val groups = getStageGroups(prevStage)
      if (groups.nonEmpty) {
        groups.find(_.pants.exists(gp => gp != null && gp.id == sno)).map { g =>
          ensureGroupCalculated(prevStage, g)
          val place = g.pants.find(gp => gp != null && gp.id == sno).map(_.place._1).getOrElse(0)
          val name = prevStage.data match {
            case StageData.RoundRobinStage(_) => "Jeder gegen Jeden"
            case _ => g.name
          }
          if (place > 0) s"$name, PLATZ $place"
          else name
        }.getOrElse("-")
      } else "-"
    }.getOrElse("-")

  private def getSelectedPlayersCount(): Int = selectedSnos().length

  /**
   * Startnummern der für die Auslosung ausgewählten Teilnehmer.
   *
   * - Folgeabschnitt: die angehakten Checkboxen (Auswahl aus dem vorherigen Abschnitt).
   * - Erster Abschnitt: alle aktiven Teilnehmer, die Teilnahme wird bei der Anmeldung festgelegt.
   *
   * @return Startnummern als String (wie `data-sno`)
   */
  private def selectedSnos(): Seq[String] =
    if Global.currentSelection.stage.exists(_.prefId.isDefined) then
      val checks = dom.document.querySelectorAll(".player-draw-check")
      (0 until checks.length).map(i => checks.item(i).asInstanceOf[dom.html.Input]).filter(_.checked).map(_.getAttribute("data-sno"))
    else
      Global.currentSelection.competition.map(_.pants1Stage.toSeq.filter(_.active).map(_.id.toString)).getOrElse(Seq())

  private def showGroupCountDialog(modeStr: String): Unit =
    val count = getSelectedPlayersCount()
    val cfg = StageConfig.valueOf(modeStr)
    val defCount = DrawRules.calculateDistribution(cfg, count).length
    
    val (sLow, sHigh) = modeStr match
      case "GRPS34" => (3, 4)
      case "GRPS45" => (4, 5)
      case "GRPS56" => (5, 6)
      case _ => (3, 4)
    
    val minG = scala.math.ceil(count.toDouble / sHigh).toInt
    val maxG = scala.math.floor(count.toDouble / sLow).toInt

    if (minG >= maxG) {
      activeCustomGroupCount = Some(minG)
      updateButtonState()
      return
    }

    val modalId = "customGroupCountModal"
    val existing = dom.document.getElementById(modalId)
    if (existing != null) existing.parentNode.removeChild(existing)

    val modalDiv = dom.document.createElement("div").asInstanceOf[dom.html.Div]
    modalDiv.id = modalId
    modalDiv.className = "modal fade show d-block animate-fade-in"
    modalDiv.setAttribute("style", "background: rgba(0,0,0,0.5); z-index: 1050;")
    
    val validRangeStr = if (minG == maxG) s"exakt $minG" else s"zwischen $minG und $maxG"

    modalDiv.innerHTML = s"""
      <div class="modal-dialog modal-dialog-centered" style="max-width: 480px;">
        <div class="modal-content border-0 shadow-lg" style="border-radius: 12px; overflow: hidden;">
          <div class="modal-header bg-primary text-white py-3 border-0">
            <h5 class="modal-title fw-bold"><i class="bi bi-grid-3x3-gap me-2"></i>Anzahl der Gruppen festlegen</h5>
          </div>
          <div class="modal-body p-4 bg-light-subtle">
            <p class="mb-3 text-muted small">
              Bei <strong>$count Teilnehmern</strong> und <strong>${sLow}er und ${sHigh}er Gruppen</strong> muss die Anzahl der Gruppen <strong>$validRangeStr</strong> sein.
            </p>
            <div class="mb-4">
              <label class="form-label small fw-bold text-secondary mb-2">Anzahl Gruppen:</label>
              <input type="number" id="customGroupInputVal" class="form-control form-control-lg border-2 text-center fw-bold" 
                     value="$defCount" min="$minG" max="$maxG" style="font-size: 1.5rem; color: #0d6efd;" />
              <div id="customGroupFeedback" class="form-text mt-2 text-center text-success small fw-bold"></div>
            </div>
            
            <div class="p-3 bg-white rounded border border-light-subtle text-muted small mb-1" id="customGroupDistributionInfo">
            </div>
          </div>
          <div class="modal-footer bg-light p-3 border-0 d-flex justify-content-end gap-2">
            <div class="dlg-btns">
              <button class="btn btn-outline-secondary fw-bold" id="customGroupCancelBtn">Abbrechen</button>
              <button class="btn btn-hero-primary fw-bold px-4" id="customGroupOkBtn">OK</button>
            </div>
          </div>
        </div>
      </div>
    """
    
    getOrCreateDiv(HtmlId("Main_BodyScope")).appendChild(modalDiv)   // im Bereich der Styles (tourney-bs)

    val input = dom.document.getElementById("customGroupInputVal").asInstanceOf[dom.html.Input]
    val okBtn = dom.document.getElementById("customGroupOkBtn").asInstanceOf[dom.html.Button]
    val cancelBtn = dom.document.getElementById("customGroupCancelBtn").asInstanceOf[dom.html.Button]
    val feedback = dom.document.getElementById("customGroupFeedback").asInstanceOf[dom.html.Div]
    val distInfo = dom.document.getElementById("customGroupDistributionInfo").asInstanceOf[dom.html.Div]

    def updateValidity(): Unit =
      val gVal = input.value.toIntOption.getOrElse(0)
      val isValid = gVal >= minG && gVal <= maxG
      
      okBtn.disabled = !isValid
      if (isValid) {
        okBtn.classList.remove("opacity-50")
        input.classList.remove("border-danger")
        input.classList.add("border-success")
        
        val noHigh = count - (sLow * gVal)
        val noLow = gVal - noHigh
        
        val descHigh = if (noHigh > 0) s"$noHigh Gruppe(n) mit $sHigh Spielern" else ""
        val descLow = if (noLow > 0) s"$noLow Gruppe(n) mit $sLow Spielern" else ""
        val combined = Seq(descHigh, descLow).filter(_.nonEmpty).mkString(" und ")
        
        feedback.innerHTML = "<i class='bi bi-check-circle-fill me-1'></i>Gültige Gruppenanzahl!"
        feedback.className = "form-text mt-2 text-center text-success small fw-bold"
        distInfo.innerHTML = s"<strong>Aufteilung:</strong> $combined"
        distInfo.classList.remove("d-none")
      } else {
        okBtn.classList.add("opacity-50")
        input.classList.remove("border-success")
        input.classList.add("border-danger")
        feedback.innerHTML = s"<i class='bi bi-x-circle-fill me-1'></i>Ungültig! Muss $validRangeStr sein."
        feedback.className = "form-text mt-2 text-center text-danger small fw-bold"
        distInfo.classList.add("d-none")
      }

    input.oninput = (e: dom.Event) => updateValidity()
    
    cancelBtn.onclick = (e: dom.Event) =>
      val select = gE(SelectDrawMode).asInstanceOf[dom.html.Select]
      if (select != null) select.value = "UNKN"
      activeCustomGroupCount = None
      dom.document.body.removeChild(modalDiv)
      updateButtonState()

    okBtn.onclick = (e: dom.Event) =>
      val gVal = input.value.toIntOption
      activeCustomGroupCount = gVal
      dom.document.body.removeChild(modalDiv)
      updateButtonState()

    updateValidity()
