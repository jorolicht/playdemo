package dialogs

import scala.concurrent.{ Future, Promise }
import org.scalajs.dom
import org.scalajs.dom.MouseEvent

import base.*
import base.Bootstrap.*

/**
 * Dialog „Aufgabe / kampflos“ zu einem Spiel der Ergebniseingabe (siehe [[shared.format.Walkover]]): Aufgabe während
 * des Spiels (mit den Punkten des Aufgebenden im laufenden Satz) bzw. nicht angetreten, jeweils für Spieler A oder B,
 * oder Kennzeichnung entfernen.
 */
object DlgWalkover extends BaseDialog with JsWrapper:

  /** Name des Dialogs. */
  def name = PageNameTyp("DlgWalkover")

  val LoadId:   HtmlId = genId(name)
  val ModalId:  HtmlId = genId(name)
  val PointsId: HtmlId = genId(name)
  val ErrorId:  HtmlId = genId(name)
  val OkId:     HtmlId = genId(name)

  /**
   * Auswahl im Dialog.
   *
   * @param wo     Kennzeichnung "ret:A", "wo:B" … oder "" (entfernen)
   * @param points Punkte des Aufgebenden im laufenden Satz
   */
  case class Choice(wo: String, points: Int)

  /** Kein eigenes Rendern, der Inhalt entsteht in [[show]]. */
  def render(param: String = ""): Boolean = true

  /**
   * Zeigt den Dialog.
   *
   * @param nameA      Spieler bzw. Paar A
   * @param nameB      Spieler bzw. Paar B
   * @param current    aktuelle Kennzeichnung (vorausgewählt)
   * @param showPoints Eingabe der Punkte im laufenden Satz anbieten (Spiel noch ohne Ergebnis)
   * @param check      prüft die Auswahl; Some(Fehlertext) lässt den Dialog offen
   * @return Auswahl oder None bei Abbruch
   */
  def show(nameA: String, nameB: String, current: String, showPoints: Boolean, check: Choice => Option[String]): Future[Option[Choice]] =
    val p = Promise[Option[Choice]]()
    setHtml(eE(LoadId, "span"), cviews.dialogs.html.DlgWalkover(nameA, nameB, current, showPoints))
    val modal = Modal(gE(ModalId))
    gE(ModalId).addEventListener("hidden.bs.modal", (_: dom.Event) => if !p.isCompleted then p.success(None))
    gE(OkId).onclick = (_: MouseEvent) =>
      val sel    = Option(dom.document.querySelector("input[name='dlg-walkover-kind']:checked")).map(_.asInstanceOf[dom.html.Input].value).getOrElse("")
      val points = Option(gE(PointsId, false)).flatMap(_.asInstanceOf[dom.html.Input].value.trim.toIntOption).getOrElse(0)
      val choice = Choice(sel, points)
      check(choice) match
        case Some(msg) =>
          val err = gE(ErrorId)
          err.textContent = msg
          err.classList.remove("d-none")
        case None =>
          if !p.isCompleted then p.success(Some(choice))
          modal.hide()
    modal.show()
    p.future
