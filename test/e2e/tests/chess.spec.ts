import { test, expect, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';
import { TourneyNewPage } from '../pages/TourneyNewPage';
import { TourneyInfoPage } from '../pages/TourneyInfoPage';

/**
 * UseCase 64: Schach als Sportart (shared/sports/ch_001.json, CompCategory.CH, SportConfig.scoreStyle "chess", doc/sports/chess.md).
 *
 * Eine Partie zählt 2 Halbpunkte (1-0 = 2:0, ½-½ = 1:1, 0-1 = 0:2); Anzeige und Eingabe in Schachschreibweise,
 * Punkte mit ½, Spielstärke „Elo/DWZ“, Spielort Brett.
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

/** Legt ein lokales Schachturnier an (Start in 14 Tagen) und liefert das Startdatum (JJJJ-MM-TT). */
async function createChessTourney(page: Page, name: string): Promise<string> {
  const main = new MainViewPage(page);
  const form = new TourneyNewPage(page);
  await main.goto();
  await main.startFullTourney();
  await expect(form.inputName).toBeVisible({ timeout: 5000 });
  const start = isoDate(new Date(Date.now() + 14 * 86400000));
  await form.fillForm({ name, ident: 'CH-01', organizer: 'Schachclub Test', startDate: start, endDate: start });
  await expect(form.selectTyp.locator('option[value="CH"]')).toHaveText('Schach');
  await form.selectTyp.selectOption('CH');
  await form.save();
  await expect(page.locator('body')).toContainText(name, { timeout: 7000 });
  return start;
}

/**
 * Schachturnier mit Wettbewerb „Open“, vier Platzhaltern und gestartetem Rundenturnier; öffnet die Ergebniseingabe
 * und liefert die Nummern der Spiele der ersten Runde. `onDraw` läuft auf der Auslosungsseite vor dem Start.
 */
async function startRoundRobin(page: Page, onDraw?: () => Promise<void>): Promise<string[]> {
  const info = new TourneyInfoPage(page);
  const start = await createChessTourney(page, `Schach Cup ${Date.now() % 100000}`);
  await info.openAddCompetition();
  await info.fillCompetition('Open', `${start}T10:00`, 'SINGLE');
  await info.saveCompetition();
  await expect(info.compTable).toContainText('Open', { timeout: 5000 });
  await page.locator('tr', { hasText: 'Open' }).locator('.comp-link').click();
  await page.evaluate(() => (window as any).appLoadPage('CompetitionInfo', ''));
  await page.locator('button[id*="BtnStartStage"]').click();
  await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Turnier');
  await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
  await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
  // feste Anzahl: nur eine Option „Partie“ (2 Halbpunkte)
  const sets = page.locator('#rnd-sets');
  expect((await sets.locator('option').allTextContents()).map(o => o.trim())).toEqual(['Partie']);
  await expect(sets).toHaveValue('2');
  for (let i = 0; i < 4; i++) await page.locator('#StageAdmin_BtnAddDummy').click();
  await page.locator('#StageAdmin_SelectDrawMode').selectOption('RR');
  await page.locator('#StageAdmin_BtnStartDrawing').click();
  if (onDraw) await onDraw();
  await page.locator('#StageDraw_BtnStartPlaying').click();
  const app = page.locator('#Main_AppWrapper');
  await expect(app.locator('tr[id^="row-"]').first()).toBeVisible({ timeout: 5000 });
  const ids = await app.locator('tr[id^="row-"]').evaluateAll(rows => rows.map(r => r.id.substring(4)));
  return ids;
}

/**
 * Schachturnier mit Wettbewerb „Swiss“, acht Platzhaltern (Schweizer System ab 7) und Auslosung im Schweizer System (Runde 1 noch nicht
 * gestartet); bleibt auf der Auslosungsseite. `beforeStage` läuft nach dem Anlegen des Wettbewerbs (z. B. Anmeldungen),
 * `dummies` ist die Zahl der Platzhalter.
 */
async function drawSwiss(page: Page, beforeStage?: () => Promise<void>, dummies = 8): Promise<void> {
  const info = new TourneyInfoPage(page);
  const start = await createChessTourney(page, `Schach Swiss ${Date.now() % 100000}`);
  await info.openAddCompetition();
  await info.fillCompetition('Swiss', `${start}T10:00`, 'SINGLE');
  await info.saveCompetition();
  await expect(info.compTable).toContainText('Swiss', { timeout: 5000 });
  await page.locator('tr', { hasText: 'Swiss' }).locator('.comp-link').click();
  if (beforeStage) await beforeStage();
  await page.evaluate(() => (window as any).appLoadPage('CompetitionInfo', ''));
  await page.locator('button[id*="BtnStartStage"]').click();
  await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Turnier');
  await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
  await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
  for (let i = 0; i < dummies; i++) await page.locator('#StageAdmin_BtnAddDummy').click();
  await page.locator('#StageAdmin_SelectDrawMode').selectOption('SW');
  await page.locator('#StageAdmin_BtnStartDrawing').click();
  await expect(page.locator('[id^="StageDraw_PlayerItem-"]').first()).toBeVisible({ timeout: 5000 });
}

test.describe('UseCase 64: Schach als Sportart', () => {
  test('TC-CH-01 [👤]: Schach wählbar, Wettbewerb mit Wertungssystem ch_001', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const start = await createChessTourney(page, `Schach Open ${Date.now() % 100000}`);
    await info.openAddCompetition();
    await expect(info.selectCompCategory).toHaveValue('CH');
    // nur Einzel (Wertungssystem ch_001 kennt kein Doppel/Mixed), Spielstärke Elo/DWZ
    expect((await info.dlgCompModal.locator('select[id*="DlgCompetition_CompTypId"] option').allTextContents()).map(t => t.trim()))
      .toEqual(['Einzel']);
    await expect(info.dlgCompModal).toContainText('Elo/DWZ von');
    await info.fillCompetition('Open', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Open', { timeout: 5000 });
    await expect.poll(async () => {
      const c = await localCompetition(page, 'Open');
      return c && { category: c.category, scoring: c.scoring };
    }, { timeout: 5000 }).toEqual({ category: 'CH', scoring: 'ch_001' });
  });

  test('TC-CH-02 [👤]: Ergebnis per Knopf oder Eingabe in Schachschreibweise, Brett statt Tisch', async ({ page }) => {
    const app = page.locator('#Main_AppWrapper');
    const [no1, no2] = await startRoundRobin(page);
    await expect(app.locator('th', { hasText: 'Brett' }).first()).toBeVisible();
    await expect(app).not.toContainText('Tisch');

    // Knopf ½ trägt ½-½ ein, Speichern
    const save1 = page.locator(`#row-${no1} button.btn-success`).first();
    await expect(page.locator(`#row-${no1} [data-testid="chess-buttons"] button`)).toHaveText(['1-0', '½', '0-1']);
    await page.locator(`#row-${no1} [data-testid="chess-buttons"] button`, { hasText: '½' }).click();
    await expect(page.locator(`#input_${no1}_1`)).toHaveValue('½-½');
    await expect(save1).toBeEnabled();
    await save1.click();
    await expect(save1).toBeDisabled();

    // Eingabe von Hand: ungültig, dann „1“ = Weiß gewinnt
    const input2 = page.locator(`#input_${no2}_1`);
    const save2 = page.locator(`#row-${no2} button.btn-success`).first();
    await input2.fill('2:1');
    await expect(save2).toBeDisabled();
    await input2.fill('1');
    await expect(save2).toBeEnabled();
    await save2.click();
    await expect(save2).toBeDisabled();

    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(page.locator(`#input_${no1}_1`)).toHaveValue('½-½', { timeout: 5000 });
    await expect(page.locator(`#input_${no2}_1`)).toHaveValue('1-0');

    // Schiri-Zettel: Ergebnis einkreisen statt Satzzeilen
    await page.locator(`button[id$="SchiriBtn-${no1}"]`).first().click();
    const card = page.locator('.refereeGrid').first();
    await expect(card.locator('.RefereeLabelSet1')).toHaveText('Einkreisen', { timeout: 10000 });
    await expect(card.locator('.RefereePlayer1Set1')).toHaveText('1 · ½ · 0');
    await expect(card.locator('.RefereeLabelSet2')).toHaveText('');
    await expect(card.locator('.RefereeLabelSets')).toHaveText('Punkte');
  });

  test('TC-CH-03 [👤]: Tabelle mit Punkten (½), Summe der Punkte = Anzahl der Partien', async ({ page }) => {
    const app = page.locator('#Main_AppWrapper');
    const nos = await startRoundRobin(page);
    // erste Runde: ein Remis, ein Sieg Schwarz
    await page.locator(`#row-${nos[0]} [data-testid="chess-buttons"] button`, { hasText: '½' }).click();
    await page.locator(`#row-${nos[0]} button.btn-success`).first().click();
    await page.locator(`#row-${nos[1]} [data-testid="chess-buttons"] button`, { hasText: '0-1' }).click();
    await page.locator(`#row-${nos[1]} button.btn-success`).first().click();
    await expect(page.locator(`#row-${nos[1]} button.btn-success`).first()).toBeDisabled();

    await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
    const table = app.locator('table', { has: page.locator('th', { hasText: 'Punkte' }) }).first();
    await expect(table).toBeVisible({ timeout: 5000 });
    const heads = (await table.locator('thead th').allTextContents()).map(t => t.trim());
    const col = heads.indexOf('Punkte');
    const points = await Promise.all((await table.locator('tbody tr').all()).map(async row =>
      (await row.locator('td').nth(col).textContent())!.trim()));
    expect(points.sort()).toEqual(['0', '1', '½', '½']);
  });

  test('TC-CH-04 [👤]: Farben im Schweizer System: Auslosung, Seitentausch = Farbtausch, Ergebniseingabe', async ({ page }) => {
    await drawSwiss(page);
    const app = page.locator('#Main_AppWrapper');
    const items = page.locator('.tab-pane.active [id^="StageDraw_PlayerItem-"]');
    await expect(items).toHaveCount(8);
    // je Paarung links Weiß (♔), rechts Schwarz (♚)
    const colors = async () => await items.locator('[data-testid="chess-color"]').evaluateAll(es => es.map(e => (e as HTMLElement).dataset.color));
    expect(await colors()).toEqual(['w', 'b', 'w', 'b', 'w', 'b', 'w', 'b']);
    const names = async () => (await items.locator('.player-name').allTextContents()).map(t => t.replace(/[♔♚]/g, '').trim());
    const [white, black] = (await names()).slice(0, 2);

    // beide Spieler der ersten Paarung tauschen -> Farben getauscht
    await items.nth(0).click();
    await items.nth(1).click();
    await page.locator('#BoxButton_Yes').click();
    await expect.poll(async () => (await names()).slice(0, 2), { timeout: 5000 }).toEqual([black, white]);

    // Runde starten: Ergebniseingabe mit ♔ vor Seite A und ♚ vor Seite B
    await page.locator('#StageDraw_BtnStartSwiss').click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    const row = app.locator('tr[id^="row-"]', { hasText: black }).first();
    await expect(row).toBeVisible({ timeout: 5000 });
    await expect(row.locator('[data-testid="chess-color"]')).toHaveCount(2);
    await expect(app.locator('th', { hasText: 'Weiß' }).first()).toBeVisible();
    await expect(app.locator('th', { hasText: 'Schwarz' }).first()).toBeVisible();
    await expect(row.locator('td', { has: page.locator('[data-color="w"]') })).toContainText(black);
    await expect(row.locator('td', { has: page.locator('[data-color="b"]') })).toContainText(white);
  });

  test('TC-CH-05 [👤]: Schweizer System über die Paarungs-Engine: Anfangsfarbe, Rundenzahl, drei Runden', async ({ page }) => {
    await drawSwiss(page);
    const app = page.locator('#Main_AppWrapper');
    const opts = page.locator('[data-testid="chess-draw-options"]');
    await expect(opts).toBeVisible();
    await expect(page.locator('#StageDraw_SelectChessRounds')).toHaveValue('5');   // 8 Spieler: ⌈log2 8⌉ + 2

    /** Wertungen (Badge) je Paarung der aktiven Runde: [Weiß, Schwarz]. */
    const boards = async () => {
      const r = await page.locator('.tab-pane.active [id^="StageDraw_PlayerItem-"] .badge.bg-white').allTextContents();
      const n = r.map(Number);
      return Array.from({ length: n.length / 2 }, (_, i) => [n[2 * i], n[2 * i + 1]]);
    };
    // Runde 1 von der Engine: Brett 1 hat den Setzlisten-Ersten mit Weiß, die Farben wechseln je Brett
    const all = (await boards()).flat();
    const top = Math.max(...all);
    expect((await boards())[0][0]).toBe(top);
    await page.locator('#StageDraw_SelectChessColor').selectOption('b');
    await expect.poll(async () => (await boards())[0][1], { timeout: 5000 }).toBe(top);
    await expect(page.locator('#StageDraw_SelectChessColor')).toHaveValue('b');
    await page.locator('#StageDraw_SelectChessRounds').selectOption('3');
    await expect(page.locator('#StageDraw_SelectChessRounds')).toHaveValue('3');

    const pairs = new Set<string>();
    for (let round = 1; round <= 3; round++) {
      // Paarungen der Runde: keine Wiederholung
      const names = (await page.locator('.tab-pane.active [id^="StageDraw_PlayerItem-"] .player-name').allTextContents())
        .map(t => t.replace(/[♔♚]/g, '').trim());
      for (let i = 0; i < names.length; i += 2) {
        const key = [names[i], names[i + 1]].sort().join('|');
        expect(pairs.has(key), `Runde ${round}: ${key} wiederholt`).toBe(false);
        pairs.add(key);
      }
      await page.locator('#StageDraw_BtnStartSwiss').click();
      await expect(app.locator(`#round-section-${round}`)).toBeVisible({ timeout: 5000 });
      const rows = app.locator(`#round-section-${round} tr[id^="row-"]`);
      await expect(rows).toHaveCount(4);
      for (let i = 0; i < 4; i++) {
        const row = rows.nth(i);
        await row.locator('[data-testid="chess-buttons"] button').nth(i % 3).click();
        await row.locator('button.btn-success').first().click();
        await expect(row.locator('button.btn-success').first()).toBeDisabled();
      }
      await page.locator('#StageInput_BtnStartNextRound').click();
      if (round < 3) await expect(page.locator(`#round${round + 1}-tab`)).toBeVisible({ timeout: 10000 });
    }
    // alle Runden gespielt: Meldung statt Auslosung
    await expect(page.locator('.modal.show')).toContainText('Alle 3 Runden sind gespielt.', { timeout: 10000 });
    await page.locator('.modal.show #BoxButton_Close').click();
    await expect(page.locator('.modal.show')).toHaveCount(0);

    // Tabelle: Punkte mit ½ und Feinwertungen; Summe der Punkte = Anzahl der Partien (3 Runden × 4 Bretter)
    await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
    const table = page.locator('#standings-pane table');
    await expect(table).toBeVisible({ timeout: 5000 });
    expect((await table.locator('thead th').allTextContents()).map(t => t.trim()))
      .toEqual(['Platz', 'Name', 'Punkte', 'Bh-1', 'Bh', 'SB', 'Siege', 'Elo/DWZ']);
    const pts = (await table.locator('tbody tr td:nth-child(3)').allTextContents())
      .map(t => t.trim()).map(t => (t.replace('½', '') === '' ? 0 : Number(t.replace('½', ''))) + (t.includes('½') ? 0.5 : 0));
    expect(pts.reduce((a, b) => a + b, 0)).toBe(12);
    expect([...pts].sort((a, b) => b - a)).toEqual(pts);   // absteigend nach Punkten
  });

  test('TC-CH-06 [👤]: TRF-Export mit FIDE-ID und Verband, offene Partien fehlen', async ({ page }) => {
    const app = page.locator('#Main_AppWrapper');
    await drawSwiss(page, async () => {
      // Spieler mit Elo/DWZ, FIDE-ID und Verband anmelden (Felder nur bei Schach)
      await page.evaluate(() => (window as any).appLoadPage('PlayerRegistration', ''));
      await page.locator('button[id*="PlayerRegistration_BtnAddParticipant"]').click();
      const dlg = page.locator('.modal.show');
      await expect(dlg.locator('[data-testid="chess-fide"]')).toBeVisible({ timeout: 5000 });
      await expect(dlg).toContainText('Elo/DWZ');
      await dlg.locator('input[id*="DlgAddSingle_InputLastId"]').fill('Springer');
      await dlg.locator('input[id*="DlgAddSingle_InputFirstId"]').fill('Sophie');
      await dlg.locator('input[id*="DlgAddSingle_InputClubId"]').fill('SC Test');
      await dlg.locator('input[id*="DlgAddSingle_InputTtrId"]').fill('2105');
      // ungültige FIDE-ID: Hinweis, Dialog bleibt offen
      await dlg.locator('input[id*="DlgAddSingle_InputFideId"]').fill('46x');
      page.once('dialog', d => d.accept());
      await dlg.locator('button[id*="DlgAddSingle_ApplyId"]').click();
      await expect(dlg).toBeVisible();
      await dlg.locator('input[id*="DlgAddSingle_InputFideId"]').fill('4600001');
      await dlg.locator('input[id*="DlgAddSingle_InputFedId"]').fill('ger');
      await dlg.locator('button[id*="DlgAddSingle_ApplyId"]').click();
      await expect(page.locator('.modal.show')).toHaveCount(0, { timeout: 5000 });
      await expect(app).toContainText('Springer', { timeout: 5000 });
    }, 7);

    // Runde 1 starten, ein Ergebnis eintragen (die übrigen Partien bleiben offen)
    await page.locator('#StageDraw_BtnStartSwiss').click();
    const rows = app.locator('#round-section-1 tr[id^="row-"]');
    await expect(rows).toHaveCount(4, { timeout: 5000 });
    await rows.nth(0).locator('[data-testid="chess-buttons"] button').nth(0).click();
    await rows.nth(0).locator('button.btn-success').first().click();
    await expect(rows.nth(0).locator('button.btn-success').first()).toBeDisabled();

    // Tabelle: TRF-Datei herunterladen
    await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
    const btn = page.locator('[data-testid="trf-download"]');
    await expect(btn).toBeVisible({ timeout: 5000 });
    const [download] = await Promise.all([page.waitForEvent('download'), btn.click()]);
    expect(download.suggestedFilename()).toMatch(/^Schach-Swiss-\d+_Swiss\.trf$/);
    const fs = await import('fs');
    const trf = fs.readFileSync(await download.path(), 'utf-8');
    const lines = trf.split(/\r?\n/);
    expect(lines.find(l => l.startsWith('012 '))).toContain('Schach Swiss');
    const players = lines.filter(l => l.startsWith('001 '));
    expect(players).toHaveLength(8);
    const sophie = players.find(l => l.includes('Springer'));
    expect(sophie, trf).toBeTruthy();
    expect(sophie!).toContain('4600001');
    expect(sophie!).toContain(' GER ');
    expect(sophie!).toContain('2105');
    // nur die beendete Partie steht darin (Weiß 1, Schwarz 0); die offenen Partien fehlen
    const games = players.map(l => l.substring(91).trim()).filter(g => g !== '');
    expect(games).toHaveLength(2);
    expect(games.map(g => g.split(/\s+/).slice(1).join(' ')).sort()).toEqual(['b 0', 'w 1']);
  });

  test('TC-CH-07 [👤]: Rundenturnier nach Berger-Tabelle mit ausgeglichenen Farben', async ({ page }) => {
    let pos: string[] = [];
    await startRoundRobin(page, async () => {
      const items = page.locator('.player-draw-item strong');
      await expect(items).toHaveCount(4, { timeout: 5000 });
      pos = (await items.allTextContents()).map(t => t.trim());
    });
    // FIDE-Berger-Tabelle für 4: 1-4 2-3 | 4-3 1-2 | 2-4 3-1 (erster Platz = Weiß = Seite A)
    const berger = [[1, 4], [2, 3], [4, 3], [1, 2], [2, 4], [3, 1]];
    const app = page.locator('#Main_AppWrapper');
    for (let g = 1; g <= 6; g++) {
      const [w, b] = berger[g - 1];
      await expect(app.locator(`#nameA-${g}`)).toHaveText(pos[w - 1]);
      await expect(app.locator(`#nameB-${g}`)).toHaveText(pos[b - 1]);
    }
    await expect(app.locator('[data-testid="chess-color"][data-color="w"]')).toHaveCount(6);
  });

  test('TC-CH-08 [👤]: Abwesenheit: Halbpunkt-Freilos und Rückzug, Neuauslosung, Punkte in der Tabelle', async ({ page }) => {
    await drawSwiss(page);
    const app = page.locator('#Main_AppWrapper');
    const abs = page.locator('[data-testid="chess-absence"]');
    await expect(abs).toBeVisible();
    const boards = page.locator('.tab-pane.active .col-md-2 .badge');   // „VS“ je Paarung
    await expect(boards).toHaveCount(4);
    const player = page.locator('#StageDraw_SelectAbsPlayer');
    const typ = page.locator('#StageDraw_SelectAbsType');
    const absentName = (await player.locator('option').first().textContent())!.trim();

    // Halbpunkt-Freilos: 7 Spieler werden gepaart (3 Bretter + Freilos)
    await typ.selectOption('H');
    await page.locator('#StageDraw_BtnAbsAdd').click();
    await expect(abs.locator('[data-testid="chess-absent"]')).toHaveCount(1, { timeout: 5000 });
    await expect(abs.locator('[data-testid="chess-absent"]')).toContainText(`${absentName} · ½`);
    await expect(player.locator('option', { hasText: absentName })).toHaveCount(0);
    const names = async () => (await page.locator('.tab-pane.active [id^="StageDraw_PlayerItem-"] .player-name').allTextContents())
      .map(t => t.replace(/[♔♚]/g, '').trim());
    expect(await names()).not.toContain(absentName);

    // Rückzug eines zweiten Spielers: 6 Spieler, 3 Bretter; Entfernen nimmt ihn wieder auf
    const withdrawnName = (await player.locator('option').first().textContent())!.trim();
    await typ.selectOption('W');
    await page.locator('#StageDraw_BtnAbsAdd').click();
    await expect(abs.locator('[data-testid="chess-absent"]')).toHaveCount(2, { timeout: 5000 });
    await expect(abs).toContainText(`${withdrawnName} · zurückgezogen ab Runde 1`);
    await expect(boards).toHaveCount(3);
    await abs.locator('[data-testid="chess-absent"]', { hasText: withdrawnName }).locator('button').click();
    await expect(abs.locator('[data-testid="chess-absent"]')).toHaveCount(1, { timeout: 5000 });
    await expect(boards).toHaveCount(4);

    // Runde 1 spielen: alle Partien Remis
    await page.locator('#StageDraw_BtnStartSwiss').click();
    await expect(app.locator('#round-section-1')).toBeVisible({ timeout: 5000 });
    const rows = app.locator('#round-section-1 tr[id^="row-"]:has([data-testid="chess-buttons"])');
    await expect(rows).toHaveCount(3);
    for (let i = 0; i < 3; i++) {
      await rows.nth(i).locator('[data-testid="chess-buttons"] button').nth(1).click();
      await rows.nth(i).locator('button.btn-success').first().click();
      await expect(rows.nth(i).locator('button.btn-success').first()).toBeDisabled();
    }

    // Runde 2 (Folgerunde): der Spieler mit Halbpunkt-Freilos ist wieder dabei; ein anderer fehlt ohne Punkte
    await page.locator('#StageInput_BtnStartNextRound').click();
    await expect(page.locator('#round2-tab')).toBeVisible({ timeout: 10000 });
    await expect(abs).toBeVisible();
    await expect(abs.locator('[data-testid="chess-absent"]')).toHaveCount(0);
    expect(await names()).toContain(absentName);
    const zeroName = (await player.locator('option', { hasNotText: absentName }).first().textContent())!.trim();
    await player.selectOption({ label: zeroName });
    await typ.selectOption('Z');
    await page.locator('#StageDraw_BtnAbsAdd').click();
    await expect(abs.locator('[data-testid="chess-absent"]')).toContainText(`${zeroName} · 0`, { timeout: 5000 });
    await expect.poll(names, { timeout: 5000 }).not.toContain(zeroName);
    expect(await names()).toContain(absentName);

    // Tabelle: der Abwesende hat ½ Punkt (wie Remis), Summe 3×1 + 1 (Freilos der Paarung) + ½ = 4½
    await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
    const table = page.locator('#standings-pane table');
    await expect(table).toBeVisible({ timeout: 5000 });
    await expect(table.locator('tbody tr', { hasText: absentName }).locator('td:nth-child(3)')).toHaveText('½');
    const pts = (await table.locator('tbody tr td:nth-child(3)').allTextContents())
      .map(t => t.trim()).map(t => (t.replace('½', '') === '' ? 0 : Number(t.replace('½', ''))) + (t.includes('½') ? 0.5 : 0));
    expect(pts.reduce((a, b) => a + b, 0)).toBe(4.5);
  });

  test('TC-CH-09 [👤]: Kompletter Ablauf: 9 Spieler, 5 Runden mit Freilos, Tabelle und TRF-Export', async ({ page }) => {
    test.setTimeout(120000);
    await drawSwiss(page, undefined, 9);
    const app = page.locator('#Main_AppWrapper');
    await expect(page.locator('#StageDraw_SelectChessRounds')).toHaveValue('6');   // Vorschlag ⌈log2 9⌉ + 2
    await page.locator('#StageDraw_SelectChessRounds').selectOption('5');
    await expect(page.locator('#StageDraw_SelectChessRounds')).toHaveValue('5');
    for (let round = 1; round <= 5; round++) {
      await page.locator('#StageDraw_BtnStartSwiss').click();
      await expect(app.locator(`#round-section-${round}`)).toBeVisible({ timeout: 5000 });
      const rows = app.locator(`#round-section-${round} tr[id^="row-"]:has([data-testid="chess-buttons"])`);
      await expect(rows).toHaveCount(4);   // 9 Spieler: 4 Bretter + Freilos
      for (let i = 0; i < 4; i++) {
        await rows.nth(i).locator('[data-testid="chess-buttons"] button').nth((i + round) % 3).click();
        await rows.nth(i).locator('button.btn-success').first().click();
        await expect(rows.nth(i).locator('button.btn-success').first()).toBeDisabled();
      }
      await page.locator('#StageInput_BtnStartNextRound').click();
      if (round < 5) await expect(page.locator(`#round${round + 1}-tab`)).toBeVisible({ timeout: 10000 });
    }
    await expect(page.locator('.modal.show')).toContainText('Alle 5 Runden sind gespielt.', { timeout: 10000 });
    await page.locator('.modal.show #BoxButton_Close').click();
    await expect(page.locator('.modal.show')).toHaveCount(0);

    // Tabelle: 9 Spieler, Summe 5 × (4 Partien + 1 Freilos) = 25 Punkte, absteigend
    await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
    const table = page.locator('#standings-pane table');
    await expect(table).toBeVisible({ timeout: 5000 });
    await expect(table.locator('tbody tr')).toHaveCount(9);
    const pts = (await table.locator('tbody tr td:nth-child(3)').allTextContents())
      .map(t => t.trim()).map(t => (t.replace('½', '') === '' ? 0 : Number(t.replace('½', ''))) + (t.includes('½') ? 0.5 : 0));
    expect(pts.reduce((a, b) => a + b, 0)).toBe(25);
    expect([...pts].sort((a, b) => b - a)).toEqual(pts);

    // TRF: 9 Spieler mit je 5 Runden, insgesamt 5 Freilose U (eines je Runde), Plätze 1 … 9
    const [download] = await Promise.all([page.waitForEvent('download'), page.locator('[data-testid="trf-download"]').click()]);
    const fs = await import('fs');
    const lines = fs.readFileSync(await download.path(), 'utf-8').split(/\r?\n/);
    expect(lines).toContain('142 5');
    const players = lines.filter(l => l.startsWith('001 '));
    expect(players).toHaveLength(9);
    for (const l of players) expect(l.substring(91).trim().split(/\s{2,}/)).toHaveLength(5);
    expect(players.map(l => (l.match(/0000 - U/g) || []).length).reduce((a, b) => a + b, 0)).toBe(5);
    expect(players.map(l => Number(l.substring(85, 89).trim())).sort((a, b) => a - b)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9]);
  });

  test('TC-CH-10 [👤]: Schach-Demo: Open im Schweizer System (Runde 4 ausgelost), Senioren als Rundenturnier', async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.btnDemo.first().click();
    const dlg = page.locator('div[id*="DlgDemoSport_ModalId"]');
    await expect(dlg).toBeVisible({ timeout: 5000 });
    await expect(dlg.locator('#DlgDemoSport_Sport-CH')).toHaveText('Schach');
    await page.locator('#DlgDemoSport_Sport-CH').click();
    if (await main.dlgStartDemoModal.isVisible({ timeout: 1500 }).catch(() => false)) {
      await main.btnStartDemoApply.click();
      await expect(main.dlgStartDemoModal).not.toBeVisible({ timeout: 7000 });
    }
    const app = page.locator('#Main_AppWrapper');
    await expect(app).toContainText('Schach Open', { timeout: 15000 });
    for (const c of ['Open', 'Senioren']) await expect(app).toContainText(c);
    await expect(app).not.toContainText('TTR');

    // Open: Tabelle nach 3 Runden (12 Spieler, 6 Partien je Runde = 18 Punkte), Feinwertungen, TRF-Knopf
    await page.locator('tr', { hasText: 'Open' }).locator('.comp-link').click();
    await page.locator('.stage-link', { hasText: 'Turnier' }).first().click();
    await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
    const table = page.locator('#standings-pane table');
    await expect(table).toBeVisible({ timeout: 5000 });
    expect((await table.locator('thead th').allTextContents()).map(t => t.trim()))
      .toEqual(['Platz', 'Name', 'Punkte', 'Bh-1', 'Bh', 'SB', 'Siege', 'Elo/DWZ']);
    await expect(table.locator('tbody tr')).toHaveCount(12);
    const pts = (await table.locator('tbody tr td:nth-child(3)').allTextContents())
      .map(t => t.trim()).map(t => (t.replace('½', '') === '' ? 0 : Number(t.replace('½', ''))) + (t.includes('½') ? 0.5 : 0));
    expect(pts.reduce((a, b) => a + b, 0)).toBe(18);
    await expect(page.locator('[data-testid="trf-download"]')).toBeVisible();

    // Runde 4 ist ausgelost, aber nicht gestartet: Auslosung mit Farben und Abwesenheits-Zeile
    await page.evaluate(() => (window as any).appLoadPage('StageDraw', ''));
    await expect(page.locator('#round4-tab')).toBeVisible({ timeout: 5000 });
    await expect(page.locator('[data-testid="chess-absence"]')).toBeVisible();
    await expect(page.locator('#StageDraw_BtnStartSwiss')).toContainText('Runde 4');

    // Senioren: Rundenturnier, alle 15 Partien beendet (Summe 15 Punkte)
    await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
    await page.locator('tr', { hasText: 'Senioren' }).locator('.comp-link').click();
    await page.locator('.stage-link', { hasText: 'Turnier' }).first().click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(app.locator('tr[id^="row-"]')).toHaveCount(15, { timeout: 5000 });
    await expect(app.locator('[data-testid="chess-color"][data-color="w"]')).toHaveCount(15);
  });

  test('TC-CH-12 [👤]: CSV-Import mit Schachspalten: DWZ als Spielstärke, Elo, FIDE-ID, Verband, Titel, Geschlecht', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const start = await createChessTourney(page, `Schach CSV ${Date.now() % 100000}`);
    await info.openAddCompetition();
    await info.fillCompetition('Open', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Open', { timeout: 5000 });
    await page.locator('tr', { hasText: 'Open' }).locator('.comp-link').click();
    await page.evaluate(() => (window as any).appLoadPage('PlayerRegistration', ''));

    // Info zum CSV-Format zeigt die Schachspalten und ein Schach-Beispiel
    await page.locator('[id*="PlayerRegistration_BtnCsvInfo"]').click();
    const dlg = page.locator('.modal.show');
    await expect(dlg.locator('[data-testid="csv-chess-cols"]')).toBeVisible({ timeout: 5000 });
    await expect(dlg).toContainText('FIDE-ID');
    await expect(dlg).toContainText('Springer;Sophie;SC Turm;4600001');
    await dlg.locator('button[id*="DlgCsvInfo_OkId"]').click();
    await expect(page.locator('.modal.show')).toHaveCount(0, { timeout: 5000 });

    // 4. Spalte ist die FIDE-ID: sie darf nicht als Spielstärke gelesen werden
    const csv = [
      'Nachname;Vorname;Verein;FIDE-ID;DWZ;Elo;Jahrgang;Geschlecht;Titel;Föderation',
      'Springer;Sophie;SC Turm;4600001;2105;2150;1998;w;wfm;ger',
      'Läufer;Lukas;SV Rochade;;;1720;2009;männlich;Dr.;Deutschland',
      'Bauer;Ben;SC Turm;46x;;;;;;',
    ].join('\n');
    const [chooser] = await Promise.all([
      page.waitForEvent('filechooser'),
      page.locator('[id*="PlayerRegistration_BtnUploadCsv"]').click(),
    ]);
    await chooser.setFiles({ name: 'schach.csv', mimeType: 'text/csv', buffer: Buffer.from(csv, 'utf-8') });
    const app = page.locator('#Main_AppWrapper');
    await expect(app).toContainText('Bauer', { timeout: 5000 });

    // die Spieler werden verzögert gespeichert (debounced)
    const stored = async () => await page.evaluate(() => {
      const raw = window.localStorage.getItem('App.demo_players');
      return raw ? JSON.parse(raw).players : [];
    });
    await expect.poll(async () => (await stored()).length, { timeout: 10000 }).toBe(3);
    const players = await stored();
    const by = (last: string) => players.find((p: any) => p.lastName === last);
    const sophie = by('Springer'), lukas = by('Läufer'), ben = by('Bauer');
    // Spielstärke = DWZ, Elo getrennt; Titel und Verband normiert; Geschlecht weiblich (2)
    expect(sophie.meta).toMatchObject({ ttr: 2105, elo: 2150, fideId: '4600001', nationality: 'GER', title: 'WFM' });
    expect(sophie.sex).toBe(2);
    expect(sophie.birthYear).toBe(1998);
    // ohne DWZ: Spielstärke = Elo; „Dr.“ ist kein FIDE-Titel, „Deutschland“ kein Verbandskürzel
    expect(lukas.meta).toMatchObject({ ttr: 1720, elo: 1720 });
    expect(lukas.meta.title ?? null).toBeNull();
    expect(lukas.meta.nationality ?? null).toBeNull();
    expect(lukas.sex).toBe(1);
    // ungültige FIDE-ID bleibt leer, keine Spielstärke (leere Metadaten werden nicht gespeichert)
    expect(ben.meta?.fideId ?? null).toBeNull();
    expect(ben.meta?.ttr ?? null).toBeNull();

    // gemeldet mit der Spielstärke (DWZ) in der Anmeldeliste
    const comp = await localCompetition(page, 'Open');
    const pant = (name: string) => comp.pants1Stage.find((p: any) => p.name.includes(name));
    expect(pant('Springer').rating).toBe(2105);
    expect(pant('Läufer').rating).toBe(1720);
  });

  test('TC-CH-13 [👤]: Fortschrittstabelle der Schach-Demo: Gegner als Platz, Farbe, Ergebnis, Gegenprobe, Druck', async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.btnDemo.first().click();
    await expect(page.locator('div[id*="DlgDemoSport_ModalId"]')).toBeVisible({ timeout: 5000 });
    await page.locator('#DlgDemoSport_Sport-CH').click();
    if (await main.dlgStartDemoModal.isVisible({ timeout: 1500 }).catch(() => false)) {
      await main.btnStartDemoApply.click();
      await expect(main.dlgStartDemoModal).not.toBeVisible({ timeout: 7000 });
    }
    const app = page.locator('#Main_AppWrapper');
    await expect(app).toContainText('Schach Open', { timeout: 15000 });
    await page.locator('tr', { hasText: 'Open' }).locator('.comp-link').click();
    await page.locator('.stage-link', { hasText: 'Turnier' }).first().click();
    await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
    await expect(page.locator('#standings-pane table')).toBeVisible({ timeout: 5000 });
    const standingsPts = (await page.locator('#standings-pane tbody tr td:nth-child(3)').allTextContents()).map(t => t.trim());

    // Reiter Fortschrittstabelle: 3 gespielte Runden (Runde 4 nur ausgelost), 12 Spieler in der Reihenfolge der Tabelle
    await page.locator('#crosstable-tab').click();
    const table = page.locator('[data-testid="crosstable"]');
    await expect(table).toBeVisible();
    expect((await table.locator('thead th').allTextContents()).map(t => t.trim()))
      .toEqual(['Rg.', 'Nr.', 'Name', 'Elo/DWZ', 'Verein', '1', '2', '3', 'Punkte', 'Bh-1', 'Bh', 'SB', 'Siege']);
    const rows = table.locator('tbody tr');
    await expect(rows).toHaveCount(12);
    const cells: string[][] = await rows.evaluateAll(trs => trs.map(tr => Array.from(tr.querySelectorAll('td')).map(td => (td.textContent || '').trim())));
    expect(cells.map(c => c[0])).toEqual(Array.from({ length: 12 }, (_, i) => String(i + 1)));
    expect(cells.map(c => c[8])).toEqual(standingsPts);

    // Gegenprobe: „12w1“ bei Platz r verlangt bei Platz 12 in derselben Runde „r s 0“ (bzw. ½ – ½)
    const other: Record<string, string> = { '1': '0', '0': '1', '½': '½' };
    let games = 0;
    cells.forEach((c, i) => {
      for (let round = 0; round < 3; round++) {
        const cell = c[5 + round];
        const m = cell.match(/^(\d+)([ws])(1|½|0)$/);
        if (!m) { expect(cell, `Platz ${i + 1}, Runde ${round + 1}`).toMatch(/^– [+½0]$|^\d+[+-]$/); continue; }
        games++;
        const back = cells[Number(m[1]) - 1][5 + round];
        expect(back, `Gegner von Platz ${i + 1} in Runde ${round + 1}`).toBe(`${i + 1}${m[2] === 'w' ? 's' : 'w'}${other[m[3]]}`);
      }
    });
    expect(games).toBe(36);                                           // 3 Runden × 6 Partien × 2 Seiten
    await expect(page.locator('#crosstable-pane')).toContainText('Platz des Gegners');

    // Druck-Button: öffnet den Reiter und druckt; im Druck ist nur die Fortschrittstabelle sichtbar
    await page.locator('#standings-tab').click();
    await page.evaluate(() => { (window as any).__printed = 0; window.print = () => { (window as any).__printed++; }; });
    await page.locator('[data-testid="crosstable-print"]').click();
    await expect.poll(() => page.evaluate(() => (window as any).__printed)).toBe(1);
    await expect(page.locator('#crosstable-pane')).toHaveClass(/active/);
    await page.emulateMedia({ media: 'print' });
    await expect(table).toBeVisible();
    await expect(page.locator('#standings-pane table')).toBeHidden();
    await expect(page.locator('[data-testid="crosstable-print"]')).toBeHidden();
    await page.emulateMedia({ media: 'screen' });
  });

  test('TC-CH-11 [👤]: Einzelner Wettbewerb: Seite passt sich der Sportart an (Elo/DWZ, nur Einzel bei Schach)', async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.startQuickCompetition();
    const cat = page.locator('select[id*="CompetitionNew_CompCategoryId"]');
    const typ = page.locator('select[id*="CompetitionNew_CompTypId"]');
    const name = page.locator('input[id*="CompetitionNew_CompNameId"]');
    const from = page.locator('input[id*="CompetitionNew_TtrFromId"]');
    const fromLabel = page.locator('label[for*="CompetitionNew_TtrFromId"]');
    await expect(name).toBeVisible({ timeout: 7000 });
    const typTexts = async () => (await typ.locator('option').allTextContents()).map(t => t.trim());

    // Tischtennis (Standard): TTR, Einzel/Doppel/Mixed/Mannschaften
    await expect(cat).toHaveValue('TT');
    await expect(fromLabel).toContainText('TTR von');
    expect(await typTexts()).toEqual(expect.arrayContaining(['Einzel', 'Doppel', 'Mixed']));
    const start = await page.locator('input[id*="CompetitionNew_StartDateId"]').inputValue();

    // Schach: Elo/DWZ, nur Einzel; Name und Startzeit bleiben
    const compName = `Schach Schnell ${Date.now() % 100000}`;
    await name.fill(compName);
    await cat.selectOption('CH');
    await expect(fromLabel).toContainText('Elo/DWZ von');
    expect(await typTexts()).toEqual(['Einzel']);
    await expect(name).toHaveValue(compName);
    await expect(page.locator('input[id*="CompetitionNew_StartDateId"]')).toHaveValue(start);

    // Badminton: keine Spielstärke
    await cat.selectOption('BD');
    await expect(from).toBeHidden();
    expect(await typTexts()).toEqual(expect.arrayContaining(['Einzel', 'Doppel', 'Mixed']));

    // zurück zu Schach und speichern: Wettbewerb mit Sportart Schach und Elo/DWZ-Grenzen
    await cat.selectOption('CH');
    await from.fill('1500');
    await page.locator('input[id*="CompetitionNew_TtrToId"]').fill('2000');
    await page.locator('button[id*="CompetitionNew_BtnSave"]').click();
    const app = page.locator('#Main_AppWrapper');
    await expect(app).toContainText(compName, { timeout: 10000 });
    await expect(app).toContainText('Schach');
    await expect(app).toContainText('Elo/DWZ: 1500 - 2000');
  });
});
