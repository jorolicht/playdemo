package comps

import org.scalajs.dom
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import base.*
import base.Messages.gM
import shared.model.*

/**
 * Editor für den Hallenplan in der Turnier-Administration (Reiter "Hallenplan", nur Cloud-Turniere der Website,
 * siehe doc/HallPlan.md).
 *
 * Bedienung auf dem Plan: Tippen auf eine freie Stelle setzt einen Tisch mit der nächsten freien Nummer, Ziehen
 * einer Marke verschiebt den Tisch, Antippen einer Marke öffnet die Eingabe der Nummer (leer = Tisch löschen).
 * Ohne Bild erzeugt "Raster" Tische in Reihen und Spalten. Das Bild wird sofort hochgeladen bzw. gelöscht
 * (tourney/v1/hall-plan), die Tische erst mit "Speichern" (save-aci).
 */
object HallPlanEditor:

  /** Bearbeiteter Plan (auch nicht gespeicherte Änderungen). */
  var plan: HallPlan = HallPlan()

  /** Turnier, zu dem [[plan]] gehört. */
  private var wpId: Int = 0

  /** Ungespeicherte Änderungen an den Tischen. */
  private var dirty: Boolean = false

  /** Ziehen einer Marke: Nummer, Startpunkt (Bildschirm) und aktuelle Position (Anteil). */
  private case class Drag(no: String, startX: Double, startY: Double, var x: Double, var y: Double, var moved: Boolean)
  private var drag: Option[Drag] = None

  /**
   * Übernimmt den gespeicherten Plan des Turniers (beim Öffnen des Reiters bzw. bei einem anderen Turnier).
   *
   * @param t     Turnier
   * @param force auch dann neu laden, wenn der Plan schon zu diesem Turnier gehört
   */
  def load(t: Tourney, force: Boolean): Unit =
    if force || wpId != t.wpId then
      wpId = t.wpId
      plan = Global.currentAci.hallPlan.getOrElse(HallPlan())
      dirty = false

  /** Zeichnet den Plan neu und bindet die Bedienung an. */
  private def renderCanvas(): Unit =
    val wrap = dom.document.getElementById("hall-plan-wrap")
    if wrap != null then
      wrap.innerHTML = cviews.comps.html.HallPlan(plan, editable = true).toString
      val canvas = dom.document.getElementById("hall-plan-canvas").asInstanceOf[dom.html.Div]
      if canvas != null then wireCanvas(canvas)
    val status = dom.document.getElementById("hall-plan-status")
    if status != null then
      status.textContent = gM("hallPlan.count", plan.tables.size.toString) + (if dirty then " · " + gM("hallPlan.unsaved") else "")

  /**
   * Position eines Zeigers als Anteil der Planfläche.
   *
   * @param canvas Planfläche
   * @param e      Zeiger-Ereignis
   * @return (x, y) jeweils 0..1
   */
  private def relPos(canvas: dom.html.Div, e: dom.PointerEvent): (Double, Double) =
    val r = canvas.getBoundingClientRect()
    (((e.clientX - r.left) / r.width).max(0).min(1), ((e.clientY - r.top) / r.height).max(0).min(1))

  /** Tippen, Ziehen und Antippen auf der Planfläche. */
  private def wireCanvas(canvas: dom.html.Div): Unit =
    canvas.addEventListener("pointerdown", (e: dom.PointerEvent) => {
      e.preventDefault()
      val marker = e.target.asInstanceOf[dom.Element].closest(".hall-table")
      val (x, y) = relPos(canvas, e)
      if marker != null then
        drag = Some(Drag(marker.getAttribute("data-no"), e.clientX, e.clientY, x, y, moved = false))
        marker.classList.add("dragging")
        canvas.asInstanceOf[scala.scalajs.js.Dynamic].setPointerCapture(e.pointerId)
      else
        plan = plan.place(plan.nextNo, x, y)
        dirty = true
        renderCanvas()
    })
    canvas.addEventListener("pointermove", (e: dom.PointerEvent) => {
      drag.foreach { d =>
        if math.abs(e.clientX - d.startX) + math.abs(e.clientY - d.startY) > 4 then d.moved = true
        if d.moved then
          val (x, y) = relPos(canvas, e)
          d.x = x; d.y = y
          val m = canvas.querySelector(".hall-table.dragging").asInstanceOf[dom.html.Div]
          if m != null then
            m.style.left = s"${x * 100}%"
            m.style.top = s"${y * 100}%"
      }
    })
    canvas.addEventListener("pointerup", (_: dom.PointerEvent) => {
      drag.foreach { d =>
        drag = None
        if d.moved then
          plan = plan.place(d.no, d.x, d.y)
          dirty = true
        else
          val answer = dom.window.prompt(gM("hallPlan.editPrompt", d.no), d.no)
          if answer != null then
            plan.rename(d.no, answer) match
              case Right(p)  => if p != plan then { plan = p; dirty = true }
              case Left(_)   => dom.window.alert(gM("hallPlan.duplicate", answer.trim))
        renderCanvas()
      }
    })
    canvas.addEventListener("pointercancel", (_: dom.PointerEvent) => { drag = None; renderCanvas() })

  /**
   * Meldung unter den Schaltflächen anzeigen.
   *
   * @param text  Text
   * @param error Fehler (rot) bzw. Erfolg (grün)
   */
  private def showMsg(text: String, error: Boolean): Unit =
    val el = dom.document.getElementById("hall-plan-msg")
    if el != null then
      el.textContent = text
      el.setAttribute("class", s"alert ${if error then "alert-danger" else "alert-success"} py-2 small mt-2 mb-0")

  /** Text zu einem Fehlercode des Servers (hallplan_type, hallplan_too_large, …). */
  private def errText(code: String): String =
    val key = s"hallPlan.err.$code"
    val msg = gM(key)
    if msg == key then gM("hallPlan.err.hallplan_save") else msg

  /** Übernimmt die Adresse des Hallenbilds in Editor und ACI. */
  private def setImage(url: String): Unit =
    plan = plan.copy(imageUrl = url)
    Global.currentAci = Global.currentAci.copy(hallPlan = Some(Global.currentAci.hallPlan.getOrElse(HallPlan()).copy(imageUrl = url)))

  /**
   * Bindet den Editor im Reiter "Hallenplan" an (nach dem Rendern der Seite).
   *
   * @param t        Turnier
   * @param rerender Seite neu zeichnen (nach Hochladen bzw. Löschen des Bilds)
   */
  def wire(t: Tourney, rerender: () => Unit): Unit =
    renderCanvas()
    def byId[T](id: String): T = dom.document.getElementById(id).asInstanceOf[T]
    val fileInput = byId[dom.html.Input]("hall-plan-file")
    val uploadBtn = byId[dom.html.Button]("hall-plan-upload-btn")
    if uploadBtn != null && fileInput != null then
      uploadBtn.onclick = (_: dom.Event) => { fileInput.value = ""; fileInput.click() }
      fileInput.onchange = (_: dom.Event) => {
        if fileInput.files.length > 0 then
          val file = fileInput.files(0)
          if !Seq("image/png", "image/jpeg", "image/webp").contains(file.`type`) then showMsg(errText("hallplan_type"), error = true)
          else if file.size > 5 * 1024 * 1024 then showMsg(errText("hallplan_too_large"), error = true)
          else
            uploadBtn.disabled = true
            services.TourneyDB.uploadHallPlan(t.wpId, file).map {
              case Right(url) => setImage(url); rerender()
              case Left(err)  => uploadBtn.disabled = false; showMsg(errText(err.msgCode), error = true)
            }
      }
    val delImgBtn = byId[dom.html.Button]("hall-plan-delete-image-btn")
    if delImgBtn != null then
      delImgBtn.onclick = (_: dom.Event) => {
        delImgBtn.disabled = true
        services.TourneyDB.deleteHallPlan(t.wpId).map {
          case Right(_)  => setImage(""); rerender()
          case Left(err) => delImgBtn.disabled = false; showMsg(errText(err.msgCode), error = true)
        }
      }
    val gridBtn = byId[dom.html.Button]("hall-plan-grid-btn")
    if gridBtn != null then
      gridBtn.onclick = (_: dom.Event) => {
        val rows = byId[dom.html.Input]("hall-plan-rows").value.toIntOption.getOrElse(0)
        val cols = byId[dom.html.Input]("hall-plan-cols").value.toIntOption.getOrElse(0)
        if rows < 1 || cols < 1 || rows > 20 || cols > 20 then showMsg(gM("hallPlan.gridInvalid"), error = true)
        else if plan.tables.isEmpty || dom.window.confirm(gM("hallPlan.gridConfirm")) then
          plan = plan.copy(tables = HallPlan.gridTables(rows, cols), grid = Some(HallGrid(rows, cols)))
          dirty = true
          renderCanvas()
      }
    val clearBtn = byId[dom.html.Button]("hall-plan-clear-btn")
    if clearBtn != null then
      clearBtn.onclick = (_: dom.Event) => {
        if plan.tables.nonEmpty && dom.window.confirm(gM("hallPlan.clearConfirm")) then
          plan = plan.copy(tables = Seq(), grid = None)
          dirty = true
          renderCanvas()
      }
    val saveBtn = byId[dom.html.Button]("hall-plan-save-btn")
    if saveBtn != null then
      saveBtn.onclick = (_: dom.Event) => {
        saveBtn.disabled = true
        val aci = Global.currentAci.copy(hallPlan = if plan.isEmpty && plan.grid.isEmpty then None else Some(plan))
        services.TourneyDB.saveAci(t.wpId, aci).map {
          case Right(_) =>
            dirty = false
            saveBtn.disabled = false
            renderCanvas()
            showMsg(gM("hallPlan.saved"), error = false)
          case Left(err) =>
            saveBtn.disabled = false
            showMsg(Messages.errText(err), error = true)
        }
      }
