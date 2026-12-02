package addon

import shared.model.*
import shared.basic.*
import services.{TourneyDB, CompetitionDB}
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.collection.mutable.ArrayBuffer
import scala.util.control.NonFatal

/**
 * TestCompetition provides addon console commands to test Competition functionality.
 */
object TestCompetition:

  def exec(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    number match
      case 1 => testCompetition_add(group, number, param)
      case 2 => testCompetition_delete(group, number, param)
      case 3 => testCompetition_list(group, number, param)
      case 4 => testCompetition_sync(group, number, param)
      case 5 => testCompetition_addPants(group, number, param)
      case 6 => testCompetition_jsonDecode(group, number, param)
      case 7 => testCompetition_listWithStages(group, number, param)
      case 8 => testCompetition_addDemoPlayers(group, number, param)
      case 9 => testCompetition_addLateEntries(group, number, param)
      case _ =>
        addOutput(s"FAILED: ${group}-Test:${number} param:${param} unknown test number")
        Future(Left(AppError("unknown test number")))

  /**
   * Test 1: Add a competition. Param format: "name,type,startDate"
   * Example: "Herren A,single,2026-06-01"
   */
  def testCompetition_add(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val parts = param.split(",")
    if (parts.length < 3) {
      addOutput("Param must be 'name,type,startDate'")
      return Future(Left(AppError("invalid.param")))
    }

    val name = parts(0).trim
    val typStr = parts(1).trim
    val startDate = parts(2).trim
    val typ = CompTyp.fromString(typStr)

    TourneyDB.tourney.addCompetition(name, typ, CompCategory.TT, startDate) match
      case Left(err) =>
        addOutput(s"Error adding competition '$name': ${err.msg}")
        Future(Left(err))
      case Right(comp) =>
        addOutput(s"Added competition: ${comp.name} (ID: ${comp.id.value}, Type: ${comp.typ}, Date: ${comp.startDate}, Version: ${comp.version})")
        Future(Right(s"FINISHED: ${group}-Test:${number}"))

  /**
   * Test 2: Delete a competition. Param: compId
   */
  def testCompetition_delete(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    try
      val id = CompId.fromInt(param.toInt)
      TourneyDB.tourney.deleteCompetition(id) match
        case Left(err) =>
          addOutput(s"Error deleting competition ID $param: ${err.msg}")
          Future(Left(err))
        case Right(_) =>
          addOutput(s"Deleted (soft delete) competition ID $param successfully")
          Future(Right(s"FINISHED: ${group}-Test:${number}"))
    catch
      case _: Exception =>
        addOutput(s"Invalid ID: $param")
        Future(Left(AppError("invalid.id")))

  /**
   * Test 3: List competitions.
   */
  def testCompetition_list(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val activeComps = TourneyDB.tourney.competitions.filter(c => c != null)
    addOutput(s"Competitions in DB (${activeComps.length}):")
    activeComps.foreach { c =>
      val pantsInfo = if (c.pants1Stage.isEmpty) "no participants" else s"${c.pants1Stage.length} participants"
      addOutput(s"- [${c.id.value}] ${c.name} (Type: ${c.typ}, Date: ${c.startDate}, Pants: $pantsInfo, Deleted: ${c.deleted}, Version: ${c.version})")
      c.pants1Stage.take(3).foreach { p =>
        addOutput(s"  * ${p.name} (${p.club})")
      }
      if (c.pants1Stage.length > 3) addOutput("  * ...")
    }
    Future(Right(s"FINISHED: ${group}-Test:${number}"))

  /**
   * Test 4: Sync competitions with server.
   */
  def testCompetition_sync(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    addOutput(s"Syncing competitions...")
    TourneyDB.tourney.syncCompetitions()
    Future.successful(Right(s"FINISHED: ${group}-Test:${number}"))

  /**
   * Test 5: Add participants to competition. Param: "compId,name1;club1,name2;club2,..."
   * Example: "1,Max Mustermann;TTC Test,Erika Musterfrau;TTV Beispiel"
   */
  def testCompetition_addPants(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val parts = param.split(",")
    if (parts.length < 2) {
      addOutput("Param must be 'compId,name1;club1,name2;club2,...'")
      return Future(Left(AppError("invalid.param")))
    }

    try
      val id = CompId.fromInt(parts(0).trim.toInt)
      val compIdx = id.value - 1
      val t = TourneyDB.tourney
      
      if (compIdx < 0 || compIdx >= 64 || t.competitions(compIdx) == null) {
         addOutput(s"Competition ID ${id.value} not found.")
         return Future(Left(AppError("competition.notFound")))
      }

      val comp = t.competitions(compIdx)
      val newPants = parts.drop(1).map { pStr =>
        val pParts = pStr.split(";")
        val name = pParts(0).trim
        val club = if (pParts.length > 1) pParts(1).trim else ""
        Pant(
          id = SNO.fromString(s"P${comp.pants1Stage.length + 1}"),
          name = name,
          club = club,
          status = PantStatus.REDY
        )
      }

      val updatedComp = comp.copy()
      updatedComp.pants1Stage ++= newPants
      
      t.updateCompetition(updatedComp) match
        case Left(err) =>
          addOutput(s"Error updating competition: ${err.msg}")
          Future(Left(err))
        case Right(c) =>
          addOutput(s"Added ${newPants.length} participants to competition ${c.name} (ID: ${c.id.value}, Total: ${c.pants1Stage.length}, Version: ${c.version})")
          Future(Right(s"FINISHED: ${group}-Test:${number}"))

    catch
      case _: Exception =>
        addOutput(s"Invalid parameters: $param")
        Future(Left(AppError("invalid.param")))

  /**
   * Test 6: Test JSON decoding of a Competition object.
   */
  def testCompetition_jsonDecode(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    import shared.basic.Pickle.*
    
    val json = """{"id":1,"version":4,"name":"Wettbewerb 1","typ":"SINGLE","category":"TT","startDate":"2026-04-14","status":"RUN","startStage":null,"activ":true,"webRegister":true,"lowLevel":0,"upperLevel":2500,"cttInfo":{"ageGroup":"Herren","ratingRemark":"A-Klasse","ratingLowLevel":0,"ratingUpperLevel":2500,"sex":1,"maxPersons":64,"entryFee":"15,00 \u20ac","ageFrom":"","ageTo":"","preliminaryRoundMode":"Gruppen","finalRoundMode":"KO-System","manualFinalRankings":false},"pants":[],"deleted":false}"""
    
    addOutput(s"Starting JSON decode test...")
    try
      val comp = read[Competition](json)
      addOutput(s"Successfully decoded competition: ${comp.name} (ID: ${comp.id.value})")
      addOutput(s"- Typ: ${comp.typ}")
      addOutput(s"- Status: ${comp.status}")
      addOutput(s"- StartDate: ${comp.startDate}")
      addOutput(s"- AgeGroup: ${comp.cttInfo.map(_.ageGroup).getOrElse("N/A")}")
      addOutput(s"- EntryFee: ${comp.cttInfo.map(_.entryFee).getOrElse("N/A")}")
      Future(Right(s"FINISHED: ${group}-Test:${number}"))
    catch
      case ex: Throwable =>
        val msg = s"Failed to decode competition: ${ex.getClass.getName}: ${ex.getMessage}"
        addOutput(msg)
        println(msg)
        ex.printStackTrace()
        Future(Left(AppError("decode.failed", msg)))

  /**
   * Test 7: List all competitions along with their stages.
   */
  def testCompetition_listWithStages(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val activeComps = TourneyDB.tourney.competitions.filter(c => c != null)
    addOutput(s"Competitions and their Stages in DB (${activeComps.length}):")
    activeComps.foreach { c =>
      addOutput(s"- [${c.id.value}] ${c.name} (Type: ${c.typ}, Date: ${c.startDate})")
      val stages = TourneyDB.tourney.stages.filter(s => s != null && s.coId == c.id)
      if (stages.isEmpty) {
        addOutput("  * No stages found for this competition.")
      } else {
        stages.foreach { s =>
          addOutput(s"  * Stage: ${s.name} [ID: ${s.id.value}] (Format: ${s.stageConfig.format}, Status: ${s.status}, Matches: ${s.matches.length})")
        }
      }
    }
    Future.successful(Right(s"FINISHED: ${group}-Test:${number}"))

  /** Vor- und Nachnamen für Demo-Spieler (kombiniert, bereits vorhandene Namen werden übersprungen). */
  private val demoFirst = Seq("Anna", "Ben", "Clara", "David", "Eva", "Felix", "Greta", "Hannes", "Ida", "Jonas")
  private val demoLast  = Seq("Huber", "Maier", "Schmid", "Wagner", "Bauer", "Fischer", "Weber", "Koch", "Richter", "Wolf")

  /** Verein der Demo-Spieler. */
  val DemoClub = "TTC Demo"

  /**
   * Test 8: Demo-Spieler anlegen und im ausgewählten Wettbewerb (Einzel) anmelden, bereit zum Spielen.
   * Param: Anzahl (Standard 4, höchstens 32). Konsole: test --group competition --number 8 --param 5
   */
  def testCompetition_addDemoPlayers(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val t     = TourneyDB.tourney
    val count = if param.trim.isEmpty then Some(4) else param.trim.toIntOption.filter(n => n >= 1 && n <= 32)
    val comp  = base.Global.currentSelection.competition.flatMap(sel => t.competitions.find(c => c != null && c.id == sel.id))
    (count, comp) match
      case (None, _) =>
        addOutput(s"Param must be the number of players (1-32), got '$param'")
        Future(Left(AppError("invalid.param")))
      case (_, None) =>
        addOutput("No competition selected (select a competition first)")
        Future(Left(AppError("competition.notSelected")))
      case (_, Some(c)) if c.typ != CompTyp.SINGLE =>
        addOutput(s"Competition ${c.name} is not a singles competition (${c.typ})")
        Future(Left(AppError("competition.notSingle")))
      case (Some(n), Some(c)) =>
        t.addClub(DemoClub, checkSimilarity = false) match
          case Left(err) =>
            addOutput(s"Error adding club $DemoClub: ${err.msg}")
            Future(Left(err))
          case Right(club) =>
            val names = for l <- demoLast; f <- demoFirst
                        if !t.players.exists(p => p.firstName == f && p.lastName == l) yield (f, l)
            val added = names.iterator
              .flatMap { case (f, l) => t.addPlayer(f, l, club.id.toInt, Some(1990 + scala.util.Random.nextInt(20))).toOption }
              .take(n).toSeq
            added.foreach { pl =>
              val ttr = 1200 + scala.util.Random.nextInt(600)
              pl.meta = pl.meta.copy(ttr = Some(ttr))
              t.updatePlayer(pl)
              c.pants1Stage += Pant(id = SNO.single(pl.id), name = pl.displayName, club = club.name, rating = ttr,
                                    birthYear = pl.birthYear.map(_.toString).getOrElse(""), active = true, status = PantStatus.PLAY)
            }
            t.updateCompetition(c) match
              case Left(err) =>
                addOutput(s"Error updating competition: ${err.msg}")
                Future(Left(err))
              case Right(uc) =>
                added.foreach(pl => addOutput(s"+ [${pl.id.value}] ${pl.displayName} ($DemoClub, TTR ${pl.meta.ttr.getOrElse(0)})"))
                addOutput(s"Added ${added.size} demo players to ${uc.name} (now ${uc.pants1Stage.size} participants)")
                // Auswahl und aktuelle Seite (Wettbewerb, Teilnehmer) aktualisieren
                base.Global.currentSelection = base.Global.currentSelection.copy(competition = Some(uc))
                pages.loadPage(shared.PageNameTyp(base.Global.activePageName), "")
                Future(Right(s"FINISHED: ${group}-Test:${number}"))

  /**
   * Nachmeldung aus test/CTT/CTTTestUpdate.xml, so eingetragen, wie sie in der Halle erfasst sein könnte.
   *
   * @param ageGroup Altersklasse der click-TT-Konkurrenz (cttInfo.ageGroup)
   * @param remark   Klasse der click-TT-Konkurrenz (cttInfo.ratingRemark)
   * @param first    Vorname (mit Tippfehler)
   * @param last     Nachname (mit Tippfehler)
   * @param club     Verein (mit Tippfehler)
   * @param year     Jahrgang, falls erfasst
   * @param correct  richtiger Name und Verein laut click-TT (nur für die Ausgabe)
   */
  private case class LateEntry(ageGroup: String, remark: String, first: String, last: String, club: String,
                               year: Option[Int], correct: String)

  /** Nachmeldungen in test/CTT/CTTTestUpdate.xml gegenüber CTTTest.xml (Herren S-Klasse 3, Damen B-Klasse 1). */
  private val lateEntries = Seq(
    LateEntry("Herren", "S-Klasse", "Robert", "Lichteneger",   "TTC Freisng",       Some(1963), "Robert Lichtenegger, TTC Freising"),
    LateEntry("Herren", "S-Klasse", "Josef",  "Lichtennegger", "TTC Freising",      None,       "Josef Lichtenegger, TTC Freising"),
    LateEntry("Herren", "S-Klasse", "Alfonz", "Lichtenegger",  "TC Freising",       Some(1958), "Alfons Lichtenegger, TTC Freising"),
    LateEntry("Damen",  "B-Klasse", "Michela", "Petzet",       "TSV Vatterstetten", None,       "Michaela Petzet, TSV Vaterstetten"))

  /**
   * Test 9: Nachmeldungen aus test/CTT/CTTTestUpdate.xml mit Tippfehlern bei Name bzw. Verein anmelden (ohne Lizenz und
   * click-TT-Kennung), um "ClickTT → Update" mit dieser Datei und die Zuordnung zu testen. Die Wettbewerbe werden wie
   * beim Update über cttInfo (Altersklasse, Klasse) gefunden, sonst über den Namen; bereits angemeldete Nachmeldungen
   * werden übersprungen. Param: keiner. Konsole: test --group competition --number 9
   */
  def testCompetition_addLateEntries(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val t = TourneyDB.tourney
    /** Einzel-Wettbewerb zur click-TT-Konkurrenz. */
    def compFor(e: LateEntry): Option[Competition] =
      val singles = t.competitions.filter(c => c != null && !c.deleted && c.typ == CompTyp.SINGLE)
      singles.find(c => c.cttInfo.exists(i => i.ageGroup == e.ageGroup && i.ratingRemark == e.remark))
        .orElse(singles.find(c => c.name.contains(e.remark) && c.name.contains(e.ageGroup)))
    val changed = scala.collection.mutable.LinkedHashMap[CompId, Competition]()   // nach ID (Competition ist veränderlich)
    lateEntries.foreach { e =>
      compFor(e) match
        case None => addOutput(s"- ${e.first} ${e.last}: no competition ${e.ageGroup} ${e.remark} (Einzel) found")
        case Some(c) =>
          val existing = t.players.find(p => p != null && p.firstName == e.first && p.lastName == e.last)
          if existing.exists(p => c.pants1Stage.exists(_.id == SNO.single(p.id))) then
            addOutput(s"- ${e.first} ${e.last}: already registered in ${c.name}")
          else
            val res = for
              club <- t.addClub(e.club, checkSimilarity = false)
              pl   <- existing.map(Right(_)).getOrElse(t.addPlayer(e.first, e.last, club.id.toInt, e.year))
            yield (club, pl)
            res match
              case Left(err) => addOutput(s"- ${e.first} ${e.last}: ${err.msg}")
              case Right((club, pl)) =>
                c.pants1Stage += Pant(id = SNO.single(pl.id), name = pl.displayName, club = club.name,
                                      birthYear = pl.birthYear.map(_.toString).getOrElse(""), active = true, status = PantStatus.PLAY)
                changed(c.id) = c
                addOutput(s"+ [${pl.id.value}] ${pl.displayName} (${club.name}) in ${c.name}   [click-TT: ${e.correct}]")
    }
    changed.values.foreach(c => t.updateCompetition(c))
    base.Global.currentSelection.competition.flatMap(sel => changed.get(sel.id)).foreach { c =>
      base.Global.currentSelection = base.Global.currentSelection.copy(competition = Some(c))
    }
    addOutput(s"Added late entries to ${changed.size} competition(s); next: ClickTT > Update with test/CTT/CTTTestUpdate.xml")
    if changed.nonEmpty then pages.loadPage(shared.PageNameTyp(base.Global.activePageName), "")
    Future(Right(s"FINISHED: ${group}-Test:${number}"))
