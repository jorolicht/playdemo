package shared.model

import shared.basic.Pickle.*
import shared.basic.*
import scala.util.control.NonFatal
import scala.collection.mutable.ArrayBuffer
import shared.format.*

/**
 * Represents a tournament with all its related data.
 */
case class Tourney(
  var wpId:         Int,             // Wordpress Page Id, 0 for new entries
  var name:         String,          // Tournament name
  var organizer:    String,          // Organizer name (club or registered program user)
  var startDate:    Int,             // Format: yyyymmdd
  var endDate:      Int,
  var ident:        String,          // clickTT id
  var category:     CompCategory,
  var contact:      Option[Contact] = None,
  var address:      Option[Address] = None,
  var version:      Int = 0,
  var slug:         String = "",
  val clubs:        ArrayBuffer[Club] = ArrayBuffer(),
  val players:      ArrayBuffer[Player] = ArrayBuffer(),
  val competitions: ArrayBuffer[Competition] = ArrayBuffer.fill(64)(null),
  val stages:       ArrayBuffer[Stage] = ArrayBuffer.fill(128)(null),
  var certTemplate: String = "",
  var clicktt:      String = ""
):

  // --- Buffers for tracking changes ---
  val dirtyClubs: ArrayBuffer[Club] = ArrayBuffer()
  val dirtyPlayer: ArrayBuffer[Player] = ArrayBuffer()
  val dirtyCompetition: ArrayBuffer[Competition] = ArrayBuffer()
  val dirtyStage: ArrayBuffer[Stage] = ArrayBuffer()

  private def addDirtyClub(c: Club): Unit =
    val idx = dirtyClubs.indexWhere(_.id == c.id)
    if (idx == -1) dirtyClubs += c else dirtyClubs.update(idx, c)

  private def addDirtyPlayer(p: Player): Unit =
    val idx = dirtyPlayer.indexWhere(_.id == p.id)
    if (idx == -1) dirtyPlayer += p else dirtyPlayer.update(idx, p)

  private def addDirtyCompetition(c: Competition): Unit =
    val idx = dirtyCompetition.indexWhere(_.id == c.id)
    if (idx == -1) dirtyCompetition += c else dirtyCompetition.update(idx, c)

  private def addDirtyStage(s: Stage): Unit =
    val idx = dirtyStage.indexWhere(_.id == s.id)
    if (idx == -1) dirtyStage += s else dirtyStage.update(idx, s)

  // --- Callbacks for client-side synchronization ---
  private var onSyncClubs: Option[Seq[Club] => Unit] = None
  def setSyncHandler(handler: Seq[Club] => Unit): Unit = onSyncClubs = Some(handler)

  private var onSyncPlayers: Option[Seq[Player] => Unit] = None
  def setPlayerSyncHandler(handler: Seq[Player] => Unit): Unit = onSyncPlayers = Some(handler)

  private var onSyncCompetitions: Option[Seq[Competition] => Unit] = None
  def setCompSyncHandler(handler: Seq[Competition] => Unit): Unit = onSyncCompetitions = Some(handler)

  private var onSyncStages: Option[Seq[Stage] => Unit] = None
  def setStageSyncHandler(handler: Seq[Stage] => Unit): Unit = onSyncStages = Some(handler)

  // --- Helpers ---
  def nextClubId(): ClubId = ClubId(clubs.length + 1)
  def nextPlayerId(): PlayerId = PlayerId(players.length + 1)

  // ===========================================================================
  // Competition Management
  // ===========================================================================

  /**
   * Adds a new competition to the tournament.
   * Validates that the competition date is within the tournament period and that no active
   * competition with the same name already exists in this tournament.
   *
   * @param name The competition name.
   * @param typ The competition type (SINGLE, DOUBLE, etc.).
   * @param category The competition category.
   * @param startDate The competition start date and time.
   * @param lowLevel Optional lower rating limit.
   * @param upperLevel Optional upper rating limit.
   * @param doSync Whether to trigger sync handler.
   * @return Either an AppError or the newly created Competition.
   */
  def addCompetition(
    name: String, 
    typ: CompTyp, 
    category: CompCategory, 
    startDate: String, 
    lowLevel: Option[Int] = None, 
    upperLevel: Option[Int] = None, 
    doSync: Boolean = true
  ): Either[AppError, Competition] =
    val compDateInt = startDate.take(10).replace("-", "").take(8).toIntOption.getOrElse(0)
    if (this.startDate > 0 && this.endDate > 0 && compDateInt > 0 && (compDateInt < this.startDate || compDateInt > this.endDate)) {
      Left(AppError("competition.date.outside.tourney"))
    } else if (competitions.exists(c => c != null && !c.deleted && c.name.trim.equalsIgnoreCase(name.trim))) {
      Left(AppError("error.competition_already_exists"))
    } else {
      val firstNull = competitions.indexOf(null)
      val index = if (firstNull != -1) firstNull else competitions.indexWhere(c => c != null && c.deleted)
      
      if (index != -1) {
      val c = Competition(
        id = CompId(index + 1), 
        name = name, 
        typ = typ, 
        category = category, 
        startDate = startDate, 
        status = CompStatus.CFG,
        startStage = None,
        activ = true,
        webRegister = false,
        lowLevel = lowLevel,
        upperLevel = upperLevel,
        cttInfo = None,
        pants1Stage = ArrayBuffer(),
        deleted = false,
        version = 1,
        scoring = shared.sport.Sports.latestKey(category.sportId)  // neueste Version des Wertungssystems der Sportart
      )
      competitions(index) = c
      addDirtyCompetition(c)
      if (doSync) triggerCompSync()
      Right(c)
    } else {
      Left(AppError("max.competitions.reached"))
    }
  }

  /**
   * Checks if player registration modifications are locked for the given competition.
   * Registration is locked if the competition status is FIN or its start stage is no longer in CFG status.
   *
   * @param comp The competition to check.
   * @return True if registration changes should be disabled.
   */
  def isRegLocked(comp: Competition): Boolean =
    comp.status == CompStatus.FIN || {
      comp.startStage.flatMap { sid =>
        val sIdx = sid.value - 1
        if (sIdx >= 0 && sIdx < 128 && stages(sIdx) != null) Some(stages(sIdx)) else None
      }.exists(_.status != StageStatus.CFG)
    }

  /**
   * Updates an existing competition.
   * Validates that no other active competition with the same name already exists in this tournament.
   *
   * @param comp The competition with updated fields.
   * @param doSync Whether to trigger sync handler.
   * @return Either an AppError or the updated Competition.
   */
  def updateCompetition(comp: Competition, doSync: Boolean = true): Either[AppError, Competition] =
    val i = comp.id.value - 1
    if (i < 0 || i >= 64 || competitions(i) == null) {
      Left(AppError("competition.notFound"))
    } else if (competitions.exists(c => c != null && !c.deleted && c.id != comp.id && c.name.trim.equalsIgnoreCase(comp.name.trim))) {
      Left(AppError("error.competition_already_exists"))
    } else {
      val originalComp = competitions(i)
      if (originalComp.status == CompStatus.FIN && comp.status == CompStatus.FIN) {
        Left(AppError("competition.finalized"))
      } else {
        val activeStages = stages.filter(s => s != null && s.coId == comp.id && !s.deleted)
        val finalComp = if (activeStages.isEmpty) {
          comp.copy(status = CompStatus.CFG, startStage = None)
        } else {
          comp
        }
        val updatedComp = finalComp.copy(version = finalComp.version + 1)
        competitions(i) = updatedComp
        addDirtyCompetition(updatedComp)
        if (doSync) triggerCompSync()
        Right(updatedComp)
      }
    }

  /** Performs a soft delete on a competition. */
  def deleteCompetition(id: CompId, doSync: Boolean = true): Either[AppError, Unit] =
    val i = id.value - 1
    if (i < 0 || i >= 64 || competitions(i) == null) {
      Left(AppError("competition.notFound"))
    } else {
      val oldComp = competitions(i)
      if (oldComp.status == CompStatus.FIN) {
        Left(AppError("competition.finalized"))
      } else {
        val c = oldComp.copy(deleted = true, version = oldComp.version + 1)
        competitions(i) = c
        addDirtyCompetition(c)
        if (doSync) triggerCompSync()
        Right(())
      }
    }

  /** Bulk synchronizes competitions from external data (e.g., ClickTT). */
  def syncCompetitions(newComps: Seq[Competition] = Nil): Unit = 
    if (newComps.nonEmpty) {
      newComps.foreach { c =>
        val i = c.id.value - 1
        if (i >= 0 && i < 64) {
           competitions(i) = c
           addDirtyCompetition(c)
        }
      }
    }
    triggerCompSync()

  /** Internal trigger for client-side competition synchronization. */
  private def triggerCompSync(): Unit = 
    if (dirtyCompetition.nonEmpty) {
      val dirty = dirtyCompetition.toSeq
      dirtyCompetition.clear()
      onSyncCompetitions.foreach(_(dirty))
    }

  // ===========================================================================
  // Stage Management
  // ===========================================================================

  /** Adds a new stage to a competition, optionally linking to a predecessor. */
  def addStage(coId: CompId, prefId: Option[StageId], name: String, stageConfig: StageConfig, size: Int, noPlayers: Int, doSync: Boolean = true): Either[AppError, Stage] =
    while (stages.length < 128) stages += null
    while (competitions.length < 64) competitions += null
    val cIdx = coId.value - 1
    val compOpt = if (cIdx >= 0 && cIdx < 64 && competitions(cIdx) != null && competitions(cIdx).id == coId) Some(competitions(cIdx)) else competitions.find(c => c != null && c.id == coId)
    val compIsFin = compOpt.exists(_.status == CompStatus.FIN)
    if (compIsFin) {
      Left(AppError("competition.finalized"))
    } else if (stages.exists(s => s != null && s.coId == coId && !s.deleted && s.name.equalsIgnoreCase(name))) {
      Left(AppError("stage.duplicateName"))
    } else {
      val firstNull = stages.indexOf(null)
      val index = if (firstNull != -1) firstNull else stages.indexWhere(r => r != null && r.deleted)

      if (index != -1) {
        val id = StageId(index + 1)
        val r = Stage(
          id = id, 
          coId = coId, 
          name = name, 
          stageConfig = stageConfig, 
          status = StageStatus.CFG, 
          demo = false, 
          size = size, 
          noPlayers = noPlayers, 
          data = stageConfig.format match {
            case StageFormat.GR => StageData.GroupsStage(ArrayBuffer.empty)
            case StageFormat.KO => StageData.KnockoutStage(KoStage(id.value, name, coId.value.toLong, 0, 0))
            case StageFormat.SW => StageData.SwissStage(SwissSys(id.value.toLong, name, coId.value, 0))
            case StageFormat.RR => StageData.RoundRobinStage(Group(1, 0, 1, name, 0))
            case _              => StageData.GroupsStage(ArrayBuffer.empty)
          },
          noWinSets = 0,
          prefId = prefId, 
          nextIds = List(), 
          quali = QualifyTyp.ALL,
          deleted = false,
          version = 1
        )
        stages(index) = r
        addDirtyStage(r)

        // Update predecessor
        prefId.foreach { pid =>
          val pIdx = if (pid.value > 0 && pid.value <= 128 && stages(pid.value - 1) != null && stages(pid.value - 1).id == pid) pid.value - 1 else stages.indexWhere(s => s != null && s.id == pid)
          if (pIdx >= 0 && pIdx < 128 && stages(pIdx) != null) {
            val pref = stages(pIdx)
            val updatedPref = pref.copy(nextIds = pref.nextIds :+ id, version = pref.version + 1)
            stages(pIdx) = updatedPref
            addDirtyStage(updatedPref)
          }
        }

        // Update Competition if no predecessor (sets as startStage)
        if (prefId.isEmpty) {
          compOpt.foreach { comp =>
            val compCIdx = if (cIdx >= 0 && cIdx < 64 && competitions(cIdx) != null && competitions(cIdx).id == coId) cIdx else competitions.indexOf(comp)
            if (comp.startStage.isEmpty && compCIdx >= 0 && compCIdx < 64) {
              val updatedComp = comp.copy(startStage = Some(id), status = CompStatus.RUN, version = comp.version + 1)
              competitions(compCIdx) = updatedComp
              addDirtyCompetition(updatedComp)
              if (doSync) triggerCompSync()
            }
          }
        }

        if (doSync) triggerStageSync()
        Right(r)
      } else {
        Left(AppError("max.stages.reached"))
      }
    }

  /** Deletes a stage and its successors recursively (soft delete). */
  def deleteStage(id: StageId, doSync: Boolean = true): Either[AppError, Unit] =
    while (stages.length < 128) stages += null
    while (competitions.length < 64) competitions += null

    val targetIdx =
      if (id.value > 0 && id.value <= 128 && stages(id.value - 1) != null && stages(id.value - 1).id == id) {
        id.value - 1
      } else {
        stages.indexWhere(s => s != null && s.id == id)
      }

    if (targetIdx < 0 || targetIdx >= 128 || stages(targetIdx) == null) {
      Left(AppError("stage.notFound"))
    } else {
      val r = stages(targetIdx)
      val cIdx = r.coId.value - 1
      val compOpt = if (cIdx >= 0 && cIdx < 64 && competitions(cIdx) != null && competitions(cIdx).id == r.coId) Some(competitions(cIdx)) else competitions.find(c => c != null && c.id == r.coId)
      val compIsFin = compOpt.exists(_.status == CompStatus.FIN)
      if (compIsFin) {
        Left(AppError("competition.finalized"))
      } else {
        // Delete successors recursively
        r.nextIds.foreach(nid => deleteStage(nid, doSync = false))

        // Soft delete current stage
        val updatedR = r.copy(deleted = true, version = r.version + 1)
        stages(targetIdx) = updatedR
        addDirtyStage(updatedR)

        // Gekoppelte Partner-Stage (z. B. Rückrunde) mit löschen
        r.link.foreach { l =>
          if (stages.exists(s => s != null && s.id == l.partner && !s.deleted)) deleteStage(l.partner, doSync = false)
        }

        // Remove from predecessor's nextIds
        r.prefId.foreach { pid =>
          val pIdx = if (pid.value > 0 && pid.value <= 128 && stages(pid.value - 1) != null && stages(pid.value - 1).id == pid) pid.value - 1 else stages.indexWhere(s => s != null && s.id == pid)
          if (pIdx >= 0 && pIdx < 128 && stages(pIdx) != null) {
            val pref = stages(pIdx)
            val updatedPref = pref.copy(nextIds = pref.nextIds.filterNot(_ == id), version = pref.version + 1)
            stages(pIdx) = updatedPref
            addDirtyStage(updatedPref)
          }
        }

        // Update Competition if it was startStage or if no active stages remain
        val compCIdx = if (cIdx >= 0 && cIdx < 64 && competitions(cIdx) != null && competitions(cIdx).id == r.coId) cIdx else competitions.indexWhere(c => c != null && c.id == r.coId)
        if (compCIdx >= 0 && compCIdx < 64 && competitions(compCIdx) != null) {
          val comp = competitions(compCIdx)
          val activeStages = stages.filter(s => s != null && s.coId == r.coId && !s.deleted)
          if (activeStages.isEmpty || comp.startStage.contains(id)) {
            val updatedComp = comp.copy(startStage = None, status = CompStatus.CFG, version = comp.version + 1)
            competitions(compCIdx) = updatedComp
            addDirtyCompetition(updatedComp)
            if (doSync) triggerCompSync()
          }
        }

        if (doSync) triggerStageSync()
        Right(())
      }
    }

  /** Updates an existing stage. */
  def updateStage(stage: Stage, doSync: Boolean = true): Either[AppError, Stage] =
    while (stages.length < 128) stages += null
    while (competitions.length < 64) competitions += null

    val targetIdx =
      if (stage.id.value > 0 && stage.id.value <= 128 && stages(stage.id.value - 1) != null && stages(stage.id.value - 1).id == stage.id) {
        stage.id.value - 1
      } else {
        val found = stages.indexWhere(s => s != null && s.id == stage.id)
        if (found != -1) found
        else if (stage.id.value > 0 && stage.id.value <= 128) stage.id.value - 1
        else stages.indexOf(null)
      }

    if (targetIdx < 0 || targetIdx >= 128) {
      Left(AppError("stage.notFound"))
    } else {
      val cIdx = stage.coId.value - 1
      val compOpt = if (cIdx >= 0 && cIdx < 64 && competitions(cIdx) != null && competitions(cIdx).id == stage.coId) Some(competitions(cIdx)) else competitions.find(c => c != null && c.id == stage.coId)
      val compIsFin = compOpt.exists(_.status == CompStatus.FIN)
      if (compIsFin) {
        Left(AppError("competition.finalized"))
      } else {
        val finalId = if (stage.id.value > 0) stage.id else StageId(targetIdx + 1)
        val updatedR = stage.copy(id = finalId, version = stage.version + 1)
        stages(targetIdx) = updatedR
        addDirtyStage(updatedR)
        syncPartner(updatedR)
        if (doSync) triggerStageSync()
        Right(updatedR)
      }
    }

  /**
   * Gibt die Rückrunde einer Doppelten Runde zum Spielen frei (AUS → EIN), sobald die Hinrunde beendet ist.
   *
   * @param stage gerade gespeicherte Stage
   */
  private def releasePartner(stage: Stage): Unit =
    if (stage.isPrimary && stage.status == StageStatus.FIN) {
      stage.link.foreach { l =>
        val pIdx = stages.indexWhere(s => s != null && s.id == l.partner && !s.deleted)
        if (pIdx >= 0 && stages(pIdx).status == StageStatus.AUS) {
          val p = stages(pIdx)
          val released = p.copy(status = StageStatus.EIN, version = p.version + 1)
          stages(pIdx) = released
          addDirtyStage(released)
        }
      }
    }

  /**
   * Hält gekoppelte Stages nach dem Speichern einer Stage konsistent: Doppelte Runde → Rückrunde freigeben,
   * Doppeltes K.-o. → Verlierer der Gewinnerrunde und Sieger der Verliererrunde weitergeben.
   *
   * @param stage gerade gespeicherte Stage
   */
  private def syncPartner(stage: Stage): Unit =
    stage.link.foreach { l =>
      l.kind match
        case LinkKind.DRR => releasePartner(stage)
        case LinkKind.DE  =>
          val pIdx = stages.indexWhere(s => s != null && s.id == l.partner && !s.deleted)
          if (pIdx >= 0) {
            val other = stages(pIdx)
            val (wb, lb) = if (stage.isPrimary) (stage, other) else (other, stage)
            // die gespeicherte LB teilt sich die Matches mit `lb`; bei gespeicherter WB die LB neu ablegen
            if (DoubleElimination.propagate(wb, lb) && stage.isPrimary) {
              val upd = lb.copy(version = lb.version + 1)
              stages(pIdx) = upd
              addDirtyStage(upd)
            }
          }
    }

  /** Liefert die gekoppelte Partner-Stage einer Stage (nicht gelöscht). */
  def partnerOf(stage: Stage): Option[Stage] =
    stage.link.flatMap(l => stages.find(s => s != null && s.id == l.partner && !s.deleted))

  /**
   * Legt zur ausgelosten und gestarteten ersten Stage eines Verbunds die gekoppelte Partner-Stage an.
   *
   * - Doppelte Runde: Rückrunde mit gleichen Teilnehmern in gleicher Reihenfolge, gleichen Paarungen mit
   *   vertauschtem Heim/Gast, Spielnummern wieder ab 1. Status AUS, bis die Hinrunde beendet ist.
   * - Doppeltes K.-o.: Verliererrunde mit Finale (ggf. Rückspiel), Status EIN wie die Gewinnerrunde; Freilose
   *   der ersten Runde werden sofort durchgereicht.
   *
   * @param primary     erste Stage (Matches bereits initialisiert)
   * @param kind        Art der Kopplung
   * @param primaryName neuer Name der ersten Stage
   * @param partnerName Name der Partner-Stage
   * @param doSync      Synchronisation auslösen
   * @return (erste Stage, Partner-Stage) wie gespeichert
   */
  def addLinkedStage(primary: Stage, kind: LinkKind, primaryName: String, partnerName: String, doSync: Boolean = true): Either[AppError, (Stage, Stage)] =
    val cfg = kind match
      case LinkKind.DRR => StageConfig.DRR2
      case LinkKind.DE  => StageConfig.DEL
    addStage(primary.coId, None, partnerName, cfg, primary.size, primary.noPlayers, doSync = false).flatMap { p =>
      p.noWinSets  = primary.noWinSets
      p.encVariant = primary.encVariant
      p.encSystem  = primary.encSystem
      p.demo       = primary.demo
      p.finalReset = primary.finalReset
      kind match
        case LinkKind.DRR =>
          p.data = primary.data match
            case StageData.RoundRobinStage(g) => StageData.RoundRobinStage(RoundRobin.returnGroup(g))
            case other                        => other
          p.matches ++= RoundRobin.mirrorMatches(primary.matches.toSeq, p.id)
          p.status = StageStatus.AUS
        case LinkKind.DE =>
          p.data = StageData.KnockoutStage(KoStage(p.id.value, partnerName, p.coId.value.toLong, primary.noWinSets, size = DoubleElimination.wbSize(primary)))
          p.matches ++= DoubleElimination.initLbMatches(p.id, primary, primary.finalReset)
          p.status = StageStatus.EIN
      p.link       = Some(StageLink(kind, primary = false, partner = primary.id))
      primary.name = primaryName
      primary.link = Some(StageLink(kind, primary = true, partner = p.id))
      val res = for
        first  <- updateStage(primary, doSync = false)
        second <- updateStage(p, doSync = false)
      yield (first, second)
      if (doSync) triggerStageSync()
      res
    }

  /**
   * Löst die Kopplung einer Hinrunde: Die Rückrunde wird gelöscht, die Hinrunde ist wieder eine einfache Stage.
   * Aufruf beim Zurücksetzen der Auslosung oder Konfiguration der Hinrunde.
   *
   * @param primary Hinrunde
   * @param name    Name der Hinrunde nach dem Lösen
   */
  def unlinkStage(primary: Stage, name: String): Unit =
    primary.link.foreach { l =>
      primary.link = None
      primary.name = name
      // Kopplung der Rückrunde vorher lösen, sonst löscht deleteStage die Hinrunde mit
      stages.find(s => s != null && s.id == l.partner && !s.deleted).foreach { p =>
        p.link = None
        deleteStage(p.id, doSync = false)
      }
    }

  /** Bulk synchronizes stages from external data. */
  def syncStages(newStages: Seq[Stage] = Nil): Unit = 
    while (stages.length < 128) stages += null
    if (newStages.nonEmpty) {
      newStages.foreach { r =>
        val targetIdx = if (r.id.value > 0 && r.id.value <= 128) r.id.value - 1 else stages.indexOf(null)
        if (targetIdx >= 0 && targetIdx < 128) {
           stages(targetIdx) = r
           addDirtyStage(r)
        }
      }
    }
    triggerStageSync()

  /** Internal trigger for client-side stage synchronization. */
  private def triggerStageSync(): Unit = 
    if (dirtyStage.nonEmpty) {
      val dirty = dirtyStage.toSeq
      dirtyStage.clear()
      onSyncStages.foreach(_(dirty))
    }

  // ===========================================================================
  // Player Management
  // ===========================================================================

  /** Internal helper to add or update a Player object in the buffer. */
  private def addPlayerObj(p: Player, doSync: Boolean = true): Unit = 
    players.find(_.id == p.id) match
      case Some(existing) => 
        val idx = players.indexOf(existing)
        players.update(idx, p)
        if (!dirtyPlayer.exists(_.id == p.id)) dirtyPlayer += p
        if (doSync) triggerPlayerSync()
      case None =>
        players += p
        if (!dirtyPlayer.exists(_.id == p.id)) dirtyPlayer += p
        if (doSync) triggerPlayerSync()

  /** Adds a new player with duplicate check. */
  def addPlayer(
    firstName: String, 
    lastName: String, 
    clubId: Int, 
    birthYear: Option[Int] = None,
    email: Option[String] = None,
    whatsApp: Option[String] = None,
    doSync: Boolean = true
  ): Either[AppError, Player] =
    val exists = players.exists(p =>
      p.firstName == firstName &&
      p.lastName == lastName &&
      p.clubId == clubId &&
      p.birthYear == birthYear
    )
    if (exists) {
      Left(AppError("player.already.exists", s"$firstName $lastName already exists"))
    } else {
      val player = Player(
        id = nextPlayerId(),
        firstName = firstName,
        lastName = lastName,
        clubId = clubId,
        birthYear = birthYear,
        email = email,
        whatsApp = whatsApp,
        active = true
      )
      addPlayerObj(player, doSync)
      Right(player)
    }

  /** Updates an existing player. */
  def updatePlayer(p: Player, doSync: Boolean = true): Either[AppError, Player] =
    players.find(_.id == p.id) match
      case Some(_) => 
        addPlayerObj(p, doSync)

        // Propagate changes to all competitions and stages
        val clubName = clubs.find(_.id.toInt == p.clubId).map(_.name).getOrElse("")

        // 1. Update competition participants (pants1Stage)
        competitions.filter(_ != null).foreach { comp =>
          var compChanged = false
          for (j <- 0 until comp.pants1Stage.length) {
            val pant = comp.pants1Stage(j)
            if (pant.id.isSingle && pant.id.singleId == p.id) {
              val updatedPant = pant.copy(
                name = p.displayName,
                club = clubName,
                rating = p.meta.ttr.getOrElse(0),
                birthYear = p.birthYear.map(_.toString).getOrElse("")
              )
              comp.pants1Stage.update(j, updatedPant)
              compChanged = true
            } else if (pant.id.isDouble) {
              val (p1, p2) = pant.id.doubleId
              if (p1 == p.id || p2 == p.id) {
                val p1Opt = players.find(_.id == p1)
                val p2Opt = players.find(_.id == p2)
                for {
                  pl1 <- p1Opt
                  pl2 <- p2Opt
                } {
                  val c1 = clubs.find(_.id.toInt == pl1.clubId).map(_.name).getOrElse("")
                  val c2 = clubs.find(_.id.toInt == pl2.clubId).map(_.name).getOrElse("")
                  val dClub = if (pl1.clubId == pl2.clubId) c1 else s"$c1, $c2"
                  val dRating = (pl1.meta.ttr.getOrElse(0) + pl2.meta.ttr.getOrElse(0)) / 2
                  val dName = s"${pl1.lastName} / ${pl2.lastName}"
                  
                  val updatedPant = pant.copy(
                    name = dName,
                    club = dClub,
                    rating = dRating
                  )
                  comp.pants1Stage.update(j, updatedPant)
                  compChanged = true
                }
              }
            }
          }
          if (compChanged) {
            updateCompetition(comp, doSync)
          }
        }

        // 2. Update stages candidates and stage format data
        stages.filter(_ != null).foreach { stage =>
          var stageChanged = false

          // 2a. Update candidates
          for (idx <- 0 until stage.candidates.length) {
            val (pant, active) = stage.candidates(idx)
            if (pant.id.isSingle && pant.id.singleId == p.id) {
              val updatedPant = pant.copy(
                name = p.displayName,
                club = clubName,
                rating = p.meta.ttr.getOrElse(0),
                birthYear = p.birthYear.map(_.toString).getOrElse("")
              )
              stage.candidates.update(idx, (updatedPant, active))
              stageChanged = true
            } else if (pant.id.isDouble) {
              val (p1, p2) = pant.id.doubleId
              if (p1 == p.id || p2 == p.id) {
                val p1Opt = players.find(_.id == p1)
                val p2Opt = players.find(_.id == p2)
                for {
                  pl1 <- p1Opt
                  pl2 <- p2Opt
                } {
                  val c1 = clubs.find(_.id.toInt == pl1.clubId).map(_.name).getOrElse("")
                  val c2 = clubs.find(_.id.toInt == pl2.clubId).map(_.name).getOrElse("")
                  val dClub = if (pl1.clubId == pl2.clubId) c1 else s"$c1, $c2"
                  val dRating = (pl1.meta.ttr.getOrElse(0) + pl2.meta.ttr.getOrElse(0)) / 2
                  val dName = s"${pl1.lastName} / ${pl2.lastName}"
                  
                  val updatedPant = pant.copy(
                    name = dName,
                    club = dClub,
                    rating = dRating
                  )
                  stage.candidates.update(idx, (updatedPant, active))
                  stageChanged = true
                }
              }
            }
          }

          // 2b. Update stage format data
          stage.data match {
            case StageData.GroupsStage(groups) =>
              groups.foreach { group =>
                for (idx <- 0 until group.pants.length) {
                  val pant = group.pants(idx)
                  if (pant != null) {
                    if (pant.id.isSingle && pant.id.singleId == p.id) {
                      val updatedPant = pant.copy(
                        name = p.displayName,
                        club = clubName,
                        rating = p.meta.ttr.getOrElse(0),
                        birthYear = p.birthYear.map(_.toString).getOrElse("")
                      )
                      group.pants(idx) = updatedPant
                      stageChanged = true
                    } else if (pant.id.isDouble) {
                      val (p1, p2) = pant.id.doubleId
                      if (p1 == p.id || p2 == p.id) {
                        val p1Opt = players.find(_.id == p1)
                        val p2Opt = players.find(_.id == p2)
                        for {
                          pl1 <- p1Opt
                          pl2 <- p2Opt
                        } {
                          val c1 = clubs.find(_.id.toInt == pl1.clubId).map(_.name).getOrElse("")
                          val c2 = clubs.find(_.id.toInt == pl2.clubId).map(_.name).getOrElse("")
                          val dClub = if (pl1.clubId == pl2.clubId) c1 else s"$c1, $c2"
                          val dRating = (pl1.meta.ttr.getOrElse(0) + pl2.meta.ttr.getOrElse(0)) / 2
                          val dName = s"${pl1.lastName} / ${pl2.lastName}"
                          
                          val updatedPant = pant.copy(
                            name = dName,
                            club = dClub,
                            rating = dRating
                          )
                          group.pants(idx) = updatedPant
                          stageChanged = true
                        }
                      }
                    }
                  }
                }
              }
            case StageData.KnockoutStage(koStage) =>
              for (idx <- 0 until koStage.pants.length) {
                val pant = koStage.pants(idx)
                if (pant != null) {
                  if (pant.id.isSingle && pant.id.singleId == p.id) {
                    val updatedPant = pant.copy(
                      name = p.displayName,
                      club = clubName,
                      rating = p.meta.ttr.getOrElse(0),
                      birthYear = p.birthYear.map(_.toString).getOrElse("")
                    )
                    koStage.pants.update(idx, updatedPant)
                    stageChanged = true
                  } else if (pant.id.isDouble) {
                    val (p1, p2) = pant.id.doubleId
                    if (p1 == p.id || p2 == p.id) {
                      val p1Opt = players.find(_.id == p1)
                      val p2Opt = players.find(_.id == p2)
                      for {
                        pl1 <- p1Opt
                        pl2 <- p2Opt
                      } {
                        val c1 = clubs.find(_.id.toInt == pl1.clubId).map(_.name).getOrElse("")
                        val c2 = clubs.find(_.id.toInt == pl2.clubId).map(_.name).getOrElse("")
                        val dClub = if (pl1.clubId == pl2.clubId) c1 else s"$c1, $c2"
                        val dRating = (pl1.meta.ttr.getOrElse(0) + pl2.meta.ttr.getOrElse(0)) / 2
                        val dName = s"${pl1.lastName} / ${pl2.lastName}"
                        
                        val updatedPant = pant.copy(
                          name = dName,
                          club = dClub,
                          rating = dRating
                        )
                        koStage.pants.update(idx, updatedPant)
                        stageChanged = true
                      }
                    }
                  }
                }
              }
            case StageData.RoundRobinStage(rrGroup) =>
              for (idx <- 0 until rrGroup.pants.length) {
                val pant = rrGroup.pants(idx)
                if (pant != null) {
                  if (pant.id.isSingle && pant.id.singleId == p.id) {
                    val updatedPant = pant.copy(
                      name = p.displayName,
                      club = clubName,
                      rating = p.meta.ttr.getOrElse(0),
                      birthYear = p.birthYear.map(_.toString).getOrElse("")
                    )
                    rrGroup.pants(idx) = updatedPant
                    stageChanged = true
                  } else if (pant.id.isDouble) {
                    val (p1, p2) = pant.id.doubleId
                    if (p1 == p.id || p2 == p.id) {
                      val p1Opt = players.find(_.id == p1)
                      val p2Opt = players.find(_.id == p2)
                      for {
                        pl1 <- p1Opt
                        pl2 <- p2Opt
                      } {
                        val c1 = clubs.find(_.id.toInt == pl1.clubId).map(_.name).getOrElse("")
                        val c2 = clubs.find(_.id.toInt == pl2.clubId).map(_.name).getOrElse("")
                        val dClub = if (pl1.clubId == pl2.clubId) c1 else s"$c1, $c2"
                        val dRating = (pl1.meta.ttr.getOrElse(0) + pl2.meta.ttr.getOrElse(0)) / 2
                        val dName = s"${pl1.lastName} / ${pl2.lastName}"
                        
                        val updatedPant = pant.copy(
                          name = dName,
                          club = dClub,
                          rating = dRating
                        )
                        rrGroup.pants(idx) = updatedPant
                        stageChanged = true
                      }
                    }
                  }
                }
              }
            case _ =>
          }

          if (stageChanged) {
            updateStage(stage, doSync)
          }
        }

        Right(p)
      case None => 
        Left(AppError("player.notFound"))

  /** Deactivates a player (soft delete). */
  def deletePlayer(id: PlayerId, doSync: Boolean = true): Either[AppError, Unit] =
    players.find(_.id == id) match
      case Some(p) =>
        if (p.active) {
          val updated = p.copy(active = false)
          val idx = players.indexOf(p)
          players.update(idx, updated)
          addDirtyPlayer(updated)
          if (doSync) triggerPlayerSync()
        }
        Right(())
      case None =>
        Left(AppError("player.notFound"))

  /**
   * Removes a player from the tournament and from all competitions' participants list (pants1Stage).
   *
   * @param playerId The PlayerId of the player to remove.
   * @param doSync Whether to trigger sync after removal.
   */
  def removePlayer(playerId: PlayerId, doSync: Boolean = true): Unit =
    players.find(_.id == playerId).foreach { p =>
      players -= p
      if (!dirtyPlayer.exists(_.id == p.id)) dirtyPlayer += p
      competitions.filter(_ != null).foreach { comp =>
        val toRemove = comp.pants1Stage.filter { pant =>
          (pant.id.isSingle && pant.id.singleId == playerId) ||
          (pant.id.isDouble && (pant.id.doubleId._1 == playerId || pant.id.doubleId._2 == playerId))
        }
        // Spieler aus den Mannschaften des Wettbewerbs entfernen (die Mannschaft bleibt gemeldet)
        val inTeams = comp.teams.filter(_.players.contains(playerId))
        inTeams.foreach(t => t.players = t.players.filterNot(_ == playerId))
        if (toRemove.nonEmpty || inTeams.nonEmpty) {
          comp.pants1Stage --= toRemove
          updateCompetition(comp, doSync)
        }
      }
      if (doSync) triggerPlayerSync()
    }

  /** Merges one player into another. The merged player is deactivated. */
  def mergePlayer(mainId: PlayerId, mergedId: PlayerId, doSync: Boolean = true): Either[AppError, Unit] =
    if (mainId == mergedId) return Left(AppError("player.merge.sameId"))
    val mainOpt = players.find(_.id == mainId)
    val mergedOpt = players.find(_.id == mergedId)
    (mainOpt, mergedOpt) match
      case (Some(_), Some(merged)) =>
        val updatedMerged = merged.copy(active = false, merge = Some(mainId))
        val idx = players.indexOf(merged)
        players.update(idx, updatedMerged)
        addDirtyPlayer(updatedMerged)
        if (doSync) triggerPlayerSync()
        Right(())
      case _ => 
        Left(AppError("player.merge.notFound"))

  /** Bulk synchronizes players from external data. */
  def syncPlayers(newPlayers: Seq[Player] = Nil): Unit = 
    if (newPlayers.nonEmpty) {
      newPlayers.foreach(addDirtyPlayer)
    }
    triggerPlayerSync()

  /** Internal trigger for client-side player synchronization. */
  private def triggerPlayerSync(): Unit = 
    if (dirtyPlayer.nonEmpty) {
      dirtyPlayer.clear()
      onSyncPlayers.foreach(_(players.toSeq))
    }

  // ===========================================================================
  // Club Management
  // ===========================================================================

  /** Internal helper to add or reactivate a Club object in the buffer. */
  private def addClubObj(club: Club, doSync: Boolean = true): Unit = 
    clubs.find(_.id == club.id) match
      case Some(existing) => 
        if (!existing.active) {
          val updated = existing.copy(active = true)
          val idx = clubs.indexOf(existing)
          clubs.update(idx, updated)
          addDirtyClub(updated)
          if (doSync) triggerSync()
        }
      case None =>
        clubs += club
        addDirtyClub(club)
        if (doSync) triggerSync()

  /** Adds a club by name with similarity and normalization checks. */
  def addClub(name: String, checkSimilarity: Boolean = true, doSync: Boolean = true): Either[AppError, Club] =
    try
      val normalized = Club.normalize(name)
      val threshold = if (checkSimilarity) 0.90 else 1.0
      Club.findSimilar(name, clubs, threshold) match
        case Some((existingId, _)) =>
          val existing = clubs.find(_.id == existingId).get
          if (!existing.active) {
            addClubObj(existing, doSync)
            Right(existing.copy(active = true))
          } else {
            Right(existing)
          }
        case None =>
          val club = Club(nextClubId(), name.trim, normalized, None, true)
          addClubObj(club, doSync)
          Right(club)
    catch
      case NonFatal(e) => Left(AppError(s"club.add.failed: ${e.getMessage}"))

  /** Deactivates a club (soft delete). */
  def deleteClub(clubId: ClubId, doSync: Boolean = true): Either[AppError, Unit] = 
    clubs.find(_.id == clubId) match
      case Some(c) =>
        if (c.active) {
          val updated = c.copy(active = false)
          val idx = clubs.indexOf(c)
          clubs.update(idx, updated)
          addDirtyClub(updated)
          if (doSync) triggerSync()
        }
        Right(())
      case None =>
        Left(AppError("club.notFound"))

  /** Merges one club into another. Affects all players associated with the source club. */
  def mergeClubs(sourceId: ClubId, targetId: ClubId, doSync: Boolean = true): Either[String, Unit] = 
    if (sourceId == targetId) return Left("Source and target are identical")
    
    val sourceOpt = clubs.find(_.id == sourceId)
    val targetOpt = clubs.find(_.id == targetId)

    (sourceOpt, targetOpt) match
      case (Some(source), Some(target)) =>
        if (!source.active) return Left(s"Source club '${source.name}' is already inactive")
        
        // 1. Re-assign players locally
        players.indices.foreach { i =>
          if (players(i).clubId == sourceId.toInt) {
            val updatedPlayer = players(i).copy(clubId = targetId.toInt)
            players.update(i, updatedPlayer)
            addDirtyPlayer(updatedPlayer)
          }
        }
        triggerPlayerSync()

        // 2. Update target with source's CTT info if target doesn't have it
        val mergedCtt = target.ctt.orElse(source.ctt)
        val updatedTarget = target.copy(ctt = mergedCtt)
        clubs.update(clubs.indexOf(target), updatedTarget)
        addDirtyClub(updatedTarget)

        // 3. Deactivate source
        val deactivatedSource = source.copy(active = false)
        clubs.update(clubs.indexOf(source), deactivatedSource)
        addDirtyClub(deactivatedSource)

        if (doSync) triggerSync()
        Right(())
      case _ => Left("Source or target club not found")

  def syncClubs(newClubs: Seq[Club] = Nil): Unit = 
    if (newClubs.nonEmpty) {
      newClubs.foreach(addDirtyClub)
    }
    triggerSync()

  /** Internal trigger for client-side club synchronization. */
  private def triggerSync(): Unit = 
    if (dirtyClubs.nonEmpty) {
      dirtyClubs.clear()
      onSyncClubs.foreach(_(clubs.toSeq))
    }

  /** Triggers all client-side entity synchronizations in batch. */
  def triggerAllSyncs(): Unit = 
    triggerSync()       // Club sync
    triggerPlayerSync()  // Player sync
    triggerCompSync()    // Competition sync
    triggerStageSync()    // Stage sync

  /**
   * Validates tournament data.
   */
  def check(): Either[AppError, Boolean] =
    val (y, _, _) = int2ymd(startDate)

    if name.length <= 3 then
      Left(AppError("TODOerr0179.Tourney.name", "", "", "Tourney.check"))
    else if startDate > endDate then
      Left(AppError("TODOerr0180.Tourney.edate"))
    else if y < 2022 then
      Left(AppError("TODOerr0181.Tourney.sdate"))
    else
      Right(true)

  /**
   * Returns formatted contact name in form:
   * "Lastname, Firstname"
   */
  def getContactName: String =
    contact match
      case Some(person) =>
        val lname = person.lastname
        val fname = person.firstname

        if lname.isBlank && fname.isBlank then
          s"$lname, $fname"
        else
          lname + fname
      case None =>
        ""

  def getStartDate(lang: String, fmt: Int = 0): String =
    int2date(startDate, lang, fmt)

  def getEndDate(lang: String, fmt: Int = 0): String =
    int2date(endDate, lang, fmt)


