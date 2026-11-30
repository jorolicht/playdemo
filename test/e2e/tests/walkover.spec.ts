import { test, expect, Page } from '@playwright/test';
import fs from 'fs';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * UseCase 49: Aufgabe und kampflose Spiele nach den WO-Regeln (shared.format.Walkover, dialogs.DlgWalkover,
 * pages.Stage.StageInput) sowie Prüfung und Anleitung beim click-TT-Export (pages.ClickTTPanel).
 *
 * Demo-Turnier, D-Klasse Damen Einzel, Vorrunde (Gruppen, Spiele 3–5 offen).
 */

/** Startet das Demo-Turnier und öffnet die Ergebniseingabe der Vorrunde der D-Klasse Damen Einzel. */
async function openInput(page: Page) {
  const main = new MainViewPage(page);
  await main.goto();
  await main.startDemo();
  await page.locator('tr', { hasText: 'D-Klasse Damen Einzel' }).locator('.comp-link').click();
  await page.locator('.stage-link', { hasText: 'Vorrunde' }).click();
  await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
  await expect(page.locator('#nameA-4')).toBeVisible({ timeout: 10000 });
}

/** Öffnet über den Spielinfo-Dialog den Dialog „Aufgabe / kampflos“. */
async function openWalkover(page: Page, gameNo: number) {
  await page.locator(`button[id$="InfoMatchBtn-${gameNo}"]`).click();
  const info = page.locator('.modal.show');
  await expect(info).toBeVisible();
  await info.locator('#BoxButton_Walkover').click();
  const dlg = page.locator('[data-testid="dlg-walkover"]');
  await expect(dlg).toBeVisible({ timeout: 5000 });
  return dlg;
}

/** Name von Spieler B eines Spiels (Ergebniseingabe). */
async function nameB(page: Page, gameNo: number): Promise<string> {
  return ((await page.locator(`#nameB-${gameNo}`).textContent()) || '').trim();
}

