import { test, expect } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';
import { TourneyNewPage } from '../pages/TourneyNewPage';
import { TourneyInfoPage } from '../pages/TourneyInfoPage';

/**
 * UseCase 56: Pickleball als Sportart (shared/sports/pb_001.json, CompCategory.PB, doc/sports/pickleball.md).
 *
 * Schritt 2: Sportart beim Anlegen des Turniers wählen; neue Wettbewerbe übernehmen die Sportart des Turniers und
 * bekommen das Wertungssystem von Pickleball (pb_001). Tischtennis bleibt Standard.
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
});