object Tourney:
  given rw: ReadWriter[Tourney] = macroRW

  def default: Tourney = Tourney(
    wpId = 0, 
    name = "", 
    organizer = "", 
    startDate = 0, 
    endDate = 0, 
    ident = "", 
    category = CompCategory.UNKNOWN,
    contact = None,
    address = None,
    version = 0,
    slug = "",
    clubs = ArrayBuffer(),
    players = ArrayBuffer(),
    competitions = ArrayBuffer.fill(64)(null),
    stages = ArrayBuffer.fill(128)(null),
    certTemplate = "",
    clicktt = ""
  )

  /**
   * Decodes a single Tourney from JSON.
   */
  def decode(json: String): Either[AppError, Tourney] =
    if json.isBlank then
      Left(AppError("TODOerr0062.decode.Tourney", "<empty input>", "", "Tourney.decode"))
    else
      try Right(read[Tourney](json))
      catch
        case NonFatal(_) =>
          Left(AppError("TODOerr0062.decode.Tourney", json.take(20), "", "Tourney.decode"))

  /**
   * Encodes a sequence of tournaments into JSON.
   */
  def encSeq(values: Seq[Tourney]): String =
    write(values)

  /**
   * Decodes a sequence of tournaments from JSON.
   */
  def decSeq(json: String): Either[AppError, Seq[Tourney]] =
    try Right(read[Seq[Tourney]](json))
    catch
      case NonFatal(_) =>
        Left(AppError("TODOerr0144.decode.Tourney", json.take(20), "", "Tourney.decSeq"))

