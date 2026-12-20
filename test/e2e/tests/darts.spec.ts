import { test, expect, Browser, BrowserContext, Page } from '@playwright/test';
import fs from 'fs';
import path from 'path';
import { ADMIN_STATE, ADMIN_USER, ADMIN_PASS } from '../helpers/adminAuth';
import { MainViewPage } from '../pages/MainViewPage';
import { TourneyNewPage } from '../pages/TourneyNewPage';
import { TourneyInfoPage } from '../pages/TourneyInfoPage';

/**
 * UseCase 61: Darts als Sportart (shared/sports/dt_001.json, CompCategory.DT, StageHelper.directScore).
 *
 * Legs liegen direkt unter dem Spiel: Die Ergebniseingabe erfasst nur den Stand (z. B. 3:1), keine Einzelergebnisse.
 * Keine Spielstärke, Best of 5 (Varianten Best of 3 bis 11), Spielort Board.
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

/** Legt ein lokales Darts-Turnier an (Start in 14 Tagen) und liefert das Startdatum (JJJJ-MM-TT). */
async function createDartsTourney(page: Page, name: string): Promise<string> {
  const main = new MainViewPage(page);
  const form = new TourneyNewPage(page);
  await main.goto();
  await main.startFullTourney();
  await expect(form.inputName).toBeVisible({ timeout: 5000 });
  const start = isoDate(new Date(Date.now() + 14 * 86400000));
  await form.fillForm({ name, ident: 'DT-01', organizer: 'Dartclub Test', startDate: start, endDate: start });
  await form.selectTyp.selectOption('DT');
  await form.save();
  await expect(page.locator('body')).toContainText(name, { timeout: 7000 });
  return start;
}

/**
 * Darts-Turnier mit Wettbewerb „Herren“, drei Platzhaltern und gestarteter Jeder-gegen-jeden-Runde; öffnet die
 * Ergebniseingabe und liefert die Nummer des ersten Spiels.
 */
async function startRoundRobin(page: Page): Promise<string> {
  const info = new TourneyInfoPage(page);
  const start = await createDartsTourney(page, `Darts Cup ${Date.now() % 100000}`);
  await info.openAddCompetition();
  await info.fillCompetition('Herren', `${start}T10:00`, 'SINGLE');
  await info.saveCompetition();
  await expect(info.compTable).toContainText('Herren', { timeout: 5000 });
  await page.locator('tr', { hasText: 'Herren' }).locator('.comp-link').click();
  await page.evaluate(() => (window as any).appLoadPage('CompetitionInfo', ''));
  await page.locator('button[id*="BtnStartStage"]').click();
  await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Gruppe');
  await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
  await expect(page.locator('#DlgStageStart_ModalId')).not.toBeVisible({ timeout: 5000 });
  await expect(page.locator('#rnd-sets')).toHaveValue('3', { timeout: 5000 });
  for (let i = 0; i < 3; i++) await page.locator('#StageAdmin_BtnAddDummy').click();
  await page.locator('#StageAdmin_SelectDrawMode').selectOption('RR');
  await page.locator('#StageAdmin_BtnStartDrawing').click();
  await page.locator('#StageDraw_BtnStartPlaying').click();
  const app = page.locator('#Main_AppWrapper');
  await expect(app.locator('tr[id^="row-"]').first()).toBeVisible({ timeout: 5000 });
  return (await app.locator('tr[id^="row-"]').first().getAttribute('id'))!.substring(4);
}

