package dialogs

import scala.concurrent.{ Future, Promise }
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import org.scalajs.dom
import org.scalajs.dom.{ MouseEvent, Event }
import org.scalajs.dom.raw.HTMLElement

import base.*
import base.Bootstrap.*
import shared.model.*
import services.*

case class DlgAddSingleResult(
  firstName: String,
  lastName:  String,
  clubName:  String,
  ttr:       Option[Int],
  year:      Option[Int],
  email:     Option[String],
  whatsApp:  Option[String],
  enroll:    Boolean,
  fideId:    Option[String] = None,   // nur Schach
  fed:       Option[String] = None    // Verband (3 Buchstaben), nur Schach
):
  /**
   * Übernimmt Wertung, FIDE-ID und Verband aus den Eingaben in die Metadaten eines Spielers
   * (leere FIDE-ID bzw. leerer Verband lassen den bisherigen Wert stehen).
   *
   * @param m bisherige Metadaten
   * @return neue Metadaten
   */
  def applyMeta(m: PlayerMeta): PlayerMeta =
    m.copy(ttr = ttr, fideId = fideId.orElse(m.fideId), nationality = fed.orElse(m.nationality))

object DlgAddSingle extends BaseDialog with JsWrapper:
  def name = PageNameTyp("DlgAddSingle")
  
  val LoadId:         HtmlId = genId(name)
  val ModalId:        HtmlId = genId(name)
  val FormId:         HtmlId = genId(name)
  val InputLastId:    HtmlId = genId(name)
  val InputFirstId:   HtmlId = genId(name)
  val InputClubId:    HtmlId = genId(name)
  val ClubListId:     HtmlId = genId(name)
  val InputTtrId:     HtmlId = genId(name)
  val InputYearId:    HtmlId = genId(name)
  val InputEmailId:   HtmlId = genId(name)
  val InputWhatsappId: HtmlId = genId(name)
  val InputFideId:    HtmlId = genId(name)
  val InputFedId:     HtmlId = genId(name)
  val RadioPlayId:    HtmlId = genId(name)
  val RadioRegId:     HtmlId = genId(name)
  
  val ApplyId:        HtmlId = genId(name)
  val CancelId:       HtmlId = genId(name)
  val CloseId:        HtmlId = genId(name)

  private var modal: Modal = null

  def render(param: String = ""): Boolean = true

  /**
   * Zeigt den Dialog zum Anlegen eines Teilnehmers bzw. Spielers.
   *
   * @param clubs      Vereine (Vorschläge)
   * @param playerOnly true = nur Spieler anlegen (Titel "Spieler neu anlegen", ohne Auswahl Registrieren/Anmelden)
   * @return Ergebnis oder Fehler "dlg.cancel" bei Abbruch
   */
  def show(clubs: Seq[Club], playerOnly: Boolean = false): Future[Either[AppError, DlgAddSingleResult]] =
    val p = Promise[Either[AppError, DlgAddSingleResult]]()
    val f = p.future

    val currentYear = 2026 // Could be dynamic
    
    setHtml(eE(LoadId, "span"), cviews.dialogs.html.DlgAddSingle(clubs, currentYear, playerOnly))
    modal = Modal(gE(ModalId))
    
    modal.show()

    gE(ApplyId).onclick = { (_: MouseEvent) =>
      val last  = getInput(gE(InputLastId)).trim
      val first = getInput(gE(InputFirstId)).trim
      val club  = getInput(gE(InputClubId)).trim
      val ttr   = SportText.parseRating(getInput(gE(InputTtrId)))
      val yearVal = try getInput(gE(InputYearId)).toInt catch { case _: Exception => 0 }
      val year  = if (yearVal == 0) None else Some(yearVal)
      val emailVal = getInput(gE(InputEmailId)).trim
      val email = if (emailVal.isEmpty) None else Some(emailVal)
      val whatsappVal = getInput(gE(InputWhatsappId)).trim
      val whatsApp = if (whatsappVal.isEmpty) None else Some(whatsappVal)
      val enroll = gE(RadioPlayId).asInstanceOf[dom.html.Input].checked
      def opt(id: HtmlId) = Option(getInput(gE(id)).trim).filter(_.nonEmpty)
      val fideId = if SportText.isChess then opt(InputFideId) else None
      val fed    = if SportText.isChess then opt(InputFedId).map(_.toUpperCase) else None

      if (last.isEmpty || first.isEmpty || club.isEmpty) {
        dom.window.alert(base.Messages.getMsg("DlgAddSingle.err_fill"))
      } else if (fideId.exists(!_.matches("[0-9]{1,11}")) || fed.exists(!_.matches("[A-Z]{3}"))) {
        dom.window.alert(base.Messages.getMsg("DlgAddSingle.err_fide"))
      } else {
        if (!p.isCompleted) p.success(Right(DlgAddSingleResult(first, last, club, ttr, year, email, whatsApp, enroll, fideId, fed)))
        modal.hide()
      }
    }

    val onCancel = { (_: MouseEvent) =>
      if (!p.isCompleted) p.success(Left(AppError("dlg.cancel")))
      modal.hide()
    }
    gE(CancelId).onclick = onCancel
    gE(CloseId).onclick = onCancel

    f
