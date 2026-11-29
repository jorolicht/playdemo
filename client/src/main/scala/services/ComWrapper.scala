package services

import org.scalajs.dom
import org.scalajs.dom.ext.Ajax
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.reflect.ClassTag
import shared.basic.Pickle._

import base.Global
import base.Logging.*
import base.*
import shared.basic.*


// PlayerApi - example of an authenticated API call using JWT token
// object PlayerApi:
//   def list()(using cw: ComWrapper): Future[Either[AppError,List[Player]]] =
//     AuthComWrapper.ajaxGetAuth[List[Player]](
//       "/wp-json/tourney/v1/players"
//     )

// Example usage of PlayerApi.list() - this would typically be called from a component or service that needs the player list
// PlayerApi.list().map {
//   case Right(players) =>
//     println(players)
//   case Left(err) =>
//     println(err)
// }

// Example of how to use the ComWrapper for an authenticated POST request
// case class CreatePlayer(name: String)
// case class Player(id: Int, name: String)

// AuthComWrapper.ajaxPostAuth[CreatePlayer, Player](
//   "/wp-json/tourney/v1/player",
//   data = CreatePlayer("Roger")
// )

object AuthComWrapper:

  def ajaxGetAuth[T](
      route: String,
      params: List[(String,String)] = Nil
  )(using cw: ComWrapper, r: Reader[T], ct: ClassTag[T]): Future[Either[AppError,T]] =

    JwtService.getToken.flatMap {
      case Right(token) =>
        cw.ajaxGet[T](
          route,
          params,
          hdrs = Map("Authorization" -> s"Bearer $token"),
          host = Global.homeUrl
        )
      case Left(err) =>
        Future.successful(Left(err))
    }

  def ajaxPostAuth[IN, OUT](
      route: String,
      params: List[(String,String)] = Nil,
      data: IN,
      hdrs: Map[String,String] = Map("Content-Type" -> "application/json")
  )(using cw: ComWrapper, r: Reader[OUT], ct: ClassTag[OUT], w: Writer[IN]): Future[Either[AppError, OUT]] =

    JwtService.getToken.flatMap {
      case Right(token) =>
        val headers = hdrs ++ Map("Authorization" -> s"Bearer $token")

        cw.ajaxPost[IN, OUT](
          route = route,
          params = params,
          data = data,
          hdrs = headers,
          host = Global.homeUrl
        )

      case Left(err) =>
        Future.successful(Left(err))
    }



