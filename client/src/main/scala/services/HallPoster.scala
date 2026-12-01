package services

import org.scalajs.dom
import scala.scalajs.js
import base.*
import base.Messages.gM
import shared.model.Tourney

/**
 * Hallenaushang zum Ausdrucken (nur Cloud-Turniere): Turniername, Datum, Veranstalter und ein QR-Code, der direkt
 * auf „Mein Turnier“ (`<Turnierseite>/#mein-turnier`) führt, dazu eine kurze Anleitung für die Spieler.
 *
 * Der Aushang öffnet sich als eigenständige A4-Seite in einem neuen Fenster; der QR-Code wird dort mit der lokal
 * ausgelieferten Bibliothek qrcodejs (`wp-plugin/lib`) erzeugt.
 */
object HallPoster:

  /**
   * Adresse von „Mein Turnier“ für das Turnier.
   *
   * @param tourney Turnier
   * @return Link, None bei lokal gespeicherten Turnieren und außerhalb der Website (Embed-Plugin)
   */
  def link(tourney: Tourney): Option[String] =
    if !Global.fws then None
    else dialogs.DlgExportTourney.cloudLink(tourney).map(_ + "#mein-turnier")

  /**
   * Öffnet den Aushang in einem neuen Fenster. Muss direkt aus einem Klick aufgerufen werden (Pop-up-Blocker).
   *
   * @param tourney Turnier
   */
  def open(tourney: Tourney): Unit =
    link(tourney).foreach { url =>
      val w = dom.window.open("", "_blank")
      if w == null then dom.window.alert(gM("poster.popup"))
      else
        w.document.open()
        w.document.write(html(tourney, url))
        w.document.close()
    }

  /**
   * Vollständige HTML-Seite des Aushangs.
   *
   * @param t   Turnier
   * @param url Adresse von „Mein Turnier“ (Inhalt des QR-Codes)
   * @return HTML-Dokument
   */
  def html(t: Tourney, url: String): String =
    val esc = dialogs.DlgExportTourney.escapeHtml
    val date =
      if t.startDate == 0 then ""
      else if t.endDate != 0 && t.endDate != t.startDate then s"${t.getStartDate(Global.lang, 1)} – ${t.getEndDate(Global.lang, 1)}"
      else t.getStartDate(Global.lang, 1)
    val sub    = Seq(date, Option(t.organizer).getOrElse("")).filter(_.trim.nonEmpty).map(esc).mkString(" · ")
    val libUrl = Global.dataUrl.stripSuffix("/").stripSuffix("data") + "lib/qrcodejs/qrcode.min.js"
    val urlJs  = js.JSON.stringify(url)
    s"""<!doctype html>
       |<html lang="${Global.lang}"><head><meta charset="utf-8">
       |<meta name="viewport" content="width=device-width, initial-scale=1">
       |<title>${esc(gM("poster.title"))} – ${esc(t.name)}</title>
       |<style>
       |  @page { size: A4 portrait; margin: 15mm; }
       |  html, body { margin: 0; background: #fff; color: #222; font-family: system-ui, -apple-system, "Segoe UI", Roboto, Arial, sans-serif; }
       |  .sheet { max-width: 180mm; margin: 0 auto; padding: 10mm 0; text-align: center; }
       |  .name { font-size: 30pt; font-weight: 700; line-height: 1.2; margin: 0 0 3mm; }
       |  .sub { font-size: 14pt; color: #555; margin: 0 0 12mm; }
       |  .title { font-size: 40pt; font-weight: 800; color: #0d6efd; margin: 0 0 2mm; }
       |  .lead { font-size: 16pt; margin: 0 0 10mm; }
       |  #qr { display: inline-block; padding: 4mm; border: 1px solid #ccc; border-radius: 3mm; }
       |  #qr img, #qr canvas { width: 90mm !important; height: 90mm !important; display: block; }
       |  .url { font-size: 11pt; color: #555; word-break: break-all; margin: 4mm 0 10mm; }
       |  ol { display: inline-block; text-align: left; font-size: 15pt; line-height: 1.6; margin: 0; padding-left: 8mm; }
       |  .print { margin: 8mm 0 0; padding: 3mm 8mm; font-size: 13pt; cursor: pointer; }
       |  @media print { .print { display: none; } .sheet { padding: 0; } }
       |</style></head>
       |<body><div class="sheet" data-testid="hall-poster">
       |  <h1 class="name">${esc(t.name)}</h1>
       |  <p class="sub">$sub</p>
       |  <div class="title">${esc(gM("poster.title"))}</div>
       |  <p class="lead">${esc(gM("poster.lead"))}</p>
       |  <div id="qr"></div>
       |  <div class="url">${esc(url)}</div>
       |  <ol><li>${esc(gM("poster.step1"))}</li><li>${esc(gM("poster.step2"))}</li><li>${esc(gM("poster.step3"))}</li></ol>
       |  <div><button class="print" onclick="window.print()">${esc(gM("poster.print"))}</button></div>
       |</div>
       |<script src="${esc(libUrl)}"></script>
       |<script>new QRCode(document.getElementById("qr"), { text: $urlJs, width: 512, height: 512, correctLevel: QRCode.CorrectLevel.M });</script>
       |</body></html>""".stripMargin