test.describe('UseCase 49: Aufgabe und kampflose Spiele (WO-Regeln)', () => {

  test('TC-WO-01 [👤]: Aufgabe während des Spiels: Ergebnis bis zum Sieg aufgefüllt, offene Spiele des Spielers kampflos, Kennzeichnung wieder entfernbar', async ({ page }) => {
    await openInput(page);
    const retiring = await nameB(page, 4);
    // ein vollständiger Satz eingetragen (11:5 für A), B gibt im 2. Satz bei 6 Punkten auf
    await page.locator('#input_4_1').fill('5');
    let dlg = await openWalkover(page, 4);
    await dlg.locator('#dlg-walkover-retB').check();
    await dlg.locator('[data-testid="dlg-walkover-points"]').fill('6');
    await dlg.locator('[data-testid="dlg-walkover-ok"]').click();
    await expect(dlg).toBeHidden();

    // Spiel 4: Aufgabe gekennzeichnet, Ergebnis 3:0 für A (11:5, 11:6, 11:0)
    const flag4 = page.locator('#row-4 [data-testid="wo-flag"]');
    await expect(flag4).toHaveAttribute('data-wo', 'ret:B', { timeout: 10000 });
    await expect(flag4).toHaveText('Aufg.');
    expect(await page.locator('#input_4_1').inputValue()).toBe('5');
    expect(await page.locator('#input_4_2').inputValue()).toBe('6');
    expect(await page.locator('#input_4_3').inputValue()).toBe('0');

    // weitere offene Spiele der Aufgebenden: automatisch kampflos (w.o.)
    const autoRows = page.locator('tr', { hasText: retiring }).filter({ has: page.locator('[data-wo^="awo:"]') });
    const auto = await autoRows.count();
    for (let i = 0; i < auto; i++) await expect(autoRows.nth(i).locator('[data-testid="wo-flag"]')).toHaveText('w.o.');

    // Kennzeichnung entfernen: automatische Wertungen werden zurückgenommen
    dlg = await openWalkover(page, 4);
    await expect(dlg.locator('#dlg-walkover-retB')).toBeChecked();
    await dlg.locator('#dlg-walkover-').check();
    await dlg.locator('[data-testid="dlg-walkover-ok"]').click();
    await expect(page.locator('#row-4 [data-testid="wo-flag"]')).toHaveCount(0, { timeout: 10000 });
    await expect(page.locator('[data-wo^="awo:"]')).toHaveCount(0);
  });

  test('TC-WO-02 [👤]: Nicht angetreten: 0:11 je Satz für den Gegner; Aufgabe bei entschiedenem Spiel bzw. falschem Sieger abgelehnt', async ({ page }) => {
    await openInput(page);
    let dlg = await openWalkover(page, 5);
    await dlg.locator('#dlg-walkover-woA').check();
    await dlg.locator('[data-testid="dlg-walkover-ok"]').click();
    const flag = page.locator('#row-5 [data-testid="wo-flag"]');
    await expect(flag).toHaveAttribute('data-wo', 'wo:A', { timeout: 10000 });
    await expect(flag).toHaveText('w.o.');
    expect(await page.locator('#input_5_1').inputValue()).toBe('-0');

    // Spiel 5 ist entschieden (B gewinnt): „A gibt auf“ passt, „B gibt auf“ wird abgelehnt
    dlg = await openWalkover(page, 5);
    await dlg.locator('#dlg-walkover-retB').check();
    await dlg.locator('[data-testid="dlg-walkover-ok"]').click();
    await expect(dlg.locator('[data-testid="dlg-walkover-error"]')).toContainText('Gegner das Spiel gewonnen');
    await dlg.locator('#dlg-walkover-retA').check();
    await dlg.locator('[data-testid="dlg-walkover-ok"]').click();
    await expect(dlg).toBeHidden();
    await expect(flag).toHaveAttribute('data-wo', 'ret:A', { timeout: 10000 });
  });

  test('TC-WO-03 [👤]: click-TT-Export: Prüfung, Liste der Aufgaben zum Kennzeichnen, Anleitung; Ergebnis der Aufgabe in der XML', async ({ page }) => {
    await openInput(page);
    const a = ((await page.locator('#nameA-4').textContent()) || '').trim();
    await page.locator('#input_4_1').fill('5');
    const dlg = await openWalkover(page, 4);
    await dlg.locator('#dlg-walkover-retB').check();
    await dlg.locator('[data-testid="dlg-walkover-points"]').fill('6');
    await dlg.locator('[data-testid="dlg-walkover-ok"]').click();
    await expect(page.locator('#row-4 [data-testid="wo-flag"]')).toHaveAttribute('data-wo', 'ret:B', { timeout: 10000 });

    await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
    await page.locator('#TourneyInfo_BtnClickTT').click();
    await page.locator('#TourneyInfo_BtnCttExport').click();
    await page.locator('#generate-ctt-results-btn').click();
    await expect(page.locator('[data-testid="ctt-export-check"]')).toBeVisible({ timeout: 5000 });
    await expect(page.locator('[data-testid="ctt-export-check"]')).toContainText('Prüfung');
    await expect(page.locator('[data-testid="ctt-export-guide"]')).toContainText('Ergebnis-Importer');
    const wo = page.locator('[data-testid="ctt-export-wo"]');
    await expect(wo).toBeVisible();
    await expect(wo).toContainText(`Sieg ${a.split(',')[0]}`);   // Liste mit vollem Namen
    await expect(wo).toContainText('Aufgabe von');
    await expect(wo).toContainText('nicht angetreten');            // automatisch kampflose Folgespiele

    // Auswahl ändern: Prüfung wird neu berechnet (ohne Abschnitte keine Liste)
    const boxes = page.locator('.ctt-stage-checkbox');
    for (let i = 0; i < await boxes.count(); i++) await boxes.nth(i).uncheck();
    await expect(wo).toBeHidden();
    for (let i = 0; i < await boxes.count(); i++) await boxes.nth(i).check();
    await expect(wo).toBeVisible();

    const download = page.waitForEvent('download');
    await page.locator('#download-ctt-results-btn').click();
    const xml = fs.readFileSync(await (await download).path()!, 'utf8');
    expect(xml).toContain('<matches>');
    // Aufgabe von B im 2. Satz bei 6 Punkten: 11:5, 11:6, 11:0 (TTR-relevant, normal exportiert)
    expect(xml).toMatch(/<match [^>]*set-a-1="11" set-b-1="5" set-a-2="11" set-b-2="6" set-a-3="11" set-b-3="0"[^>]*sets-a="3" sets-b="0"/);
  });

  test('TC-WO-04 [👤]: click-TT-Export: jede Spieler- bzw. Paar-ID gehört zur Konkurrenz, in der das Spiel steht', async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.startDemo();
    await page.locator('#TourneyInfo_BtnClickTT').click();
    await page.locator('#TourneyInfo_BtnCttExport').click();
    await page.locator('#generate-ctt-results-btn').click();
    await expect(page.locator('[data-testid="ctt-export-check"]')).toBeVisible({ timeout: 5000 });
    const download = page.waitForEvent('download');
    await page.locator('#download-ctt-results-btn').click();
    const xml = fs.readFileSync(await (await download).path()!, 'utf8');

    const blocks = xml.split('<competition ').slice(1);
    let checked = 0;   // Demo-Turnier: nur Einzel mit Spielen (Doppel ohne Spielphase)
    for (const block of blocks) {
      const own = new Set([...block.matchAll(/<player [^>]*\bid="([^"]+)"/g)].map(m => m[1]));   // Reihenfolge der Attribute beliebig
      for (const m of block.matchAll(/<match [^>]*player-a="([^"]*)" player-b="([^"]*)"/g)) {
        expect(own.has(m[1]), `player-a ${m[1]}`).toBe(true);
        expect(own.has(m[2]), `player-b ${m[2]}`).toBe(true);
        checked++;
      }
    }
    expect(checked).toBeGreaterThan(0);
  });
});
