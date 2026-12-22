package shared.format

import scala.collection.mutable.{ ArrayBuffer }
import shared.model.*
import shared.basic.*
import shared.sport.{ Level, Sports }

/**
 * Helper object providing utility methods for validating, parsing, and calculating
 * scores, sets, and points for a stage's matches.
 */
object StageHelper {

  /**
   * Spielstufe des aktuellen Wertungssystems ([[Sports.current]]) mit der Anzahl der Gewinnsätze der Stage. Eine negative Anzahl steht bei
   * Mannschaften für "alle n Spiele" (siehe [[TeamEncounter.winSetsCode]]).
   *
   * @param noSets number of winning sets required (`Stage.noWinSets` bzw. `MEntry.winSets`)
   * @return match level of the sport configuration
   */
  def matchLevel(noSets: Int): Level =
    if noSets < 0 then TeamEncounter.levelFromCode(noSets)
    else Sports.current.withToWin(noSets).matchLevel

  /**
   * Stand bei einem Freilos: Der Gegner des Freiloses gewinnt mit der nötigen Anzahl (`bestOf`: Gewinneinheiten,
   * `fixed`: alle Einheiten, z. B. Schach 2:0 Halbpunkte).
   *
   * @param winSets `winSets` des Eintrags
   * @param aIsBye  true, wenn Seite A das Freilos ist
   * @return Stand (A, B)
   */
  def byeSets(winSets: Int, aIsBye: Boolean): (Int, Int) =
    val lv = matchLevel(winSets)
    val n  = if lv.kind == shared.sport.Level.BestOf then lv.toWin else lv.count
    if aIsBye then (0, n) else (n, 0)

  /** Satzstufe (eine Ebene unter dem Spiel) des aktuellen Wertungssystems ([[Sports.current]]). */
  def setLevel: Level = Sports.current.levelBelowMatch(1).get

  /**
   * Direkte Ergebniseingabe: Liegt unter dem Spiel direkt die atomare Stufe (Darts: Legs), wird nur der Stand des
   * Spiels erfasst (z. B. 3:1), Einzelergebnisse (`MEntry.result`) bleiben leer.
   *
   * @return true bei direkter Eingabe im aktuellen Wertungssystem ([[Sports.current]])
   */
  def directScore: Boolean = Sports.current.levelBelowMatch(1).forall(_.kind == Level.Atomic)

  /**
   * Liest den Stand eines Spiels bei direkter Eingabe. Erlaubt sind "a:b" sowie die Schnelleingabe mit dem Wert des
   * Verlierers (bei 3 Gewinn-Legs: "1" = 3:1, "0" = 3:0, "-2" = 2:3). Bei Schach (siehe [[parseChess]]) zusätzlich die
   * Schachschreibweise.
   *
   * @param input  Eingabe
   * @param noSets Gewinneinheiten des Spiels (`Stage.noWinSets`)
   * @return gültiger, abgeschlossener Stand (A, B) oder None
   */
  def parseDirect(input: String, noSets: Int): Option[(Int, Int)] =
    val t = Option(input).getOrElse("").trim
    val chess = if Sports.current.isChess then parseChess(t) else None
    val score = if chess.isDefined then chess else t.split(':') match
      case Array(a, b) => for x <- a.trim.toIntOption; y <- b.trim.toIntOption yield (x, y)
      case Array(s)    => Level("direct", Level.Race, target = noSets, winBy = 1).parseShort(s)
      case _           => None
    score.filter(validSets(_, noSets))

