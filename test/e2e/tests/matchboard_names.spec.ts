import { test, expect, Browser, BrowserContext, Page } from '@playwright/test';
import { ADMIN_STATE } from '../helpers/adminAuth';
import fs from 'fs';
import path from 'path';

/**
 * UseCase 38: Matchboard – Namen der Spieler wie in der Ergebniseingabe: Einzel „Nachname, Vorname“, länger als
 * 20 Zeichen mit gekürztem Vornamen (pages.Stage.StageInput.formatSnoName, shared.utils.PlayerName).
 *
 * Cloud-Turnier aus den Demo-Daten; Spielerin 59 (Fehr, Luzie) heißt hier „Müller-Lüdenscheidt“. D-Klasse Damen Einzel,
 * Vorrunde, Spiel 3: Brandenburg, Mark – Müller-Lüdenscheidt, Luzie. Die Turnierleitung weist Tisch 9 zu; die Meldung
 * an den Play-Server (/matchboard/set) und die Anzeigetafel enthalten die Namen im neuen Format.
 */

const USER = process.env.WP_ADMIN_USER || '';
const PASS = process.env.WP_ADMIN_PASSWORD || '';

test.describe.configure({ mode: 'serial' });

test.describe('UseCase 38: Matchboard – Spielernamen', () => {
  test.skip(!USER || !PASS, 'WP_ADMIN_USER/WP_ADMIN_PASSWORD nicht gesetzt');
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (Cloud-Turnier)');

  let admin: BrowserContext;
  let page: Page;
  let slug = '';
  let postId = 0;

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

    const demo = JSON.parse(fs.readFileSync(path.resolve(__dirname, '../../../wp-plugin/data/demo_tourney.json'), 'utf8'));
    const t = demo.tourney.tourney;
    t.wpId = 0;
    t.name = `Matchboard-Namen ${Date.now() % 100000}`;
    t.players.find((p: any) => p && p.id === 59).lastName = 'Müller-Lüdenscheidt';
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

  test('TC-MB-02 [👤]: Tischzuweisung meldet „Nachname, Vorname“ (über 20 Zeichen gekürzt) ans Matchboard', async () => {
    await page.goto(`/${slug}/`);
    await page.waitForFunction(() => typeof (window as any).appLoadPage === 'function');
    await expect(async () => {
      await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
      await page.locator('tr', { hasText: 'D-Klasse Damen Einzel' }).locator('.comp-link').click({ timeout: 2000 });
    }).toPass({ timeout: 15000 });
    await page.locator('.stage-link', { hasText: 'Vorrunde' }).click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(page.locator('#nameB-3')).toHaveText('Müller-Lüdenscheidt, L.', { timeout: 10000 });

    const sent = page.waitForRequest(r => r.url().includes('/matchboard/set') && (r.postData() || '').includes('"start"'));
    await page.locator('#table_3').fill('9');
    await page.locator('#table_3').press('Tab');
    const body = (await sent).postDataJSON();
    expect(body.entry.nameA).toBe('Brandenburg, Mark');
    expect(body.entry.nameB).toBe('Müller-Lüdenscheidt, L.');
    expect(body.entry.court).toBe('9');

    // Anzeigetafel zeigt das Spiel mit den Namen
    await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
    const href = await page.locator('a[href*="/matchboard/view/"]').first().getAttribute('href', { timeout: 15000 });
    const board = await (await page.context().browser()!.newContext({ ignoreHTTPSErrors: true })).newPage();
    await board.goto(new URL(href!, page.url()).toString());
    await expect(board.locator('body')).toContainText('Müller-Lüdenscheidt, L.', { timeout: 15000 });
    await expect(board.locator('body')).toContainText('Brandenburg, Mark');
    await board.context().close();
  });
  test('TC-MB-03 [👤]: Spielansetzungen erscheinen unter „Nächste Spiele“, verschwinden beim Aufruf an einen Tisch', async () => {
    const pad = (n: number) => String(n).padStart(2, '0');
    const ymd = (d: Date) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
    const today = ymd(new Date());
    const tomorrow = new Date(Date.now() + 86400000);

    // Funktion Spielansetzung einschalten (InfoAnzeige ist standardmäßig an)
    await page.goto(`/${slug}/`);
    await page.waitForFunction(() => typeof (window as any).appLoadPage === 'function');
    await expect(page.getByText('Turnier-Informationen')).toBeVisible({ timeout: 15000 });
    await page.evaluate(() => (window as any).appLoadPage('TourneyAdmin', 'DATEFORMAT'));
    const cb = page.locator('#feature-schedule-cb');
    await expect(cb).not.toBeChecked({ timeout: 10000 });
    const saved = page.waitForResponse(r => r.url().includes('/tourney/v1/save-aci'));
    await cb.check();
    expect((await saved).status()).toBe(200);

    // Eingabe öffnen
    await page.goto(`/${slug}/`);
    await page.waitForFunction(() => typeof (window as any).appLoadPage === 'function');
    await expect(async () => {
      await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
      await page.locator('tr', { hasText: 'D-Klasse Damen Einzel' }).locator('.comp-link').click({ timeout: 2000 });
    }).toPass({ timeout: 15000 });
    await page.locator('.stage-link', { hasText: 'Vorrunde' }).click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(page.locator('#nameA-4')).toBeVisible({ timeout: 10000 });

    /** Ansetzung im Spielinfo-Dialog speichern und die Meldung ans Matchboard abwarten. */
    async function schedule(gameNo: number, value: string) {
      const sent = page.waitForRequest(r => r.url().includes('/matchboard/set') && (r.postData() || '').includes('"schedule"'));
      await page.locator(`button[id$="InfoMatchBtn-${gameNo}"]`).click();
      const dlg = page.locator('.modal.show');
      await dlg.locator('[data-testid="msgbox-scheduled"]').fill(value);
      await dlg.getByRole('button', { name: 'Speichern' }).click();
      await expect(dlg).toBeHidden();
      return (await sent).postDataJSON();
    }
    const body = await schedule(5, `${ymd(tomorrow)}T09:15`);
    expect(body.entry.entryType).toBe('schedule');
    expect(body.entry.text).toBe(`${ymd(tomorrow)}T09:15`);
    await schedule(4, `${today}T23:45`);

    // Anzeigetafel: nach Zeit sortiert, Datum nur bei einem anderen Tag
    await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
    const href = await page.locator('a[href*="/matchboard/view/"]').first().getAttribute('href', { timeout: 15000 });
    const board = await (await page.context().browser()!.newContext({ ignoreHTTPSErrors: true })).newPage();
    await board.goto(new URL(href!, page.url()).toString());
    await expect(board.locator('#sched-section')).toBeVisible({ timeout: 15000 });
    await expect(board.locator('.sched-title')).toHaveText('Nächste Spiele');
    const cards = board.locator('[data-testid="sched-card"]');
    await expect(cards).toHaveCount(2);
    await expect(cards.nth(0).locator('.sched-time')).toHaveText('23:45');
    await expect(cards.nth(0)).toContainText('Kaemmerling, T.');
    await expect(cards.nth(1).locator('.sched-time')).toHaveText(`${pad(tomorrow.getDate())}.${pad(tomorrow.getMonth() + 1)}.09:15`);
    await expect(cards.nth(1)).toContainText('D-Klasse Damen Einzel');

    // Aufruf an Tisch 7: Spiel 4 läuft, Ansetzung verschwindet
    await page.locator('tr', { hasText: 'D-Klasse Damen Einzel' }).locator('.comp-link').click();
    await page.locator('.stage-link', { hasText: 'Vorrunde' }).click();
    await page.evaluate(() => (window as any).appLoadPage('StageInput', ''));
    await expect(page.locator('#table_4')).toBeVisible({ timeout: 10000 });
    await page.locator('#table_4').fill('7');
    await page.locator('#table_4').press('Tab');
    await expect(cards).toHaveCount(1, { timeout: 10000 });
    await expect(board.locator('.match-card', { hasText: 'Kaemmerling, T.' })).toContainText('7');

    // Ansetzung entfernen: Abschnitt verschwindet
    await schedule(5, '');
    await expect(board.locator('#sched-section')).toBeHidden({ timeout: 10000 });
    await board.context().close();
  });
});
