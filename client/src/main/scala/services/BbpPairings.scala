package services

import scala.collection.mutable
import scala.concurrent.{ Future, Promise }
import scala.scalajs.js
import org.scalajs.dom
import shared.basic.AppError
import shared.format.BbpPairingsOutput
import shared.format.BbpPairingsOutput.Pairing
import base.{ Global, Logging }

/**
 * Paarungs-Engine bbpPairings (Schweizer System Schach, FIDE Dutch) als WebAssembly-Modul in einem Web Worker.
 *
 * Die Engine liegt im Plugin unter `lib/bbppairings/` (gebaut von wasm/bbppairings/build.sh): `worker.js` startet je
 * Auftrag eine frische Instanz von `bbpPairings.js`/`.wasm` und ruft das Kommandozeilenprogramm mit Dateien im
 * Speicher auf. Der Worker wird erst beim ersten Aufruf geladen (nur Schachturniere brauchen ihn) und danach
 * wiederverwendet. Eingabe ist TRF (FIDE Tournament Report File), siehe doc/sports/chess.md.
 */
object BbpPairings:

  /**
   * Antwort des Workers.
   *
   * @param code  Exit-Code der Engine (0 = ok, -1 = Worker/Modul nicht ladbar)
   * @param files gelesene Ausgabedateien (Pfad → Inhalt)
   * @param log   Meldungen der Engine
   * @param ms    Laufzeit der Engine in Millisekunden
   */
  case class Result(code: Int, files: Map[String, String], log: Seq[String], ms: Double)

  private var worker: Option[dom.Worker] = None
  private var nextId = 0
  private val pending = mutable.Map.empty[Int, Promise[Result]]

  /** Adresse von lib/bbppairings/ im Plugin, abgeleitet von der Adresse der Daten (…/plugins/tourney/data/). */
  def libUrl: String = Global.dataUrl.stripSuffix("/").stripSuffix("data") + "lib/bbppairings/"

  /** Startet den Worker beim ersten Aufruf; bei einem Ladefehler schlagen alle offenen Aufträge fehl. */
  private def getWorker(): dom.Worker = worker.getOrElse {
    val opts = new dom.WorkerOptions { `type` = dom.WorkerType.module }
    val w = new dom.Worker(libUrl + "worker.js", opts)
    w.onmessage = (e: dom.MessageEvent) =>
      val d = e.data.asInstanceOf[js.Dynamic]
      val files = d.files.asInstanceOf[js.Dictionary[String]].toMap
      val res = Result(d.code.asInstanceOf[Int], files, d.log.asInstanceOf[js.Array[String]].toSeq, d.ms.asInstanceOf[Double])
      pending.remove(d.id.asInstanceOf[Int]).foreach(_.success(res))
    w.onerror = (e: dom.ErrorEvent) =>
      Logging.error(s"BbpPairings: worker error ${e.message}")
      e.preventDefault()
      failAll(s"worker: ${e.message}")
    worker = Some(w)
    w
  }

  /** Beendet den Worker und lässt offene Aufträge mit Exit-Code -1 enden (nächster Aufruf lädt neu). */
  private def failAll(msg: String): Unit =
    worker.foreach(_.terminate())
    worker = None
    val open = pending.values.toSeq
    pending.clear()
    open.foreach(_.trySuccess(Result(-1, Map.empty, Seq(msg), 0)))

  /**
   * Ruft die Engine mit Argumenten wie auf der Kommandozeile auf.
   *
   * @param args  z. B. `Seq("--dutch", "/in.trf", "-p", "/out.txt")`
   * @param trf   Inhalt von /in.trf (optional)
   * @param cfg   Inhalt von /cfg.txt für den Zufallsgenerator (optional)
   * @param files Dateien, die danach gelesen werden
   * @return Antwort des Workers (auch bei Exit-Code ≠ 0)
   */
  def run(args: Seq[String], trf: Option[String] = None, cfg: Option[String] = None, files: Seq[String] = Nil): Future[Result] =
    val p = Promise[Result]()
    try
      val w = getWorker()
      nextId += 1
      pending(nextId) = p
      val msg = js.Dynamic.literal(id = nextId, args = js.Array(args*), files = js.Array(files*))
      trf.foreach(t => msg.trf = t)
      cfg.foreach(c => msg.cfg = c)
      w.postMessage(msg)
    catch case e: Throwable => p.trySuccess(Result(-1, Map.empty, Seq(s"worker: ${e.getMessage}"), 0))
    p.future

  /**
   * Paart die nächste Runde nach dem FIDE (Dutch) System.
   *
   * @param trf Turnier im TRF-Format mit Gesamtzahl der Runden (XXR) und, vor Runde 1, der Anfangsfarbe (XXC)
   * @return Paarungen in Brettreihenfolge oder Fehler (err0270–err0273)
   */
  def pair(trf: String): Future[Either[AppError, Seq[Pairing]]] =
    run(Seq("--dutch", "/in.trf", "-p", "/out.txt"), trf = Some(trf), files = Seq("/out.txt")).map { r =>
      if r.code != BbpPairingsOutput.ExitOk then Left(BbpPairingsOutput.error(r.code, r.log))
      else r.files.get("/out.txt").map(BbpPairingsOutput.parse).getOrElse(Left(BbpPairingsOutput.error(-1, Seq("no output"))))
    }(using scala.scalajs.concurrent.JSExecutionContext.queue)

  /**
   * Prüft alle gespielten Runden eines Turniers gegen die Paarungsregeln (Free Pairings Checker der Engine).
   *
   * @param trf Turnier im TRF-Format
   * @return Meldungen der Engine (Runden, Abweichungen) oder Fehler
   */
  def check(trf: String): Future[Either[AppError, Seq[String]]] =
    run(Seq("--dutch", "/in.trf", "-c"), trf = Some(trf)).map { r =>
      if r.code == BbpPairingsOutput.ExitOk then Right(r.log) else Left(BbpPairingsOutput.error(r.code, r.log))
    }(using scala.scalajs.concurrent.JSExecutionContext.queue)