  /**
   * Ergebnis einer Schachpartie in Halbpunkten (Weiß = Seite A).
   *
   *  - Sieg Weiß: "1-0", "1:0", "1"
   *  - Remis: "½-½", "½", "=", "r", "remis", "draw", "0,5", "0.5", "0.5-0.5"
   *  - Sieg Schwarz: "0-1", "0:1", "0"
   *
   * @param input Eingabe
   * @return (2, 0), (1, 1), (0, 2) oder None (dann gilt "a:b" in Halbpunkten)
   */
  def parseChess(input: String): Option[(Int, Int)] =
    Option(input).getOrElse("").trim.toLowerCase.replace(" ", "").replace(',', '.').replace("1/2", "½") match
      case "1-0" | "1:0" | "1"                                          => Some((2, 0))
      case "0-1" | "0:1" | "0"                                          => Some((0, 2))
      case "½-½" | "½:½" | "½" | "=" | "r" | "remis" | "draw" | "0.5" | "0.5-0.5" | "0.5:0.5" => Some((1, 1))
      case _                                                            => None

  /**
   * Liest einen noch nicht entschiedenen Zwischenstand bei direkter Eingabe ("a:b", leer = 0:0), z. B. bei Aufgabe.
   *
   * @param input  Eingabe
   * @param noSets Gewinneinheiten des Spiels
   * @return Stand (A, B) mit beiden Werten unter `noSets` oder None
   */
  def parsePartial(input: String, noSets: Int): Option[(Int, Int)] =
    Option(input).getOrElse("").trim.split(':') match
      case Array("")   => Some((0, 0))
      case Array(a, b) =>
        for x <- a.trim.toIntOption; y <- b.trim.toIntOption if x >= 0 && y >= 0 && x < noSets && y < noSets yield (x, y)
      case _           => None

  /**
   * Inverts a ball score representation (e.g. swaps positive/negative sign).
   *
   * @param x the string representation of a ball score
   * @return the inverted ball score string
   */
  def invBall(x: String): String = { x(0) match { case '-' => x.substring(1); case '+' => "-" + x.substring(1); case _ => "-" + x } } 

  /**
   * Parses a ball score string into a tuple of points (Player A, Player B).
   *
   * @param b the ball score string
   * @return a tuple containing points for player A and player B
   */
  def getBallFromStr(b: String): (Int, Int) = setLevel.parseShort(b).getOrElse((-1, -1))

  /**
   * Calculates the total sum of ball points won by each player in a match.
   *
   * @param balls array of ball score strings
   * @param noSets number of winning sets required
   * @return a tuple containing total points for player A and player B
   */
  def getBalls(balls: Array[String], noSets: Int): (Int, Int) = {
    var res    = (0,0)
    var nASets = 0
    var nBSets = 0
    for (i <- 0 to balls.length-1) {
      val bs = getBallFromStr(balls(i))
      if (bs != (-1,-1) & nASets < noSets & nBSets < noSets) {
        res = res + bs
        if (bs._1 > bs._2) nASets += 1
        if (bs._2 > bs._1) nBSets += 1
      }  
    }
    (res)
  } 

  /**
   * Checks if the given set score is valid for a match.
   *
   * @param sets a tuple containing set score (Player A, Player B)
   * @param noSets number of winning sets required
   * @return true if the sets score is valid, false otherwise
   */
  def validSets(sets: (Int, Int), noSets: Int): Boolean = matchLevel(noSets).isValid(sets)

  /**
   * Checks if the given ball points tuple represents a valid set outcome.
   *
   * @param balls a tuple containing points in a set (Player A, Player B)
   * @return true if the ball points represent a valid set outcome, false otherwise
   */
  def validBalls(balls: (Int, Int)): Boolean = setLevel.isValid(balls)

  /**
   * Determines the set score outcome (1,0 or 0,1) for a single set based on ball points.
   *
   * @param balls a tuple containing ball points of a set
   * @return a tuple representing the set won (1,0 or 0,1), or (0,0) if invalid
   */
  def getSets(balls: (Int, Int)): (Int, Int) = 
    if (!validBalls(balls)) (0,0) else {
      if      (balls._1 > balls._2) (1,0) 
      else if (balls._2 > balls._1) (0,1)
      else                          (0,0)
    }

