import { test, expect, Browser, BrowserContext, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * UseCase 51: Hallenplan (TourneyAdmin, Reiter „Hallenplan“; includes/api/hallplan.php; doc/HallPlan.md Stufe 1).
 *
 * Ein Administrator legt ein Cloud-Turnier an, erzeugt ein Raster, setzt/verschiebt/benennt Tische und lädt ein
 * Hallenbild hoch (JPEG 2000×1000 mit EXIF-Beschreibung). Das Bild wird auf 1600 px verkleinert und ohne EXIF
 * gespeichert. Der Plan erscheint auf der Turnierseite. Nur Cloud-Turniere der Website.
 */

const USER = process.env.WP_ADMIN_USER || '';
const PASS = process.env.WP_ADMIN_PASSWORD || '';
const SECRET = 'GPS-SECRET-48.40N-11.74E';

test.describe.configure({ mode: 'serial' });

test.describe('UseCase 51: Hallenplan', () => {
  test.skip(!USER || !PASS, 'WP_ADMIN_USER/WP_ADMIN_PASSWORD nicht gesetzt');
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (legt ein Cloud-Turnier an)');

  let admin: BrowserContext, anon: BrowserContext;
  let adminPage: Page, page: Page;
  let slug = '';
  let postId = 0;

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

  /** Öffnet die Turnier-Administration, Reiter „Hallenplan“. */
  async function openTab() {
    await adminPage.goto(`/${slug}/`);
    await adminPage.waitForFunction(() => typeof (window as any).appLoadPage === 'function');
    await expect(adminPage.getByText('Turnier-Informationen')).toBeVisible({ timeout: 15000 });
    await adminPage.evaluate(() => (window as any).appLoadPage('TourneyAdmin', 'HALLPLAN'));
    await expect(adminPage.locator('#hall-plan-canvas')).toBeVisible({ timeout: 10000 });
  }

  /** Klick (Zeiger) an einer Stelle der Planfläche, Anteile 0..1. */
  async function tapAt(x: number, y: number) {
    await adminPage.locator('#hall-plan-canvas').scrollIntoViewIfNeeded();
    const box = (await adminPage.locator('#hall-plan-canvas').boundingBox())!;
    await adminPage.mouse.click(box.x + x * box.width, box.y + y * box.height);
  }

  /** Position (Anteile) einer Tischmarke im Editor. */
  async function posOf(no: string): Promise<{ x: number, y: number }> {
    return await adminPage.locator(`#hall-plan-canvas .hall-table[data-no="${no}"]`).evaluate((el: HTMLElement) =>
      ({ x: parseFloat(el.style.left) / 100, y: parseFloat(el.style.top) / 100 }));
  }

  const marker = (no: string) => adminPage.locator(`#hall-plan-canvas .hall-table[data-no="${no}"]`);

  /** JPEG 2000×1000 (Canvas) mit eingefügtem EXIF-Segment (ImageDescription = SECRET). */
  async function jpegWithExif(): Promise<Buffer> {
    const bytes: number[] = await adminPage.evaluate(async () => {
      const c = document.createElement('canvas'); c.width = 2000; c.height = 1000;
      const g = c.getContext('2d')!; g.fillStyle = '#cfe2ff'; g.fillRect(0, 0, 2000, 1000);
      g.fillStyle = '#336699'; for (let i = 0; i < 6; i++) g.fillRect(150 + i * 300, 400, 200, 120);
      const blob: Blob = await new Promise(res => c.toBlob(b => res(b!), 'image/jpeg', 0.8));
      return Array.from(new Uint8Array(await blob.arrayBuffer()));
    });
    const jpg = Buffer.from(bytes);
    const desc = Buffer.from(SECRET + '\0', 'latin1');
    const ifd = Buffer.alloc(18);
    ifd.writeUInt16LE(1, 0);                // 1 Eintrag
    ifd.writeUInt16LE(0x010e, 2);           // ImageDescription
    ifd.writeUInt16LE(2, 4);                // ASCII
    ifd.writeUInt32LE(desc.length, 6);
    ifd.writeUInt32LE(8 + 18, 10);          // Offset des Texts
    ifd.writeUInt32LE(0, 14);               // kein weiteres IFD
    const tiff = Buffer.concat([Buffer.from([0x49, 0x49, 0x2a, 0x00, 0x08, 0x00, 0x00, 0x00]), ifd, desc]);
    const payload = Buffer.concat([Buffer.from('Exif\0\0', 'latin1'), tiff]);
    const len = Buffer.alloc(2); len.writeUInt16BE(payload.length + 2);
    return Buffer.concat([jpg.subarray(0, 2), Buffer.from([0xff, 0xe1]), len, payload, jpg.subarray(2)]);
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
    const t = { wpId: 0, name: `Hallenplan-Test ${Date.now()}`, organizer: 'TTC Test', startDate: day, endDate: day,
                ident: '', category: 'TT', clubs: [], players: [], competitions: [], stages: [], address: null };
    const res = await api(adminPage, 'POST', 'create', t);
    expect(res.status, JSON.stringify(res.json)).toBe(200);
    slug = res.json.slug;
    postId = res.json.pageId;
    anon = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE' });
    page = await anon.newPage();
  });

  test.afterAll(async () => {
    if (postId && adminPage) await api(adminPage, 'DELETE', `delete?postId=${postId}`).catch(() => {});
    await anon?.close();
    await admin?.close();
  });

  test('TC-HALL-01 [👤]: Raster 2×3 erzeugen und speichern; ohne Plan keine Karte auf der Turnierseite', async () => {
    await page.goto(`/${slug}/`);
    await expect(page.getByText('Wettbewerbe').first()).toBeVisible({ timeout: 15000 });
    await expect(page.locator('[data-testid="hall-plan-card"]')).toHaveCount(0);

    await openTab();
    await expect(adminPage.locator('[data-testid="hall-plan-no-image"]')).toBeVisible();
    await adminPage.locator('#hall-plan-rows').fill('2');
    await adminPage.locator('#hall-plan-cols').fill('3');
    await adminPage.locator('#hall-plan-grid-btn').click();
    await expect(adminPage.locator('#hall-plan-canvas .hall-table')).toHaveText(['1', '2', '3', '4', '5', '6']);
    await expect(adminPage.locator('[data-testid="hall-plan-status"]')).toHaveText('6 Tische · nicht gespeichert');
    await adminPage.locator('#hall-plan-save-btn').click();
    await expect(adminPage.locator('[data-testid="hall-plan-msg"]')).toHaveText('Hallenplan gespeichert.');
    await expect(adminPage.locator('[data-testid="hall-plan-status"]')).toHaveText('6 Tische');
    const aci = (await api(adminPage, 'GET', `read-aci?postId=${postId}`)).json;
    expect(aci.hallPlan.tables.length).toBe(6);
    expect(aci.hallPlan.grid).toEqual({ rows: 2, cols: 3 });
    expect(aci.hallPlan.imageUrl).toBe('');
  });

  test('TC-HALL-02 [👤]: Tische setzen, verschieben, umbenennen, löschen; doppelte Nummer abgelehnt; nach Neuladen unverändert', async () => {
    await openTab();
    await tapAt(0.5, 0.5);                                     // freie Stelle (zwischen den Reihen)
    await expect(marker('7')).toBeVisible();

    const before = await posOf('1');
    await marker('1').scrollIntoViewIfNeeded();
    const box = (await marker('1').boundingBox())!;
    await adminPage.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await adminPage.mouse.down();
    await adminPage.mouse.move(box.x + box.width / 2 + 120, box.y + box.height / 2 + 40, { steps: 5 });
    await adminPage.mouse.up();
    const after = await posOf('1');
    expect(after.x).toBeGreaterThan(before.x + 0.05);
    await expect(adminPage.locator('#hall-plan-canvas .hall-table')).toHaveCount(7);

    adminPage.once('dialog', d => d.accept('12'));
    await marker('2').click();
    await expect(marker('12')).toBeVisible();
    adminPage.once('dialog', d => d.accept(''));
    await marker('3').click();
    await expect(marker('3')).toHaveCount(0);
    const msgs: string[] = [];
    adminPage.on('dialog', d => { msgs.push(d.message()); d.type() === 'prompt' ? d.accept('12') : d.accept(); });
    await marker('4').click();
    await expect.poll(() => msgs.length).toBe(2);
    adminPage.removeAllListeners('dialog');
    expect(msgs[1]).toBe('Die Nummer 12 ist schon vergeben.');
    await expect(marker('4')).toBeVisible();

    await adminPage.locator('#hall-plan-save-btn').click();
    await expect(adminPage.locator('[data-testid="hall-plan-msg"]')).toHaveText('Hallenplan gespeichert.');
    await openTab();
    await expect(adminPage.locator('#hall-plan-canvas .hall-table')).toHaveText(['1', '12', '4', '5', '6', '7']);
    expect((await posOf('1')).x).toBeCloseTo(after.x, 2);
  });

  test('TC-HALL-03 [👤]: Hallenbild hochladen: verkleinert auf 1600 px, ohne EXIF; Tische bleiben', async () => {
    await openTab();
    const jpg = await jpegWithExif();
    expect(jpg.includes(Buffer.from(SECRET))).toBe(true);
    const up = adminPage.waitForResponse(r => r.url().includes('/tourney/v1/hall-plan') && r.request().method() === 'POST');
    await adminPage.locator('#hall-plan-file').setInputFiles({ name: 'halle.jpg', mimeType: 'image/jpeg', buffer: jpg });
    expect((await up).status()).toBe(200);
    const img = adminPage.locator('#hall-plan-canvas img');
    await expect(img).toBeVisible({ timeout: 10000 });
    await expect.poll(() => img.evaluate((el: HTMLImageElement) => el.complete ? el.naturalWidth : 0)).toBe(1600);
    await expect(adminPage.locator('#hall-plan-canvas .hall-table')).toHaveCount(6);
    const url = (await api(adminPage, 'GET', `read-aci?postId=${postId}`)).json.hallPlan.imageUrl;
    expect(url).toMatch(/\/wp-content\/uploads\/.+hallenplan-.+\.jpg$/);
    const stored = await (await adminPage.request.get(url)).body();
    expect(stored.includes(Buffer.from(SECRET))).toBe(false);
    expect(stored.includes(Buffer.from('Exif\0\0', 'latin1'))).toBe(false);
  });

  test('TC-HALL-04 [🌐]: Turnierseite zeigt Bild und Tische', async () => {
    await page.goto(`/${slug}/`);
    const card = page.locator('[data-testid="hall-plan-card"]');
    await expect(card).toBeVisible({ timeout: 15000 });
    await expect(card.locator('img')).toHaveAttribute('src', /hallenplan-/);
    await expect(card.locator('.hall-table')).toHaveText(['1', '12', '4', '5', '6', '7']);
    await expect(card.locator('.hall-plan-edit')).toHaveCount(0);
  });

  test('TC-HALL-05 [👤]: Falsches Format abgelehnt (Client und Server); ohne Anmeldung 401; Bild entfernen behält die Tische', async () => {
    await openTab();
    await adminPage.locator('#hall-plan-file').setInputFiles({ name: 'plan.txt', mimeType: 'text/plain', buffer: Buffer.from('kein Bild') });
    await expect(adminPage.locator('[data-testid="hall-plan-msg"]')).toContainText('PNG-, JPG- oder WebP');
    const upload = async (p: Page, withNonce: boolean) => p.evaluate(async ([postId, withNonce]: any) => {
      const el = document.getElementById('Main_ParamId')!;
      const home = (el.dataset.homeurl || '').replace(/\/$/, '');
      const fd = new FormData();
      fd.append('file', new Blob(['<svg onload="alert(1)"></svg>'], { type: 'image/png' }), 'evil.png');
      const r = await fetch(`${home}/wp-json/tourney/v1/hall-plan?postId=${postId}`,
        { method: 'POST', body: fd, credentials: 'include', headers: withNonce ? { 'X-WP-Nonce': el.dataset.nonce || '' } : {} });
      return { status: r.status, json: await r.json().catch(() => null) };
    }, [postId, withNonce]);
    const bad = await upload(adminPage, true);
    expect(bad.status).toBe(400);
    expect(bad.json.msgCode).toBe('hallplan_type');
    await page.goto(`/${slug}/`);
    expect((await upload(page, false)).status).toBe(401);

    await adminPage.locator('#hall-plan-delete-image-btn').click();
    await expect(adminPage.locator('[data-testid="hall-plan-no-image"]')).toBeVisible({ timeout: 10000 });
    await expect(adminPage.locator('#hall-plan-canvas .hall-table')).toHaveCount(6);
    const aci = (await api(adminPage, 'GET', `read-aci?postId=${postId}`)).json;
    expect(aci.hallPlan.imageUrl).toBe('');
    expect(aci.hallPlan.tables.length).toBe(6);
  });

  test('TC-HALL-06 [🌐]: Lokales Demo-Turnier: kein Reiter „Hallenplan“', async () => {
    const main = new MainViewPage(page);
    await main.goto();
    await main.startDemo();
    await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 10000 });
    await page.evaluate(() => (window as any).appLoadPage('TourneyAdmin', 'HALLPLAN'));
    await expect(page.locator('.nav-tabs')).toBeVisible({ timeout: 10000 });
    await expect(page.locator('[data-testid="tab-hallplan"]')).toHaveCount(0);
    await expect(page.locator('[data-testid="hall-plan-editor"]')).toHaveCount(0);
  });
});
