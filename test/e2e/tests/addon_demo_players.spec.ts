import { test, expect, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * UseCase 53: Addon-Konsole – Demo-Spieler und Gruppenergebnisse mit direktem Vergleich
 * (addon.TestCompetition Nr. 8, addon.TestResult Nr. 2, shared.format.HeadToHeadDemo; doc/AddonCommands.md).
 *
 * Nur mit eingebundener Konsole (APP_ADDON=true, Standard bei APP_ENV=dev). Lokales Demo-Turnier ohne Anmeldung.
 */

/** Führt ein Konsolenkommando aus und liefert die gesamte Ausgabe (die Konsole öffnet sich nach jedem Kommando neu). */
async function consoleCmd(page: Page, cmd: string, expectText: string | RegExp): Promise<string> {
  const input = page.locator('input[id^="DlgPrompt_"]');
  if (!(await input.isVisible())) await page.evaluate(() => (window as any).startConsole());
  await page.waitForTimeout(400);                      // Neustart der Konsole (200 ms) abwarten
  await expect(input).toBeVisible({ timeout: 5000 });
  await input.fill(cmd);
  await page.getByRole('button', { name: 'EXECUTE' }).click();
  const out = page.locator('pre[id^="DlgPrompt_"]');
  await expect(out).toContainText(expectText, { timeout: 10000 });
  return (await out.textContent()) || '';
}

/** Legt einen Einzel-Wettbewerb an (neueste Version des Wertungssystems, tt_003) und öffnet ihn. */
async function newCompetition(page: Page, name: string) {
  await page.locator('[id^="TourneyInfo_BtnAddComp"]').click();
  await page.locator('#DlgCompetition_CompNameId').fill(name);
  await page.locator('#DlgCompetition_CompTypId').selectOption('SINGLE');
  await page.locator('#DlgCompetition_ApplyId').click();
  await expect(page.locator('#DlgCompetition_ModalId')).not.toBeVisible({ timeout: 5000 });
  await page.locator('tr', { hasText: name }).locator('.comp-link').click();
}

test.describe('UseCase 53: Addon-Konsole, Demo-Spieler und direkter Vergleich', () => {
  test.beforeEach(async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    test.skip(await page.evaluate(() => typeof (window as any).startConsole !== 'function'), 'ohne Addon-Konsole (APP_ADDON)');
    await main.startDemo();
  });

  test('TC-ADDON-01 [🌐]: competition 8 meldet Demo-Spieler im ausgewählten Wettbewerb an', async ({ page }) => {
    await page.locator('tr', { hasText: 'B-Klasse Damen Einzel' }).locator('.comp-link').click();
    const out = await consoleCmd(page, 'test --group competition --number 8 --param 5', /Added 5 demo players/);
    expect(out).toContain('now 16 participants');
    expect((out.match(/TTC Demo, TTR/g) || []).length).toBe(5);
    // erneuter Aufruf: andere Namen, keine Dubletten
    const out2 = await consoleCmd(page, 'test --group competition --number 8 --param 3', /now 19 participants/);
    const names = [...out2.matchAll(/\] ([^(]+) \(TTC Demo/g)].map(m => m[1].trim());
    expect(names.length).toBe(8);
    expect(new Set(names).size).toBe(8);
    await consoleCmd(page, 'test --group competition --number 8 --param 99', /number of players \(1-32\)/);
  });

  for (const n of [3, 4, 5]) {
    test(`TC-ADDON-0${n - 1} [🌐]: ${n}er-Gruppe: result 2 trägt ein, der direkte Vergleich entscheidet die Plätze`, async ({ page }) => {
      const expected: Record<number, string[]> = { 3: ['2', '3', '1'], 4: ['1', '2', '4', '3'], 5: ['1', '2', '4', '3', '5'] };
      await newCompetition(page, `Direkter Vergleich ${n}`);
      // zwei n-er-Gruppen (Gruppenmodi verlangen mindestens zwei Gruppen)
      await consoleCmd(page, `test --group competition --number 8 --param ${2 * n}`, new RegExp(`Added ${2 * n} demo players`));
      await page.locator('#DlgPrompt_CancelId').click();     // Konsole verdeckt sonst die Buttons oben rechts
      await expect(page.getByText(`Teilnehmerliste (${2 * n})`)).toBeVisible({ timeout: 5000 });

      // Abschnitt mit einer n-er-Gruppe auslosen und starten
      await page.locator('button[id*="BtnStartStage"]').click();
      await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Vorrunde');
      await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
      await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
      await page.evaluate(() => (window as any).appLoadPage('StageAdmin', ''));
      await expect(page.locator('select[id$="SelScoring"]')).toHaveValue('tt_003', { timeout: 10000 });
      await page.locator('select[id*="SelectDrawMode"]').selectOption(`GRPS${n}`);
      await page.locator('button[id*="BtnStartDrawing"]').click();
      await page.locator('button[id*="BtnStartPlaying"]').click();
      await expect(page.locator('button[id*="BtnDemoScores"]')).toBeVisible({ timeout: 10000 });

      const out = await consoleCmd(page, 'test --group result --number 2', /expected places/);
      const line = `(${n} players): expected places by position ${expected[n].join(', ')}`;
      expect(out.split(line).length - 1).toBe(2);
      expect(out).not.toContain('Warning');

      // Ergebnistabelle: Plätze in Reihenfolge der Positionen
      await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
      const tables = page.locator('table:has(th:text-is("Platz"))');
      await expect(tables).toHaveCount(2, { timeout: 10000 });
      for (let g = 0; g < 2; g++)
        await expect(tables.nth(g).locator('tbody tr td:last-child')).toHaveText(expected[n]);
    });
  }
});
