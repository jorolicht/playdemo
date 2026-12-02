import { test, expect } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';
import { ADMIN_STATE, ADMIN_USER } from '../helpers/adminAuth';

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

test('TC-I18N-02 [👑]: Verwaltungsseite (Management) auf Englisch, auch die per Scala erzeugten Teile', async ({ browser, browserName }) => {
  test.skip(!ADMIN_USER, 'WP_ADMIN_USER nicht gesetzt');
  test.skip(browserName !== 'chromium', 'nur Chromium');
  const ctx = await browser.newContext({ ignoreHTTPSErrors: true, storageState: ADMIN_STATE });
  await ctx.addInitScript(() => localStorage.setItem('tourney_lang', 'en'));   // Seite ohne eigene Sprach-URL
  const page = await ctx.newPage();
  await page.goto('/login/');
  await page.getByRole('link', { name: 'Management' }).click();   // Navbar (erscheint, sobald die Rolle geladen ist)
  await expect(page.getByText('User management')).toBeVisible({ timeout: 10000 });
  await expect(page.locator('body')).not.toContainText('Benutzer Suchen');
  // Vereinsliste wird per Scala erzeugt (Buttons „Rename“)
  await expect(page.getByRole('button', { name: 'Rename' }).first()).toBeVisible({ timeout: 10000 });
  await ctx.close();
});