test.describe('UseCase 61: Darts als Sportart', () => {
  test('TC-DT-01 [👤]: Darts beim Anlegen wählbar, Tischtennis vorausgewählt', async ({ page }) => {
    const main = new MainViewPage(page);
    const form = new TourneyNewPage(page);
    await main.goto();
    await main.startFullTourney();
    await expect(form.selectTyp.locator('option[value="DT"]')).toHaveText('Darts', { timeout: 5000 });
    await expect(form.selectTyp).toHaveValue('TT');
  });

  test('TC-DT-02 [👤]: Darts-Turnier: Wettbewerb ohne Spielstärke mit Wertungssystem dt_001', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const start = await createDartsTourney(page, `Darts Open ${Date.now() % 100000}`);
    await expect(page.locator('#Main_AppWrapper')).toContainText('Darts');
    await info.openAddCompetition();
    await expect(info.selectCompCategory).toHaveValue('DT');
    await expect(page.locator('input[id*="DlgCompetition_TtrFromId"]')).toBeHidden();
    await info.fillCompetition('Herren', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await expect(info.compTable).toContainText('Herren', { timeout: 5000 });
    await expect.poll(async () => {
      const c = await localCompetition(page, 'Herren');
      return c && { category: c.category, scoring: c.scoring };
    }, { timeout: 5000 }).toEqual({ category: 'DT', scoring: 'dt_001' });
  });

  test('TC-DT-03 [👤]: Gewinn-Legs wählbar, Ergebniseingabe nur mit dem Stand der Legs, Board statt Tisch', async ({ page }) => {
    const app = page.locator('#Main_AppWrapper');
    const no = await startRoundRobin(page);

    // eine Eingabespalte „Legs“, keine Spalten je Leg, Board statt Tisch
    await expect(app.locator('th', { hasText: 'Legs' }).first()).toBeVisible();
    await expect(app.locator('th', { hasText: 'Leg 1' })).toHaveCount(0);
    await expect(page.locator(`#input_${no}_2`)).toHaveCount(0);
    await expect(app).not.toContainText('Tisch');
    await expect(app).not.toContainText('TTR');

    const input = page.locator(`#input_${no}_1`);
    const save = page.locator(`#row-${no} button.btn-success`).first();
    await input.fill('2:1');               // noch nicht entschieden
    await expect(save).toBeDisabled();
    await input.fill('4:1');               // mehr als 3 Gewinn-Legs
    await expect(save).toBeDisabled();
    await input.fill('-2');                // Schnelleingabe: 2:3
    await expect(save).toBeEnabled();
    await input.fill('3:1');
    await expect(save).toBeEnabled();
    await save.click();
    await expect(save).toBeDisabled();

    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(page.locator(`#input_${no}_1`)).toHaveValue('3:1', { timeout: 5000 });
  });

  test('TC-DT-04 [👤]: Varianten Best of 3 bis 11 Legs', async ({ page }) => {
    const info = new TourneyInfoPage(page);
    const start = await createDartsTourney(page, `Darts Var ${Date.now() % 100000}`);
    await info.openAddCompetition();
    await info.fillCompetition('Damen', `${start}T10:00`, 'SINGLE');
    await info.saveCompetition();
    await page.locator('tr', { hasText: 'Damen' }).locator('.comp-link').click();
    await page.evaluate(() => (window as any).appLoadPage('CompetitionInfo', ''));
    await page.locator('button[id*="BtnStartStage"]').click();
    await page.locator('input[id*="DlgStageStart_InputNameId"]').fill('Gruppe');
    await page.locator('button[id*="DlgStageStart_ApplyId"]').click();
    const sets = page.locator('#rnd-sets');
    await expect(sets).toHaveValue('3', { timeout: 5000 });
    expect((await sets.locator('option').allTextContents()).map(o => o.trim())).toEqual([
      '2 Gewinn-Legs (Best of 3)', '3 Gewinn-Legs (Best of 5)', '4 Gewinn-Legs (Best of 7)',
      '5 Gewinn-Legs (Best of 9)', '6 Gewinn-Legs (Best of 11)',
    ]);
  });

  test('TC-DT-05 [👤]: Aufgabe mit Zwischenstand, kampflos ohne Einzelergebnisse', async ({ page }) => {
    const no = await startRoundRobin(page);

    // Aufgabe von B beim Stand 1:2 -> 3:2 für A
    await page.locator(`#input_${no}_1`).fill('1:2');
    await page.locator(`button[id$="InfoMatchBtn-${no}"]`).click();
    await page.locator('.modal.show #BoxButton_Walkover').click();
    const dlg = page.locator('[data-testid="dlg-walkover"]');
    await expect(dlg).toBeVisible({ timeout: 5000 });
    await expect(dlg.locator('[data-testid="dlg-walkover-points"]')).toBeHidden();
    await dlg.locator('#dlg-walkover-retB').check();
    await dlg.locator('[data-testid="dlg-walkover-ok"]').click();
    await expect(dlg).toBeHidden();
    await expect(page.locator(`#row-${no} [data-testid="wo-flag"]`)).toHaveAttribute('data-wo', 'ret:B', { timeout: 10000 });
    await expect(page.locator(`#input_${no}_1`)).toHaveValue('3:2');

    // die weiteren offenen Spiele des Aufgebenden sind kampflos 3:0 bzw. 0:3
    const autoRows = page.locator('tr[id^="row-"]', { has: page.locator('[data-wo^="awo"]') });
    await expect(autoRows.first()).toBeVisible({ timeout: 10000 });
    const autoNo = (await autoRows.first().getAttribute('id'))!.substring(4);
    await expect(page.locator(`#input_${autoNo}_1`)).toHaveValue(/^(3:0|0:3)$/);
  });

  test('TC-DT-06 [👤]: Demo starten: Darts wählbar, Darts-Demo mit Ergebnissen in Legs', async ({ page }) => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.btnDemo.first().click();
    const dlg = page.locator('div[id*="DlgDemoSport_ModalId"]');
    await expect(dlg).toBeVisible({ timeout: 5000 });
    await expect(dlg.locator('#DlgDemoSport_Sport-DT')).toHaveText('Darts');
    await page.locator('#DlgDemoSport_Sport-DT').click();

    const app = page.locator('#Main_AppWrapper');
    await expect(app).toContainText('Darts Open', { timeout: 15000 });
    for (const c of ['Herreneinzel', 'Dameneinzel', 'Doppel']) await expect(app).toContainText(c);
    await expect(app).not.toContainText('TTR');

    await page.locator('tr', { hasText: 'Herreneinzel' }).locator('.comp-link').click();
    await page.locator('.stage-link', { hasText: 'Vorrunde' }).first().click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    const no = (await app.locator('tr[id^="row-"]').first().getAttribute('id'))!.substring(4);
    await expect(page.locator(`#input_${no}_1`)).toHaveValue(/^(3:[0-2]|[0-2]:3)$/, { timeout: 5000 });
    await expect(app).not.toContainText('Tisch');

    // Tabelle: Spiele, Legs und Leg-Differenz, keine leere dritte Ebene
    await page.evaluate(() => (window as any).appLoadPage('StageResult', ''));
    const table = app.locator('table', { has: page.locator('th', { hasText: 'Legs' }) }).first();
    await expect(table).toBeVisible({ timeout: 5000 });
    expect((await table.locator('thead th').allTextContents()).map(t => t.trim())).toEqual(['Platz', 'Name', 'Spiele', 'Legs', 'Diff.']);
    for (const row of await table.locator('tbody tr').all()) {
      const cells = (await row.locator('td').allTextContents()).map(t => t.trim());
      const [won, lost] = cells[3].split(':').map(Number);
      expect(Number(cells[4].replace('+', ''))).toBe(won - lost);
    }
  });
});

