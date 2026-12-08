import { test, expect } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';
import { TourneyNewPage } from '../pages/TourneyNewPage';
import { TourneyInfoPage } from '../pages/TourneyInfoPage';

/**
 * UseCase 56: Pickleball als Sportart (shared/sports/pb_001.json, CompCategory.PB, doc/sports/pickleball.md).
 *
 * Schritt 2: Sportart beim Anlegen des Turniers wählen; neue Wettbewerbe übernehmen die Sportart des Turniers und
 * bekommen das Wertungssystem von Pickleball (pb_001). Tischtennis bleibt Standard.
 * Schritt 3: Spielstärke DUPR (3 Nachkommastellen, gespeichert in Tausendsteln) statt TTR.
 * Schritt 4: Begriffe Game/Court statt Satz/Tisch, Standard 2 Gewinn-Games (Best of 3).
 * Schritt 5: Demo-Turnier je Sportart (Auswahl im Dialog DlgDemoSport, Daten site/data/demo_tourney_pb.json).
 */

/** Datum als JJJJ-MM-TT. */
function isoDate(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** Wettbewerbe des lokalen Turniers aus dem localStorage (App.demo_comps): Name → Kategorie und Wertungssystem. */
async function localCompetitions(page: import('@playwright/test').Page): Promise<Record<string, { category: string; scoring: string }>> {
  return await page.evaluate(() => {
    const out: Record<string, { category: string; scoring: string }> = {};
    const raw = window.localStorage.getItem('App.demo_comps');
    for (const c of (raw ? JSON.parse(raw).events : []) || []) out[c.name] = { category: c.category, scoring: c.scoring };
    return out;
  });
}

/** Rohdaten eines Wettbewerbs des lokalen Turniers (App.demo_comps). */
async function localCompetition(page: import('@playwright/test').Page, name: string): Promise<any> {
  return await page.evaluate((n) => {
    const raw = window.localStorage.getItem('App.demo_comps');
    return ((raw ? JSON.parse(raw).events : []) || []).find((c: any) => c.name === n) ?? null;
  }, name);
}

/** Legt ein lokales Pickleball-Turnier an (Start in 14 Tagen) und liefert das Startdatum (JJJJ-MM-TT). */
async function createPickleballTourney(page: import('@playwright/test').Page, name: string): Promise<string> {
  const main = new MainViewPage(page);
  const form = new TourneyNewPage(page);
  await main.goto();
  await main.startFullTourney();
  await expect(form.inputName).toBeVisible({ timeout: 5000 });
  const start = isoDate(new Date(Date.now() + 14 * 86400000));
  await form.fillForm({ name, ident: 'PB-01', organizer: 'Pickleball Club Test', startDate: start, endDate: start });
  await form.selectTyp.selectOption('PB');
  await form.save();
  await expect(page.locator('body')).toContainText(name, { timeout: 7000 });
  return start;
}

test.describe('UseCase 56: Pickleball als Sportart', () => {
  test('TC-PB-01 [👤]: Sportart beim Anlegen wählbar, Tischtennis vorausgewählt', async ({ page }) => {
    const main = new MainViewPage(page);
    const form = new TourneyNewPage(page);
    await main.goto();
    await main.startFullTourney();
    await expect(form.selectTyp).toBeVisible({ timeout: 5000 });
    const options = await form.selectTyp.locator('option').allTextContents();
    expect(options.map(o => o.trim())).toEqual(expect.arrayContaining(['Tischtennis', 'Pickleball']));
    await expect(form.selectTyp).toHaveValue('TT');
  });

  test('TC-PB-02 [👤]: Pickleball-Turnier: Sportart angezeigt, Wettbewerb mit Wertungssystem pb_001', async ({ page }) => {
    const main = new MainViewPage(page);
    const form = new TourneyNewPage(page);
    const info = new TourneyInfoPage(page);
    await main.goto();
    await main.startFullTourney();
    await expect(form.inputName).toBeVisible({ timeout: 5000 });

    const start = new Date(Date.now() + 14 * 86400000);
    const name = `Pickleball Open ${Date.now() % 100000}`;
    await form.fillForm({ name, ident: 'PB-01', organizer: 'Pickleball Club Test', startDate: isoDate(start), endDate: isoDate(start) });
    await form.selectTyp.selectOption('PB');
    await form.save();

    // Turnier-Info zeigt die Sportart
    await expect(page.locator('body')).toContainText(name, { timeout: 7000 });
    await expect(page.locator('#Main_AppWrapper')).toContainText('Pickleball');

    // neuer Wettbewerb: Sportart des Turniers vorausgewählt
    await info.openAddCompetition();
    await expect(info.selectCompCategory).toHaveValue('PB');
    await expect(info.selectCompCategory.locator('option:checked')).toHaveText('Pickleball');
    await info.fillCompetition('Mixed offen', `${isoDate(start)}T10:00`, 'MIXED');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Mixed offen', { timeout: 5000 });

    // gespeichert mit Kategorie PB und Wertungssystem Pickleball
    await expect.poll(async () => (await localCompetitions(page))['Mixed offen'], { timeout: 5000 })
      .toEqual({ category: 'PB', scoring: 'pb_001' });
  });

  test('TC-PB-03 [👤]: Spielstärke DUPR: Grenzen am Wettbewerb und Spieler mit Dezimalwert', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const start = await createPickleballTourney(page, `Pickleball DUPR ${Date.now() % 100000}`);

    // Wettbewerb mit DUPR-Grenzen 3,0 bis 4,5
    await info.openAddCompetition();
    await expect(info.dlgCompModal).toContainText('DUPR von');
    await expect(info.dlgCompModal).not.toContainText('TTR');
    await info.fillCompetition('Herren Einzel', `${start}T10:00`, 'SINGLE');
    await page.locator('input[id*="DlgCompetition_TtrFromId"]').fill('3.0');
    await page.locator('input[id*="DlgCompetition_TtrToId"]').fill('4.5');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('3,000 - 4,500', { timeout: 5000 });
    await expect.poll(async () => {
      const c = await localCompetition(page, 'Herren Einzel');
      return c && [c.lowLevel, c.upperLevel];
    }, { timeout: 5000 }).toEqual([3000, 4500]);

    // Spieler mit DUPR 4,235 anmelden
    await page.locator('tr', { hasText: 'Herren Einzel' }).locator('.comp-link').click();
    await page.evaluate(() => (window as any).appLoadPage('PlayerRegistration', ''));
    await page.locator('button[id*="PlayerRegistration_BtnAddParticipant"]').click();
    const dlg = page.locator('.modal.show');
    await expect(dlg).toContainText('DUPR-Wert', { timeout: 5000 });
    await dlg.locator('input[id*="DlgAddSingle_InputLastId"]').fill('Dink');
    await dlg.locator('input[id*="DlgAddSingle_InputFirstId"]').fill('Paula');
    await dlg.locator('input[id*="DlgAddSingle_InputClubId"]').fill('PC Test');
    await dlg.locator('input[id*="DlgAddSingle_InputTtrId"]').fill('4.235');
    await dlg.locator('button[id*="DlgAddSingle_ApplyId"]').click();
    await expect(page.locator('.modal.show')).toHaveCount(0, { timeout: 5000 });

    const main = page.locator('#Main_AppWrapper');
    await expect(main).toContainText('4,235', { timeout: 5000 });
    await expect(main).toContainText('DUPR');
    await expect(main).not.toContainText('TTR');
    await expect.poll(async () => {
      const c = await localCompetition(page, 'Herren Einzel');
      return (c?.pants1Stage || []).map((p: any) => p.rating);
    }, { timeout: 5000 }).toEqual([4235]);
  });

  test('TC-PB-04 [👤]: Abschnitt und Ergebniseingabe mit Games und Court, Standard Best of 3', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const start = await createPickleballTourney(page, `Pickleball Games ${Date.now() % 100000}`);
    await info.openAddCompetition();
    await info.fillCompetition('Damen Einzel', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Damen Einzel', { timeout: 5000 });

    // Abschnitt mit 4 Platzhaltern: Gewinn-Games aus den Varianten, Standard 2 (Best of 3)
    await page.locator('tr', { hasText: 'Damen Einzel' }).locator('.comp-link').click();
    await page.locator('button[id*="BtnStartStage"]').click();
    await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Gruppe');
    await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
    await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
    const sets = page.locator('#rnd-sets');
    await expect(sets).toHaveValue('2', { timeout: 5000 });
    expect((await sets.locator('option').allTextContents()).map(o => o.trim()))
      .toEqual(['1 Game', '2 Gewinn-Games (Best of 3)', '3 Gewinn-Games (Best of 5)']);
    await expect(page.locator('label', { hasText: 'Gewinn-Games' })).toBeVisible();

    for (let i = 0; i < 4; i++) await page.locator('#StageAdmin_BtnAddDummy').click();
    await page.locator('#StageAdmin_SelectDrawMode').selectOption('RR');
    await page.locator('#StageAdmin_BtnStartDrawing').click();
    await page.locator('#StageDraw_BtnStartPlaying').click();

    // Ergebniseingabe: Spalten "Game 1 … Game 3" und "Games", Court statt Tisch
    const main = page.locator('#Main_AppWrapper');
    await expect(main.locator('th', { hasText: 'Game 1' }).first()).toBeVisible({ timeout: 5000 });
    await expect(main.locator('th', { hasText: 'Game 3' }).first()).toBeVisible();
    await expect(main.locator('th', { hasText: 'Game 4' })).toHaveCount(0);
    await expect(main).not.toContainText('Satz');
    await expect(main).not.toContainText('Sätze');
    await expect(main).not.toContainText('Tisch');
    await expect(main).not.toContainText('TTR');
  });

  test('TC-PB-05 [👤]: Demo starten: Auswahl der Sportart, Pickleball-Demo mit Ergebnissen in Games', async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.btnDemo.first().click();
    const dlg = page.locator('div[id*="DlgDemoSport_ModalId"]');
    await expect(dlg).toBeVisible({ timeout: 5000 });
    await expect(dlg.locator('#DlgDemoSport_Sport-TT')).toHaveText('Tischtennis');
    await expect(dlg.locator('#DlgDemoSport_Sport-PB')).toHaveText('Pickleball');
    await page.locator('#DlgDemoSport_Sport-PB').click();

    const app = page.locator('#Main_AppWrapper');
    await expect(app).toContainText('Pickleball Open', { timeout: 15000 });
    for (const c of ['Mixed offen', 'Herren Doppel 4.0+', 'Damen Doppel', 'Einzel offen']) await expect(app).toContainText(c);
    await expect(app).toContainText('Pickleball');

    // Vorrunde Mixed: Ergebnisse mit Games, keine Tischtennis-Begriffe
    await page.locator('tr', { hasText: 'Mixed offen' }).locator('.comp-link').click();
    await page.locator('.stage-link', { hasText: 'Vorrunde' }).first().click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(app.locator('th', { hasText: 'Game 1' }).first()).toBeVisible({ timeout: 5000 });
    await expect(app).not.toContainText('Satz');
    await expect(app).not.toContainText('Tisch');
    await expect(app).not.toContainText('TTR');
  });
});