/**
 * Access Control and Configuration Info (ACI)
 *
 * @param homepageInfo      Informationstext der Turnierseite (Markdown)
 * @param allowRegistration Online-Anmeldung auf der Turnierseite erlaubt (Hauptschalter)
 * @param dateFormat        Datumsformat (DE, UK, US)
 * @param showMessagesTab   Reiter "Nachrichten" in der Turnier-Administration anzeigen (alt; gilt nur, solange
 *                          features keinen Eintrag "messages" hat, siehe [[Feature.switchedOn]])
 * @param registrationHint  Hinweis für Spieler nach der Online-Anmeldung; None = Standardtext (reg.defaultHint),
 *                          "" = kein Hinweis
 * @param logoUrl           Adresse des eigenen Logos (Turnierseite, Urkunden), "" = kein Logo; wird vom Server
 *                          aus dem Logo-Anhang ermittelt (read-aci) und nicht gespeichert
 * @param certBgUrl         Adresse des Hintergrundbilds der Urkunden (mitgelieferte Designs), "" = keins; wird vom
 *                          Server aus dem Anhang ermittelt (read-aci) und nicht gespeichert
 * @param archived          Turnier archiviert (1 Jahr nach Turnierende, schreibgeschützt); vom Server ermittelt
 * @param hallPlan          Hallenplan (Tische auf Bild bzw. Raster), nur Cloud-Turniere der Website; None = keiner
 * @param features          Schalter der Funktionen (Schlüssel [[Feature.key]]), nur Abweichungen vom Standard der
 *                          Sportart, siehe [[Feature]]
 * @param canEdit           Darf der angemeldete Benutzer das Turnier bearbeiten? Vom Server ermittelt (read-aci, gleiche
 *                          Prüfung wie bei Schreibzugriffen: tourney_user_can_edit_post) und nicht gespeichert;
 *                          None = unbekannt (lokal bzw. ältere Server)
 */
