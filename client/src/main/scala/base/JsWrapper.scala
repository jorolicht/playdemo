package base

import scala.scalajs.js

import scala.scalajs.js.annotation.*
import org.scalajs.dom
import org.scalajs.dom.HTMLElement
import shared.DomTypes.HtmlId
import shared.MainIds.*
import shared.basic.*
import Logging.*
import shared.MainIds

trait JsWrapper:

  /**
   * Lädt Cloudflare Turnstile bei Bedarf (erst hier, nicht beim Seitenaufruf) und rendert alle noch leeren
   * `.cf-turnstile`-Elemente; beim ersten Aufruf sobald das Script geladen ist.
   */
  def triggerTurnstile(): Unit =
    def renderAll(): Unit =
      try {
        val ts = js.Dynamic.global.turnstile
        if (!js.isUndefined(ts) && ts != null) {
          val elements = dom.document.getElementsByClassName("cf-turnstile")
          for (i <- 0 until elements.length) {
            val el = elements(i).asInstanceOf[dom.html.Div]
            if (el.childNodes.length == 0) {
              val sitekey = el.getAttribute("data-sitekey")
              if (sitekey != null && sitekey.nonEmpty) {
                ts.render(el, js.Dynamic.literal("sitekey" -> sitekey))
              }
            }
          }
        }
      } catch { case _: Exception => () }

    try {
      if (dom.document.getElementById("cloudflare-turnstile-script") == null) {
        val script = dom.document.createElement("script").asInstanceOf[dom.html.Script]
        script.id = "cloudflare-turnstile-script"
        script.src = "https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit"
        script.async = true
        script.onload = (_: dom.Event) => renderAll()
        dom.document.body.appendChild(script)
      } else {
        // Script schon da (bzw. noch im Laden): nach dem Rendern des Templates zeichnen
        dom.window.setTimeout(() => renderAll(), 100)
      }
    } catch { case _: Exception => () }

  def newUuidString: String = js.Dynamic.global.crypto.randomUUID().asInstanceOf[String]
