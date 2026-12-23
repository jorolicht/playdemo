package pages
package Stage

import org.scalajs.dom
import org.scalajs.dom.raw.HTMLElement
import base.*
import shared.model.*
import shared.format.StageHelper
import scala.scalajs.js
import scala.scalajs.js.annotation.*

trait QRCodeParam extends js.Object {
  val width: Int
  val height: Int
}

@js.native
@JSGlobal
class QRCode(elem: HTMLElement, param: QRCodeParam) extends js.Object {
  def makeCode(url: String): js.Any = js.native
}

/**
 * Schiedsrichterzettel eines Spiels (Einzel/Doppel) einer Mannschaftsbegegnung.
 *
 * @param encounterNo Spielnummer der Begegnung
 * @param encounter   Begegnung ("Mannschaft A – Mannschaft B")
 * @param label       Spielnummer auf dem Zettel, z. B. "12.3"
 * @param playfield   Tisch
 * @param nameA       Spieler/Doppel Heim (leer = vor Abgabe der Aufstellung, wird von Hand eingetragen)
 * @param nameB       Spieler/Doppel Gast
 * @param clubA       Mannschaft und Position Heim, z. B. "TTC Musterstadt · A1"
 * @param clubB       Mannschaft und Position Gast
 * @param info1       Gruppe bzw. Runde
 * @param info2       Runde und Art des Spiels (Einzel/Doppel)
 */
case class TeamSheet(encounterNo: Int, encounter: String, label: String, playfield: String, nameA: String, nameB: String,
                     clubA: String, clubB: String, info1: String, info2: String)