trait ComWrapper: 

  /**
   * Gesperrtes Demo-Turnier (Server: demo_locked, wp-plugin/includes/demo.php): einmalig einen Hinweis zeigen, da
   * Änderungen sonst still verworfen würden.
   *
   * @param err Fehler der Anfrage.
   * @return derselbe Fehler.
   */
  protected def checkDemoLocked(err: AppError): AppError =
    if err.is("demo_locked") && !ComWrapper.demoLockedShown then
      ComWrapper.demoLockedShown = true
      dialogs.DlgMsgbox.show(base.Messages.gM("demo_locked"), base.Messages.gM("msgbox.hintTitle"), List(shared.BoxButton.Close))
    err

  /** True, wenn der Request an den Play-Server ginge, dieser aber nicht genutzt werden darf (siehe Global.usePlayServer). */
  private def isPlayServerBlocked(host: String): Boolean =
    host == Global.playUrl && !Global.usePlayServer

  /** Fehlerergebnis für einen unterdrückten Play-Server-Request. */
  private def playServerBlocked[OUT](route: String, name: String): Future[Either[AppError, OUT]] =
    debug(s"Play-Server-Aufruf unterdrückt: $route")
    Future.successful(Left(AppError("err00010.playserver.disabled", route, "", name)))

  def ajaxPost[IN, OUT](
    route: String,
    params: List[(String,String)],
    data: IN,
    hdrs: Map[String,String] =
      Map("Content-Type" -> "application/json", "X-WP-Nonce" -> Global.wpNonce),
    host: String = Global.playUrl,
    cred: Boolean = true
  )(
    using
      r: Reader[OUT],
      ct: ClassTag[OUT],
      w: Writer[IN]
  ): Future[Either[AppError, OUT]] =
      val name = route.split("/").lastOption.getOrElse("ajaxPost")
      if (isPlayServerBlocked(host)) return playServerBlocked(route, name)
      val jsonData = write(data)
      val dataStr = if (jsonData.length > 40) s"${jsonData.take(25)} ... ${jsonData.takeRight(10)}" else jsonData
      val finalHdrs = hdrs ++ Map(
        "Csrf-Token" -> "nocheck",
        "X-Requested-With" -> "XMLHttpRequest"
      )
      debug(
        s"ajaxPost -> route:$route " +
        s"params:${params.mkString(", ")} " +
        s"data:$dataStr " +
        s"hdrs:${finalHdrs.mkString(", ")}"
      )
      Ajax.post(genPath(host, route, params), jsonData, headers = finalHdrs, withCredentials = cred)
        .map(_.responseText).map(content => Return.decode[OUT](content) )
        .recover({
          // Recover from a failed error code into a successful future
          case dom.ext.AjaxException(req) => Left(checkDemoLocked(parseError(req.responseText, name)))   
          case _: Throwable               => Left(AppError("err00001.ajax.post", s"${route}/${params.mkString(":")}", "request status unknown", name))    
        })

  /** ajaxGet - basic wrapper for get requests   
   * @return either an error or a result type T 
   */
  def ajaxGet[T](route: String, params: List[(String,String)]=List(), hdrs: Map[String,String]=Map(), host: String = Global.playUrl)
                (using r: Reader[T], ct: ClassTag[T]): Future[Either[AppError,T]] =
    val name = route.split("/").lastOption.getOrElse("ajaxGet")
    if (isPlayServerBlocked(host)) return playServerBlocked(route, name)
    debug(s"ajaxGet -> route:${route} params:${params.mkString("=")} hdrs: ${hdrs.mkString("=")}")
    Ajax(
      method = "GET",
      url = genPath(host, route, params),
      data = "",
      timeout = 0,
      headers = hdrs,
      withCredentials = true,
      responseType = ""
    ).map(_.responseText)
      .map(content => parseJson[T](content).flatMap(res =>
        if (res == null || res.asInstanceOf[AnyRef] == null) {
          Left(AppError("err00009.ajax.get", s"${route}/${params.mkString(":")}", "response is null", name))
        } else {
          Right(res)
        }
      ))  
      .recover({
        case dom.ext.AjaxException(req) => Left(checkDemoLocked(parseError(req.responseText, name))) 
        case _: Throwable               => Left(AppError("err00009.ajax.get", s"${route}/${params.mkString(":")}", "request status unknown", name))   
    })

  /** ajaxDelete - basic wrapper for delete requests   
   * @return either an error or a result type T 
   */
  def ajaxDelete[T](route: String, params: List[(String,String)]=List(), hdrs: Map[String,String]=Map("X-WP-Nonce" -> Global.wpNonce), host: String = Global.homeUrl)
                   (using r: Reader[T], ct: ClassTag[T]): Future[Either[AppError,T]] =
    val name = route.split("/").lastOption.getOrElse("ajaxDelete")
    debug(s"ajaxDelete -> route:${route} params:${params.mkString("=")} hdrs: ${hdrs.mkString("=")}")
    Ajax(
      method = "DELETE", 
      url = genPath(host, route, params), 
      data = "", 
      timeout = 0, 
      headers = hdrs,
      withCredentials = true,
      responseType = ""
    ).map(_.responseText)
      .map(content => parseJson[T](content) )  
      .recover({
        case dom.ext.AjaxException(req) => Left(checkDemoLocked(parseError(req.responseText, name))) 
        case _: Throwable               => Left(AppError("err00010.ajax.delete", s"${route}/${params.mkString(":")}", "request status unknown", name))   
    })


  // genPath - encodes params to URL encoded 
  def genPath(host: String, route: String, params: List[(String,String)]): String = 
    val activeHost = if (host.trim.nonEmpty) {
      host
    } else {
      val isLocalhost = dom.window.location.hostname == "localhost" || dom.window.location.hostname == "127.0.0.1"
      if (isLocalhost) "/srv" else "http://backend:9500"
    }
    val urlParams = params.map(x => s"${x._1}=${x._2}").mkString("&") 
    if (params.isEmpty) s"${activeHost}${route}" else s"${activeHost}${route}?${urlParams}"

/** Zustand für ComWrapper (Hinweis auf gesperrtes Demo-Turnier nur einmal je Seitenaufruf). */
object ComWrapper:
  var demoLockedShown = false
