package base

import org.scalajs.dom
import shared.basic.Pickle._
import scala.scalajs.js
import scala.concurrent.Future
import scala.collection.mutable.Map
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.js.JSON
import scala.scalajs.js.annotation.*

import Logging.*
import shared.basic.AppError
import services.ComWrapper

// atou - decode base64 encoded string to utf
def atou(text: String) = js.Dynamic.global.atou(text.asInstanceOf[js.Any]).asInstanceOf[String]
// utob - encode string to base64
def utob(b64: String) = js.Dynamic.global.utob(b64.asInstanceOf[js.Any]).asInstanceOf[String]

object Messages extends JsWrapper with ComWrapper:
  private var messages: Map[String, String] = Map (""->"")

  def initMsg(version: String, dataUrl: String, lang: String): Future[Boolean] =
    val isDebug = base.Logging.getLogLevel().contains("debug")
    messages = read[Map[String, String]](getLocalStorage("messages", "{}"))
    if (!isDebug && messages.isDefinedAt("app.version") && messages("app.version") == version) then
      debug("Took messages from local storage")
      Future(true)
    else
      loadConfigMsg(s"${dataUrl}msgs_${lang}.json").map {
        case Left(err)   => error(s"Loading messages from server: ${err}") ; false
        case Right(msgs) => 
          debug("Load new messages from server")
          setLocalStorage("messages", write[Map[String, String]](msgs)) 
          messages = msgs 
          true
      }

  /** getMsg
    *
    * @param key of message
    * @param args inserts to message
    */
  def getMsg(key: String, args: String*): String = 
    try
      var m = messages.getOrElse(sportKey(key), messages(key))
      args.zipWithIndex.foreach{ case(x,i) => m = m.replace(s"{${i}}",x) }
      withRatingName(m)
    catch { case _: Throwable => error(s"getMsg -> key:${key} args:${args.mkString(":")} not found"); key }

  /**
   * Schlüssel der Textvariante für die Sportart des geladenen Turniers (`<key>.<sportId>`, z. B. "StageInput.table.PB"
   * = "Court" statt "Tisch"); bei der Standard-Sportart der Schlüssel selbst. Fehlt die Variante, gilt der Text ohne
   * Zusatz.
   *
   * @param key Schlüssel
   * @return Schlüssel der Variante
   */
  private def sportKey(key: String): String =
    val t = try services.TourneyDB.tourney catch { case _: Throwable => null }
    val sportId = if t == null then shared.sport.Sports.DefaultId else t.category.sportId
    if sportId == shared.sport.Sports.DefaultId then key else s"${key}.${sportId}"

  /**
   * Ersetzt „TTR“ durch den Namen der Spielstärke der Sportart des geladenen Turniers (z. B. „DUPR“ bei Pickleball),
   * damit die Meldungstexte für alle Sportarten gelten.
   *
   * @param m Meldungstext
   * @return Text mit dem Namen der Spielstärke
   */
  private def withRatingName(m: String): String =
    if !m.contains("TTR") then m
    else
      val name = try SportText.ratingName catch { case _: Throwable => "TTR" }
      if name.isEmpty || name == "TTR" then m else m.replaceAll("\\bTTR\\b", name)

  /**
   * Allgemeiner Meldungstext. Seitenbezogene Texte über `gMP` der Seite bzw. Komponente (comps.BaseComp); ein
   * Schlüssel mit "+" (frühere Schreibweise) wird hier nicht aufgelöst und als Warnung gemeldet.
   *
   * @param key     Schlüssel, z. B. "btn.save"
   * @param inserts Werte für {0}, {1} …
   */
  def gM(key: String, inserts: String*): String =
    if key.startsWith("+") then warn(s"gM -> Seitenschlüssel '$key' ohne Seite; gMP verwenden")
    getMsg(key, inserts*)


  /** getErr
    *
    * @param err
    */
  def getErr(err: AppError): String = 
    try messages(err.msgCode).replace(s"{0}", err.in1).replace(s"{1}", err.in2)
    catch { case _: Throwable => error(s"getErr -> key:${err.msgCode} in1:${err.in1} in2:${err.in2} not found"); err.msgCode }     

  /**
   * Anzeigetext eines Fehlers (Fehlerdialog, Hinweise): Meldungstext zu msgCode mit den Inserts; ohne Meldungstext
   * der Text des Servers (in1/in2, bei WordPress-Fehlern dessen message); ohne beides "Unbekannter Fehler (Code)".
   * Siehe doc/API.md Abschnitt 14.
   *
   * @param err Fehler
   * @return Text für den Nutzer, nie der nackte Code
   */
  def errText(err: AppError): String =
    if messages.contains(err.msgCode) then getErr(err)
    else Seq(err.in1, err.in2).filter(_.trim.nonEmpty).mkString("\n") match
      case ""      => gM("error.unknown", err.msgCode)
      case inserts => inserts



  def loadConfigMsg(jsFile: String): Future[Either[AppError, Map[String, String]]] = {

    val cacheBustedFile = if (base.Logging.getLogLevel().contains("debug")) {
      val timestamp = new scala.scalajs.js.Date().getTime().toLong
      if (jsFile.contains("?")) s"$jsFile&t=$timestamp" else s"$jsFile?t=$timestamp"
    } else {
      jsFile
    }

    val fetchOptions = new dom.RequestInit {
      method = dom.HttpMethod.GET
      // 'reload' zwingt den Browser, die Datei vom Server zu holen,
      // ohne den Cache zu beachten.
      cache = dom.RequestCache.reload 
    }

    // Die Hauptlogik muss im Future bleiben, um asynchrone Fehler zu fangen
    dom.fetch(cacheBustedFile, fetchOptions)
      .toFuture
      .flatMap { response =>
        // --- 1. HTTP-Status prüfen ---
        if (!response.ok) {
          // Fehler asynchron zurückgeben (z.B. bei 404 Not Found)
          Future.successful(Left(AppError(s"HTTP-Fehler ${response.status} beim Laden von $jsFile")))
        } else {
          // Response-Body als Text lesen
          response.text().toFuture
        }
      }
      .flatMap {
        case Left(error) => Future.successful(Left(error)) // Fehler aus dem Response-Check weiterleiten
        case jsonString: String =>
          // --- 2. JSON-Parsing mit try-catch ---
          try {
            val configMap = read[Map[String, String]](jsonString)
            Future.successful(Right(configMap))
          } catch {
            // Parsing-Fehler asynchron zurückgeben
            case e: Exception =>
              Future.successful(Left(AppError(s"Parsing-Fehler in $jsFile: ${e.getMessage}")))
          }
      }
      // --- 3. Generische Fehlerbehandlung (z.B. Netzwerkfehler) ---
      .recover {
        case e: Throwable =>
          Left(AppError(s"Unerwarteter Fehler beim Fetch: ${e.getMessage}"))
      }
  }