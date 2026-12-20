package dialogs

import scala.concurrent.{ Future, Promise }
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

import org.scalajs.dom.MouseEvent
import org.scalajs.dom.Event
import org.scalajs.dom.KeyboardEvent
import org.scalajs.dom.raw.HTMLElement

import base.*
import base.Bootstrap.*
import shared.BoxButton


object DlgMsgbox extends BaseDialog with JsWrapper:
  def name = PageNameTyp("DlgMsgbox")
  val LoadId:  HtmlId = genId(name)
  val ModalId: HtmlId = genId(name)
  val TitleId: HtmlId = genId(name)
  val BodyId:  HtmlId = genId(name)
  val CloseId: HtmlId = genId(name)
  val DetailsBtnId: HtmlId = genId(name)
  val DetailsId:    HtmlId = genId(name)
  val InputId:      HtmlId = genId(name)

  /**
   * Optionales Eingabefeld im Dialog (z. B. Bemerkung oder geplante Ansetzung eines Spiels).
   *
   * @param label     Beschriftung
   * @param value     Vorbelegung
   * @param maxLength Höchstlänge (nur Textfeld)
   * @param readOnly  nur anzeigen, nicht bearbeiten
   * @param kind      Art des Felds: "textarea" (mehrzeiliger Text) oder ein Typ von `<input>`, z. B. "datetime-local"
   * @param testId    Wert von data-testid
   */
  case class InputField(label: String, value: String, maxLength: Int, readOnly: Boolean = false,
                        kind: String = "textarea", testId: String = "msgbox-input")

  /** Inhalt der Eingabefelder beim Schließen des Dialogs (Reihenfolge wie übergeben). */
  private var inputValues: List[String] = Nil

  /**
   * HTML-Id des Eingabefelds an Position idx.
   *
   * @param idx Position (0 = erstes Feld)
   * @return Id
   */
  def inputId(idx: Int): String = if idx == 0 then InputId.id else s"${InputId.id}_$idx"

  var modal: Modal = null
  def render(param: String = ""): Boolean = true

  /**
   * Zeigt einen Fehler: nur den Fehlertext (Übersetzung von msgCode mit den Inserts in1/in2,
   * ohne Übersetzung die Inserts selbst). Code und CallStack erscheinen über den Button "Details".
   *
   * @param err     Der anzuzeigende Fehler.
   * @param context Optionale Einleitung, z. B. "Fehler beim Speichern".
   * @return Future mit dem gedrückten Button.
   */
  def showError(err: shared.basic.AppError, context: String = ""): Future[BoxButton] =
    if (err.msgCode == "tourney_limit_reached") return showLimitReached()
    val text = Messages.errText(err)
    val body = if (context.nonEmpty) s"$context:\n$text" else text
    show(body, gM("msgbox.errorTitle"), List(BoxButton.Close), Some((err.msgCode, err.callStack)))

  /**
   * Hinweis statt Fehler, wenn kein Turnier-Kontingent vorhanden ist: Kontingent kaufen (Preisseite) oder vom Verein
   * freischalten lassen.
   *
   * @return Future mit dem gedrückten Button (Ok = zur Preisseite).
   */
  def showLimitReached(): Future[BoxButton] =
    show(gM("tourney_limit_reached"), gM("msgbox.hintTitle"), List(BoxButton.Ok, BoxButton.Close),
         labels = Map(BoxButton.Ok -> gM("msgbox.toPricing"))).map { btn =>
      if (btn == BoxButton.Ok) pages.loadPage(pages.MainView.name, "pricing")
      btn
    }

  /**
   * Zeigt eine Meldung mit Buttons.
   *
   * @param body    Text
   * @param title   Titel
   * @param btns    Buttons in Anzeigereihenfolge
   * @param details optional (Code, CallStack), über den Button "Details" einblendbar
   * @param labels  optionale Beschriftungen einzelner Buttons statt des Standardtexts
   * @return Future mit dem gedrückten Button (Schließen = Cancel)
   */
  def show(body: String, title: String, btns: List[BoxButton], details: Option[(String, String)] = None,
           labels: Map[BoxButton, String] = Map()): Future[BoxButton] =
    open(body, title, btns, details, labels, Nil)

  /**
   * Zeigt eine Meldung mit einem Textfeld und Buttons.
   *
   * @param body   Text
   * @param title  Titel
   * @param btns   Buttons in Anzeigereihenfolge
   * @param input  Textfeld
   * @param labels optionale Beschriftungen einzelner Buttons statt des Standardtexts
   * @return Future mit dem gedrückten Button (Schließen = Cancel) und dem Inhalt des Textfelds
   */
  def showWithInput(body: String, title: String, btns: List[BoxButton], input: InputField,
                    labels: Map[BoxButton, String] = Map()): Future[(BoxButton, String)] =
    showWithInputs(body, title, btns, List(input), labels).map((btn, values) => (btn, values.headOption.getOrElse("")))

  /**
   * Zeigt eine Meldung mit mehreren Eingabefeldern und Buttons.
   *
   * @param body   Text
   * @param title  Titel
   * @param btns   Buttons in Anzeigereihenfolge
   * @param inputs Eingabefelder in Anzeigereihenfolge
   * @param labels optionale Beschriftungen einzelner Buttons statt des Standardtexts
   * @return Future mit dem gedrückten Button (Schließen = Cancel) und den Inhalten der Felder (Reihenfolge wie inputs)
   */
  def showWithInputs(body: String, title: String, btns: List[BoxButton], inputs: List[InputField],
                     labels: Map[BoxButton, String] = Map()): Future[(BoxButton, List[String])] =
    open(body, title, btns, None, labels, inputs).map(btn => (btn, inputValues))

  private def open(body: String, title: String, btns: List[BoxButton], details: Option[(String, String)],
                   labels: Map[BoxButton, String], inputs: List[InputField]): Future[BoxButton] =
    val p = Promise[BoxButton]()
    val f = p.future

    // init modal dialog, always copy and replace literal \n with real newlines
    val formattedBody = body.replace("\\n", "\n")
    setHtml(getOrCreateDiv(LoadId), cviews.dialogs.html.DlgMsgbox(title, formattedBody, btns, details, labels, inputs))
    inputValues = inputs.map(_.value)
    def readInput(): Unit =
      inputValues = inputs.indices.toList.map { i =>
        org.scalajs.dom.document.getElementById(inputId(i)) match
          case t: org.scalajs.dom.html.TextArea => t.value
          case in: org.scalajs.dom.html.Input   => in.value
          case _                                => inputs(i).value
      }
    modal = Modal(gE(ModalId))
    modal.show()

    // Details (Code, CallStack) ein-/ausblenden
    details.foreach { _ =>
      gE(DetailsBtnId).addEventListener("click", (e: MouseEvent) => gE(DetailsId).classList.toggle("d-none"))
    }

    gE(CloseId).addEventListener("click", (e: MouseEvent) => {
      if (!p.isCompleted) then p success BoxButton.Cancel
      modal.hide()      
    })

    for btn <- btns do
      gE(btn.getId).addEventListener("click", (e: MouseEvent) => {
        readInput()
        if (!p.isCompleted) then p success btn
        modal.hide()      
      })

    f.recover { case e: Exception =>  BoxButton.Cancel }