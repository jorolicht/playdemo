import { test, expect, Browser, BrowserContext, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * UseCase 52: Funktionen ein- und ausschalten (TourneyAdmin, Reiter „Einstellungen“, Karte „Funktionen“;
 * base.Features, shared.model.Feature; doc/Einstellungen.md).
 *
 * Ein Administrator legt ein Cloud-Turnier mit Hallenplan an und schaltet Messages, Hallenplan, InfoAnzeige,
 * Durchsagen, click-TT und Aushang aus und wieder ein. Abgeschaltete Funktionen verschwinden aus Administration,
 * Turnierübersicht, Turnierseite und „Mein Turnier“; die Daten (Hallenplan, Durchsagen) bleiben erhalten.
 * Gespeichert werden nur Abweichungen vom Standard (ACI-Feld features).
 */

const USER = process.env.WP_ADMIN_USER || '';
const PASS = process.env.WP_ADMIN_PASSWORD || '';

test.describe.configure({ mode: 'serial' });

test.describe('UseCase 52: Funktionen ein- und ausschalten', () => {
  test.skip(!USER || !PASS, 'WP_ADMIN_USER/WP_ADMIN_PASSWORD nicht gesetzt');
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (legt ein Cloud-Turnier an)');

  let admin: BrowserContext, anon: BrowserContext;
  let adminPage: Page, page: Page;
  let slug = '';
  let postId = 0;
  const stamp = Date.now() % 100000;
  const KEYS = ['messages', 'hallPlan', 'matchboard', 'announcements', 'clicktt', 'poster'];

  /** REST-Aufruf im Seitenkontext (mit Nonce und Cookies). */
  async function api(p: Page, method: string, route: string, body?: any): Promise<any> {
    return await p.evaluate(async ([method, route, body]: any) => {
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

  /** Öffnet eine Seite des Testturniers als Administrator. */
  async function openAdmin(pageName: string, param = '') {
    await adminPage.goto(`/${slug}/`);
    await adminPage.waitForFunction(() => typeof (window as any).appLoadPage === 'function');
    await expect(adminPage.getByText('Turnier-Informationen')).toBeVisible({ timeout: 15000 });
    await adminPage.evaluate(([n, p]) => (window as any).appLoadPage(n, p), [pageName, param]);
  }

  /** Öffnet den Reiter „Einstellungen“ der Administration. */
  async function openSettings() {
    await openAdmin('TourneyAdmin', 'DATEFORMAT');
    await expect(adminPage.locator('[data-testid="features-card"]')).toBeVisible({ timeout: 10000 });
  }

  /** Schaltet eine Funktion im Reiter „Einstellungen“ um und wartet auf das Speichern. */
  async function toggle(key: string, on: boolean) {
    const cb = adminPage.locator(`#feature-${key}-cb`);
    await expect(cb).toBeEnabled();
    const saved = adminPage.waitForResponse(r => r.url().includes('/tourney/v1/save-aci'));
    if (on) await cb.check(); else await cb.uncheck();
    expect((await saved).status()).toBe(200);
    await expect(adminPage.locator(`#feature-${key}-cb`)).toBeChecked({ checked: on });
  }

  /** Gespeichertes ACI des Testturniers. */
  async function aci(): Promise<any> {
    return (await api(adminPage, 'GET', `read-aci?postId=${postId}`)).json;
  }

  test.beforeAll(async ({ browser }: { browser: Browser }) => {
    admin = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE' });
    adminPage = await admin.newPage();
    await adminPage.goto('/login/');
    await adminPage.locator('input[id*="LoginId"]').fill(USER);
    await adminPage.locator('input[id*="PasswordId"]').fill(PASS);
    await adminPage.locator('button[id*="BtnLogin"]').click();
    await expect.poll(async () => (await admin.cookies()).some(c => c.name.startsWith('wordpress_logged_in')),
                      { timeout: 10000 }).toBe(true);
    await adminPage.goto('/');
    const d = new Date(Date.now() + 20 * 86400000);
    const day = d.getFullYear() * 10000 + (d.getMonth() + 1) * 100 + d.getDate();
    const t = { wpId: 0, name: `Funktionen-Test ${stamp}`, organizer: 'TTC Test', startDate: day, endDate: day,
                ident: '', category: 'TT', clubs: [], players: [], competitions: [], stages: [], address: null };
    const res = await api(adminPage, 'POST', 'create', t);
    expect(res.status, JSON.stringify(res.json)).toBe(200);
    slug = res.json.slug;
    postId = res.json.pageId;
    // Hallenplan (Raster 1×2) und eine Durchsage als Daten, die beim Abschalten erhalten bleiben müssen
    const plan = { tables: [{ no: '1', x: 0.25, y: 0.5 }, { no: '2', x: 0.75, y: 0.5 }], grid: { rows: 1, cols: 2 } };
    expect((await api(adminPage, 'POST', `save-aci?postId=${postId}`, { hallPlan: plan })).status).toBe(200);
    expect((await api(adminPage, 'POST', `announcements?postId=${postId}`, { text: `Durchsage ${stamp}` })).status).toBe(200);
    anon = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE' });
    page = await anon.newPage();
  });

  test.afterAll(async () => {
    if (postId && adminPage) await api(adminPage, 'DELETE', `delete?postId=${postId}`).catch(() => {});
    await anon?.close();
    await admin?.close();
  });

  test('TC-FEAT-01 [👤]: Karte „Funktionen“ mit sechs Schaltern, alle an; alle Funktionen sichtbar', async () => {
    await openSettings();
    for (const k of KEYS) {
      await expect(adminPage.locator(`#feature-${k}-cb`)).toBeChecked();
      await expect(adminPage.locator(`#feature-${k}-cb`)).toBeEnabled();
    }
    await expect(adminPage.locator('[data-testid$="-blocked"]')).toHaveCount(0);
    for (const tab of ['tab-hallplan', 'tab-matchboard']) await expect(adminPage.locator(`[data-testid="${tab}"]`)).toBeVisible();
    await expect(adminPage.locator('.nav-tabs').getByText('Messages')).toBeVisible();

    await openAdmin('TourneyInfo');
    await expect(adminPage.locator('[data-testid="clicktt-menu"]')).toBeVisible({ timeout: 10000 });
    await expect(adminPage.locator('[data-testid="hall-poster-btn"]')).toBeVisible();
    await expect(adminPage.locator('[data-testid="announce-card"]')).toBeVisible();
    expect((await aci()).features ?? {}).toEqual({});
  });

  test('TC-FEAT-02 [👤]: InfoAnzeige aus: kein Reiter, kein Matchboard-Link; Durchsage geht nicht ans Matchboard', async () => {
    await openSettings();
    await toggle('matchboard', false);
    await expect(adminPage.locator('[data-testid="tab-matchboard"]')).toHaveCount(0);
    expect((await aci()).features).toEqual({ matchboard: false });

    await openAdmin('TourneyAdmin', 'MATCHBOARD');                 // Aufruf mit Parameter fällt auf Urkunden zurück
    await expect(adminPage.locator('.nav-tabs .nav-link.active')).not.toContainText('InfoAnzeige', { timeout: 10000 });

    await openAdmin('TourneyInfo');
    await expect(adminPage.locator('[data-testid="announce-card"]')).toBeVisible({ timeout: 10000 });
    await expect(adminPage.locator('a[href*="/matchboard/view/"]')).toHaveCount(0);
    const boardCalls: string[] = [];
    adminPage.on('request', r => { if (r.url().includes('/matchboard/set')) boardCalls.push(r.url()); });
    if ((await adminPage.locator('[data-testid="announce-body"]').getAttribute('class'))?.includes('d-none'))
      await adminPage.locator('[data-testid="announce-toggle"]').click();
    await adminPage.locator('[data-testid="announce-body"] input').fill(`Zweite Durchsage ${stamp}`);
    const added = adminPage.waitForResponse(r => r.url().includes('/tourney/v1/announcements') && r.request().method() === 'POST');
    await adminPage.locator('[data-testid="announce-body"] button').first().click();
    expect((await added).status()).toBe(200);
    await adminPage.waitForTimeout(1500);
    expect(boardCalls).toEqual([]);
  });

  test('TC-FEAT-03 [👤]: Messages, Hallenplan, Durchsagen, click-TT und Aushang aus: Reiter und Buttons verschwinden', async () => {
    await openSettings();
    for (const k of ['messages', 'hallPlan', 'announcements', 'clicktt', 'poster']) await toggle(k, false);
    const a = await aci();
    expect(a.features).toEqual({ matchboard: false, messages: false, hallPlan: false, announcements: false, clicktt: false, poster: false });
    expect(a.showMessagesTab).toBe(false);
    expect(a.hallPlan.tables.length).toBe(2);                     // Daten bleiben erhalten
    await expect(adminPage.locator('[data-testid="tab-hallplan"]')).toHaveCount(0);
    await expect(adminPage.locator('.nav-tabs').getByText('Messages')).toHaveCount(0);

    await openAdmin('TourneyAdmin', 'HALLPLAN');
    await expect(adminPage.locator('.nav-tabs')).toBeVisible({ timeout: 10000 });
    await expect(adminPage.locator('#hall-plan-canvas')).toHaveCount(0);

    await openAdmin('TourneyInfo');
    await expect(adminPage.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 10000 });
    await expect(adminPage.locator('[data-testid="clicktt-menu"]')).toHaveCount(0);
    await expect(adminPage.locator('[data-testid="hall-poster-btn"]')).toHaveCount(0);
    await expect(adminPage.locator('[data-testid="announce-card"]')).toHaveCount(0);
  });

  test('TC-FEAT-04 [🌐]: Besucher: Turnierseite ohne Hallenplan, „Mein Turnier“ ohne Durchsagen', async () => {
    await page.goto(`/${slug}/`);
    await expect(page.getByText('Wettbewerbe').first()).toBeVisible({ timeout: 15000 });
    await expect(page.locator('[data-testid="hall-plan-card"]')).toHaveCount(0);
    await page.goto(`/${slug}/#mein-turnier`);
    await expect(page.locator('[data-testid="my-tourney"]')).toBeVisible({ timeout: 15000 });
    await page.waitForTimeout(1500);
    await expect(page.locator('[data-testid="my-announcements"]')).toHaveCount(0);
    await expect(page.locator('[data-testid="push-btn"], [data-testid="push-denied"]')).toHaveCount(0);
  });

  test('TC-FEAT-05 [👤🌐]: Alles wieder an: nichts mehr gespeichert, Hallenplan und Durchsagen wieder da', async () => {
    await openSettings();
    for (const k of KEYS) await toggle(k, true);
    const a = await aci();
    expect(a.features ?? {}).toEqual({});
    expect(a.showMessagesTab ?? true).toBe(true);                 // Standardwert wird nicht gespeichert
    await expect(adminPage.locator('[data-testid="tab-hallplan"]')).toBeVisible();
    await expect(adminPage.locator('[data-testid="tab-matchboard"]')).toBeVisible();

    await page.goto(`/${slug}/`);
    const card = page.locator('[data-testid="hall-plan-card"]');
    await expect(card).toBeVisible({ timeout: 15000 });
    await expect(card.locator('.hall-table')).toHaveText(['1', '2']);
    await page.goto(`/${slug}/#mein-turnier`);
    await expect(page.locator('[data-testid="my-announcements"] [data-testid="announce-text"]'))
      .toHaveText([`Zweite Durchsage ${stamp}`, `Durchsage ${stamp}`], { timeout: 15000 });
  });

  test('TC-FEAT-06 [🌐]: Lokales Demo-Turnier: Hallenplan, Durchsagen und Aushang grau mit Hinweis', async () => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.startDemo();
    await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 10000 });
    await page.evaluate(() => (window as any).appLoadPage('TourneyAdmin', 'DATEFORMAT'));
    await expect(page.locator('[data-testid="features-card"]')).toBeVisible({ timeout: 10000 });
    for (const k of ['hallPlan', 'announcements', 'poster']) {
      await expect(page.locator(`#feature-${k}-cb`)).toBeDisabled();
      await expect(page.locator(`[data-testid="feature-${k}-blocked"]`)).toContainText('Cloud-Turniere');
    }
    for (const k of ['messages', 'matchboard', 'clicktt']) {
      await expect(page.locator(`#feature-${k}-cb`)).toBeEnabled();
      await expect(page.locator(`[data-testid="feature-${k}-blocked"]`)).toHaveCount(0);
    }
    // Lokal speichert der Schalter im Browser: click-TT aus → kein Dropdown in der Turnierübersicht
    await page.locator('#feature-clicktt-cb').uncheck();
    await expect(page.locator('#feature-clicktt-cb')).not.toBeChecked();
    await page.evaluate(() => (window as any).appLoadPage('TourneyInfo', ''));
    await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 10000 });
    await expect(page.locator('[data-testid="clicktt-menu"]')).toHaveCount(0);
  });
});
