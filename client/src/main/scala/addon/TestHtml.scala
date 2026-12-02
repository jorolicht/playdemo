package addon

import shared.basic.Pickle._

import base.*
import pages.*
import shared.basic.*
import shared.model.*
import shared.*

import services.Authentication

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import shared.basic.Pickle.{ReadWriter => RW, macroRW}

import cviews.pages.html.Welcome

object TestHtml extends BasePage with Authentication with JsWrapper:
  def name = PageNameTyp("TestHtml")
  def render(param: String = ""): Boolean = true

  def exec(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    number match 
      case 1 => testHtml_welcome(group, number, param)
      case 2 => testHtml_renderError(group, number, param)

      case _ => 
        addOutput(s"FAILED: ${group}-Test:${number} param:${param} unknown test number")
        Future(Left(AppError("unknonw test number")))

 
  // Konsole: test --group html --number 1 --param TestString
  def testHtml_welcome(group: String, number: Int, param: String): Future[Either[AppError, String]] = 
    val NAME = "testHtml_welcome"
    //setMain(s"""<div class='d-flex mt-5 justify-content-center'><h5>${param}</h5></div>""")
    setMain(Welcome("Robert", "Joe"))

    Future(Right(s"FINISHED ${NAME}: ${group}-Test:${number} param:${param}"))

    

  /**
   * Test 2: Fehler beim Zeichnen auslösen (Inhalt wirft eine Ausnahme); setMain zeigt den Hinweis
   * (data-testid="render-error") und schreibt Meldung und Stack in die Browser-Konsole.
   * Konsole: test --group html --number 2 [--param Text]
   */
  def testHtml_renderError(group: String, number: Int, param: String): Future[Either[AppError, String]] =
    val text = if param.trim.nonEmpty then param.trim else "Testfehler"
    setMain[String](throw new IllegalStateException(text))
    addOutput(s"setMain mit Ausnahme '$text' aufgerufen")
    Future(Right(s"FINISHED: ${group}-Test:${number}"))

