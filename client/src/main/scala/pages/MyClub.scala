package pages

import org.scalajs.dom
import org.scalajs.dom.raw.HTMLElement
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import base.*
import base.Messages.gM
import shared.model.OrgMember
import services.ComWrapper

/**
 * „Mein Verein“ für Vereins-Admins (wp-plugin/includes/organizer.php, siehe doc/AccountMgmt.md).
 *
 * Der Vereins-Admin sieht die Mitglieder seines Vereins, nimmt Turnier-Admins ohne Verein über die genaue
 * E-Mail-Adresse auf und entfernt Mitglieder wieder (nicht andere Vereins-Admins). Mitglieder bearbeiten alle Turniere
 * des Vereins und nutzen dessen gemeinsames Kontingent. Darüber steht das Kontingent des Vereins (Lizenz bzw.
 * verfügbare Turniere mit Ablaufdatum, Käufe).
 */
object MyClub extends BasePage with JsWrapper with ComWrapper:
  def name = PageNameTyp("MyClub")

  val EmailId:   HtmlId = genId(name)
  val BtnAdd:    HtmlId = genId(name)
  val BtnRemove: HtmlId = genId(name)
  val MsgId:     HtmlId = genId(name)

  private var members: List[OrgMember] = Nil

  /** Rendert die Seite (nur für Vereins-Admins) und lädt die Mitglieder. */
  def render(param: String = ""): Boolean =
    if !Global.user.exists(_.orgMaster) then
      pages.loadPage(PageNameTyp("PgError"), gM("myclub.noAccess"))
      false
    else
      show()
      comps.Navbar.refreshQuota().foreach(_ => show())
      ajaxGet[List[OrgMember]]("/wp-json/tourney/v1/org/members", List(), Map("X-WP-NONCE" -> Global.wpNonce), Global.homeUrl).map {
        case Right(list) => members = list; show()
        case Left(err)   => dialogs.DlgMsgbox.showError(err)
      }
      true

  override def handleEvent(elem: HTMLElement, event: dom.Event): Unit =
    event.preventDefault()
    if elem.id == BtnAdd.id then
      val email = getInput(gE(EmailId)).trim
      if email.contains("@") then change(email, "add") else message(gM("myclub.errEmail"), ok = false)
    else if elem.id.startsWith(BtnRemove.id + "-") then
      val uid = elem.id.substring(BtnRemove.id.length + 1).toIntOption.getOrElse(0)
      members.find(_.user_id == uid).foreach { m =>
        if dom.window.confirm(gM("myclub.confirmRemove", m.email)) then change(m.email, "remove")
      }

  /**
   * Nimmt ein Mitglied auf bzw. entfernt es.
   *
   * @param email  E-Mail-Adresse.
   * @param action "add" oder "remove".
   */
  private def change(email: String, action: String): Unit =
    ajaxPost[Map[String, String], ujson.Value]("/wp-json/tourney/v1/org/member", List(), Map("email" -> email, "action" -> action),
                                               host = Global.homeUrl).map {
      case Right(res) =>
        members = shared.basic.Pickle.read[List[OrgMember]](res("members"))
        Option(gE(EmailId)).foreach(_.asInstanceOf[dom.html.Input].value = "")
        show()
        message(gM(if action == "add" then "myclub.added" else "myclub.removed", email), ok = true)
      case Left(err) => message(Messages.errText(err), ok = false)
    }

  /** Rendert die Seite neu; eine bereits eingegebene Adresse bleibt erhalten (Mitglieder werden nachgeladen). */
  private def show(): Unit =
    val typed = Option(gE(EmailId, false)).map(_.asInstanceOf[dom.html.Input].value).getOrElse("")
    setMain(cviews.pages.html.MyClub(Global.user.map(_.org).getOrElse(""), members))
    Option(gE(EmailId)).foreach(_.asInstanceOf[dom.html.Input].value = typed)

  private def message(text: String, ok: Boolean): Unit =
    Option(gE(MsgId)).foreach { el =>
      el.textContent = text
      el.className = s"alert ${if ok then "alert-success" else "alert-danger"}"
    }