case class ACI(
  homepageInfo: String = "",
  allowRegistration: Boolean = false,
  dateFormat: String = "DE",
  showMessagesTab: Boolean = true,
  registrationHint: Option[String] = None,
  logoUrl: String = "",
  certBgUrl: String = "",
  archived: Boolean = false,
  hallPlan: Option[HallPlan] = None,
  features: Map[String, Boolean] = Map(),
  canEdit: Option[Boolean] = None
) derives ReadWriter

/**
 * Tisch auf dem Hallenplan.
 *
 * @param no Tischnummer wie in MEntry.playfield (Text, z. B. "12" oder "H2-5")
 * @param x  waagrechte Position als Anteil 0..1 der Breite (Mitte des Tisches)
 * @param y  senkrechte Position als Anteil 0..1 der Höhe
 */
case class HallTable(no: String, x: Double, y: Double) derives ReadWriter

/**
 * Raster für einen Hallenplan ohne Bild.
 *
 * @param rows Reihen
 * @param cols Spalten
 */
case class HallGrid(rows: Int, cols: Int) derives ReadWriter

/**
 * Hallenplan eines Turniers (siehe doc/HallPlan.md): Tische mit Position auf einem Hallenbild bzw. einem Raster.
 * Positionen sind Anteile von Breite und Höhe, damit der Plan bei jeder Anzeigegröße passt.
 *
 * @param tables   Tische
 * @param grid     Raster für den Plan ohne Bild (bestimmt das Seitenverhältnis), None = freie Positionen
 * @param imageUrl Adresse des Hallenbilds, "" = kein Bild; vom Server aus dem Anhang ermittelt, nicht gespeichert
 */
