package pages

import org.scalajs.dom
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import base.*
import shared.model.*
import shared.basic.Pickle.*

object Certificate extends BasePage with JsWrapper with services.ComWrapper:
  def name = PageNameTyp("Certificate")

  case class WpContent(rendered: String) derives ReadWriter
  case class WpTitle(rendered: String) derives ReadWriter
  case class WpPage(id: Int, parent: Int, title: WpTitle, content: WpContent) derives ReadWriter

  /** Mitgelieferte Designs; Wert in `Tourney.certTemplate`: "builtin:<design>" ("" = "plain"). */
  val Designs: Seq[String] = Seq("plain", "classic", "modern")

  /**
   * Schlüssel eines mitgelieferten Designs für `Tourney.certTemplate`.
   *
   * @param design Name aus [[Designs]]
   * @return z. B. "builtin:classic"
   */
  def builtinKey(design: String): String = s"builtin:$design"

  /**
   * Schlüssel einer Vorlage aus einer WordPress-Seite für `Tourney.certTemplate`.
   *
   * @param id ID der WordPress-Seite
   * @return z. B. "page:346"
   */
  def pageKey(id: Int): String = s"page:$id"

  /**
   * Mitgeliefertes Design zu einem Wert von `Tourney.certTemplate`.
   *
   * @param certTemplate gespeicherter Wert
   * @return Some(design) für "" bzw. "builtin:…" (unbekannte Designs → "plain"),
   *         None für Vorlagen aus WordPress-Seiten ("page:<id>" oder früher gespeicherter Seitentitel)
   */
  def designOf(certTemplate: String): Option[String] =
    if (certTemplate.isEmpty) Some("plain")
    else if (certTemplate.startsWith("builtin:")) Some(Some(certTemplate.stripPrefix("builtin:")).filter(Designs.contains).getOrElse("plain"))
    else None

  /**
   * Prüft, ob eine Vorlage (WordPress-Seite) zur Sportart passt. Ein Titel mit dem Präfix
   * einer Sportart („TT-…“, „DT …“) gilt nur für diese, ein Titel ohne Präfix für alle.
   *
   * @param title   Titel der Seite
   * @param sportId Kennung der Sportart des Turniers (z. B. "TT")
   * @return true, wenn die Vorlage angeboten wird
   */
  def forSport(title: String, sportId: String): Boolean =
    val prefix = title.trim.split("[-\\s_]", 2).head.toUpperCase
    val known  = CompCategory.values.filter(_ != CompCategory.UNKNOWN).map(_.toString)
    !known.contains(prefix) || prefix == sportId

  /**
   * Akzentfarbe der Sportart für das Design "modern".
   *
   * @param category Kategorie des Turniers
   * @return CSS-Farbe
   */
  def sportColor(category: CompCategory): String = category match
    case CompCategory.PB => "#2e7d32"
    case CompCategory.BD => "#00838f"
    case CompCategory.SQ => "#6a1b9a"
    case CompCategory.DT => "#c62828"
    case CompCategory.CH => "#4e342e"
    case _               => "#1565c0"

  /**
   * CSS für das Hintergrundbild der Urkunden (Turnier-Administration, Reiter "Urkunden"): blattfüllend hinter dem
   * mitgelieferten Design, mit weißem Schleier (70 %), damit der Text auch auf dunklen Bildern lesbar bleibt.
   *
   * @return Inline-CSS oder "" ohne Hintergrundbild
   */
  def bgStyle: String =
    val url = Global.currentAci.certBgUrl
    if (url.isEmpty) ""
    else
      val u = url.replace("'", "%27").replace("\"", "%22")
      s"background-image: linear-gradient(rgba(255,255,255,0.7), rgba(255,255,255,0.7)), url('$u'); background-size: cover; background-position: center;"

  var templateHtml: Option[String] = None
  var loadedTemplateName: String = ""
  var isLoading = false
  var currentParam = ""

  // State variables for edited certificate content
  var currentTourneyName = ""
  var currentCompName = ""
  var currentPlayerName = ""
  var currentRank = ""

  def render(param: String = ""): Boolean = 
    comps.ContextHeader.render()
    
    val tourneyOpt = Global.currentSelection.tourney

    if (currentParam != param) {
      currentParam = param
      val parts = param.split("\\|")
      currentPlayerName = if (parts.length > 0) parts(0) else "Unbekannt"
      currentCompName   = if (parts.length > 1) parts(1) else "Wettbewerb"
      currentRank       = if (parts.length > 2) parts(2) else "X"
      currentTourneyName = tourneyOpt.map(_.name).getOrElse("")
    }

    val design   = tourneyOpt.flatMap(t => designOf(t.certTemplate)).getOrElse("plain")
    val category = tourneyOpt.map(_.category).getOrElse(CompCategory.UNKNOWN)

    tourneyOpt match {
      case Some(tourney) if designOf(tourney.certTemplate).isEmpty =>
        if ((templateHtml.isEmpty || loadedTemplateName != tourney.certTemplate) && !isLoading) {
          fetchTemplateContent(tourney.certTemplate, param)
          setMain(cviews.pages.html.Certificate(param, currentTourneyName, currentCompName, currentPlayerName, currentRank, design, category, None, true))
        } else {
          // Perform replacements on the templateHtml if defined
          val substitutedHtml = templateHtml.map { rawHtml =>
            replaceKeywords(rawHtml, currentTourneyName, currentCompName, currentPlayerName, currentRank)
          }
          setMain(cviews.pages.html.Certificate(param, currentTourneyName, currentCompName, currentPlayerName, currentRank, design, category, substitutedHtml, false))
          wireInputEvents()
        }
      case _ =>
        // Mitgeliefertes Design
        setMain(cviews.pages.html.Certificate(param, currentTourneyName, currentCompName, currentPlayerName, currentRank, design, category, None, false))
        wireInputEvents()
    }
    true

  private def wireInputEvents(): Unit =
    wireInput("CertEdit_Tourney", (v) => { currentTourneyName = v; updatePreview() })
    wireInput("CertEdit_Comp", (v) => { currentCompName = v; updatePreview() })
    wireInput("CertEdit_Name", (v) => { currentPlayerName = v; updatePreview() })
    wireInput("CertEdit_Rank", (v) => { currentRank = v; updatePreview() })

  private def wireInput(elementId: String, onChange: String => Unit): Unit =
    val inputElem = dom.document.getElementById(elementId).asInstanceOf[dom.html.Input]
    if (inputElem != null) {
      inputElem.oninput = (e: dom.Event) => {
        onChange(inputElem.value)
      }
    }

  private def updatePreview(): Unit =
    val previewWrapper = dom.document.getElementById("CertificatePreviewWrapper").asInstanceOf[dom.raw.HTMLElement]
    if (previewWrapper != null) {
      val substitutedHtml = templateHtml.map { rawHtml =>
        replaceKeywords(rawHtml, currentTourneyName, currentCompName, currentPlayerName, currentRank)
      }
      val tourneyOpt = Global.currentSelection.tourney
      val design     = tourneyOpt.flatMap(t => designOf(t.certTemplate)).getOrElse("plain")
      val category   = tourneyOpt.map(_.category).getOrElse(CompCategory.UNKNOWN)
      setHtml(previewWrapper, cviews.pages.html.CertificatePreview(currentParam, currentTourneyName, currentPlayerName, currentCompName, currentRank, design, category, substitutedHtml, false).toString)
    }

  private def replaceKeywords(rawHtml: String, tourneyName: String, compName: String, playerName: String, rank: String): String =
    val tNameRepl = scala.util.matching.Regex.quoteReplacement(tourneyName)
    val cNameRepl = scala.util.matching.Regex.quoteReplacement(compName)
    val pNameRepl = scala.util.matching.Regex.quoteReplacement(playerName)
    val rNameRepl = scala.util.matching.Regex.quoteReplacement(rank)

    val html1 = "(?i)#(Turnier|Tourney)".r.replaceAllIn(rawHtml, tNameRepl)
    val html2 = "(?i)#(Wettbewerb|Competition)".r.replaceAllIn(html1, cNameRepl)
    val html3 = "(?i)#Name".r.replaceAllIn(html2, pNameRepl)
    val html4 = "(?i)#(Platz|Place)".r.replaceAllIn(html3, rNameRepl)
    // #Logo: eigenes Logo des Turniers (Turnier-Administration, Reiter "Homepage"), ohne Logo entfällt es
    "(?i)#Logo".r.replaceAllIn(html4, scala.util.matching.Regex.quoteReplacement(logoHtml))

  /** HTML für den Platzhalter #Logo in Urkundenvorlagen; "" ohne Logo. */
  private def logoHtml: String =
    val url = Global.currentAci.logoUrl
    if (url.isEmpty) ""
    else s"""<img src="${url.replace("\"", "&quot;")}" alt="Logo" class="cert-logo" style="max-height: 140px; max-width: 320px; object-fit: contain;">"""

  /**
   * Lädt den Inhalt einer Vorlage aus einer WordPress-Seite: "page:<id>" direkt über die ID,
   * ältere Turniere (gespeicherter Seitentitel) über die Suche nach dem Titel.
   * Ist die Seite nicht (mehr) vorhanden, wird das schlichte Design angezeigt.
   *
   * @param templateKey Wert von `Tourney.certTemplate`
   * @param param       Seitenparameter (für das erneute Rendern)
   */
  private def fetchTemplateContent(templateKey: String, param: String): Unit =
    isLoading = true
    val content: Future[Option[String]] =
      if (templateKey.startsWith("page:"))
        ajaxGet[WpPage](s"/wp-json/wp/v2/pages/${templateKey.stripPrefix("page:")}", List(), host = Global.homeUrl)
          .map(_.toOption.map(_.content.rendered))
      else
        ajaxGet[Seq[WpPage]]("/wp-json/wp/v2/pages?per_page=100", List(), host = Global.homeUrl)
          .map(_.toOption.flatMap(_.find(_.title.rendered.trim.equalsIgnoreCase(templateKey)).map(_.content.rendered)))

    content.recover { case ex => debug(s"Failed to fetch template: ${ex.getMessage}"); None }.foreach { html =>
      if (html.isEmpty) debug(s"Configured template '$templateKey' not found")
      templateHtml = Some(html.getOrElse(""))  // "" → schlichtes Design
      loadedTemplateName = templateKey
      isLoading = false
      render(param)
    }
