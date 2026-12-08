package dialogs

import scala.concurrent.{ Future, Promise }
import org.scalajs.dom
import org.scalajs.dom.{ MouseEvent, Event }

import base.*
import base.Bootstrap.*
import shared.DomTypes.HtmlId

/**
 * Auswahl der Sportart beim Start des Demo-Turniers (je Sportart ein Button). Wird nur gezeigt, wenn es mehr als eine
 * Sportart gibt (siehe services.StartManager).
 */
object DlgDemoSport extends BaseDialog with JsWrapper:
  def name = PageNameTyp("DlgDemoSport")

  val LoadId:   HtmlId = genId(name)
  val ModalId:  HtmlId = genId(name)
  val TitleId:  HtmlId = genId(name)
  val CloseId:  HtmlId = genId(name)
  val CancelId: HtmlId = genId(name)

  /** Präfix der Element-Ids der Sportart-Buttons (`<Präfix>-<sportId>`). */
  val SportBtnPrefix = "DlgDemoSport_Sport"

  private var modal: Modal = null

  def render(param: String = ""): Boolean = true

  /**
   * Zeigt die Auswahl.
   *
   * @param sportIds Kennungen der Sportarten (z. B. Seq("TT", "PB"))
   * @return Future mit der gewählten Sportart, None bei Abbruch
   */
  def show(sportIds: Seq[String]): Future[Option[String]] =
    val p = Promise[Option[String]]()
    setHtml(getOrCreateDiv(LoadId), cviews.dialogs.html.DlgDemoSport(sportIds))
    val modalElem = gE(ModalId)
    modal = Modal(modalElem)

    sportIds.foreach { id =>
      val btn = dom.document.getElementById(s"$SportBtnPrefix-$id").asInstanceOf[dom.html.Element]
      if (btn != null) btn.onclick = (e: MouseEvent) => {
        e.preventDefault()
        p.trySuccess(Some(id))
        modal.hide()
      }
    }
    val cancelHandler = (e: MouseEvent) => { e.preventDefault(); p.trySuccess(None); modal.hide() }
    Seq(CancelId, CloseId).foreach { id => val b = gE(id, withWarning = false); if (b != null) b.onclick = cancelHandler }
    modalElem.addEventListener("hidden.bs.modal", (_: Event) => p.trySuccess(None))

    modal.show()
    p.future
