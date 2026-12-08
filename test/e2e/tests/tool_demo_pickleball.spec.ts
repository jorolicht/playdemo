import { test, expect, Page, Download } from '@playwright/test';
import * as fs from 'fs';
import * as path from 'path';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * Werkzeug (kein Test): baut das Pickleball-Demo-Turnier site/data/demo_tourney_pb.json fertig.
 *
 * Voraussetzung: Grunddaten aus `python3 site/data/make_demo_pickleball.py` und ein Build (`APP_ENV=dev sbt compile`),
 * der sie ins Plugin kopiert. Das Werkzeug startet das Pickleball-Demo, legt für "Mixed offen" eine Vorrunde
 * (Jeder gegen jeden) mit Ergebnissen und für "Herren Doppel 4.0+" eine ausgeloste Vorrunde ohne Ergebnisse an und
 * exportiert das Turnier zurück in die Datei. Danach erneut bauen.
 *
 * Aufruf: MAKE_DEMO=1 npx playwright test tests/tool_demo_pickleball.spec.ts --project=chromium
 */
test.skip(!process.env.MAKE_DEMO, 'nur mit MAKE_DEMO=1 (erzeugt site/data/demo_tourney_pb.json)');

/** Legt im geöffneten Demo-Turnier für einen Wettbewerb einen Abschnitt "Vorrunde" (Jeder gegen jeden) an und lost aus. */
async function startRoundRobin(page: Page, compName: string) {
  await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
  await page.locator('tr', { hasText: compName }).locator('.comp-link').click();
  await page.locator('button[id*="BtnStartStage"]').click();
  await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Vorrunde');
  await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
  await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
  await page.locator('#StageAdmin_SelectDrawMode').selectOption('RR');
  await page.locator('#StageAdmin_BtnStartDrawing').click();
  await page.locator('#StageDraw_BtnStartPlaying').click();
  await expect(page.locator('button[id*="BtnDemoScores"]')).toBeVisible({ timeout: 5000 });
}

test('Pickleball-Demo erzeugen', async ({ browser }) => {
  const ctx = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE', acceptDownloads: true });
  const page = await ctx.newPage();
  const main = new MainViewPage(page);
  await main.goto();
  await main.startDemo('PB');
  await expect(page.locator('body')).toContainText('Pickleball Open', { timeout: 15000 });

  await startRoundRobin(page, 'Mixed offen');
  await page.locator('button[id*="BtnDemoScores"]').click();
  await expect(page.locator('button[id*="BtnDemoScores"]')).toBeDisabled({ timeout: 5000 });

  await startRoundRobin(page, 'Herren Doppel 4.0+');

  // Export über "Meine Turniere → Turnier in Datei exportieren"
  await page.locator('#myTourneysDropdown').click();
  await page.locator('a[id*="ExportLocalId"]').click();
  await expect(page.locator('div[id*="DlgExportTourney_ModalId"].modal')).toBeVisible({ timeout: 5000 });
  await page.locator('input[id*="DlgExportTourney_InputFilenameId"]').fill(`demo_pb_${Date.now()}.json`);
  const [download]: [Download, void] = await Promise.all([
    page.waitForEvent('download', { timeout: 7000 }),
    page.locator('button[id*="DlgExportTourney_ApplyId"]').click(),
  ]);
  const data = JSON.parse(fs.readFileSync(await download.path(), 'utf8'));
  const t = data.tourney.tourney;
  // ohne Präfix "Demo:" speichern (wird beim Laden ergänzt), Platzhalter (null) am Ende entfernen
  t.name = String(t.name).replace(/^Demo:\s*/, '');
  t.competitions = t.competitions.filter((c: any) => c !== null);
  t.stages = t.stages.filter((s: any) => s !== null);
  expect(t.stages.length).toBe(2);
  const out = path.resolve(__dirname, '../../../site/data/demo_tourney_pb.json');
  fs.writeFileSync(out, JSON.stringify(data, null, 1) + '\n');
  await ctx.close();
});
