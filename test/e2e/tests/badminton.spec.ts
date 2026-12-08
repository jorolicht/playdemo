import { test, expect, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';
import { TourneyNewPage } from '../pages/TourneyNewPage';
import { TourneyInfoPage } from '../pages/TourneyInfoPage';

/**
 * UseCase 57: Badminton als Sportart (shared/sports/bd_001.json, CompCategory.BD, doc/sports/badminton.md).
 *
 * Schritt 2: Sportart beim Anlegen des Turniers wählen; neue Wettbewerbe übernehmen die Sportart des Turniers und
 * bekommen das Wertungssystem von Badminton (bd_001).
 * Schritt 3: keine Spielstärke (Eingabe und Anzeige ausgeblendet), nur Best of 3, Begriffe Feld/Punkte.
 */

/** Datum als JJJJ-MM-TT. */
function isoDate(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** Rohdaten eines Wettbewerbs des lokalen Turniers (App.demo_comps). */
async function localCompetition(page: Page, name: string): Promise<any> {
  return await page.evaluate((n) => {
    const raw = window.localStorage.getItem('App.demo_comps');
    return ((raw ? JSON.parse(raw).events : []) || []).find((c: any) => c.name === n) ?? null;
  }, name);
}

/** Legt ein lokales Badminton-Turnier an (Start in 14 Tagen) und liefert das Startdatum (JJJJ-MM-TT). */
async function createBadmintonTourney(page: Page, name: string): Promise<string> {
  const main = new MainViewPage(page);
  const form = new TourneyNewPage(page);
  await main.goto();
  await main.startFullTourney();
  await expect(form.inputName).toBeVisible({ timeout: 5000 });
  const start = isoDate(new Date(Date.now() + 14 * 86400000));
  await form.fillForm({ name, ident: 'BD-01', organizer: 'Badminton Club Test', startDate: start, endDate: start });
  await form.selectTyp.selectOption('BD');
  await form.save();
  await expect(page.locator('body')).toContainText(name, { timeout: 7000 });
  return start;
}

test.describe('UseCase 57: Badminton als Sportart', () => {
  test('TC-BD-01 [👤]: Badminton beim Anlegen wählbar, Tischtennis vorausgewählt', async ({ page }) => {
    const main = new MainViewPage(page);
    const form = new TourneyNewPage(page);
    await main.goto();
    await main.startFullTourney();
    await expect(form.selectTyp).toBeVisible({ timeout: 5000 });
    await expect(form.selectTyp.locator('option[value="BD"]')).toHaveText('Badminton');
    await expect(form.selectTyp).toHaveValue('TT');
  });

  test('TC-BD-02 [👤]: Badminton-Turnier: Sportart angezeigt, Wettbewerb mit Wertungssystem bd_001', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const name = `Badminton Open ${Date.now() % 100000}`;
    const start = await createBadmintonTourney(page, name);
    await expect(page.locator('#Main_AppWrapper')).toContainText('Badminton');

    await info.openAddCompetition();
    await expect(info.selectCompCategory).toHaveValue('BD');
    await expect(info.selectCompCategory.locator('option:checked')).toHaveText('Badminton');
    await info.fillCompetition('Herreneinzel', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Herreneinzel', { timeout: 5000 });

    await expect.poll(async () => {
      const c = await localCompetition(page, 'Herreneinzel');
      return c && { category: c.category, scoring: c.scoring };
    }, { timeout: 5000 }).toEqual({ category: 'BD', scoring: 'bd_001' });
  });

  test('TC-BD-03 [👤]: Keine Spielstärke, nur Best of 3, Ergebniseingabe mit Sätzen, Feld statt Tisch', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const start = await createBadmintonTourney(page, `Badminton Satz ${Date.now() % 100000}`);
    const app = page.locator('#Main_AppWrapper');

    // Wettbewerb: keine Grenzen der Spielstärke
    await info.openAddCompetition();
    await expect(page.locator('input[id*="DlgCompetition_TtrFromId"]')).toBeHidden();
    await expect(page.locator('input[id*="DlgCompetition_TtrToId"]')).toBeHidden();
    await info.fillCompetition('Herreneinzel', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Herreneinzel', { timeout: 5000 });
    await expect(app).not.toContainText('TTR');

    // Spieler anmelden: kein Feld für die Spielstärke, keine Spalte in der Liste
    await page.locator('tr', { hasText: 'Herreneinzel' }).locator('.comp-link').click();
    await page.evaluate(() => (window as any).appLoadPage('PlayerRegistration', ''));
    await page.locator('button[id*="PlayerRegistration_BtnAddParticipant"]').click();
    const dlg = page.locator('.modal.show');
    await expect(dlg.locator('input[id*="DlgAddSingle_InputLastId"]')).toBeVisible({ timeout: 5000 });
    await expect(dlg.locator('input[id*="DlgAddSingle_InputTtrId"]')).toBeHidden();
    await dlg.locator('input[id*="DlgAddSingle_InputLastId"]').fill('Feder');
    await dlg.locator('input[id*="DlgAddSingle_InputFirstId"]').fill('Ball');
    await dlg.locator('input[id*="DlgAddSingle_InputClubId"]').fill('BC Test');
    await dlg.locator('button[id*="DlgAddSingle_ApplyId"]').click();
    await expect(page.locator('.modal.show')).toHaveCount(0, { timeout: 5000 });
    await expect(app).toContainText('Feder', { timeout: 5000 });
    await expect(app).not.toContainText('TTR');

    // Abschnitt: nur "2 Gewinnsätze (Best of 3)"
    await page.evaluate(() => (window as any).appLoadPage('CompetitionInfo', ''));
    await page.locator('button[id*="BtnStartStage"]').click();
    await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Gruppe');
    await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
    await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
    const sets = page.locator('#rnd-sets');
    await expect(sets).toHaveValue('2', { timeout: 5000 });
    expect((await sets.locator('option').allTextContents()).map(o => o.trim())).toEqual(['2 Gewinnsätze (Best of 3)']);
    await expect(app).not.toContainText('TTR');

    for (let i = 0; i < 3; i++) await page.locator('#StageAdmin_BtnAddDummy').click();
    await page.locator('#StageAdmin_SelectDrawMode').selectOption('RR');
    await page.locator('#StageAdmin_BtnStartDrawing').click();
    await expect(app).not.toContainText('TTR');
    await page.locator('#StageDraw_BtnStartPlaying').click();

    // Ergebniseingabe: "Satz 1 … Satz 3", Feld statt Tisch, keine Spielstärke
    await expect(app.locator('th', { hasText: 'Satz 1' }).first()).toBeVisible({ timeout: 5000 });
    await expect(app.locator('th', { hasText: 'Satz 3' }).first()).toBeVisible();
    await expect(app.locator('th', { hasText: 'Satz 4' })).toHaveCount(0);
    await expect(app).not.toContainText('Tisch');
    await expect(app).not.toContainText('TTR');

    // Schnelleingabe mit Obergrenze 30: "29" = 30:29, "-19" = 19:21, "28" = 30:28 -> 2:1
    const no = (await app.locator('tr[id^="row-"]').first().getAttribute('id'))!.substring(4);
    await page.locator(`#input_${no}_1`).fill('29');
    await page.locator(`#input_${no}_2`).fill('-19');
    await page.locator(`#input_${no}_3`).fill('28');
    await expect(page.locator(`#input_${no}_2`)).toHaveValue('-19');
    await expect(page.locator(`#sets_${no}`)).toHaveText('2:1');
    const save = page.locator(`#row-${no} button.btn-success`).first();
    await expect(save).toBeEnabled();
    await save.click();
    // gespeichert: nach Neuladen der Seite Ergebnis 2:1 und die Eingaben unverändert
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(page.locator(`#sets_${no}`)).toHaveText('2:1', { timeout: 5000 });
    await expect(page.locator(`#input_${no}_1`)).toHaveValue('29');
    await expect(page.locator(`#input_${no}_2`)).toHaveValue('-19');
    await expect(page.locator(`#input_${no}_3`)).toHaveValue('28');
  });

  test('TC-BD-05 [👤]: Demo starten: Auswahl aus drei Sportarten, Badminton-Demo mit 21er-Sätzen', async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.btnDemo.first().click();
    const dlg = page.locator('div[id*="DlgDemoSport_ModalId"]');
    await expect(dlg).toBeVisible({ timeout: 5000 });
    await expect(dlg.locator('#DlgDemoSport_Sport-TT')).toHaveText('Tischtennis');
    await expect(dlg.locator('#DlgDemoSport_Sport-PB')).toHaveText('Pickleball');
    await expect(dlg.locator('#DlgDemoSport_Sport-BD')).toHaveText('Badminton');
    await page.locator('#DlgDemoSport_Sport-BD').click();

    const app = page.locator('#Main_AppWrapper');
    await expect(app).toContainText('Badminton Open', { timeout: 15000 });
    for (const c of ['Herreneinzel', 'Dameneinzel', 'Herrendoppel', 'Damendoppel', 'Mixed']) await expect(app).toContainText(c);
    await expect(app).not.toContainText('TTR');

    // Vorrunde Herreneinzel: Ergebnisse mit Sätzen bis 21 (Gewinner mindestens 21 Punkte), Feld statt Tisch
    await page.locator('tr', { hasText: 'Herreneinzel' }).locator('.comp-link').click();
    await page.locator('.stage-link', { hasText: 'Vorrunde' }).first().click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(app.locator('th', { hasText: 'Satz 1' }).first()).toBeVisible({ timeout: 5000 });
    await expect(app).not.toContainText('Tisch');
    await expect(app).not.toContainText('TTR');
    const no = (await app.locator('tr[id^="row-"]').first().getAttribute('id'))!.substring(4);
    await expect(page.locator(`#sets_${no}`)).toHaveText(/^[0-2]:[0-2]$/);
    const v = await page.locator(`#input_${no}_1`).inputValue();
    expect(Math.abs(parseInt(v, 10))).toBeLessThanOrEqual(29);
  });
});