case class HallPlan(tables: Seq[HallTable] = Seq(), grid: Option[HallGrid] = None, imageUrl: String = "") derives ReadWriter:

  /** Kein Bild und keine Tische: auf der Turnierseite nicht anzeigen. */
  def isEmpty: Boolean = tables.isEmpty && imageUrl.isEmpty

  /** Kleinste noch nicht vergebene Nummer ab 1 (als Vorschlag für einen neuen Tisch). */
  def nextNo: String =
    val used = tables.map(_.no.trim).toSet
    Iterator.from(1).map(_.toString).find(n => !used.contains(n)).get

  /** Höhe des Plans ohne Bild im Verhältnis zur Breite (Raster: Reihen/Spalten, Zellen 4:3; sonst 3:5). */
  def blankAspect: Double =
    grid.filter(g => g.rows > 0 && g.cols > 0).map(g => g.rows.toDouble / g.cols * 0.75).getOrElse(0.6).max(0.25).min(1.5)

  /**
   * Tisch hinzufügen bzw. verschieben (Position auf 0..1 begrenzt).
   *
   * @param no Tischnummer
   * @param x  waagrechte Position
   * @param y  senkrechte Position
   * @return Plan mit dem Tisch an der neuen Position
   */
  def place(no: String, x: Double, y: Double): HallPlan =
    val t = HallTable(no, x.max(0).min(1), y.max(0).min(1))
    if tables.exists(_.no == no) then copy(tables = tables.map(o => if o.no == no then t else o))
    else copy(tables = tables :+ t)

  /**
   * Tischnummer ändern; "" entfernt den Tisch. Eine schon vergebene Nummer wird nicht übernommen.
   *
   * @param no    bisherige Nummer
   * @param newNo neue Nummer
   * @return Right(Plan) bzw. Left("duplicate"), wenn die neue Nummer schon vergeben ist
   */
  def rename(no: String, newNo: String): Either[String, HallPlan] =
    val n = newNo.trim
    if n.isEmpty then Right(copy(tables = tables.filterNot(_.no == no)))
    else if n != no && tables.exists(_.no == n) then Left("duplicate")
    else Right(copy(tables = tables.map(t => if t.no == no then t.copy(no = n) else t)))

object HallPlan:

  /**
   * Tische in einem Raster, zeilenweise von links oben nummeriert (1, 2, …), jeweils in der Mitte der Zelle.
   *
   * @param rows Reihen (1..20)
   * @param cols Spalten (1..20)
   * @return Tische
   */
  def gridTables(rows: Int, cols: Int): Seq[HallTable] =
    val r = rows.max(1).min(20)
    val c = cols.max(1).min(20)
    for i <- 0 until r; j <- 0 until c yield HallTable((i * c + j + 1).toString, (j + 0.5) / c, (i + 0.5) / r)

case class SaveAciResponse(success: Boolean) derives ReadWriter