test('TC-DT-08 [👤]: CSV-Export der Ergebnisse ohne Spalten für Bälle', async ({ page }) => {
  const main = new MainViewPage(page);
  await main.goto();
  await main.startDemo('DT');
  await expect(page.locator('#Main_AppWrapper')).toContainText('Darts Open', { timeout: 15000 });
  await expect(async () => {
    await page.evaluate(() => (window as any).appLoadPage('ResultList', ''));
    await expect(page.locator('[data-testid="results-export"]')).toBeVisible({ timeout: 1000 });
  }).toPass({ timeout: 15000 });

  /** Lädt eine Auswertung herunter und liefert die Zeilen (ohne BOM und letzte Leerzeile). */
  async function csv(kind: string): Promise<string[]> {
    await page.locator('[data-testid="results-export"]').click();
    const [dl] = await Promise.all([page.waitForEvent('download'), page.locator(`[data-testid="export-${kind}"]`).click()]);
    return fs.readFileSync((await dl.path())!, 'utf8').replace(/^\uFEFF/, '').split('\r\n').filter(l => l !== '');
  }

  const m = await csv('matches');
  expect(m[0]).toBe('Wettbewerb;Abschnitt;Runde;Teilnehmer A;Verein A;Teilnehmer B;Verein B;Legs');
  expect(m.length).toBeGreaterThan(1);
  expect(m.slice(1).every(l => /;(3:[0-2]|[0-2]:3)$/.test(l))).toBe(true);

  const s = await csv('stats');
  expect(s[0]).toBe('Name, Vorname;Verein;Spiele;Siege;Niederlagen;Legs gewonnen;Legs verloren;Längstes Spiel');
  expect(s.slice(1).every(l => l.split(';').length === 8)).toBe(true);
});

