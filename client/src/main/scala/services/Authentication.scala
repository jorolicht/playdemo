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

  /**
   * SHA-256 eines Textes als Hex-String (Web Crypto, siehe base.CryptoUtils; nur in sicherem Kontext, also https).
   *
   * @param text Text
   * @return Hash bzw. AppError, wenn Web Crypto nicht verfügbar ist
   */
  def sha256(text: String): FuEiErr[String] =
    Future(CryptoUtils.sha256(text)).flatten
      .map(hash => Right(hash): Either[AppError, String])
      .recover { case error => Left(AppError("", error.toString)) }
