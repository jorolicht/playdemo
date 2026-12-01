package addon

import java.util.UUID
import cats.data.EitherT
import cats.syntax.all._  
import scala.util.control.NonFatal
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

import shared.model.User
import shared.basic.*
import base.*
import services.*

val authMode: AuthMode = AuthMode.AppPassword
val wpUserName: String = "robert"

def getTokenInfo(using cw: ComWrapper): Future[Either[AppError, String]] =

    // 1. Credentials zusammenbauen
    val credentials = s"${Global.wpUserName}:${Global.wpAppPassword}"

    // 2. Base64 Kodierung (Sicherstellen, dass keine Newlines entstehen)
    // In Scala.js / Browser-Umfeld kann man auch 'btoa' nutzen, 
    // aber java.util.Base64 ist in Scala 3 meist stabiler.
    val basicAuth = java.util.Base64.getEncoder.encodeToString(credentials.getBytes("UTF-8"))

    println(s"1. Credentials: $credentials")
    println(s"2. Sending Auth Header: Basic $basicAuth")

    cw.ajaxPost[Map[String, String], JwtResponse](
        route = "/wp-json/tourney/v1/get-jwt-token",
        params = Nil,
        data = Map.empty, // Leer lassen, da curl auch keinen Body sendet
        hdrs = Map(
            "Authorization" -> s"Basic $basicAuth"
        ),
        host = Global.homeUrl,
        cred = false
    ).map {
        case Right(resp) =>
            val token = resp.token
            printTokenInfo(token)
            Right("Token info printed to console")
        case Left(err) =>
            Left(err)
    }


  
def printTokenInfo(token: String): Unit =
  try
      val parts = token.split("\\.")

      if parts.length < 2 then
        println("JWT Debug: invalid token format")
        return

      val headerJson = new String(java.util.Base64.getUrlDecoder.decode(parts(0)), "UTF-8")
      val payloadJson = new String(java.util.Base64.getUrlDecoder.decode(parts(1)), "UTF-8")

      println("---- JWT DEBUG ----")
      println(s"header : $headerJson")
      println(s"payload: $payloadJson")

      JwtService.decodePayload(token).foreach { p =>
        val now = System.currentTimeMillis() / 1000
        val ttl = p.exp - now

        println(s"user_id : ${p.user_id}")
        println(s"issued  : ${p.iat}")
        println(s"expires : ${p.exp}")
        println(s"ttl(sec): $ttl")
      }

      println("-------------------")

  catch
      case NonFatal(e) =>  println(s"JWT Debug failed: ${e.getMessage}")    



object TestAuth extends Authentication with ComWrapper with JsWrapper:

  def exec(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    number match 
      case 1  => testBasic_sha256(group, number, param)
      case 2  => testBasic_checkPasswordFormat(group, number, param)
      case 10 => testBasic_getJwt(group, number, param)
      case _ => 
        addOutput(s"FAILED: ${group}-Test:${number} param:${param} unknown test number")
        Future(Left(AppError("unknonw test number")))
        
  // Konsole: test --group auth --number 1 --param simple
  def testBasic_sha256(group: String, number: Int, param: String): Future[Either[AppError, String]] =   
    sha256(param).map { 
      case Left(error)  =>
        addOutput(s"${param} Error: ${error}") 
        Left(error)
      case Right(hash) =>  
        addOutput(s"${param} hash: ${hash}")
        Right(s"FINISHED: ${group}-Test:${number} param:${param}")
    }

  // Konsole: test --group auth --number 2 --param simple  
  def testBasic_checkPasswordFormat(group: String, number: Int, param: String): Future[Either[AppError, String]] =                   
    if (isPasswordFormatValid(param)) then
      addOutput(s"password: ${param} valid")  
    else
      addOutput(s"password: ${param} invalid")
    Future(Right(s"FINISHED: ${group}-Test:${number} param:${param}"))

  // Konsole: test --group auth --number 10 --param <Anwendungspasswort>
  /** Holt ein JWT per Basic-Auth; das WordPress-Anwendungspasswort wird als `param` übergeben (steht nicht im Code). */
  def testBasic_getJwt(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val NAME = "testBasic_getJwt"

    //Global.authMode = AuthMode.AppPassword
    Global.authMode = AuthMode.Nonce
    Global.wpUserName = wpUserName
    Global.wpAppPassword = param

    object DefaultComWrapper extends ComWrapper
    given ComWrapper = DefaultComWrapper

    getTokenInfo.map {
      case Left(err)   => addOutput(s"ERROR: ${err}");       Left(err)
      case Right(res)  => addOutput(s"RESULT: res->${res}"); Right(s"FINISHED ${NAME}: ${group}-Test:${number} param:${param}")
    } 

   

