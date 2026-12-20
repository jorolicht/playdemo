package shared.model

import shared.basic.Pickle.*
import shared.sport.{ FeatureCfg, Sports }

/**
 * Tests für die abschaltbaren Funktionen ([[Feature]]): Standard der Sportart, Abweichungen im ACI, Übernahme des
 * alten Schalters showMessagesTab, Speicherung nur von Abweichungen und Lesbarkeit älterer ACI.
 */
class FeatureSuite extends munit.FunSuite:

  private val TT = CompCategory.TT

  test("Tischtennis: alle Funktionen verfügbar, standardmäßig an außer der Spielansetzung") {
    Feature.values.foreach { f =>
      assert(Feature.sportAllows(f, TT), f.key)
      assertEquals(Feature.switchedOn(f, ACI(), TT), f != Feature.Schedule, f.key)
    }
  }

  test("Spielansetzung: bei allen Sportarten standardmäßig aus, einschaltbar, Eintrag nur bei Abweichung") {
    for cat <- Seq(CompCategory.TT, CompCategory.BD, CompCategory.PB, CompCategory.SQ, CompCategory.UNKNOWN) do
      assert(Feature.sportAllows(Feature.Schedule, cat), cat.toString)
      assert(!Feature.switchedOn(Feature.Schedule, ACI(), cat), cat.toString)
    val on = Feature.switch(Feature.Schedule, true, ACI(), TT)
    assertEquals(on.features, Map("schedule" -> true))
    assert(Feature.switchedOn(Feature.Schedule, on, TT))
    assertEquals(Feature.switch(Feature.Schedule, false, on, TT).features, Map.empty[String, Boolean])
  }

  test("Unbekannte Sportart: click-TT nicht verfügbar, alles andere schon") {
    assert(!Feature.sportAllows(Feature.ClickTT, CompCategory.UNKNOWN))
    Feature.values.filter(_ != Feature.ClickTT).foreach(f => assert(Feature.sportAllows(f, CompCategory.UNKNOWN), f.key))
  }

  test("Abweichung im ACI greift") {
    val aci = ACI(features = Map("matchboard" -> false))
    assert(!Feature.switchedOn(Feature.Matchboard, aci, TT))
    assert(Feature.switchedOn(Feature.Announcements, aci, TT))
  }

  test("Alter Schalter showMessagesTab=false ohne Eintrag schaltet Messages aus, Eintrag hat Vorrang") {
    assert(!Feature.switchedOn(Feature.Messages, ACI(showMessagesTab = false), TT))
    assert(Feature.switchedOn(Feature.Messages, ACI(showMessagesTab = false, features = Map("messages" -> true)), TT))
  }

  test("switch speichert nur Abweichungen vom Standard und führt showMessagesTab mit") {
    val off = Feature.switch(Feature.Poster, false, ACI(), TT)
    assertEquals(off.features, Map("poster" -> false))
    assertEquals(Feature.switch(Feature.Poster, true, off, TT).features, Map[String, Boolean]())
    val msgOff = Feature.switch(Feature.Messages, false, ACI(), TT)
    assert(!msgOff.showMessagesTab)
    val msgOn = Feature.switch(Feature.Messages, true, msgOff, TT)
    assert(msgOn.showMessagesTab && Feature.switchedOn(Feature.Messages, msgOn, TT))
  }

  test("ACI ohne Feld features bzw. mit [] (PHP) lesbar, Schalter bleiben beim Speichern erhalten") {
    assertEquals(read[ACI]("""{"dateFormat":"UK"}""").features, Map[String, Boolean]())
    assertEquals(read[ACI]("""{"features":[]}""").features, Map[String, Boolean]())
    val aci = ACI(features = Map("hallPlan" -> false, "clicktt" -> false))
    assertEquals(read[ACI](write(aci)).features, aci.features)
  }

  test("Sport-Konfiguration ohne Block features: verfügbar und an; Block wird gelesen") {
    assertEquals(Sports.latest.features, Map[String, FeatureCfg]())
    val cfg = read[FeatureCfg]("""{"available":false}""")
    assertEquals(cfg, FeatureCfg(available = false, default = true))
  }
