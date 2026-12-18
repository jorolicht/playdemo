package services

import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import org.scalajs.dom
import shared.BoxButton
import base.{Global, Logging}
import base.Messages.gM

/**
 * Übernahme der lokal im Browser gespeicherten Daten (localStorage, z. B. lokale Turniere) von der früheren Adresse der
 * Website nach einem Domainwechsel (turnier-service.info → joroli.de).
 *
 * Ein Browser liest den localStorage nur für den eigenen Origin. Deshalb öffnet die App die Übergabeseite
 * `<Global.legacyUrl>/umzug/` als Popup; diese liest den localStorage der alten Adresse und schickt ihn per
 * `postMessage` an genau diesen Origin zurück (server/docker/prod/umzug/index.html). Angeboten wird die Übernahme nur
 * nach einer Weiterleitung von der alten Adresse (Parameter `?from=ts`) und nur einmal je Browser.
 */
object Migration:

  /** Markiert, dass die Übernahme angeboten wurde (übernommen oder abgelehnt). */
  private val DoneKey = "tourney_migration_done"

  /** Schlüssel, die nicht übernommen werden (Zwischenspeicher, Einstellungen der Diagnose). */
  private val SkipKeys = Set("messages", "LogLevel", "CmdHistory", DoneKey)

  /** Kennung der Nachricht der Übergabeseite. */
  private val MessageType = "tourney-migrate"

  /** Wartezeit auf die Antwort der Übergabeseite in Millisekunden. */
  private val TimeoutMs = 20000

  /**
   * Prüft beim Start, ob die Seite über die frühere Adresse aufgerufen wurde (`?from=ts`), entfernt den Parameter aus
   * der Adresse und bietet die Übernahme an, falls sie in diesem Browser noch nicht angeboten wurde.
   */
  def checkOnStart(): Unit =
    val query = new dom.URLSearchParams(dom.window.location.search)
    if Global.fws && Global.legacyUrl.nonEmpty && query.get("from") == "ts" then
      removeFromParam(query)
      if dom.window.localStorage.getItem(DoneKey) == null then offer()

  /**
   * Entfernt den Parameter `from` aus der Adresse, ohne die Seite neu zu laden.
   *
   * @param query Parameter der aktuellen Adresse.
   */
  private def removeFromParam(query: dom.URLSearchParams): Unit =
    query.delete("from")
    val rest = query.toString
    val loc  = dom.window.location
    dom.window.history.replaceState(null, "", loc.pathname + (if rest.nonEmpty then "?" + rest else "") + loc.hash)

  /** Fragt nach, ob die lokalen Daten der früheren Adresse übernommen werden sollen. */
  private def offer(): Unit =
    val host = new dom.URL(Global.legacyUrl).host
    dialogs.DlgMsgbox.show(gM("migration.prompt", host), gM("migration.title"), List(BoxButton.Yes, BoxButton.No)).map {
      case BoxButton.Yes => fetchFromLegacy()
      case _             => dom.window.localStorage.setItem(DoneKey, "declined")
    }

  /**
   * Öffnet die Übergabeseite als Popup und wartet auf ihre Nachricht. Angenommen wird nur eine Nachricht vom Origin der
   * früheren Adresse mit der Kennung MessageType.
   */
  private def fetchFromLegacy(): Unit =
    val legacyOrigin = new dom.URL(Global.legacyUrl).origin
    val target       = js.URIUtils.encodeURIComponent(dom.window.location.origin)
    val popup        = dom.window.open(s"$legacyOrigin/umzug/?to=$target", "tourney_migration", "width=480,height=360")
    var done         = false
    lazy val listener: js.Function1[dom.MessageEvent, Unit] = (e: dom.MessageEvent) =>
      val msg = e.data.asInstanceOf[js.Dynamic]
      if !done && e.origin == legacyOrigin && !js.isUndefined(msg) && msg != null &&
         (msg.selectDynamic("type"): Any) == MessageType then
        done = true
        dom.window.removeEventListener("message", listener)
        if popup != null then popup.close()
        receive(msg.selectDynamic("data"))
    dom.window.addEventListener("message", listener)
    dom.window.setTimeout(() =>
      if !done then
        done = true
        dom.window.removeEventListener("message", listener)
        dialogs.DlgMsgbox.show(gM("migration.failed", new dom.URL(Global.legacyUrl).host), gM("migration.title"), List(BoxButton.Ok))
    , TimeoutMs)

  /**
   * Prüft die empfangenen Daten (Objekt aus Zeichenketten) und schreibt sie in den localStorage. Liegt hier schon ein
   * lokales Turnier, wird vorher nachgefragt.
   *
   * @param data Inhalt des localStorage der früheren Adresse.
   */
  private def receive(data: js.Dynamic): Unit =
    val entries =
      if js.isUndefined(data) || data == null || js.typeOf(data) != "object" then Map.empty[String, String]
      else data.asInstanceOf[js.Dictionary[js.Any]].toMap.collect {
        case (k, v) if !SkipKeys.contains(k) && js.typeOf(v) == "string" => k -> v.asInstanceOf[String]
      }
    if entries.isEmpty then
      dom.window.localStorage.setItem(DoneKey, "empty")
      dialogs.DlgMsgbox.show(gM("migration.empty"), gM("migration.title"), List(BoxButton.Ok))
    else
      val existing = dom.window.localStorage.getItem("App.demo_tourney")
      if existing != null && entries.get("App.demo_tourney").exists(_ != existing) then
        dialogs.DlgMsgbox.show(gM("migration.overwrite"), gM("migration.title"), List(BoxButton.Yes, BoxButton.No)).map {
          case BoxButton.Yes => store(entries)
          case _             => dom.window.localStorage.setItem(DoneKey, "declined")
        }
      else store(entries)

  /**
   * Schreibt die Einträge, merkt die Übernahme und lädt die Startseite neu (mit den übernommenen Daten).
   *
   * @param entries Schlüssel und Werte des localStorage der früheren Adresse.
   */
  private def store(entries: Map[String, String]): Unit =
    entries.foreach((k, v) => dom.window.localStorage.setItem(k, v))
    dom.window.localStorage.setItem(DoneKey, "done")
    Logging.info(s"Migration: ${entries.size} Einträge übernommen")
    dialogs.DlgMsgbox.show(gM("migration.done"), gM("migration.title"), List(BoxButton.Ok)).map { _ =>
      dom.window.location.reload()
    }
