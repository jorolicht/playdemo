package pages

import org.scalajs.dom
import org.scalajs.dom.raw.HTMLElement
import org.scalajs.dom.Event
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import base.*
import shared.MainIds.*
import shared.model.*
import shared.format.ChessPlayerFields
import shared.AuthIds.*
import shared.BoxButton
import scala.scalajs.js
import dialogs.*

/**
 * Page handling the registration of players for a selected competition.
 * Allows adding single or double participants, and toggling active status.
 */
object PlayerRegistration extends BasePage with JsWrapper:
  def name = PageNameTyp("PlayerRegistration")

  /** Button to add a new participant. */
  val BtnAddParticipant: HtmlId = genId(name)
  /** Button to delete a registered participant. */
  val BtnDeleteParticipant: HtmlId = genId(name)
  /** Button to upload participant list from CSV. */
  val BtnUploadCsv:      HtmlId = genId(name)
  /** Info-Icon hinter "CSV Upload": zeigt das erlaubte CSV-Format mit Beispiel. */
  val BtnCsvInfo:        HtmlId = genId(name)
  /** Tree Node Glyph vor dem Mannschaftsnamen: Spieler der Mannschaft ein-/ausklappen, Suffix = Mannschafts-Id. */
  val BtnTeamTng:        HtmlId = genId(name)
  /** Ids der aufgeklappten Mannschaften (bleibt beim Neu-Rendern erhalten). */
  var expandedTeams: Set[Int] = Set.empty
  /** Select element to choose a competition. */
  val SelectComp:        HtmlId = genId(name)

  // Header IDs for sorting
  val IdHeaderSno:       HtmlId = genId(name)
  val IdHeaderName:      HtmlId = genId(name)
  val IdHeaderClub:      HtmlId = genId(name)
  val IdHeaderTtr:       HtmlId = genId(name)
  val IdHeaderYear:      HtmlId = genId(name)
  val IdHeaderActive:    HtmlId = genId(name)

  val IdCheckActive:     HtmlId = genId(name)
  /** Teilnahme aller Meldungen setzen (Anwesenheit am Turniertag). */
  val BtnAllActive:      HtmlId = genId(name)
  /** Teilnahme aller Meldungen aufheben (danach die Anwesenden abhaken). */
  val BtnNoneActive:     HtmlId = genId(name)

  private var sortCol = "name"
  private var sortAsc = true

  def render(param: String = ""): Boolean = 
    // Handle parameter for direct competition selection
    if (param.nonEmpty) {
      val cId = CompId(param.toInt)
      services.CompetitionDB.competitions.find(c => c != null && c.id == cId).foreach { c =>
        Global.currentSelection = Global.currentSelection.copy(competition = Some(c))
        comps.ContextHeader.render()
      }
    }

    var selection = Global.currentSelection
    val competitions = services.TourneyDB.tourney.competitions.toSeq.filter(_ != null)
    
    // If it's a SIMPLE tournament and no competition is selected, select the first one automatically
    if (selection.competition.isEmpty && services.TourneyDB.tourney.ident == "SIMPLE") {
      competitions.headOption.foreach { c =>
        Global.currentSelection = Global.currentSelection.copy(competition = Some(c))
        selection = Global.currentSelection
      }
    }

    comps.ContextHeader.render()

    selection.competition match
      case Some(c) => 
        val filteredPants = if (c.typ == CompTyp.DOUBLE || c.typ == CompTyp.MIXED) {
          c.pants1Stage.filter(_.id.isDouble).toSeq
        } else if (shared.format.TeamEncounter.isTeam(c.typ)) {
          c.pants1Stage.filter(_.id.isTeam).toSeq
        } else {
          c.pants1Stage.filter(_.id.isSingle).toSeq
        }
        val participants = sortParticipants(filteredPants)
        setMain(cviews.pages.html.PlayerRegistration(selection, competitions, participants, sortCol, sortAsc))
        true
      case None => 
        setMain(cviews.pages.html.PlayerRegistration(selection, competitions, Seq.empty, sortCol, sortAsc))
        true

  private def sortParticipants(pants: Seq[Pant]): Seq[Pant] =
    val sorted = sortCol match
      case "sno"    => pants.sortBy(_.id.startId)(Ordering.String)
      case "club"   => pants.sortBy(_.club.toLowerCase)(Ordering.String)
      case "ttr"    => pants.sortBy(-_.rating)
      case "year"   => pants.sortBy(_.birthYear)(Ordering.String)
      case "active" => pants.sortBy(_.active)
      case _        => pants.sortBy(_.name.toLowerCase)(Ordering.String)
    
    if (sortAsc) sorted else sorted.reverse

  override def handleEvent(elem: HTMLElement, event: Event): Unit = 
    HtmlId(elem.id) match
      case `SelectComp` =>
        val cIdVal = elem.asInstanceOf[dom.html.Select].value.toInt
        if (cIdVal > 0) {
          render(cIdVal.toString)
        } else {
          Global.currentSelection = Global.currentSelection.copy(competition = None)
          comps.ContextHeader.render()
          render()
        }

      case `IdHeaderSno`    => toggleSort("sno")
      case `IdHeaderName`   => toggleSort("name")
      case `IdHeaderClub`   => toggleSort("club")
      case `IdHeaderTtr`    => toggleSort("ttr")
      case `IdHeaderYear`   => toggleSort("year")
      case `IdHeaderActive` => toggleSort("active")

      case `BtnAddParticipant` =>
        handleAddParticipant()

      case `BtnUploadCsv` =>
        doUploadCsv()

      case id if id.id.startsWith(BtnTeamTng.id + "-") =>
        id.id.substring(BtnTeamTng.id.length + 1).toIntOption.foreach(toggleTeam)

      case `BtnCsvInfo` =>
        Global.currentSelection.competition.foreach(c => dialogs.DlgCsvInfo.show(c.typ))

      case id if id.id.startsWith(BtnDeleteParticipant.id) =>
        val snoStr = elem.getAttribute("data-sno")
        removeParticipant(snoStr)

      case `BtnAllActive`  => setAllParticipation(true)
      case `BtnNoneActive` =>
        val n = Global.currentSelection.competition.map(_.pants1Stage.count(p => bulkStatus(p) && p.active)).getOrElse(0)
        if (n > 0 && dom.window.confirm(gM("PlayerRegistration.none_active_confirm", n.toString))) setAllParticipation(false)

      case id if id.id.startsWith(IdCheckActive.id) =>
        val snoStr = elem.getAttribute("data-sno")
        val active = elem.asInstanceOf[dom.html.Input].checked
        updateParticipation(snoStr, active)

      case _ => 
        debug(s"PlayerRegistration handleEvent: ${elem.id}")

  /**
   * Klappt die Spielerliste einer Mannschaft ein oder aus, ohne die Seite neu zu rendern.
   *
   * @param teamId Id der Mannschaft
   */
  private def toggleTeam(teamId: Int): Unit =
    val open = !expandedTeams.contains(teamId)
    expandedTeams = if open then expandedTeams + teamId else expandedTeams - teamId
    val rows = dom.document.querySelectorAll(s".team-players-$teamId")
    (0 until rows.length).foreach(k => rows(k).classList.toggle("d-none", !open))
    Option(dom.document.getElementById(s"team-tng-icon-$teamId"))
      .foreach(_.setAttribute("class", if open then "bi bi-caret-down-fill" else "bi bi-caret-right-fill"))

  private def toggleSort(col: String): Unit =
    if (sortCol == col) sortAsc = !sortAsc
    else {
      sortCol = col
      sortAsc = true
    }
    render()

  /**
   * Checks if player registration modifications are locked for the given competition.
   * Registration is locked if the competition status is FIN or its start stage is no longer in CFG status.
   *
   * @param comp The competition to check.
   * @return True if registration changes should be disabled.
   */
  def isLocked(comp: Competition): Boolean =
    services.TourneyDB.tourney.isRegLocked(comp)

  private def updateParticipation(snoStr: String, active: Boolean): Unit =
    Global.currentSelection.competition.filter(!isLocked(_)).foreach { c =>
      val sno = SNO.fromString(snoStr)
      c.pants1Stage.find(_.id == sno).foreach { p =>
        p.active = active
        p.status = if (active) PantStatus.PLAY else PantStatus.REGI
        debug(s"Updated participant ${p.name}: active=$active")
        services.TourneyDB.tourney.updateCompetition(c)
        render() // Refresh UI
      }
    }

  /** Meldung, deren Teilnahme gesammelt gesetzt wird (angemeldet bzw. spielbereit; nicht Warteliste, offen, abgelehnt). */
  private def bulkStatus(p: Pant): Boolean =
    p.status == PantStatus.REGI || p.status == PantStatus.REDY || p.status == PantStatus.PLAY

  /**
   * Setzt die Teilnahme aller Meldungen des ausgewählten Wettbewerbs (Anwesenheit am Turniertag), nicht für Meldungen
   * auf der Warteliste, offene oder abgelehnte. Gesperrt wie der einzelne Haken (nach der Auslosung).
   *
   * @param active true = alle nehmen teil, false = keiner (danach die Anwesenden abhaken)
   */
  private def setAllParticipation(active: Boolean): Unit =
    Global.currentSelection.competition.filter(c => !isLocked(c) && Global.hasTourneyAccess(services.TourneyDB.tourney)).foreach { c =>
      c.pants1Stage.filter(bulkStatus).foreach { p =>
        p.active = active
        p.status = if (active) PantStatus.PLAY else PantStatus.REGI
      }
      services.TourneyDB.tourney.updateCompetition(c)
      render()
    }

  /**
   * Entfernt eine Meldung aus dem ausgewählten Wettbewerb. Bei Doppeln und Mannschaften wird vorher nachgefragt;
   * es wird nur das Doppel bzw. die Mannschaft gelöscht, die Spieler bleiben im Turnier.
   *
   * @param snoStr Startnummer der Meldung
   */
  private def removeParticipant(snoStr: String): Unit =
    val sno = SNO.fromString(snoStr)
    val pantOpt = Global.currentSelection.competition.flatMap(_.pants1Stage.find(_.id == sno))
    pantOpt match
      case Some(pant) if sno.isDouble || sno.isTeam =>
        val (question, title) =
          if (sno.isTeam) (gM("PlayerRegistration.delete_team_question", pant.name), gM("PlayerRegistration.delete_team_title"))
          else            (gM("PlayerRegistration.delete_double_question", pant.name), gM("PlayerRegistration.delete_double_title"))
        dialogs.DlgMsgbox.show(question, title, List(BoxButton.Yes, BoxButton.No)).map {
          case BoxButton.Yes => doRemoveParticipant(sno)
          case _             => ()
        }
      case _ => doRemoveParticipant(sno)

  /**
   * Entfernt die Meldung ohne Rückfrage; bei Mannschaften auch die Mannschaft samt Spielerzuordnung.
   *
   * @param sno Startnummer der Meldung
   */
  private def doRemoveParticipant(sno: SNO): Unit =
    Global.currentSelection.competition.filter(!isLocked(_)).foreach { c =>
      val snoStr = sno.toString
      val idx = c.pants1Stage.indexWhere(_.id == sno)
      if (idx != -1) {
        c.pants1Stage.remove(idx)
        // gemeldete Mannschaft: Mannschaft samt Spielerzuordnung entfernen
        if (sno.isTeam) c.teams.filterInPlace(_.id != sno.teamId)
        debug(s"Removed participant with SNO: $snoStr")
        services.TourneyDB.tourney.updateCompetition(c)
        services.Waitlist.promote(c) // freier Platz: Warteliste rückt nach
        render() // Refresh UI
      }
    }

  /**
   * Stellt den Verein sicher und sucht einen gleichen Spieler (Name, Verein, Jahrgang) im Turnier oder legt ihn neu an;
   * Wertung, FIDE-ID und Verband aus den Eingaben werden übernommen.
   *
   * @param res Eingaben aus [[dialogs.DlgAddSingle]]
   * @return Spieler oder Fehler
   */
  def findOrAddPlayer(res: dialogs.DlgAddSingleResult): Either[AppError, Player] =
    val tourney = services.TourneyDB.tourney
    val club = tourney.clubs.find(_.name == res.clubName).getOrElse {
      tourney.addClub(res.clubName, checkSimilarity = false, doSync = true).toOption.get
    }
    tourney.players.find(p =>
      p.firstName == res.firstName &&
      p.lastName == res.lastName &&
      p.clubId == club.id.toInt &&
      p.birthYear == res.year
    ) match {
      case Some(existingPlayer) =>
        val updatedPlayer = existingPlayer.copy(meta = res.applyMeta(existingPlayer.meta))
        tourney.updatePlayer(updatedPlayer)
        Right(updatedPlayer)
      case None =>
        tourney.addPlayer(
          firstName = res.firstName, 
          lastName = res.lastName, 
          clubId = club.id.toInt, 
          birthYear = res.year, 
          email = res.email,
          whatsApp = res.whatsApp,
          doSync = true
        ).map { player =>
          val updatedPlayer = player.copy(meta = res.applyMeta(player.meta))
          tourney.updatePlayer(updatedPlayer)
          updatedPlayer
        }
    }

  private def handleAddParticipant(): Unit =
    Global.currentSelection.competition.filter(!isLocked(_)).foreach { c =>
      val tourney = services.TourneyDB.tourney
      if (shared.format.TeamEncounter.isTeam(c.typ)) {
        // Mannschaft über den Dialog der Seite "Mannschaften" anlegen und melden
        TeamList.addTeam(c, () => render())
      } else if (c.typ == CompTyp.DOUBLE || c.typ == CompTyp.MIXED) {
        val registeredPlayerIds: Set[PlayerId] = c.pants1Stage.flatMap { pant =>
          if (pant.id.isDouble) {
            val (p1, p2) = pant.id.doubleId
            Seq(p1, p2)
          } else Seq.empty
        }.toSet

        val availablePlayers = tourney.players.toSeq.filterNot(p => registeredPlayerIds.contains(p.id))
        val clubs = tourney.clubs.toSeq
        val createPlayer = (res: dialogs.DlgAddSingleResult) =>
          findOrAddPlayer(res).map(pl => (pl, tourney.clubs.toSeq))
        dialogs.DlgAddDouble.show(availablePlayers, clubs, createPlayer).map {
          case Right(res) =>
            // Create Pant for double
            val doubleSno = SNO.double(res.player1.id, res.player2.id)
            val p = Pant(
              id = doubleSno,
              name = s"${res.player1.lastName} / ${res.player2.lastName}",
              club = if (res.player1.clubId == res.player2.clubId) {
                tourney.clubs.find(_.id.toInt == res.player1.clubId).map(_.name).getOrElse("")
              } else {
                val c1 = tourney.clubs.find(_.id.toInt == res.player1.clubId).map(_.name).getOrElse("")
                val c2 = tourney.clubs.find(_.id.toInt == res.player2.clubId).map(_.name).getOrElse("")
                s"$c1, $c2"
              },
              rating = (res.player1.meta.ttr.getOrElse(0) + res.player2.meta.ttr.getOrElse(0)) / 2,
              birthYear = "", // No combined birthyear for doubles
              active = res.enroll,
              status = if (res.enroll) PantStatus.PLAY else PantStatus.REGI
            )
            c.pants1Stage += p
            tourney.updateCompetition(c)
            render()
          case _ => debug("Add Double cancelled")
        }
      } else {
        val clubs = tourney.clubs.toSeq
        dialogs.DlgAddSingle.show(clubs).map {
          case Right(res) =>
            // 1./2. Verein sicherstellen, Spieler suchen oder neu anlegen
            val playerResult = findOrAddPlayer(res)
            val clubName = playerResult.toOption.flatMap(pl => tourney.clubs.find(_.id.toInt == pl.clubId)).map(_.name).getOrElse(res.clubName)

            playerResult match {
              case Right(updatedPlayer) =>
                // 3. Create Pant and add to competition
                val singleSno = SNO.single(updatedPlayer.id)
                if (c.pants1Stage.exists(_.id == singleSno)) {
                  dom.window.alert(gM("notice.alreadyRegistered"))
                } else {
                  val p = Pant(
                    id = singleSno,
                    name = updatedPlayer.displayName,
                    club = clubName,
                    rating = res.ttr.getOrElse(0),
                    birthYear = res.year.map(_.toString).getOrElse(""),
                    active = res.enroll,
                    status = if (res.enroll) PantStatus.PLAY else PantStatus.REGI
                  )
                  c.pants1Stage += p
                  tourney.updateCompetition(c)
                  render()
                }
                
              case Left(err) =>
                dialogs.DlgMsgbox.showError(err, gM("error.ctx.addPlayer"))
            }
          case _ => debug("Add Single cancelled")
        }
      }
    }

  /**
   * Bildet nach dem CSV-Import die Mannschaften: alle Zeilen mit gleichem Mannschaftsnamen gehören zu einer Mannschaft,
   * die Reihenfolge der Zeilen ergibt die Positionen (Stammspieler, dann Ersatz). Eine vorhandene Mannschaft gleichen
   * Namens wird ersetzt. Mannschaften mit zu vielen Spielern oder mit Spielern einer anderen Mannschaft des
   * Wettbewerbs werden nicht übernommen.
   *
   * @param comp Mannschaftswettbewerb
   * @param rows (Mannschaft, Mannschaftsverein, Spieler) in der Reihenfolge der Datei
   * @return Fehlertexte der nicht übernommenen Mannschaften
   */
  private def importTeams(comp: Competition, rows: Seq[(String, String, PlayerId)]): Seq[String] =
    shared.format.TeamEncounter.configFor(comp) match
      case None => Seq()
      case Some(cfg) =>
        val names = rows.map(_._1).distinctBy(_.toLowerCase)
        names.flatMap { name =>
          val group    = rows.filter(_._1.equalsIgnoreCase(name))
          val players  = group.map(_._3).distinct
          val clubName = group.map(_._2).find(_.nonEmpty).getOrElse("")
          val existing = comp.teams.find(_.name.equalsIgnoreCase(name))
          val inOther  = comp.teams.filterNot(t => existing.exists(_.id == t.id)).flatMap(_.players).toSet
          if (players.size > cfg.maxPlayers)
            Some(gM("PlayerRegistration.csv_team_too_many", name, players.size.toString, cfg.maxPlayers.toString))
          else if (players.exists(inOther.contains))
            Some(gM("PlayerRegistration.csv_team_in_other", name))
          else TeamList.saveTeam(comp, cfg, existing, name, clubName, players) match
            case Right(_)  => None
            case Left(err) => Some(s"${name}: ${gM(err.msgCode)}")
        }

  /**
   * Handles uploading a CSV file containing player data.
   * - For SINGLE competition: Players are added to tourney.players (if new) and added as inactive participants (PantStatus.REGI) to pants1Stage.
   * - For DOUBLE or MIXED competition: Players are added to tourney.players only (if new) and NOT added to pants1Stage.
   */
  private def doUploadCsv(): Unit = {
    val selection = Global.currentSelection
    val tourney   = services.TourneyDB.tourney
    selection.competition.foreach { c =>
      val isSingleComp = (c.typ == CompTyp.SINGLE)
      val fileInput = dom.document.createElement("input").asInstanceOf[dom.html.Input]
      fileInput.`type` = "file"
      fileInput.accept = ".csv"
      
      fileInput.addEventListener("change", (e: dom.Event) => {
        val files = fileInput.files
        if (files.length > 0) {
          val file = files(0)
          val reader = new dom.FileReader()
          reader.onload = (event: dom.Event) => {
            val csvText = reader.result.asInstanceOf[String]
            
            val lines = csvText.split("\n").map(_.trim).filter(_.nonEmpty).toSeq
            if (lines.length <= 1) {
              dom.window.alert(gM("notice.csvNoData"))
            } else {
              val header = lines.head
              val sep = if (header.contains(";")) ";" else ","
              val cols = header.split(sep).map(_.trim.toLowerCase)
              
              val idxVorname = if (cols.indexOf("vorname") >= 0) cols.indexOf("vorname") else cols.indexOf("first name")
              val idxNachname = if (cols.indexOf("nachname") >= 0) cols.indexOf("nachname") else cols.indexOf("last name")
              val idxVerein = if (cols.indexOf("verein") >= 0) cols.indexOf("verein") else cols.indexOf("club")
              val idxTtr = cols.indexWhere(Set("ttr", "dupr", "rating", SportText.ratingName.toLowerCase).contains)
              // Schach: DWZ und Elo getrennt, FIDE-ID, Verband, Titel, Geschlecht (nur über den Spaltennamen)
              val isChess = SportText.isChess
              def chessIdx(names: String*): Int = if (isChess) cols.indexWhere(names.toSet.contains) else -1
              val dwzIdx   = chessIdx("dwz")
              val eloIdx   = chessIdx("elo", "fide-elo", "fide elo")
              val fideIdx  = chessIdx("fide-id", "fideid", "fide id", "fide-nr", "fide nr")
              val fedIdx   = chessIdx("föderation", "foederation", "verband", "fed", "federation")
              val titleIdx = chessIdx("titel", "title", "fide-titel")
              val sexIdx   = chessIdx("geschlecht", "sex", "gender")
              val chessCols = Set(dwzIdx, eloIdx, fideIdx, fedIdx, titleIdx, sexIdx).filter(_ >= 0)

              val vIdx = if (idxVorname >= 0) idxVorname else 0
              val nIdx = if (idxNachname >= 0) idxNachname else 1
              val cIdx = if (idxVerein >= 0) idxVerein else 2
              // ohne erkannten Spaltennamen die 4. Spalte – außer sie ist eine erkannte Schachspalte (z. B. FIDE-ID)
              val tIdx = if (idxTtr >= 0) idxTtr else if (chessCols.contains(3)) -1 else 3
              // optionale Spalten nur über den Spaltennamen
              val yIdx = cols.indexWhere(Set("jahrgang", "geburtsjahr", "birth year", "year of birth").contains)
              val eIdx = cols.indexWhere(Set("email", "e-mail").contains)
              val wIdx = cols.indexWhere(Set("whatsapp", "whats app").contains)
              val mIdx  = cols.indexWhere(Set("mannschaft", "team").contains)
              val mcIdx = cols.indexWhere(Set("mannschaftsverein", "team club").contains)
              val curYear = new scala.scalajs.js.Date().getFullYear().toInt

              case class CsvPlayer(firstName: String, lastName: String, clubName: String, ttr: Option[Int],
                                   birthYear: Option[Int], email: Option[String], whatsApp: Option[String],
                                   team: String, teamClub: String,
                                   elo: Option[Int] = None, fideId: Option[String] = None, fed: Option[String] = None,
                                   title: Option[String] = None, sex: Option[Sex] = None) {
                /** Übernimmt die angegebenen Schachangaben in die Metadaten (fehlende Angaben lassen den alten Wert). */
                def chessMeta(m: PlayerMeta): PlayerMeta =
                  m.copy(elo = elo.orElse(m.elo), fideId = fideId.orElse(m.fideId), nationality = fed.orElse(m.nationality),
                         title = title.orElse(m.title))
              }
              
              val csvPlayers = lines.tail.flatMap { line =>
                val parts = line.split(sep).map(_.trim)
                if (parts.length > math.max(vIdx, math.max(nIdx, cIdx))) {
                  val fn = parts(vIdx)
                  val ln = parts(nIdx)
                  val cn = parts(cIdx)
                  // ohne Spielstärke der Sportart (Badminton) keine Spalte dafür
                  def opt(i: Int): Option[String] = if (i >= 0 && parts.length > i && parts(i).nonEmpty) Some(parts(i)) else None
                  val ratingCol = if (SportText.ratingShown) opt(tIdx).flatMap(SportText.parseRating) else None
                  // Schach: Spielstärke = Spalte Elo/DWZ, sonst DWZ, sonst Elo; die Elo bleibt zusätzlich für den TRF
                  val elo = opt(eloIdx).flatMap(SportText.parseRating)
                  val ttrVal = ratingCol.orElse(opt(dwzIdx).flatMap(SportText.parseRating)).orElse(elo)
                  val year  = opt(yIdx).flatMap(_.toIntOption).filter(y => y >= 1900 && y <= curYear)
                  val email = opt(eIdx).filter(_.contains("@"))
                  val wa    = opt(wIdx)

                  if (fn.nonEmpty && ln.nonEmpty && cn.nonEmpty) {
                    Some(CsvPlayer(fn, ln, cn, ttrVal, year, email, wa, opt(mIdx).getOrElse(""), opt(mcIdx).getOrElse(""),
                                   elo, opt(fideIdx).flatMap(ChessPlayerFields.fideId), opt(fedIdx).flatMap(ChessPlayerFields.federation),
                                   opt(titleIdx).flatMap(ChessPlayerFields.title), opt(sexIdx).flatMap(ChessPlayerFields.sex)))
                  } else None
                } else None
              }
              
              // importierte Spieler mit ihrer Mannschaft (für die Mannschaftsbildung am Ende)
              val imported = scala.collection.mutable.ArrayBuffer[(CsvPlayer, PlayerId)]()

              def importNext(index: Int): Future[Unit] = {
                if (index >= csvPlayers.length) {
                  val errors =
                    if (mIdx >= 0 && shared.format.TeamEncounter.isTeam(c.typ))
                      importTeams(c, imported.toSeq.collect { case (cp, id) if cp.team.nonEmpty => (cp.team, cp.teamClub, id) })
                    else Seq()
                  render()
                  if (errors.nonEmpty) DlgMsgbox.show(errors.mkString("\n"), gM("PlayerRegistration.csv_team_errors_title"), List(BoxButton.Ok))
                  Future.successful(())
                } else {
                  val p = csvPlayers(index)
                  val existingPlayerOpt = tourney.players.find(tp =>
                    tp.firstName.trim.equalsIgnoreCase(p.firstName) && tp.lastName.trim.equalsIgnoreCase(p.lastName)
                  )
                  
                  val playerRes: Either[AppError, Player] = existingPlayerOpt match {
                    case Some(player) =>
                      val updatedPlayer = player.copy(
                        birthYear = p.birthYear.orElse(player.birthYear),
                        email     = p.email.orElse(player.email),
                        whatsApp  = p.whatsApp.orElse(player.whatsApp),
                        sex       = p.sex.getOrElse(player.sex),
                        meta = p.chessMeta(player.meta.copy(ttr = p.ttr.orElse(player.meta.ttr)))
                      )
                      tourney.updatePlayer(updatedPlayer)
                      Right(updatedPlayer)
                    case None =>
                      val club = tourney.clubs.find(_.name.equalsIgnoreCase(p.clubName)).getOrElse {
                        tourney.addClub(p.clubName, checkSimilarity = false, doSync = true).toOption.get
                      }
                      tourney.addPlayer(
                        firstName = p.firstName,
                        lastName = p.lastName,
                        clubId = club.id.toInt,
                        birthYear = p.birthYear,
                        email = p.email,
                        whatsApp = p.whatsApp,
                        doSync = true
                      ).map { player =>
                        val updatedPlayer = player.copy(
                          sex  = p.sex.getOrElse(player.sex),
                          meta = p.chessMeta(player.meta.copy(ttr = p.ttr))
                        )
                        tourney.updatePlayer(updatedPlayer)
                        updatedPlayer
                      }
                  }

                  playerRes match {
                    case Right(importedPlayer) =>
                      imported += ((p, importedPlayer.id))
                      // For SINGLE competition, add to pants1Stage as inactive (PantStatus.REGI)
                      if (isSingleComp) {
                        val singleSno = SNO.single(importedPlayer.id)
                        val club = tourney.clubs.find(_.id.toInt == importedPlayer.clubId)
                        if (!c.pants1Stage.exists(_.id == singleSno)) {
                          val pant = Pant(
                            id = singleSno,
                            name = importedPlayer.displayName,
                            club = club.map(_.name).getOrElse(""),
                            rating = p.ttr.orElse(importedPlayer.meta.ttr).getOrElse(0),
                            birthYear = importedPlayer.birthYear.map(_.toString).getOrElse(""),
                            active = false,
                            status = PantStatus.REGI
                          )
                          c.pants1Stage += pant
                          tourney.updateCompetition(c)
                        }
                      }
                    case Left(err) =>
                      Logging.error(s"Failed to add player from CSV: ${err.msgCode}")
                  }

                  importNext(index + 1)
                }
              }
              
              importNext(0)
            }
          }
          reader.readAsText(file)
        }
      })
      
      fileInput.click()
    }
  }
