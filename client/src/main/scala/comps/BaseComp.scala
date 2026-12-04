package comps

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

import base.Messages
import base.Logging
import sourcecode.FullName

import shared.basic.AppError
import shared.DomTypes.HtmlId
import shared.DomTypes.genId
import base.JsWrapper

val compsMap = List(Navbar, Sidebar, ContextHeader).map(c => c.name -> c).toMap

abstract class BaseComp(using fn: FullName):
  export Logging.debug
  export Logging.error
  export Logging.warn
  export Logging.info
  export shared.PageNameTyp.PageName
  export shared.PageNameTyp
  export shared.DomTypes.HtmlId
  export shared.DomTypes.genId
  export shared.basic.AppError

  def name: PageName
  def render(param: String = ""): Boolean
  def renderAsync(param: String = ""): Future[Boolean] = Future(true)
  def handleEvent(elem: org.scalajs.dom.raw.HTMLElement, event: org.scalajs.dom.Event): Unit = {}
  
  /**
   * Allgemeiner Meldungstext (wie [[base.Messages.gM]]); hier verfügbar, damit Templates, die das Seiten-Objekt
   * importieren (z. B. `@import pages.Stage.StageAdmin.*`), ihn ohne weiteren Import nutzen können.
   *
   * @param key     Schlüssel, z. B. "btn.save"
   * @param inserts Werte für {0}, {1} …
   */
  def gM(key: String, inserts: String*): String = Messages.gM(key, inserts*)

  /**
   * Meldungstext dieser Seite bzw. Komponente: Schlüssel "<name>.<key>", z. B. in StageAdmin der Schlüssel "round.101"
   * → "StageAdmin.round.101". Ersetzt die frühere Schreibweise mit vorangestelltem "+" in gM.
   *
   * @param key     Schlüssel ohne Seitennamen
   * @param inserts Werte für {0}, {1} …
   */
  def gMP(key: String, inserts: String*): String = Messages.getMsg(s"${name}.${key}", inserts*)
  def getErr(err: AppError) = Messages.getErr(err)