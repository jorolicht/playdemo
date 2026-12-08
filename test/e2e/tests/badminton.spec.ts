import { test, expect, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';
import { TourneyNewPage } from '../pages/TourneyNewPage';
import { TourneyInfoPage } from '../pages/TourneyInfoPage';

/**
 * UseCase 57: Badminton als Sportart (shared/sports/bd_001.json, CompCategory.BD, doc/sports/badminton.md).
 *
 * Schritt 2: Sportart beim Anlegen des Turniers wählen; neue Wettbewerbe übernehmen die Sportart des Turniers und
 * bekommen das Wertungssystem von Badminton (bd_001).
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
});
