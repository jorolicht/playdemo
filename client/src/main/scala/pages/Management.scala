package pages

import org.scalajs.dom
import org.scalajs.dom.raw.HTMLElement
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import base.*
import shared.model.*
import services.ComWrapper
import shared.basic.Pickle.*

object Management extends BasePage with JsWrapper with ComWrapper:
  def name = PageNameTyp("Management")

  val BtnSearchUser:       HtmlId = genId(name)
  val BtnDecAvailable:     HtmlId = genId(name)
  val BtnIncAvailable:     HtmlId = genId(name)
  val BtnAdd5Available:    HtmlId = genId(name)
  val BtnAdd10Available:   HtmlId = genId(name)
  val BtnSaveUserProfile:  HtmlId = genId(name)
  val BtnRefreshUnmatched: HtmlId = genId(name)
  val BtnRefreshClubs:     HtmlId = genId(name)

  private var searchResults: List[AdminUserInfo] = Nil
  private var selectedUser: Option[AdminUserInfo] = None
  private var unmatchedList: List[UnmatchedPurchase] = Nil
  private var clubs: List[ClubInfo] = Nil

  /** Header für JSON-Aufrufe (ersetzen die Standard-Header von ajaxPost, daher mit Content-Type). */
  private def jsonHdrs = Map("Content-Type" -> "application/json", "X-WP-NONCE" -> Global.wpNonce)

  def render(param: String = ""): Boolean =
    if (!Global.user.exists(_.roles.contains("administrator"))) {
      pages.loadPage(PageNameTyp("PgError"), "Zugriff verweigert: Die Management-Seite steht nur Administratoren zur Verfügung.")
      false
    } else {
      setMain(cviews.pages.html.Management(Global.user))
      // Automatically load users list and unmatched purchases upon rendering
      doSearchUsers("")
      doLoadUnmatchedPurchases()
      doLoadClubs()
      true
    }

  override def handleEvent(elem: HTMLElement, event: dom.Event): Unit =
    HtmlId(elem.id) match
      case `BtnSearchUser` =>
        val inputElem = dom.document.getElementById("mgmt-user-search-input").asInstanceOf[dom.html.Input]
        val input = if (inputElem != null) inputElem.value else ""
        doSearchUsers(input)

      case `BtnDecAvailable` =>
        adjustAvailable(-1)

      case `BtnIncAvailable` =>
        adjustAvailable(1)

      case `BtnAdd5Available` =>
        adjustAvailable(5)

      case `BtnAdd10Available` =>
        adjustAvailable(10)

      case `BtnSaveUserProfile` =>
        doSaveUserProfile()

      case `BtnRefreshUnmatched` =>
        doLoadUnmatchedPurchases()

      case `BtnRefreshClubs` =>
        doLoadClubs()

      case _ => ()

  private def adjustAvailable(delta: Int): Unit =
    val elem = dom.document.getElementById("mgmt-available-input").asInstanceOf[dom.html.Input]
    if (elem != null) {
      val current = elem.value.toIntOption.getOrElse(0)
      val updated = math.max(0, current + delta)
      elem.value = updated.toString
    }

  private def doSearchUsers(query: String): Unit =
    showStatusAlert("Lade Benutzer...", isSuccess = true)
    val encodedQuery = scala.scalajs.js.URIUtils.encodeURIComponent(query.trim)
    val url = if (query.trim.nonEmpty) s"/wp-json/tourney/v1/admin/users?query=$encodedQuery" else "/wp-json/tourney/v1/admin/users"
    
    ajaxGet[List[AdminUserInfo]](url, List(), Map("X-WP-NONCE" -> Global.wpNonce), Global.homeUrl).map {
      case Right(list) =>
        searchResults = list
        renderUsersList(list)
        hideStatusAlert()
      case Left(err) =>
        showStatusAlert(s"Fehler beim Suchen von Benutzern: ${err.msgCode}", isSuccess = false)
    }

  private def renderUsersList(users: List[AdminUserInfo]): Unit =
    val container = dom.document.getElementById("mgmt-users-list-container")
    if (container == null) return

    if (users.isEmpty) {
      container.innerHTML = """<div class="text-muted small p-3 text-center bg-light rounded border">Keine Benutzer gefunden.</div>"""
      return
    }

    val sb = new StringBuilder()
    users.zipWithIndex.foreach { case (u, idx) =>
      val isSelected = selectedUser.exists(_.user_id == u.user_id)
      val activeClass = if (isSelected) "active" else ""
      val badgeColor = if (isSelected) "bg-light text-dark" else "bg-warning text-dark"
      sb.append(s"""
        <button type="button" class="list-group-item list-group-item-action d-flex justify-content-between align-items-center $activeClass" id="mgmt-user-item-$idx">
          <div>
            <div class="fw-bold">${u.username}</div>
            <div class="small text-muted">${u.email}</div>
          </div>
          <span class="badge $badgeColor rounded-pill fs-6">${u.user_profile.available} Turniere</span>
        </button>
      """)
    }
    container.innerHTML = sb.toString()

    // Attach click listeners to user list items
    users.zipWithIndex.foreach { case (u, idx) =>
      val btn = dom.document.getElementById(s"mgmt-user-item-$idx")
      if (btn != null) {
        btn.addEventListener("click", (_: dom.Event) => {
          selectUser(u)
          renderUsersList(searchResults)
        })
      }
    }

  private def selectUser(u: AdminUserInfo): Unit =
    selectedUser = Some(u)
    val placeholder = dom.document.getElementById("mgmt-user-details-placeholder")
    val card = dom.document.getElementById("mgmt-user-details-card")
    if (placeholder != null) placeholder.classList.add("d-none")
    if (card != null) card.classList.remove("d-none")

    val nameElem = dom.document.getElementById("mgmt-selected-username")
    val emailElem = dom.document.getElementById("mgmt-selected-email")
    val rolesElem = dom.document.getElementById("mgmt-selected-roles")
    val availableInput = dom.document.getElementById("mgmt-available-input").asInstanceOf[dom.html.Input]
    val executedInput = dom.document.getElementById("mgmt-executed-input").asInstanceOf[dom.html.Input]
    val tbody = dom.document.getElementById("mgmt-history-tbody")

    if (nameElem != null) nameElem.textContent = u.username
    if (emailElem != null) emailElem.textContent = u.email
    if (rolesElem != null) rolesElem.textContent = u.roles.mkString(", ")
    if (availableInput != null) availableInput.value = u.user_profile.available.toString
    if (executedInput != null) executedInput.value = u.user_profile.executed.toString
    val licenseInput = dom.document.getElementById("mgmt-license-input").asInstanceOf[dom.html.Input]
    if (licenseInput != null) licenseInput.value = u.license_until
    inputById("mgmt-club-input").foreach(_.value = u.club)
    inputById("mgmt-master-check").foreach(_.checked = u.org_master)
    inputById("mgmt-shortname-input").foreach(_.value = u.shortname)
    Option(dom.document.getElementById("mgmt-owner-hint")).foreach { hint =>
      val own = if (u.own_available > 0) s" Eigenes Restkontingent aus der Zeit vor dem Verein: ${u.own_available} (wird genutzt, wenn der Verein keines hat)." else ""
      hint.textContent = s"Kontingent, Lizenz und Kaufhistorie gelten für den Verein „${u.club}“ (gemeinsam für alle Mitglieder).$own"
      hint.classList.toggle("d-none", u.quota_owner != "club")
    }

    if (tbody != null) {
      if (u.user_profile.history.isEmpty) {
        tbody.innerHTML = """<tr><td colspan="3" class="text-muted small text-center">Keine Käufe vorhanden.</td></tr>"""
      } else {
        val hSb = new StringBuilder()
        u.user_profile.history.foreach { p =>
          val formattedDate = Global.formatPurchaseDate(p.date)
          val formattedPrice = f"${p.price}%.2f €"
          hSb.append(s"""
            <tr>
              <td>${formattedDate}</td>
              <td class="text-center fw-bold">${p.count}</td>
              <td class="text-end">${formattedPrice}</td>
            </tr>
          """)
        }
        tbody.innerHTML = hSb.toString()
      }
    }

  private def doSaveUserProfile(): Unit =
    selectedUser match
      case None =>
        showStatusAlert("Bitte wählen Sie zuerst einen Benutzer aus.", isSuccess = false)
      case Some(u) =>
        val availableInput = dom.document.getElementById("mgmt-available-input").asInstanceOf[dom.html.Input]
        val executedInput = dom.document.getElementById("mgmt-executed-input").asInstanceOf[dom.html.Input]
        val newAvailable = if (availableInput != null) availableInput.value.toIntOption.getOrElse(0) else u.user_profile.available
        val newExecuted = if (executedInput != null) executedInput.value.toIntOption.getOrElse(0) else u.user_profile.executed

        showStatusAlert("Speichere UserProfile...", isSuccess = true)

        val licenseInput = dom.document.getElementById("mgmt-license-input").asInstanceOf[dom.html.Input]
        val newLicense = if (licenseInput != null) licenseInput.value.trim else u.license_until

        val payload = ujson.Obj(
          "user_id" -> u.user_id,
          // Stand beim Öffnen (*_orig): der Server übernimmt nur die Änderung, ein Kauf in der Zwischenzeit bleibt erhalten
          "available" -> newAvailable,
          "available_orig" -> u.user_profile.available,
          "executed" -> newExecuted,
          "executed_orig" -> u.user_profile.executed,
          "license_until" -> newLicense,
          "license_until_orig" -> u.license_until,
          "club" -> inputById("mgmt-club-input").map(_.value.trim).getOrElse(u.club),
          "org_master" -> inputById("mgmt-master-check").map(_.checked).getOrElse(u.org_master),
          "shortname" -> inputById("mgmt-shortname-input").map(_.value.trim).getOrElse(u.shortname)
        )

        ajaxPost[ujson.Value, ujson.Value]("/wp-json/tourney/v1/admin/update_user_profile", List(), payload, jsonHdrs, Global.homeUrl).map {
          case Right(res) =>
            // Antwort enthält die aktuellen Daten (bei Vereinswechsel das Kontingent des neuen Inhabers)
            val updatedUser = read[AdminUserInfo](res)
            searchResults = searchResults.map(x => if (x.user_id == u.user_id) updatedUser else x)
            selectUser(updatedUser)
            renderUsersList(searchResults)
            doLoadClubs()
            showStatusAlert(s"UserProfile für ${u.username} erfolgreich gespeichert. Verfügbare Turniere: ${updatedUser.user_profile.available}.", isSuccess = true)
          case Left(err) =>
            showStatusAlert(s"Fehler beim Speichern von UserProfile: ${Messages.getErr(err)}", isSuccess = false)
        }

  // --- Vereine: gemeinsames Kontingent, Lizenz, Umbenennen ---

  private def inputById(id: String): Option[dom.html.Input] =
    Option(dom.document.getElementById(id)).map(_.asInstanceOf[dom.html.Input])

  private def doLoadClubs(): Unit =
    ajaxGet[List[ClubInfo]]("/wp-json/tourney/v1/admin/clubs", List(), Map("X-WP-NONCE" -> Global.wpNonce), Global.homeUrl).map {
      case Right(list) =>
        clubs = list
        renderClubs()
      case Left(err) =>
        debug(s"Failed to load clubs: ${err.msgCode}")
    }

  private def renderClubs(): Unit =
    Option(dom.document.getElementById("mgmt-clubs-datalist")).foreach { dl =>
      dl.innerHTML = clubs.map(c => s"""<option value="${escape(c.name)}"></option>""").mkString
    }
    val tbody = dom.document.getElementById("mgmt-clubs-tbody")
    if (tbody == null) return
    if (clubs.isEmpty) {
      tbody.innerHTML = """<tr><td colspan="5" class="text-muted small text-center">Keine Vereine vorhanden.</td></tr>"""
      return
    }
    tbody.innerHTML = clubs.map { c =>
      s"""<tr data-club="${escape(c.slug)}">
          <td class="fw-bold">${escape(c.name)}<div class="small text-muted">/tourney/${escape(c.slug)}/</div></td>
          <td class="text-center">${c.members}</td>
          <td class="text-center"><input type="number" min="0" id="mgmt-club-avail-${c.id}" class="form-control form-control-sm text-center mx-auto" style="max-width: 90px;" value="${c.user_profile.available}"></td>
          <td><input type="date" id="mgmt-club-license-${c.id}" class="form-control form-control-sm" style="max-width: 160px;" value="${c.license_until}"></td>
          <td class="text-end text-nowrap">
            <button type="button" class="btn btn-sm btn-success" id="mgmt-club-save-${c.id}"><i class="bi bi-save"></i> Speichern</button>
            <button type="button" class="btn btn-sm btn-outline-secondary" id="mgmt-club-rename-${c.id}"><i class="bi bi-pencil"></i> Umbenennen</button>
          </td>
        </tr>"""
    }.mkString
    clubs.foreach { c =>
      Option(dom.document.getElementById(s"mgmt-club-save-${c.id}")).foreach(_.addEventListener("click", (_: dom.Event) => doSaveClub(c)))
      Option(dom.document.getElementById(s"mgmt-club-rename-${c.id}")).foreach(_.addEventListener("click", (_: dom.Event) => doRenameClub(c)))
    }

  private def doSaveClub(c: ClubInfo): Unit =
    val payload = ujson.Obj(
      "club_id" -> c.id,
      "available" -> inputById(s"mgmt-club-avail-${c.id}").flatMap(_.value.toIntOption).getOrElse(c.user_profile.available),
      "available_orig" -> c.user_profile.available,
      "license_until" -> inputById(s"mgmt-club-license-${c.id}").map(_.value.trim).getOrElse(c.license_until),
      "license_until_orig" -> c.license_until
    )
    ajaxPost[ujson.Value, ujson.Value]("/wp-json/tourney/v1/admin/club", List(), payload, jsonHdrs, Global.homeUrl).map {
      case Right(_)  => showStatusAlert(s"Verein „${c.name}“ gespeichert.", isSuccess = true); doLoadClubs()
      case Left(err) => showStatusAlert(s"Fehler beim Speichern des Vereins: ${Messages.getErr(err)}", isSuccess = false)
    }

  private def doRenameClub(c: ClubInfo): Unit =
    val newName = Option(dom.window.prompt(s"Neuer Name für „${c.name}“ (Turniere und Mitglieder werden umgestellt, alte Adressen weitergeleitet):", c.name)).map(_.trim).getOrElse("")
    if (newName.nonEmpty && newName != c.name) {
      val payload = ujson.Obj("club_id" -> c.id, "name" -> newName)
      ajaxPost[ujson.Value, ujson.Value]("/wp-json/tourney/v1/admin/rename-club", List(), payload, jsonHdrs, Global.homeUrl).map {
        case Right(_)  => showStatusAlert(s"Verein „${c.name}“ umbenannt in „$newName“.", isSuccess = true); doLoadClubs(); doSearchUsers("")
        case Left(err) => showStatusAlert(s"Fehler beim Umbenennen: ${Messages.getErr(err)}", isSuccess = false)
      }
    }

  private def escape(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

  // --- Schritt 3: Unmatched Purchases Handling ---

  private def doLoadUnmatchedPurchases(): Unit =
    ajaxGet[List[UnmatchedPurchase]]("/wp-json/tourney/v1/admin/unmatched_purchases", List(), Map("X-WP-NONCE" -> Global.wpNonce), Global.homeUrl).map {
      case Right(list) =>
        unmatchedList = list
        renderUnmatchedPurchases(list)
      case Left(err) =>
        debug(s"Failed to load unmatched purchases: ${err.msgCode}")
    }

  private def renderUnmatchedPurchases(list: List[UnmatchedPurchase]): Unit =
    val tbody = dom.document.getElementById("mgmt-unmatched-tbody")
    if (tbody == null) return

    if (list.isEmpty) {
      tbody.innerHTML = """<tr><td colspan="6" class="text-muted small text-center">Keine nicht zugewiesenen Käufe vorhanden.</td></tr>"""
      return
    }

    val sb = new StringBuilder()
    list.zipWithIndex.foreach { case (p, idx) =>
      val formattedDate = Global.formatPurchaseDate(p.date)
      val formattedPrice = f"${p.price}%.2f €"
      val productName = if (p.product_name.nonEmpty) p.product_name else "-"
      
      sb.append(s"""
        <tr>
          <td class="fw-bold text-primary">${p.email}</td>
          <td>$formattedDate</td>
          <td class="text-center fw-bold">${p.count}</td>
          <td class="text-end">$formattedPrice</td>
          <td><span class="badge bg-light text-dark border">$productName</span></td>
          <td class="text-end">
            <button type="button" class="btn btn-sm btn-outline-success fw-bold" id="mgmt-assign-btn-$idx">
              <i class="bi bi-person-check me-1"></i>Zuweisen
            </button>
          </td>
        </tr>
      """)
    }
    tbody.innerHTML = sb.toString()

    // Attach click listeners to assign buttons
    list.zipWithIndex.foreach { case (p, idx) =>
      val btn = dom.document.getElementById(s"mgmt-assign-btn-$idx")
      if (btn != null) {
        btn.addEventListener("click", (_: dom.Event) => {
          doAssignUnmatchedPurchase(idx, p)
        })
      }
    }

  private def doAssignUnmatchedPurchase(index: Int, purchase: UnmatchedPurchase): Unit =
    selectedUser match {
      case None =>
        dom.window.alert(s"Bitte wählen Sie zuerst links in der User-Verwaltung den Ziel-Benutzer aus, dem der Kauf von '${purchase.email}' zugewiesen werden soll.")
      case Some(u) =>
        val confirmMsg = s"Möchten Sie den Kauf über ${purchase.count} Turnier(e) (${f"${purchase.price}%.2f €"}) von E-Mail '${purchase.email}' wirklich dem Benutzer '${u.username}' (ID: ${u.user_id}) zuweisen?"
        if (dom.window.confirm(confirmMsg)) {
          showStatusAlert(s"Zuweisung des Kaufs an ${u.username}...", isSuccess = true)
          val payload = AssignPayload(u.user_id, purchase.email, index)
          ajaxPost[AssignPayload, ujson.Value]("/wp-json/tourney/v1/admin/assign_unmatched_purchase", List(), payload, jsonHdrs, Global.homeUrl).map {
            case Right(_) =>
              showStatusAlert(s"Kauf von ${purchase.email} (${purchase.count} Turniere) erfolgreich an ${u.username} zugewiesen!", isSuccess = true)
              // Refresh selected user profile & unmatched list
              doSearchUsers(u.username)
              doLoadUnmatchedPurchases()
            case Left(err) =>
              showStatusAlert(s"Fehler bei der Zuweisung: ${err.msgCode}", isSuccess = false)
          }
        }
    }

  private def showStatusAlert(msg: String, isSuccess: Boolean): Unit =
    val alert = dom.document.getElementById("mgmt-status-alert")
    val text = dom.document.getElementById("mgmt-status-text")
    if (alert != null && text != null) {
      text.textContent = msg
      alert.classList.remove("d-none")
      alert.classList.remove("alert-success")
      alert.classList.remove("alert-danger")
      if (isSuccess) alert.classList.add("alert-success") else alert.classList.add("alert-danger")
    }

  private def hideStatusAlert(): Unit =
    val alert = dom.document.getElementById("mgmt-status-alert")
    if (alert != null) alert.classList.add("d-none")