// Ergebnis: "4a080829-d602-4660-848e-7164b4c73229"

  def idExists(name: HtmlId): Boolean = dom.document.getElementById(name.id) != null

  def getOrCreateDiv(id: HtmlId, parent: dom.Element = dom.document.body): HTMLElement =
    dom.document.getElementById(id.id) match
      case elem: HTMLElement =>
        elem

      case _ =>
        val div = dom.document.createElement("div").asInstanceOf[HTMLElement]
        div.id = id.id
        div.classList.add("tourney-bs")   // Bereich der Styles im Embed-Plugin (Dialoge liegen außerhalb der App in <body>)
        parent.appendChild(div)
        div

  /** getLocalStorage
    *
    * @param name of storage element
    */
  def getLocalStorage(name: String, default: String =""): String = 
    try 
      val s = dom.window.localStorage.getItem(s"${Global.localStoragePrefix}${name}") 
      if (s == null) || (s == "" ) then default else s
    catch { case _: Throwable => error(s"getLocalStorage -> name:${Global.localStoragePrefix}${name}"); "" }

  /** setLocalStorage
    *
    * @param name of storage element
    * @param content new valueo storage element
    */
  def setLocalStorage(name: String, content: String): Unit = 
    try dom.window.localStorage.setItem(s"${Global.localStoragePrefix}${name}", content)
    catch { case _: Throwable => error(s"setLocalStorage -> name:${Global.localStoragePrefix}${name} content:${content.take(10)}") }
    
  def displayProperty(visible: Boolean): String = if (visible) "block" else "none"

  def gE(id: HtmlId, withWarning: Boolean=true):HTMLElement = 
    try 
      val elem = dom.document.getElementById(id.id).asInstanceOf[HTMLElement]
      if (elem == null && withWarning) warn(s"gE -> id:${id.id} null")
      elem
    catch { case _: Throwable => error(s"gE -> id:${id.id}"); null } 


  /* eE ensures Element (eE) with id exists, otherwise creates it and appends to parent */
  def eE[T <: dom.Element](
    id: HtmlId,
    tag: String,
  ): T = {
    val parent = gE(MainIds.DynContentId)
    val existing = gE(id, withWarning = false)

    if (existing != null) {
      existing.asInstanceOf[T]
    } else {
      println(s"eE -> creating element with id: ${id.id} and tag: ${tag}")
      val el = dom.document.createElement(tag).asInstanceOf[T]
      el.id = id.id
      parent.appendChild(el)
      el.asInstanceOf[T]
    }
  }
  /* isEmpty checks if element is empty (no child nodes or only whitespace) */
  def isEmpty(el: dom.html.Element): Boolean =
    el.childNodes.length == 0 || el.textContent.trim.isEmpty

  def setVisible(elem: HTMLElement, visible: Boolean) = 
    try elem.style.setProperty("display", displayProperty(visible))
    catch { case _: Throwable => error(s"setVisible -> elem:${elem} visible:${visible}") }


  /**
   * Fehler beim Erzeugen von HTML (meist eine Ausnahme in einem Twirl-Template): Typ, Meldung und Stack in die
   * Browser-Konsole schreiben (unabhängig vom Log-Level) und statt des Inhalts einen Hinweis für den Nutzer liefern.
   *
   * @param where Aufrufstelle, z. B. "setMain"
   * @param e     Ausnahme
   * @return HTML des Hinweises (data-testid="render-error")
   */
  def renderFailure(where: String, e: Throwable): String =
    val msg = s"${e.getClass.getName}: ${Option(e.getMessage).getOrElse("")}"
    error(s"$where -> $msg")
    dom.console.error(s"$where -> $msg\n" + e.getStackTrace.take(15).mkString("\n  at "))
    val text = Messages.gM("error.render", msg)
      .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    s"""<div class="alert alert-danger m-3" role="alert" data-testid="render-error"><i class="bi bi-exclamation-triangle me-2"></i>$text</div>"""

  /** setHtml
    *
    * @param elem    - HTMLElement
    * @param content - html content of element
    */
  def setHtml[C](elem: HTMLElement, content: => C = ""): Unit = {
    val value = try content match 
      case _:String => content.asInstanceOf[String]
      case _        => content.toString
    catch { case e: Throwable => renderFailure(s"setHtml(${Option(elem).map(_.id).getOrElse("null")})", e) }
    
    try    elem.innerHTML = value
    catch { case _: Throwable => 
      if   (elem == null) error(s"setHtml -> elem:null content: ${value.take(10)}") 
      else error(s"setHtml -> elem.id:${elem.id} content: ${value.take(10)}") 
    }
  }

  /** setMain
    *
    * @param content - html content or string content
    */
  def setMain[C](content: => C = ""): Boolean = 
    val elem = gE(ContentId)
    val value = try content match 
      case _:String => content.asInstanceOf[String]
      case _        => content.toString
    catch { case e: Throwable => renderFailure("setMain", e) }
    
    try   { elem.innerHTML = value; true }
    catch { case _: Throwable => 
      if   (elem == null) error(s"setMain -> elem:null content: ${value.take(10)}") 
      else error(s"setMain -> content: ${value.take(10)}")
      false
    }  


  def insertHtml[C](elem: HTMLElement, pos: String, content: C): Unit = 
    try content match 
      case _:play.twirl.api.Html => elem.insertAdjacentHTML(pos, content.toString)
      case _:String              => elem.insertAdjacentHTML(pos, content.asInstanceOf[String])
    catch { case _: Throwable => error(s"insertHtml -> elem:${elem.id} pos:${pos} content:${content.toString.take(10)}") } 

  /**
    * getData read data attribute from Html element 
    *
    * @param elem
    * @param name
    * @param default
    * @return
    */
  def getData[A](elem: HTMLElement, name: String, default: A): A = 
    try default match 
      case _:Int     => elem.getAttribute(s"data-${name}").toIntOption.getOrElse(default.asInstanceOf[Int]).asInstanceOf[A]
      case _:Long    => elem.getAttribute(s"data-${name}").toLongOption.getOrElse(default.asInstanceOf[Long]).asInstanceOf[A]
      case _:String  => 
        val attr = elem.getAttribute(s"data-${name}")
        (if (attr == null) default else attr).asInstanceOf[A]
      case _:Boolean => (elem.getAttribute(s"data-${name}").asInstanceOf[String].toBooleanOption.getOrElse(false)).asInstanceOf[A]
      case _         => { info(s"getData -> elem:${elem.id} name:${name} default: ${default}"); default }
    catch { case _: Throwable => error(s"getData -> elem:${elem.id} name:${name} default:${default}"); default }

  def setData[A](elem: HTMLElement, attr: String, value: A) = 
    try elem.setAttribute(s"data-${attr}", value.toString)
    catch { case _: Throwable => error(s"setData -> elem:${elem.id} attribute:${attr} value:${value}") }
    

  def addClass(elem: HTMLElement, _class: String*): Unit = 
    try _class.foreach(cValue => elem.classList.add(cValue))
    catch { case _: Throwable => error(s"addClass -> elem:${elem.id} class:${_class}") } 


  def removeClass(elem: HTMLElement, _class: String*): Unit = 
    try _class.foreach(cValue => elem.classList.remove(cValue))
    catch { case _: Throwable => error(s"removeClass -> elem:${elem.id} class:${_class}") } 

  def changeClass(elem: HTMLElement, check: Boolean, _class: String*): Unit =   
    if (check) addClass(elem, _class:_*) else removeClass(elem, _class:_*) 

  def toggleClass(elem: HTMLElement, _class: String): Unit = 
    try elem.classList.toggle(_class)
    catch { case _: Throwable => error(s"toggleClass -> elem:${elem.id} class:${_class}") }   


  /**
    * getInput read input value from Html input element 
    *
    * @param name
    * @param defVal
    * @return
    */
  def getInput[R](elem: HTMLElement, defVal: R = ""): R = 
    try defVal match
      case _:Boolean => elem.asInstanceOf[dom.html.Input].checked.asInstanceOf[R]
      case _:Int     => elem.asInstanceOf[dom.html.Input].value.toIntOption.getOrElse(defVal).asInstanceOf[R]
      case _:Long    => elem.asInstanceOf[dom.html.Input].value.toLongOption.getOrElse(defVal).asInstanceOf[R]
      case _:String  => { val in = elem.asInstanceOf[dom.html.Input].value.asInstanceOf[R]; if (in=="") defVal else in }  
      case _         => error(s"getInput -> elem: ${elem} defVal: ${defVal}"); defVal
    catch { case _: Throwable => error(s"getInput -> elem:${elem} defVal:${defVal}"); defVal }


  def setInput(elem: HTMLElement, text: String): Unit =
    try elem.asInstanceOf[dom.html.Input].value = text
    catch { case _: Throwable => error(s"setInput -> elem:${elem.id}") }





  /**
   * Liest den Wert eines spezifischen Cookies aus dem Browser.
   * @param name Der Name des Cookies (z. B. "tourney_lang").
   * @return Der Wert des Cookies als Option[String].
   */
  def getCookie(name: String): Option[String] = {
    // Greift auf das document.cookie Property zu
    val x = dom.document.cookie.split(';')
    println(s"Cookie Result: ${x.mkString(":")}")
    dom.document.cookie.split(';').map(_.trim).collectFirst {
      case s if s.startsWith(s"$name=") => s.substring(s"$name=".length)
    }
  }   