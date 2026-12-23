import { test, expect, Page, Download } from '@playwright/test';
import * as fs from 'fs';
import * as path from 'path';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * Werkzeug (kein Test): baut das Schach-Demo-Turnier site/data/demo_tourney_ch.json fertig.
 *
 * Voraussetzung: Grunddaten aus `python3 site/data/make_demo_chess.py` und ein Build (`APP_ENV=dev sbt compile`),
 * der sie ins Plugin kopiert. Das Werkzeug startet das Schach-Demo, spielt im "Open" (Schweizer System über die
 * Paarungs-Engine, 5 Runden) die Runden 1–3 mit Demo-Ergebnissen und lost Runde 4 aus, legt für "Senioren" ein
 * Rundenturnier (Berger-Tabelle) mit allen Ergebnissen an und exportiert das Turnier zurück in die Datei.
 * Danach erneut bauen.
 *
 * Aufruf: MAKE_DEMO=1 npx playwright test tests/tool_demo_chess.spec.ts --project=chromium
 */
test.skip(!process.env.MAKE_DEMO, 'nur mit MAKE_DEMO=1 (erzeugt site/data/demo_tourney_ch.json)');

/** Öffnet einen Wettbewerb des Demo-Turniers und legt den Abschnitt "Turnier" an (bleibt in StageAdmin). */
async function newStage(page: Page, compName: string) {
  await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
  await page.locator('tr', { hasText: compName }).locator('.comp-link').click();
  await page.locator('button[id*="BtnStartStage"]').click();
  await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Turnier');
  await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
  await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
}

/** Trägt in der Ergebniseingabe Demo-Ergebnisse für alle offenen Spiele ein. */
async function demoScores(page: Page) {
  const btn = page.locator('button[id*="BtnDemoScores"]');
  await expect(btn).toBeEnabled({ timeout: 5000 });
  await btn.click();
  await expect(btn).toBeDisabled({ timeout: 5000 });
}

test('Schach-Demo erzeugen', async ({ browser }) => {
  const ctx = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE', acceptDownloads: true });
  const page = await ctx.newPage();
  const main = new MainViewPage(page);
  await main.goto();
  await main.startDemo('CH');
  await expect(page.locator('body')).toContainText('Schach Open', { timeout: 15000 });

  // Open: Schweizer System über die Engine, 5 Runden, Runden 1–3 gespielt, Runde 4 ausgelost
  await newStage(page, 'Open');
  await page.locator('#StageAdmin_SelectDrawMode').selectOption('SW');
  await page.locator('#StageAdmin_BtnStartDrawing').click();
  await expect(page.locator('#StageDraw_SelectChessRounds')).toBeVisible({ timeout: 5000 });
  await page.locator('#StageDraw_SelectChessRounds').selectOption('5');
  await expect(page.locator('#StageDraw_SelectChessRounds')).toHaveValue('5');
  for (let round = 1; round <= 3; round++) {
    await page.locator('#StageDraw_BtnStartSwiss').click();
    await expect(page.locator(`#round-section-${round}`)).toBeVisible({ timeout: 5000 });
    await demoScores(page);
    await page.locator('#StageInput_BtnStartNextRound').click();
    await expect(page.locator(`#round${round + 1}-tab`)).toBeVisible({ timeout: 10000 });
  }

  // Senioren: Rundenturnier nach Berger-Tabelle, alle Ergebnisse
  await newStage(page, 'Senioren');
  await page.locator('#StageAdmin_SelectDrawMode').selectOption('RR');
  await page.locator('#StageAdmin_BtnStartDrawing').click();
  await page.locator('#StageDraw_BtnStartPlaying').click();
  await demoScores(page);

  // Export über "Meine Turniere → Turnier in Datei exportieren"
  await page.locator('#myTourneysDropdown').click();
  await page.locator('a[id*="ExportLocalId"]').click();
  await expect(page.locator('div[id*="DlgExportTourney_ModalId"].modal')).toBeVisible({ timeout: 5000 });
  await page.locator('input[id*="DlgExportTourney_InputFilenameId"]').fill(`demo_ch_${Date.now()}.json`);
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
  const out = path.resolve(__dirname, '../../../site/data/demo_tourney_ch.json');
  fs.writeFileSync(out, JSON.stringify(data, null, 1) + '\n');
  await ctx.close();
});
