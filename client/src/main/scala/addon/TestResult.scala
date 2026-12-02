package addon

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import org.scalajs.dom
import base.*
import shared.basic.AppError
import shared.model.*
import pages.Stage.StageInput
import shared.format.HeadToHeadDemo
import shared.sport.Sports

/**
 * Test group "result" for demo automation in the StageInput view.
 */
object TestResult extends JsWrapper:

  def exec(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    number match 
      case 1 => testResult_genDemoResults(group, number, param)
      case 2 => testResult_headToHead(group, number, param)
      case _ => 
        addOutput(s"FAILED: ${group}-Test:${number} param:${param} unknown test number")
        Future(Left(AppError("unknown test number")))

  /**
   * Generiert Demo-Ergebnisse über StageInput.setRandomScores.
   *
   * @param group The test group name.
   * @param number The test number.
   * @param param Custom parameter string.
   */
  def testResult_genDemoResults(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    genDemoResults() match
      case Left(errMsg) =>
        addOutput(errMsg)
        Future(Left(AppError(errMsg)))
      case Right(msg) =>
        addOutput(msg)
        Future.successful(Right(s"FINISHED: ${group}-Test:${number}"))

  /**
   * Generiert Demo-Ergebnisse für die ausgewählte Stage (wie der Button "DEMO-Ergebnisse"); auch als globale
   * Funktion `genDemoResults()` in der Browser-Konsole verfügbar (nur mit APP_ADDON=true).
   *
   * @return Erfolgsmeldung, Left mit Fehlermeldung außerhalb von StageInput bzw. ohne ausgewählte Stage
   */
  def genDemoResults(): Either[String, String] =
    if (dom.window.sessionStorage.getItem("tourney_last_page") != "StageInput")
      Left("Fehler: Sie müssen sich im UseCase StageInput befinden!")
    else if (Global.currentSelection.stage.isEmpty)
      Left("Fehler: Keine Stage ausgewählt!")
    else
      StageInput.setRandomScores()
      Right("Demo-Ergebnisse erfolgreich eingetragen.")

  /**
   * Test 2: Feste Ergebnisse für alle 3er-, 4er- und 5er-Gruppen einer Gruppenstage, bei denen der direkte Vergleich
   * die Plätze entscheidet ([[shared.format.HeadToHeadDemo]]). Überschreibt vorhandene Ergebnisse der Gruppen.
   * Param: leer = ausgewählte Stage, sonst Stage-ID. Konsole: test --group result --number 2 [--param 3]
   */
  def testResult_headToHead(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val t = services.TourneyDB.tourney
    val stageOpt =
      if param.trim.isEmpty then Global.currentSelection.stage.flatMap(sel => t.stages.find(s => s != null && s.id == sel.id))
      else param.trim.toIntOption.flatMap(id => t.stages.find(s => s != null && s.id.value == id))
    stageOpt match
      case None =>
        addOutput(if param.trim.isEmpty then "No stage selected" else s"Stage $param not found")
        Future(Left(AppError("stage.notFound")))
      case Some(stage) if stage.stageConfig.format != StageFormat.GR =>
        addOutput(s"Stage ${stage.name} is not a group stage (${stage.stageConfig.format})")
        Future(Left(AppError("stage.notGroup")))
      case Some(stage) if stage.status != StageStatus.EIN =>
        addOutput(s"Stage ${stage.name} is not ready for result input (status ${stage.status})")
        Future(Left(AppError("stage.notInput")))
      case Some(stage) if stage.noWinSets != HeadToHeadDemo.WinSets && stage.noWinSets != 0 =>   // 0 = Standard 3
        addOutput(s"Stage ${stage.name} uses ${stage.noWinSets} winning sets, the scenarios need ${HeadToHeadDemo.WinSets}")
        Future(Left(AppError("stage.winSets")))
      case Some(stage) =>
        if !Sports.get(stage.scoring).standings.tieBreakers.contains("headToHead") then
          addOutput(s"Warning: scoring ${Sports.resolveKey(stage.scoring)} has no head-to-head criterion (from tt_003), places will differ")
        val matches = stage.matches.toSeq.collect { case m: MEntryGr => m }
        matches.groupBy(_.grId).toSeq.sortBy(_._1).foreach { case (grId, ms) =>
          val size = ms.map(m => math.max(m.wgw._1, m.wgw._2)).maxOption.getOrElse(0)
          HeadToHeadDemo.games(size) match
            case None => addOutput(s"Group $grId: size $size skipped (only 3, 4, 5)")
            case Some(games) =>
              games.foreach { gm =>
                ms.find(m => m.wgw == (gm.a, gm.b)).map(m => (m, gm.setsA, gm.setsB))
                  .orElse(ms.find(m => m.wgw == (gm.b, gm.a)).map(m => (m, gm.setsB, gm.setsA)))
                  .foreach { case (m, sa, sb) =>
                    val playfield = Option(m.playfield).map(_.trim).filter(_.nonEmpty).getOrElse(grId.toString)
                    stage.inputMatch(m.gameNo, (sa, sb), HeadToHeadDemo.setInput(sa, sb), "", playfield) match
                      case Right(_)  => ()
                      case Left(err) => addOutput(s"Group $grId game ${m.gameNo}: ${err.msgCode}")
                  }
              }
              addOutput(s"Group $grId ($size players): expected places by position ${HeadToHeadDemo.expectedPlaces(size).get.mkString(", ")}")
        }
        t.updateStage(stage) match
          case Left(err) =>
            addOutput(s"Error updating stage: ${err.msgCode}")
            Future(Left(err))
          case Right(us) =>
            if Global.currentSelection.stage.exists(_.id == us.id) then Global.currentSelection = Global.currentSelection.copy(stage = Some(us))
            if Global.activePageName == "StageInput" then StageInput.render()
            Future.successful(Right(s"FINISHED: ${group}-Test:${number}"))
