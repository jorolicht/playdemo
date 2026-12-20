import { test, expect, Browser, BrowserContext, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * UseCase 58: Übernahme lokaler Daten nach dem Umzug der Website (client services.Migration, Übergabeseite
 * server/docker/prod/umzug/index.html, doc/server/ServerUmzug.md Abschnitt 4).
 *
 * Voraussetzung Dev-Umgebung: TOURNEY_LEGACY_URL="https://127.0.0.1" in server/docker/dev/.env (frühere Adresse),
 * Router "umzug" am Dienst downloads (https://127.0.0.1/umzug/). Die App läuft unter https://localhost.
 */
const LEGACY = 'https://127.0.0.1';
const MAIN = 'https://localhost';

/** Neuer Browser-Kontext ohne gespeicherte Anmeldung und ohne lokale Daten. */
async function freshContext(browser: Browser): Promise<BrowserContext> {
  return browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE', storageState: { cookies: [], origins: [] } });
}

/** Legt unter der früheren Adresse lokale Daten an (über die Übergabeseite ohne Opener: sie sendet dann nichts). */
async function seedLegacy(ctx: BrowserContext, entries: Record<string, string>) {
  const p = await ctx.newPage();
  await p.goto(`${LEGACY}/umzug/`);
  await p.evaluate((e) => { for (const [k, v] of Object.entries(e)) localStorage.setItem(k, v); }, entries);
  await p.close();
}

/** Liest einen Eintrag des localStorage der Seite. */
async function ls(page: Page, key: string): Promise<string | null> {
  return page.evaluate((k) => localStorage.getItem(k), key);
}

test.describe('UseCase 58: Übernahme lokaler Daten nach dem Umzug', () => {

  test('TC-MIG-01 [👤]: Weiterleitung mit ?from=ts bietet die Übernahme an; Daten kommen an, Parameter verschwindet', async ({ browser }) => {
    const ctx = await freshContext(browser);
    await seedLegacy(ctx, { tourney_mig_marker: 'von-alt', 'App.demo_clubs': '[]' });
    const page = await ctx.newPage();
    await page.goto(`${MAIN}/?from=ts`);

    const dlg = page.locator('#DlgMsgbox_ModalId');
    await expect(dlg).toBeVisible({ timeout: 15000 });
    await expect(dlg).toContainText('127.0.0.1');
    expect(page.url()).not.toContain('from=ts');

    const popupPromise = ctx.waitForEvent('page');
    await page.locator('#BoxButton_Yes').click();
    const popup = await popupPromise;
    expect(popup.url()).toContain(`${LEGACY}/umzug/?to=`);

    await expect(dlg).toContainText('wurden übernommen', { timeout: 15000 });
    expect(await ls(page, 'tourney_mig_marker')).toBe('von-alt');
    expect(await ls(page, 'tourney_migration_done')).toBe('done');
    await page.locator('#BoxButton_Ok').click();
    await page.waitForLoadState('domcontentloaded');
    await ctx.close();
  });

  test('TC-MIG-02 [👤]: Nach Übernahme oder Ablehnung fragt ein erneuter Aufruf mit ?from=ts nicht noch einmal', async ({ browser }) => {
    const ctx = await freshContext(browser);
    await seedLegacy(ctx, { tourney_mig_marker: 'von-alt' });
    const page = await ctx.newPage();
    await page.goto(`${MAIN}/?from=ts`);
    await expect(page.locator('#DlgMsgbox_ModalId')).toBeVisible({ timeout: 15000 });
    await page.locator('#BoxButton_No').click();
    expect(await ls(page, 'tourney_migration_done')).toBe('declined');
    expect(await ls(page, 'tourney_mig_marker')).toBeNull();

    await page.goto(`${MAIN}/?from=ts`);
    await expect(page.locator('#MainView_BtnDemo, [id*="BtnDemo"]').first()).toBeVisible({ timeout: 15000 });
    await expect(page.locator('#DlgMsgbox_ModalId')).not.toBeVisible({ timeout: 3000 });
    await ctx.close();
  });

  test('TC-MIG-03 [👤]: Ohne ?from=ts keine Nachfrage', async ({ browser }) => {
    const ctx = await freshContext(browser);
    const page = await ctx.newPage();
    await page.goto(`${MAIN}/`);
    await expect(page.locator('[id*="BtnDemo"]').first()).toBeVisible({ timeout: 15000 });
    await expect(page.locator('#DlgMsgbox_ModalId')).not.toBeVisible({ timeout: 3000 });
    expect(await ls(page, 'tourney_migration_done')).toBeNull();
    await ctx.close();
  });

  test('TC-MIG-04 [👤]: Vorhandenes lokales Turnier wird nicht ungefragt überschrieben', async ({ browser }) => {
    const ctx = await freshContext(browser);
    await seedLegacy(ctx, { 'App.demo_tourney': '{"anders":true}', tourney_mig_marker: 'von-alt' });
    const page = await ctx.newPage();
    const main = new MainViewPage(page);
    await main.goto();
    await main.startDemo();
    await expect.poll(() => ls(page, 'App.demo_tourney'), { timeout: 10000 }).not.toBeNull();
    const before = await ls(page, 'App.demo_tourney');

    await page.goto(`${MAIN}/?from=ts`);
    const dlg = page.locator('#DlgMsgbox_ModalId');
    await expect(dlg).toBeVisible({ timeout: 15000 });
    await page.locator('#BoxButton_Yes').click();
    await expect(dlg).toContainText('ersetzt werden', { timeout: 15000 });
    await page.locator('#BoxButton_No').click();
    expect(await ls(page, 'App.demo_tourney')).toBe(before);
    expect(await ls(page, 'tourney_mig_marker')).toBeNull();
    await ctx.close();
  });

  test('TC-MIG-05 [🌐]: Übergabeseite sendet nur an erlaubte Ziele', async ({ browser }) => {
    const ctx = await freshContext(browser);
    const page = await ctx.newPage();
    const resp = await page.goto(`${LEGACY}/umzug/?to=${encodeURIComponent('https://evil.example')}`);
    expect(resp?.status()).toBe(200);
    await expect(page.locator('#msg')).toContainText('umgezogen');
    const html = await page.content();
    expect(html).toContain('"https://joroli.de", "https://localhost"');
    await ctx.close();
  });
});
