import { test, expect } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * Englische Oberfläche: Texte der Templates kommen aus den Meldungsdateien (22_Templates), nicht mehr fest auf
 * Deutsch. Lokales Demo-Turnier, gestartet von der englischen Startseite (/en/).
 */
test('TC-I18N-01 [🌐]: Ergebniseingabe und Ergebnistabelle auf Englisch', async ({ page }) => {
  await page.goto('/en/');
  await page.waitForLoadState('domcontentloaded');
  await new MainViewPage(page).startDemo();
  await page.locator('tr', { hasText: 'D-Klasse Damen Einzel' }).locator('.comp-link').click();
  await page.locator('.stage-link', { hasText: 'Vorrunde' }).click();
  await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
  const head = page.locator('table thead').first();
  await expect(head).toContainText('Player B', { timeout: 10000 });
  await expect(head).toContainText('Actions');
  await expect(head).not.toContainText('Spieler B');
  await expect(page.getByText('Back to overview')).toBeVisible();
  await expect(page.locator('button[title="Referee sheet"]').first()).toBeAttached();

  await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
  await expect(page.locator('table thead').first()).toContainText('Place', { timeout: 10000 });
});
