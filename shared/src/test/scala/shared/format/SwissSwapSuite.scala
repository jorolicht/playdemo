package shared.format

import scala.collection.mutable.ArrayBuffer
import shared.model.*

/**
 * Tests für das Tauschen von Spielern in der Paarung einer Runde ([[SwissSys.swapPairing]]): verschiedene Paarungen
 * tauschen die Spieler, dieselbe Paarung tauscht die Seiten (bei Schach die Farben).
 */
class SwissSwapSuite extends munit.FunSuite:

  private def sno(i: Int) = SNO.single(PlayerId(i))

  /** Spielphase mit vier Spielern (Index 0–3) und der Paarung (0, 1), (2, 3) in Runde 2. */
  private def stage(): Stage =
    val sw = SwissSys(1L, "Schweizer System", 1, 2, size = 4,
      pairing = ArrayBuffer(ArrayBuffer(SwissPair((0, 1), (0, 0), (0, 0)), SwissPair((2, 3), (0, 0), (0, 0))),
                            ArrayBuffer(SwissPair((0, 2), (0, 0), (0, 0)), SwissPair((1, 3), (0, 0), (0, 0)))),
      swPants = ArrayBuffer.tabulate(4)(i => SwissPlayer(i, 0, 1500, 0, sno(i + 1))))
    Stage(StageId(1), CompId(1), "Schweizer System", StageConfig.SW, StageStatus.AUS, false, 0, 0, StageData.SwissStage(sw))

  private def round2(s: Stage): Seq[(Int, Int)] =
    s.data.asInstanceOf[StageData.SwissStage].state.pairing(1).map(_.id).toSeq

  test("Spieler aus verschiedenen Paarungen werden getauscht") {
    val s = stage()
    SwissSys.swapPairing(s, 2, sno(1), sno(4))
    assertEquals(round2(s), Seq((3, 2), (1, 0)))
  }

  test("Spieler derselben Paarung: Seiten (Farben) tauschen") {
    val s = stage()
    SwissSys.swapPairing(s, 2, sno(1), sno(3))
    assertEquals(round2(s), Seq((2, 0), (1, 3)))
    SwissSys.swapPairing(s, 2, sno(3), sno(1))
    assertEquals(round2(s), Seq((0, 2), (1, 3)))
  }