object StageScoreSheet extends BasePage with JsWrapper:
  def name = PageNameTyp("StageScoreSheet")
  val PrintRoundBtn: HtmlId = genId(name)
  val PrintSingleBtn: HtmlId = genId(name)

  def render(param: String = ""): Boolean = 
    Global.currentSelection.stage match
      case Some(stage) => 
        comps.ContextHeader.render()
        val comp = Global.currentSelection.competition
        val pants = comp.map(_.pants1Stage.toSeq).getOrElse(Seq.empty)
        
        // Mannschaften: Zettel je Einzel/Doppel. "team_<gameNo>" bzw. "<gameNo>" = eine Begegnung,
        // "round_<n>" = Begegnungen einer Runde, ohne Parameter = alle Begegnungen der Stage
        val teamComp = comp.filter(c => shared.format.TeamEncounter.configFor(c, stage.encSystem).isDefined)
        teamComp.foreach { c =>
          val de = Global.lang == "de"
          val one = param.stripPrefix("team_").toIntOption
          val round = if (param.startsWith("round_")) param.substring(6).toIntOption else None
          val selected = stage.matches.toSeq.filter(m => m != null && !m.stNoA.isBye && !m.stNoB.isBye &&
            one.forall(_ == m.gameNo) && round.forall(_ == m.round))
          val sheets = selected.flatMap(m => teamSheets(stage, c, m.gameNo))
          val title = (one, round) match
            case (Some(no), _) => if (de) s"Begegnung $no" else s"tie $no"
            case (_, Some(r))  => if (de) s"Runde $r" else s"round $r"
            case _             => if (de) "alle Begegnungen" else "all ties"
          setMain(cviews.comps.html.StageLayout(stage, "SCH")(cviews.pages.Stage.html.StageScoreSheet(stage, Seq(), None, sheets, title)))
          if (param.nonEmpty && sheets.nonEmpty) dom.window.setTimeout(() => dom.window.print(), 300)
          return true
        }

        var activeSecParam: Option[Int] = None
        var isPrintRound = false
        var isPrintSingle = false
        var targetGameNo = 0
        var targetRoundNo = 0

        if (param.nonEmpty) {
          if (param.startsWith("round_")) {
            try {
              targetRoundNo = param.substring(6).toInt
              activeSecParam = Some(targetRoundNo)
              isPrintRound = true
            } catch { case _: Exception => }
          } else {
            try {
              targetGameNo = param.toInt
              isPrintSingle = true
              stage.matches.find(_.gameNo == targetGameNo).foreach { m =>
                stage.stageConfig.format match
                  case StageFormat.GR => activeSecParam = Some(m.asInstanceOf[MEntryGr].grId)
                  case _ => activeSecParam = Some(m.round)
              }
            } catch { case _: Exception => }
          }
        }

        // Filter matches to only generate and print the selected round, single game, or current active round
        val filteredMatches = if (isPrintSingle) {
          val single = stage.matches.toSeq.filter(_.gameNo == targetGameNo)
          if (single.nonEmpty) single else stage.matches.toSeq
        } else if (isPrintRound) {
          stage.matches.toSeq.filter(_.round == targetRoundNo)
        } else {
          activeSecParam match {
            case Some(secId) =>
              stage.stageConfig.format match {
                case StageFormat.GR =>
                  stage.matches.toSeq.filter(m => m.isInstanceOf[MEntryGr] && m.asInstanceOf[MEntryGr].grId == secId)
                case _ =>
                  stage.matches.toSeq.filter(_.round == secId)
              }
            case None =>
              stage.matches.toSeq
          }
        }

        val mList = filteredMatches.map { m =>
          val (nameA, clubA, _) = getPlayerInfo(m.stNoA, pants)
          val (nameB, clubB, _) = getPlayerInfo(m.stNoB, pants)
          val (info1, info2) = getInfoStrings(m, stage)
          (m, nameA, nameB, clubA, clubB, info1, info2)
        }

        setMain(cviews.comps.html.StageLayout(stage, "SCH")(cviews.pages.Stage.html.StageScoreSheet(stage, mList, activeSecParam)))
        
        // Load QRCode library and generate QRCodes
        loadQRCodeLib { () =>
          generateAllQRCodes(stage)
          
          if (isPrintRound) {
            dom.window.setTimeout(() => printRound(targetRoundNo), 300)
          } else if (isPrintSingle) {
            dom.window.setTimeout(() => printSingle(targetGameNo), 300)
          }
        }
        true
      case None => 
        debug("StageScoreSheet: No stage selected, redirecting to Competition Info")
        loadPage(CompetitionInfo.name, "")
        false

  override def handleEvent(elem: org.scalajs.dom.raw.HTMLElement, event: org.scalajs.dom.Event): Unit =
    val id = HtmlId(elem.id)
    if (id.id.startsWith(PrintRoundBtn.id)) {
      val roundNo = Option(elem.getAttribute("data-round")).flatMap(_.toIntOption).getOrElse(elem.id.substring(PrintRoundBtn.id.length + 1).toInt)
      printRound(roundNo)
    } else if (id.id.startsWith(PrintSingleBtn.id)) {
      val gameNo = Option(elem.getAttribute("data-game")).flatMap(_.toIntOption).getOrElse(elem.id.substring(PrintSingleBtn.id.length + 1).toInt)
      printSingle(gameNo)
    }

  /**
   * Schiedsrichterzettel aller Spiele einer Mannschaftsbegegnung. Entfallene und kampflos gewertete Spiele bekommen
   * keinen Zettel. Vor Abgabe der Aufstellungen bleiben die Namen leer, die Positionen (z. B. A1–B2) stehen dabei.
   *
   * @param stage  Stage
   * @param comp   Wettbewerb
   * @param gameNo Spielnummer der Begegnung
   * @return Zettel in Spielfolge, leer wenn der Eintrag keine Begegnung ist
   */
  def teamSheets(stage: Stage, comp: Competition, gameNo: Int): Seq[TeamSheet] =
    (for
      cfg <- shared.format.TeamEncounter.configFor(comp, stage.encSystem)
      m   <- stage.matches.find(_.gameNo == gameNo)
    yield
      val pants        = comp.pants1Stage.toSeq
      val teamA        = StageInput.formatSnoName(m.stNoA, pants)
      val teamB        = StageInput.formatSnoName(m.stNoB, pants)
      val (info1, inf) = getInfoStrings(m, stage)
      val enc          = stage.encounters.find(_.gameNo == gameNo)
      def name(sno: SNO) = if (sno.isNN) "" else StageInput.formatPlayerSno(sno)
      cfg.games.zipWithIndex.flatMap { case (gc, i) =>
        val g = enc.flatMap(_.games.find(_.no == i + 1))
        if (g.exists(x => x.status == MEntry.MS_SKIP || x.status == MEntry.MS_FIX)) None
        else
          val typ = SportText.game(gc.isDouble)
          Some(TeamSheet(gameNo, s"$teamA – $teamB", s"$gameNo.${i + 1}", g.map(_.playfield).getOrElse(""),
            g.map(x => name(x.snoA)).getOrElse(""), g.map(x => name(x.snoB)).getOrElse(""),
            s"$teamA · ${gc.home}", s"$teamB · ${gc.away}", info1, Seq(inf, typ).filter(_.nonEmpty).mkString(" · ")))
      }
    ).getOrElse(Seq())

  /**
   * Bereitet den Druck aller Schiedsrichterzettel einer bestimmten Runde vor und öffnet den Browser-Druckdialog.
   *
   * @param roundNo Nummer der zu druckenden Runde.
   */
  private def printRound(roundNo: Int): Unit =
    val body = dom.document.body
    val printArea = dom.document.getElementById("scoresheet-print-area")
    val cards = dom.document.querySelectorAll(s".printable-card-round-$roundNo")
    
    if (printArea != null && cards.length > 0) {
      printArea.innerHTML = ""
      for (i <- 0 until cards.length) {
        val original = cards.item(i).asInstanceOf[HTMLElement]
        val clone = original.cloneNode(true).asInstanceOf[HTMLElement]
        copyCanvasContents(original, clone)
        printArea.appendChild(clone)
      }
      
      body.classList.add("print-active")
      dom.window.setTimeout(() => {
        dom.window.print()
        dom.window.setTimeout(() => {
          body.classList.remove("print-active")
          printArea.innerHTML = ""
        }, 500)
      }, 150)
    }

  /**
   * Bereitet den Druck eines einzelnen Schiedsrichterzettels vor und öffnet den Browser-Druckdialog.
   *
   * @param gameNo Spielnummer des zu druckenden Zettels.
   */
  private def printSingle(gameNo: Int): Unit =
    val body = dom.document.body
    val printArea = dom.document.getElementById("scoresheet-print-area")
    val card = dom.document.getElementById(s"printable-card-single-$gameNo")
    
    if (printArea != null && card != null) {
      printArea.innerHTML = ""
      val original = card.asInstanceOf[HTMLElement]
      val clone = original.cloneNode(true).asInstanceOf[HTMLElement]
      copyCanvasContents(original, clone)
      printArea.appendChild(clone)
      
      body.classList.add("print-active")
      dom.window.setTimeout(() => {
        dom.window.print()
        dom.window.setTimeout(() => {
          body.classList.remove("print-active")
          printArea.innerHTML = ""
        }, 500)
      }, 150)
    }

  /**
   * Kopiert den Inhalt von HTML5 Canvas-Elementen (z. B. generierte QR-Codes) vom Quell-Element in das geklonte Element.
   *
   * @param original Ursprüngliches HTML-Element mit Canvas.
   * @param clone Geklontes HTML-Element für den Druckbereich.
   */
  private def copyCanvasContents(original: HTMLElement, clone: HTMLElement): Unit =
    val origCanvases = original.querySelectorAll("canvas")
    val cloneCanvases = clone.querySelectorAll("canvas")
    for (i <- 0 until origCanvases.length) {
      if (i < cloneCanvases.length) {
        val origCanvas = origCanvases.item(i).asInstanceOf[dom.raw.HTMLCanvasElement]
        val cloneCanvas = cloneCanvases.item(i).asInstanceOf[dom.raw.HTMLCanvasElement]
        cloneCanvas.width = origCanvas.width
        cloneCanvas.height = origCanvas.height
        val ctx = cloneCanvas.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
        if (ctx != null) {
          ctx.drawImage(origCanvas, 0, 0)
        }
      }
    }

  /**
   * Ermittelt die Spielerinformationen (Name, Verein, TTR) für den Schiedsrichterzettel.
   * Steht der Spieler noch nicht fest (sno.isNN), wird ein leeres Ergebnis ("", "", "") zurückgegeben,
   * damit der Zettel ohne Namen gedruckt und manuell beschriftet werden kann.
   *
   * @param sno Startnummer (SNO) des Spielers.
   * @param pants Liste der Teilnehmer des Abschnitts.
   * @return Tupel aus (Name, Verein, TTR-Rating).
   */
  def getPlayerInfo(sno: SNO, pants: Seq[Pant]): (String, String, String) =
    if (sno.isNN) ("", "", "")
    else if (sno.isBye) (gM("bye"), "", "")   // allgemeiner Schlüssel „Freilos“
    else
      pants.find(_.id == sno) match
        case Some(p) =>
          val name = if (sno.isDouble) {
            val (id1, id2) = sno.doubleId
            val tourney = services.TourneyDB.tourney
            val p1Opt = tourney.players.find(_.id == id1)
            val p2Opt = tourney.players.find(_.id == id2)
            (p1Opt, p2Opt) match
              case (Some(pl1), Some(pl2)) => s"${pl1.firstName}/${pl2.firstName}"
              case _ => p.name.replace(" / ", "/")
          } else {
            val parts = p.name.split(",")
            if (parts.length > 0) parts(0).trim else p.name
          }
          (name, p.club, if (p.rating > 0 && SportText.ratingShown) SportText.rating(p.rating) else "")
        case None =>
          (sno.toString, "", "")

  def getInfoStrings(m: MEntry, stage: Stage): (String, String) =
    stage.stageConfig.format match
      case StageFormat.GR =>
        val grId = m.asInstanceOf[MEntryGr].grId
        val round = m.asInstanceOf[MEntryGr].round
        (s"Gruppe ${StageHelper.cvrt2ExcelCol(grId)}", s"Runde $round")
      case StageFormat.RR =>
        val round = m.asInstanceOf[MEntryGr].round
        ("", s"Runde $round")
      case StageFormat.KO =>
        val round = m.asInstanceOf[MEntryKo].round
        val nameStr = if (round > 0) gM(s"StageInput.round.$round") else ""
        (nameStr, "")
      case StageFormat.SW =>
        ("", s"Runde ${m.round}")
      case _ =>
        ("", "")

  private def getQRCodeClass(): js.Dynamic =
    val parts = Seq("QR", "Code")
    val globalObj = dom.window.asInstanceOf[js.Dynamic]
    globalObj.selectDynamic(parts.mkString)

  private def loadQRCodeLib(callback: () => Unit): Unit =
    val qrCodeClass = getQRCodeClass()
    if (!js.isUndefined(qrCodeClass)) {
      callback()
    } else {
      val script = dom.document.createElement("script").asInstanceOf[dom.html.Script]
      // lokal aus dem Plugin (wp-plugin/lib), keine Verbindung zu einem CDN
      script.src = Global.dataUrl.stripSuffix("/").stripSuffix("data") + "lib/qrcodejs/qrcode.min.js"
      script.onload = (_: dom.Event) => callback()
      dom.document.head.appendChild(script)
    }

  private def generateAllQRCodes(stage: Stage): Unit =
    // Schiedsrichter-Eingabe läuft über den Play-Server; ohne ihn keine QR-Codes
    if (!Global.usePlayServer) return
    val t = services.TourneyDB.tourney
    val comp = t.competitions.filter(_ != null).find(_.id == stage.coId).get
    val slugName = t.slug.split('/').lastOption.getOrElse(t.slug)
    val slugParam = s"${slugName.trim}-${t.wpId}"
    val playBase = {
      val home = if (Global.homeUrl.nonEmpty) Global.homeUrl.trim else dom.window.location.origin
      val base = if (home.endsWith("/")) home.dropRight(1) else home
      s"$base/srv"
    }

    val qrCodeClass = getQRCodeClass()
    if (js.isUndefined(qrCodeClass)) {
      debug("QR Code library not loaded yet.")
      return
    }

    val grids = dom.document.querySelectorAll(".refereeGrid")
    for (i <- 0 until grids.length) {
      val grid = grids.item(i).asInstanceOf[HTMLElement]
      val qrElem = grid.querySelector(".RefereeQRCode").asInstanceOf[HTMLElement]
      val linkElem = grid.querySelector(".referee-qr-link").asInstanceOf[dom.raw.HTMLAnchorElement]

      if (qrElem != null && qrElem.innerHTML.trim.isEmpty) {
        val gameNo = qrElem.getAttribute("data-game-no")
        val nameA = qrElem.getAttribute("data-name-a")
        val nameB = qrElem.getAttribute("data-name-b")
        val info1 = qrElem.getAttribute("data-info-1")
        val info2 = qrElem.getAttribute("data-info-2")

        val roundInfo = s"${Seq(info1, info2).filter(s => s != null && s.nonEmpty).mkString(" / ")} (Spiel $gameNo)"
        val players = (nameA.nonEmpty, nameB.nonEmpty) match {
          case (true, true) => s"$nameA - $nameB"
          case (true, false) => s"$nameA -"
          case (false, true) => s"- $nameB"
          case (false, false) => ""
        }

        val gNo = scala.util.Try(gameNo.toInt).getOrElse(0)
        val matchEntryOpt = stage.matches.find(_.gameNo == gNo)
        // Spielstärke nur übergeben, wenn die Sportart eine voraussichtliche Veränderung kennt (TTR)
        val estimate = SportText.ratingEstimate
        val ratingA = if !estimate then 0 else matchEntryOpt.flatMap(m => comp.pants1Stage.find(_.id == m.stNoA)).map(_.rating).getOrElse(0)
        val ratingB = if !estimate then 0 else matchEntryOpt.flatMap(m => comp.pants1Stage.find(_.id == m.stNoB)).map(_.rating).getOrElse(0)

        // direkte Eingabe (Darts): eine Zeile für den Stand der Legs
        val direct = StageHelper.directScore
        val refereeAddr = s"$playBase/referee?" +
          s"slug=${js.URIUtils.encodeURIComponent(slugParam)}&" +
          s"tourneyName=${js.URIUtils.encodeURIComponent(t.name)}&" +
          s"competition=${js.URIUtils.encodeURIComponent(comp.name)}&" +
          s"stage=${js.URIUtils.encodeURIComponent(stage.name)}&" +
          s"roundInfo=${js.URIUtils.encodeURIComponent(roundInfo)}&" +
          s"players=${js.URIUtils.encodeURIComponent(players)}&" +
          s"winSets=${if direct then 1 else stage.noWinSets}&" +
          s"stageId=${stage.id.value}&" +
          s"gameNo=$gNo&" +
          s"ttrA=$ratingA&" +
          s"ttrB=$ratingB&" +
          (if shared.sport.Sports.current.isChess then s"scoreStyle=${shared.sport.SportConfig.ChessStyle}&" else "") +
          s"setLabel=${js.URIUtils.encodeURIComponent(shared.sport.Sports.current.levelBelowMatch(1).map(l => shared.sport.localized(l.name)("de")).map(n => if direct then n.plural else n.one).getOrElse("Satz"))}"

        val qrCodeParam = new QRCodeParam { val width = 80; val height = 80 }
        try {
          val qrCode = js.Dynamic.newInstance(qrCodeClass)(qrElem, qrCodeParam)
          qrCode.makeCode(refereeAddr)
        } catch {
          case e: Throwable =>
            println(s"Error generating QR Code: ${e.getMessage}")
        }

        if (linkElem != null) {
          linkElem.href = refereeAddr
        }
      }
    }

  // set referee page for a stage (round/group)
  def setPage(stage: Stage): Unit =
    val elem = gE(HtmlId(s"RefereeContent_${stage.coId.value}_${stage.id.value}"))
    if (elem != null) {
      debug(s"Referee init: coId: ${stage.coId.value} id: ${stage.id.value}")
      
      val noSchiris = stage.matches.length
      setHtml(elem, cviews.pages.Referee.html.RefereeCard(stage, noSchiris))
      
      val comp = services.TourneyDB.tourney.competitions.filter(_ != null).find(_.id == stage.coId).get
      val pants = comp.pants1Stage.toSeq
      
      loadQRCodeLib { () =>
        stage.matches.zipWithIndex.foreach { case (m, idx) =>
          val (nameA, clubA, _) = getPlayerInfo(m.stNoA, pants)
          val (nameB, clubB, _) = getPlayerInfo(m.stNoB, pants)
          val compTypStr = if (m.coTyp != null) gM(m.coTyp.msgCode) else ""
          
          val (info1, info2) = stage.stageConfig.format match {
            case StageFormat.GR =>
              val grId = m.asInstanceOf[MEntryGr].grId
              val round = m.asInstanceOf[MEntryGr].round
              (s"Gruppe ${StageHelper.cvrt2ExcelCol(grId)}", s"Runde $round")
            case StageFormat.RR =>
              val round = m.asInstanceOf[MEntryGr].round
              ("", s"Runde $round")
            case StageFormat.KO =>
              val round = m.asInstanceOf[MEntryKo].round
              val nameStr = if (round > 0) gM(s"StageInput.round.$round") else ""
              (nameStr, "")
            case _ =>
              ("", "")
          }
          
          val noteElem = gE(HtmlId(s"RefereeNote_${stage.coId.value}_${stage.id.value}_${idx + 1}"))
          if (noteElem != null) {
            setHtml(noteElem, cviews.pages.Referee.html.RefereeCardSingle(
              stage, m.gameNo,
              services.TourneyDB.tourney.name,
              comp.startDate.toString,
              stage.name,
              compTypStr,
              info1, info2,
              nameA, nameB, clubA, clubB
            ))
          }
        }
        
        generateAllQRCodes(stage)
      }
    }