  /**
   * Calculates the sets won by each player in a match.
   *
   * @param balls array of ball score strings
   * @param noSets number of winning sets required
   * @return a tuple representing sets won by player A and player B
   */
  def getSets(balls: Array[String], noSets: Int): (Int, Int) = {
    var nASets = 0
    var nBSets = 0
    for (i <- 0 to balls.length-1) {
      val bs = getBallFromStr(balls(i))
      if (bs != (-1,-1) & nASets < noSets & nBSets < noSets) {
        if (bs._1 > bs._2) nASets += 1
        if (bs._2 > bs._1) nBSets += 1
      }  
    }
    (nASets, nBSets)
  }

  /**
   * Calculates points awarded to each player for the match based on ball scores.
   *
   * @param balls array of ball score strings
   * @param noSets number of winning sets required
   * @return a tuple representing points won (1,0 or 0,1 or 0,0)
   */
  def getPoints(balls: Array[String], noSets: Int): (Int, Int) = getPoints(getSets(balls, noSets), noSets)

  /**
   * Calculates points awarded to each player for the match based on sets score.
   *
   * @param sets a tuple containing sets won by each player
   * @param noSets number of winning sets required
   * @return a tuple representing points won (1,0 or 0,1 or 0,0)
   */
  def getPoints(sets: (Int, Int), noSets: Int): (Int, Int) =
    matchLevel(noSets).outcome(sets) match
      case 1  => (1, 0)
      case -1 => (0, 1)
      case _  => (0, 0)

  def convertToExcelColumn(num: Int): String = {
    if (num < 1) return "" // Wenn die Eingabezahl kleiner als 1 ist, geben wir einen leeren String zurück    
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    def convertToExcelColumnHelper(n: Int): StringBuilder = {
      var num = n
      val result = new StringBuilder
      
      while (num > 0) {
        num -= 1 // Da wir die Zahl um 1 reduzieren, muss der Modulo-Rest angepasst werden
        val remainder = num % 26
        result.append(alphabet(remainder))
        num /= 26
      }      
      result.reverse
    }
    convertToExcelColumnHelper(num).toString()
  }


  def cvrt2ExcelCol(grpId: Int): String = {
    if (grpId < 1) return "?" // Wenn die Eingabezahl kleiner als 1 ist, geben wir einen Fragezeichen-String zurück
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    
    def buildColumnName(n: Int): String = {
      var num = n
      var name = new StringBuilder
      
      while (num > 0) {
        num -= 1 // Da wir die Zahl um 1 reduzieren, muss der Modulo-Rest angepasst werden
        val remainder = num % 26
        name.append(alphabet(remainder))
        num /= 26
      } 
      name.reverse.toString()
    }      
    buildColumnName(grpId)
  }


  // target function for descrete optimization
  def getMinOccBestAvg(pant: Pant, grps: ArrayBuffer[Group], pantSize: Int, maxRating: Int, maxGrpSize: Int, pantAvgRating: Int): ArrayBuffer[Long] = {
    val result = ArrayBuffer.fill[Long](grps.size)(0)

    for (i <- 0 until grps.size) {
      result(i) = {
        if (grps(i).fillCnt == grps(i).size) {
          0L 
        } else {
          // calculate improvement of average rating 
          val curDiffRating = if (grps(i).avgRating==0) 0 else (pantAvgRating - grps(i).avgRating).abs 
          val newDiffRating = (pantAvgRating - ((grps(i).avgRating * grps(i).fillCnt + pant.getEffRating(pantAvgRating)) / (grps(i).fillCnt+1))).abs
          val improveRating = maxRating + (curDiffRating - newDiffRating)

          // calculate free level
          val freeGrpLevel = (grps(i).size - grps(i).fillCnt)
          //val freeGrpLevel = (maxGrpSize - grps(i).cnt)

          // calculate occu level
          val occuLevel    = (pantSize - grps(i).occu(pant.club)) 
          Log.debug(s"Pant: ${pant} improvementRating: ${improveRating} freeGrpLevel: ${freeGrpLevel } occuLevel: ${occuLevel}")

          ((1000*occuLevel) + freeGrpLevel) * (2 * maxRating) + improveRating 
        }
      }
    }
    result
  }


}
