package services



import shared.basic.Pickle._
import scala.scalajs.js
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue


import base.*
import shared.basic.*
import shared.model.*

trait Authentication extends ComWrapper: 

  def toBytes(hex: String): Seq[Byte] = hex.sliding(2, 2).map(Integer.parseInt(_, 16).toByte).toSeq

  def isEmailValid(email: String): Boolean = 
    import scala.util.matching.Regex
    val emailMatch = """([\w\.!#$%&*+/=?^_`{|}~-]+)@([\w]+)([\.]{1}[\w]+)+""".r 
    emailMatch.pattern.matcher(email).matches

  def isPasswordFormatValid(password: String): Boolean = 
    (password.length >= 6) && password.matches(".*[a-z].*") &&
    password.matches(".*[A-Z].*") && password.matches(".*[0-9].*")

  def sha256(text: String): FuEiErr[String]  = 
    js.Dynamic.global.sha256(text.asInstanceOf[js.Any]).asInstanceOf[js.Promise[String]]
      .toFuture
      .map { res => Right(res) }
      .recover { case error => Left(AppError("", error)) }
