import { test, expect, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';
import { TourneyNewPage } from '../pages/TourneyNewPage';
import { TourneyInfoPage } from '../pages/TourneyInfoPage';

/**
 * UseCase 60: Squash als Sportart (shared/sports/sq_001.json, CompCategory.SQ, doc/sports/squash.md).
 *
 * Sportart beim Anlegen des Turniers wählen; neue Wettbewerbe bekommen das Wertungssystem von Squash (sq_001).
 * Keine Spielstärke, Best of 5 (Variante Best of 3), Sätze bis 11, Begriffe Court/Punkte.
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

/** Legt ein lokales Squash-Turnier an (Start in 14 Tagen) und liefert das Startdatum (JJJJ-MM-TT). */
async function createSquashTourney(page: Page, name: string): Promise<string> {
  const main = new MainViewPage(page);
  const form = new TourneyNewPage(page);
  await main.goto();
  await main.startFullTourney();
  await expect(form.inputName).toBeVisible({ timeout: 5000 });
  const start = isoDate(new Date(Date.now() + 14 * 86400000));
  await form.fillForm({ name, ident: 'SQ-01', organizer: 'Squash Club Test', startDate: start, endDate: start });
  await form.selectTyp.selectOption('SQ');
  await form.save();
  await expect(page.locator('body')).toContainText(name, { timeout: 7000 });
  return start;
}

test.describe('UseCase 60: Squash als Sportart', () => {
  test('TC-SQ-01 [👤]: Squash beim Anlegen wählbar, Tischtennis vorausgewählt', async ({ page }) => {
    const main = new MainViewPage(page);
    const form = new TourneyNewPage(page);
    await main.goto();
    await main.startFullTourney();
    await expect(form.selectTyp).toBeVisible({ timeout: 5000 });
    await expect(form.selectTyp.locator('option[value="SQ"]')).toHaveText('Squash');
    await expect(form.selectTyp).toHaveValue('TT');
  });

  test('TC-SQ-02 [👤]: Squash-Turnier: Sportart angezeigt, Wettbewerb mit Wertungssystem sq_001', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const name = `Squash Open ${Date.now() % 100000}`;
    const start = await createSquashTourney(page, name);
    await expect(page.locator('#Main_AppWrapper')).toContainText('Squash');

    await info.openAddCompetition();
    await expect(info.selectCompCategory).toHaveValue('SQ');
    await info.fillCompetition('Herren', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Herren', { timeout: 5000 });

    await expect.poll(async () => {
      const c = await localCompetition(page, 'Herren');
      return c && { category: c.category, scoring: c.scoring };
    }, { timeout: 5000 }).toEqual({ category: 'SQ', scoring: 'sq_001' });
  });

  test('TC-SQ-03 [👤]: Keine Spielstärke, Best of 5/3, Ergebniseingabe bis 11, Court statt Tisch', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const start = await createSquashTourney(page, `Squash Satz ${Date.now() % 100000}`);
    const app = page.locator('#Main_AppWrapper');

    // Wettbewerb: keine Grenzen der Spielstärke
    await info.openAddCompetition();
    await expect(page.locator('input[id*="DlgCompetition_TtrFromId"]')).toBeHidden();
    await info.fillCompetition('Herren', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Herren', { timeout: 5000 });
    await expect(app).not.toContainText('TTR');

    // Spieler anmelden: kein Feld für die Spielstärke
    await page.locator('tr', { hasText: 'Herren' }).locator('.comp-link').click();
    await page.evaluate(() => (window as any).appLoadPage('PlayerRegistration', ''));
    await page.locator('button[id*="PlayerRegistration_BtnAddParticipant"]').click();
    const dlg = page.locator('.modal.show');
    await expect(dlg.locator('input[id*="DlgAddSingle_InputLastId"]')).toBeVisible({ timeout: 5000 });
    await expect(dlg.locator('input[id*="DlgAddSingle_InputTtrId"]')).toBeHidden();
    await dlg.locator('input[id*="DlgAddSingle_InputLastId"]').fill('Boast');
    await dlg.locator('input[id*="DlgAddSingle_InputFirstId"]').fill('Nick');
    await dlg.locator('input[id*="DlgAddSingle_InputClubId"]').fill('SC Test');
    await dlg.locator('button[id*="DlgAddSingle_ApplyId"]').click();
    await expect(page.locator('.modal.show')).toHaveCount(0, { timeout: 5000 });
    await expect(app).toContainText('Boast', { timeout: 5000 });
    await expect(app).not.toContainText('TTR');

    // Abschnitt: Standard 3 Gewinnsätze (Best of 5), Variante Best of 3
    await page.evaluate(() => (window as any).appLoadPage('CompetitionInfo', ''));
    await page.locator('button[id*="BtnStartStage"]').click();
    await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Gruppe');
    await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
    await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
    const sets = page.locator('#rnd-sets');
    await expect(sets).toHaveValue('3', { timeout: 5000 });
    expect((await sets.locator('option').allTextContents()).map(o => o.trim()).sort())
      .toEqual(['2 Gewinnsätze (Best of 3)', '3 Gewinnsätze (Best of 5)']);

    for (let i = 0; i < 3; i++) await page.locator('#StageAdmin_BtnAddDummy').click();
    await page.locator('#StageAdmin_SelectDrawMode').selectOption('RR');
    await page.locator('#StageAdmin_BtnStartDrawing').click();
    await page.locator('#StageDraw_BtnStartPlaying').click();

    // Ergebniseingabe: "Satz 1 … Satz 5", Court statt Tisch, keine Spielstärke
    await expect(app.locator('th', { hasText: 'Satz 1' }).first()).toBeVisible({ timeout: 5000 });
    await expect(app.locator('th', { hasText: 'Satz 5' }).first()).toBeVisible();
    await expect(app).not.toContainText('Tisch');
    await expect(app).not.toContainText('TTR');

    // Schnelleingabe bis 11: "9" = 11:9, "-7" = 7:11, "10" = 12:10, "5" = 11:5 -> 3:1
    const no = (await app.locator('tr[id^="row-"]').first().getAttribute('id'))!.substring(4);
    await page.locator(`#input_${no}_1`).fill('9');
    await page.locator(`#input_${no}_2`).fill('-7');
    await page.locator(`#input_${no}_3`).fill('10');
    await page.locator(`#input_${no}_4`).fill('5');
    await expect(page.locator(`#sets_${no}`)).toHaveText('3:1');
    const save = page.locator(`#row-${no} button.btn-success`).first();
    await expect(save).toBeEnabled();
    await save.click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(page.locator(`#sets_${no}`)).toHaveText('3:1', { timeout: 5000 });
    await expect(page.locator(`#input_${no}_3`)).toHaveValue('10');
  });

  test('TC-SQ-05 [👤]: Demo starten: Squash wählbar, Squash-Demo mit Sätzen bis 11', async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.btnDemo.first().click();
    const dlg = page.locator('div[id*="DlgDemoSport_ModalId"]');
    await expect(dlg).toBeVisible({ timeout: 5000 });
    await expect(dlg.locator('#DlgDemoSport_Sport-SQ')).toHaveText('Squash');
    await page.locator('#DlgDemoSport_Sport-SQ').click();

    const app = page.locator('#Main_AppWrapper');
    await expect(app).toContainText('Squash Open', { timeout: 15000 });
    for (const c of ['Herreneinzel', 'Dameneinzel', 'Doppel']) await expect(app).toContainText(c);
    await expect(app).not.toContainText('TTR');

    // Vorrunde Herreneinzel: Ergebnisse mit Sätzen bis 11, Court statt Tisch
    await page.locator('tr', { hasText: 'Herreneinzel' }).locator('.comp-link').click();
    await page.locator('.stage-link', { hasText: 'Vorrunde' }).first().click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(app.locator('th', { hasText: 'Satz 5' }).first()).toBeVisible({ timeout: 5000 });
    await expect(app).not.toContainText('Tisch');
    const no = (await app.locator('tr[id^="row-"]').first().getAttribute('id'))!.substring(4);
    await expect(page.locator(`#sets_${no}`)).toHaveText(/^[0-3]:[0-3]$/);
  });
});
