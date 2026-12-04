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

object TestAuth extends Authentication with ComWrapper with JsWrapper:

  def exec(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    number match 
      case 1  => testBasic_sha256(group, number, param)
      case 2  => testBasic_checkPasswordFormat(group, number, param)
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
