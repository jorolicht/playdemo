import { test, expect, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * UseCase 63: Paarungs-Engine Schach – bbpPairings (FIDE Dutch) als WebAssembly im Web Worker
 * (services.BbpPairings, wp-plugin/lib/bbppairings, shared.format.Trf, addon.TestChess).
 *
 * Nur mit eingebundener Konsole (APP_ADDON=true, Standard bei APP_ENV=dev). Kein Turnier und keine Anmeldung nötig.
 */

/** Führt ein Konsolenkommando aus und liefert die gesamte Ausgabe (die Konsole öffnet sich nach jedem Kommando neu). */
async function consoleCmd(page: Page, cmd: string, expectText: string | RegExp, timeout = 15000): Promise<string> {
  const input = page.locator('input[id^="DlgPrompt_"]');
  if (!(await input.isVisible())) await page.evaluate(() => (window as any).startConsole());
  await page.waitForTimeout(400);                      // Neustart der Konsole (200 ms) abwarten
  await expect(input).toBeVisible({ timeout: 5000 });
  await input.fill(cmd);
  await page.getByRole('button', { name: 'EXECUTE' }).click();
  const out = page.locator('pre[id^="DlgPrompt_"]');
  await expect(out).toContainText(expectText, { timeout });
  return (await out.textContent()) || '';
}

test.describe('UseCase 63: Paarungs-Engine Schach (WebAssembly)', () => {
  test.beforeEach(async ({ page }) => {
    await new MainViewPage(page).goto();
    test.skip(await page.evaluate(() => typeof (window as any).startConsole !== 'function'), 'ohne Addon-Konsole (APP_ADDON)');
  });

  test('TC-CHESS-01 [🌐]: Runde 2 mit 8 Spielern, Engine aus lib/bbppairings', async ({ page }) => {
    const loaded: string[] = [];
    page.context().on('response', r => { if (r.url().includes('/lib/bbppairings/') && r.status() === 200) loaded.push(r.url().split('/').pop()!.split('?')[0]); });
    await consoleCmd(page, 'test --group chess --number 1', /pairings: 2-1 7-8 4-3 5-6/);
    expect(loaded).toEqual(expect.arrayContaining(['worker.js', 'bbpPairings.js', 'bbpPairings.wasm']));
  });

  test('TC-CHESS-02 [🌐]: Zufallsturnier mit 100 Spielern erzeugt und geprüft', async ({ page }) => {
    const out = await consoleCmd(page, 'test --group chess --number 2 --param 100', /check (ok|error)/, 60000);
    expect(out).toMatch(/generated: 100 players, 9 rounds, exit 0/);
    expect(out).toMatch(/check ok: \d+ rounds/);
  });

  test('TC-CHESS-03 [🌐]: ungültige Turnierdaten ergeben err0271 mit dem Text der Engine', async ({ page }) => {
    const out = await consoleCmd(page, 'test --group chess --number 3', /error: err0271/);
    expect(out).toContain('does not match the game results');
  });

  test('TC-CHESS-04 [🌐]: Turnier mit Trf simuliert (30 Spieler, 7 Runden) und vom Checker bestätigt', async ({ page }) => {
    const out = await consoleCmd(page, 'test --group chess --number 4 --param 30', /check (ok|error)|simulate error/, 60000);
    expect(out).toMatch(/simulated: 30 players, 7 rounds/);
    expect(out).toMatch(/check ok: 7 rounds/);
  });

  test('TC-CHESS-05 [🌐]: Turnier der Engine mit Trf eingelesen, neu geschrieben und geprüft', async ({ page }) => {
    const out = await consoleCmd(page, 'test --group chess --number 5 --param 60', /check (ok|error)|roundtrip error/, 60000);
    expect(out).toMatch(/roundtrip: 60 players, 9 rounds, equal true/);
    expect(out).toMatch(/check ok: 9 rounds/);
  });
});