test.describe('Darts im Cloud-Turnier: Schiri-Formular', () => {
  test.skip(!ADMIN_USER || !ADMIN_PASS, 'WP_ADMIN_USER/WP_ADMIN_PASSWORD nicht gesetzt');
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (Cloud-Turnier)');

  let admin: BrowserContext;
  let page: Page;
  let postId = 0;
  let slug = '';

  /** REST-Aufruf im Seitenkontext (mit Nonce und Cookies). */
  async function api(method: string, route: string, body?: any): Promise<any> {
    return await page.evaluate(async ([method, route, body]: any) => {
      const el = document.getElementById('Main_ParamId')!;
      const home = (el.dataset.homeurl || '').replace(/\/$/, '');
      const r = await fetch(`${home}/wp-json/tourney/v1/${route}`, {
        method, credentials: 'include',
        headers: { 'Content-Type': 'application/json', 'X-WP-Nonce': el.dataset.nonce || '' },
        body: body === undefined ? undefined : JSON.stringify(body),
      });
      return { status: r.status, json: await r.json().catch(() => null) };
    }, [method, route, body]);
  }

  test.beforeAll(async ({ browser }: { browser: Browser }) => {
    admin = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE', storageState: ADMIN_STATE });
    page = await admin.newPage();
    await page.goto('/');
    const demo = JSON.parse(fs.readFileSync(path.resolve(__dirname, '../../../wp-plugin/data/demo_tourney_dt.json'), 'utf8'));
    const t = demo.tourney.tourney;
    t.wpId = 0;
    t.name = `Darts-Schiri-Test ${Date.now() % 100000}`;
    const res = await api('POST', 'create', t);
    expect(res.status, JSON.stringify(res.json)).toBe(200);
    slug = res.json.slug;
    postId = res.json.pageId;
    expect((await api('POST', `clubs-sync?postId=${postId}`, { version: 0, clubs: t.clubs })).status).toBe(200);
    expect((await api('POST', `players-sync?postId=${postId}`, { version: 0, players: t.players })).status).toBe(200);
    expect((await api('POST', `competitions-sync?postId=${postId}`, { events: t.competitions.filter((c: any) => c) })).status).toBe(200);
    expect((await api('POST', `stages-sync?postId=${postId}`, { events: t.stages.filter((s: any) => s) })).status).toBe(200);
  });

  test.afterAll(async () => {
    if (postId && page) await api('DELETE', `delete?postId=${postId}`).catch(() => {});
    await admin?.close();
  });

  test('TC-DT-07 [👤]: Schiri-Formular mit einer Zeile „Legs“, Ergebnis 3:1 wird in die Ergebniseingabe übernommen', async () => {
    // Ergebniseingabe der Vorrunde Dameneinzel (ausgelost, ohne Ergebnisse)
    await page.goto(`/${slug}/`);
    await page.waitForFunction(() => typeof (window as any).appLoadPage === 'function');
    await expect(async () => {
      await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
      await page.locator('tr', { hasText: 'Dameneinzel' }).locator('.comp-link').click({ timeout: 2000 });
    }).toPass({ timeout: 15000 });
    await page.locator('.stage-link', { hasText: 'Vorrunde' }).first().click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    const app = page.locator('#Main_AppWrapper');
    await expect(app.locator('tr[id^="row-"]').first()).toBeVisible({ timeout: 10000 });
    const no = (await app.locator('tr[id^="row-"]').first().getAttribute('id'))!.substring(4);
    await expect(page.locator(`#input_${no}_1`)).toHaveValue('');

    // Schiri-Zettel: Link zum Formular mit winSets=1 und Bezeichnung „Legs“
    await page.locator(`button[id$="SchiriBtn-${no}"]`).first().click();
    const link = page.locator('.referee-qr-link').first();
    await expect(link).toHaveAttribute('href', /\/srv\/referee\?/, { timeout: 10000 });
    const href = (await link.getAttribute('href'))!;
    const params = new URL(href).searchParams;
    expect(params.get('winSets')).toBe('1');
    expect(params.get('setLabel')).toBe('Legs');

    // Formular: genau eine Zeile „Legs“ ohne Nummer, 3:1 absenden
    const form = await admin.newPage();
    await form.goto(href);
    await expect(form.locator('.set-row')).toHaveCount(1);
    await expect(form.locator('.set-label')).toHaveText('Legs');
    await form.locator('#set_1_a').fill('3');
    await form.locator('#submit-btn').click();
    await expect(form.locator('body')).toContainText('Bitte beide Werte für Legs eintragen.');
    await form.locator('#set_1_b').fill('1');
    await form.locator('#submit-btn').click();
    await expect(form.locator('body')).toContainText("Vielen Dank für die Ergebniseingabe", { timeout: 10000 });
    await form.close();

    // Ergebniseingabe: Info-Knopf blinkt, „Ergebnis übernehmen“ trägt 3:1 ein, Speichern
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    const infoBtn = page.locator(`button[id$="InfoMatchBtn-${no}"]`);
    await expect(infoBtn).toHaveClass(/blink-btn-red/, { timeout: 15000 });
    await infoBtn.click();
    const dlg = page.locator('.modal.show');
    await expect(dlg).toContainText('3:1');
    await dlg.locator('#BoxButton_AcceptResult').click();
    await expect(page.locator(`#input_${no}_1`)).toHaveValue('3:1');
    const save = page.locator(`#row-${no} button.btn-success`).first();
    await expect(save).toBeEnabled();
    await save.click();
    await expect(save).toBeDisabled();
  });
});
