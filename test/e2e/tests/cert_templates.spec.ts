import { test, expect, Browser, BrowserContext, Page } from '@playwright/test';
import { ADMIN_STATE } from '../helpers/adminAuth';

/**
 * UseCase 62: Urkunden-Vorlagen (TourneyAdmin, Reiter „Urkunden“; pages/Certificate.scala).
 *
 * Mitgelieferte Designs (Schlicht, Klassisch, Modern) für jede Sportart sowie eigene Vorlagen
 * als Unterseiten der WordPress-Seite „Templates“, gefiltert nach dem Sportart-Präfix im Titel.
 */

const USER = process.env.WP_ADMIN_USER || '';
const PASS = process.env.WP_ADMIN_PASSWORD || '';

test.describe.configure({ mode: 'serial' });

test.describe('UseCase 62: Urkunden-Vorlagen', () => {
  test.skip(!USER || !PASS, 'WP_ADMIN_USER/WP_ADMIN_PASSWORD nicht gesetzt');
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (legt Cloud-Turniere und Seiten an)');

  let admin: BrowserContext;
  let p: Page;
  const ts = Date.now();
  const tourneys: Record<string, { slug: string; postId: number; name: string }> = {};
  const createdPages: number[] = [];
  let pageAll = 0;   // Vorlage ohne Präfix (alle Sportarten)
  let pageDT = 0;    // Vorlage nur für Darts

  /** REST-Aufruf im Seitenkontext (mit Nonce und Cookies); ns = "tourney/v1" oder "wp/v2". */
  async function api(method: string, route: string, body?: any, ns = 'tourney/v1'): Promise<any> {
    return await p.evaluate(async ([method, route, body, ns]: any) => {
      const el = document.getElementById('Main_ParamId')!;
      const home = (el.dataset.homeurl || '').replace(/\/$/, '');
      const r = await fetch(`${home}/wp-json/${ns}/${route}`, {
        method, credentials: 'include',
        headers: { 'Content-Type': 'application/json', 'X-WP-Nonce': el.dataset.nonce || '' },
        body: body === undefined ? undefined : JSON.stringify(body),
      });
      return { status: r.status, json: await r.json().catch(() => null) };
    }, [method, route, body, ns]);
  }

  /** Legt eine WordPress-Seite an und merkt sie zum Löschen vor. */
  async function createPage(title: string, content: string, parent = 0): Promise<number> {
    const res = await api('POST', 'pages', { title, content, parent, status: 'publish' }, 'wp/v2');
    expect(res.status, JSON.stringify(res.json)).toBe(201);
    createdPages.unshift(res.json.id);
    return res.json.id;
  }

  /** Öffnet den Reiter „Urkunden“ der Turnier-Administration und wartet auf die eigenen Vorlagen. */
  async function openCertTab(sport: string) {
    await p.goto(`/${tourneys[sport].slug}/`);
    await p.waitForFunction(() => typeof (window as any).appLoadPage === 'function');
    await expect(p.getByText('Turnier-Informationen')).toBeVisible({ timeout: 15000 });
    await p.evaluate(() => (window as any).appLoadPage('TourneyAdmin', 'CERT'));
    await expect(p.locator('[data-testid="cert-card-plain"]')).toBeVisible({ timeout: 10000 });
    await expect(p.getByText('Lade Templates...')).toHaveCount(0, { timeout: 10000 });
  }

  /** Wählt eine Vorlage über ihre Karte (bestätigt den Hinweis). */
  async function select(testId: string) {
    p.once('dialog', d => d.accept());
    await p.locator(`[data-testid="${testId}"] button.btn-outline-primary`).click();
    await expect(p.locator(`[data-testid="${testId}"] .badge`)).toBeVisible();
  }

  /** Öffnet die Urkunde für eine Beispielplatzierung. */
  async function openCertificate() {
    await p.evaluate(() => (window as any).appLoadPage('Certificate', 'Muster, Max|Herren A|1'));
    await expect(p.locator('.certificate-container')).toBeVisible({ timeout: 10000 });
  }

  test.beforeAll(async ({ browser }: { browser: Browser }) => {
    admin = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE', storageState: ADMIN_STATE });
    p = await admin.newPage();
    await p.goto('/');
    const d = new Date(Date.now() + 20 * 86400000);
    const day = d.getFullYear() * 10000 + (d.getMonth() + 1) * 100 + d.getDate();
    for (const sport of ['TT', 'DT']) {
      const name = `Urkunden-Test ${sport} ${ts}`;
      const t = { wpId: 0, name, organizer: 'TTC Test', startDate: day, endDate: day,
                  ident: '', category: sport, clubs: [], players: [], competitions: [], stages: [], address: null };
      const res = await api('POST', 'create', t);
      expect(res.status, JSON.stringify(res.json)).toBe(200);
      tourneys[sport] = { slug: res.json.slug, postId: res.json.pageId, name };
    }
    // Elternseite „Templates“ verwenden oder anlegen
    const found = await api('GET', 'pages?search=Templates&per_page=100', undefined, 'wp/v2');
    const parent = (found.json || []).find((x: any) => x.title.rendered.trim().toLowerCase() === 'templates');
    const parentId = parent ? parent.id : await createPage('Templates', '');
    pageAll = await createPage(`Testurkunde ${ts}`, '<p>Vorlage: #Name wird #Platz. in #Wettbewerb (#Turnier)</p>', parentId);
    pageDT = await createPage(`DT-Testurkunde ${ts}`, '<p>Darts-Vorlage #Name</p>', parentId);
  });

  test.afterAll(async () => {
    for (const id of createdPages) await api('DELETE', `pages/${id}?force=true`, undefined, 'wp/v2').catch(() => {});
    for (const t of Object.values(tourneys)) await api('DELETE', `delete?postId=${t.postId}`).catch(() => {});
    await admin?.close();
  });

  test('TC-CERT-01 [👤]: Drei mitgelieferte Designs, „Schlicht“ ist vorausgewählt', async () => {
    await openCertTab('TT');
    for (const d of ['plain', 'classic', 'modern']) await expect(p.locator(`[data-testid="cert-card-${d}"]`)).toBeVisible();
    await expect(p.locator('[data-testid="cert-card-plain"] .badge')).toBeVisible();
    await openCertificate();
    await expect(p.locator('.certificate-container h1')).toHaveText('URKUNDE');
    await expect(p.locator('.certificate-container .cert-frame')).toHaveCount(0);
  });

  test('TC-CERT-02 [👤]: Design „Klassisch“ mit Turniername und Sportart', async () => {
    await openCertTab('TT');
    await select('cert-card-classic');
    await openCertificate();
    const frame = p.locator('.certificate-container [data-testid="cert-design-classic"]');
    await expect(frame).toBeVisible();
    await expect(frame).toContainText('Muster, Max');
    await expect(frame).toContainText('1. Platz');
    await expect(frame).toContainText(tourneys.TT.name);
    await expect(frame).toContainText('Tischtennis');
    // Auswahl bleibt nach dem Neuladen erhalten
    await openCertTab('TT');
    await expect(p.locator('[data-testid="cert-card-classic"] .badge')).toBeVisible();
  });

  test('TC-CERT-03 [👤]: Darts mit Design „Modern“ (Sportart und Akzentfarbe)', async () => {
    await openCertTab('DT');
    await select('cert-card-modern');
    await openCertificate();
    const frame = p.locator('.certificate-container [data-testid="cert-design-modern"]');
    await expect(frame).toContainText('Darts');
    await expect(frame).toHaveCSS('border-top-color', 'rgb(198, 40, 40)');
  });

  test('TC-CERT-04 [👤]: Eigene Vorlagen nach Sportart-Präfix gefiltert', async () => {
    await openCertTab('TT');
    await expect(p.locator(`[data-testid="cert-card-page-${pageAll}"]`)).toBeVisible();
    await expect(p.locator(`[data-testid="cert-card-page-${pageDT}"]`)).toHaveCount(0);
    await openCertTab('DT');
    await expect(p.locator(`[data-testid="cert-card-page-${pageAll}"]`)).toBeVisible();
    await expect(p.locator(`[data-testid="cert-card-page-${pageDT}"]`)).toBeVisible();
    // Tischtennis-Vorlagen („TT-…“) erscheinen bei Darts nicht
    await expect(p.locator('[data-testid^="cert-card-page-"] .card-header span.fw-bold', { hasText: /^\s*TT-/ })).toHaveCount(0);
  });

  test('TC-CERT-05 [👤]: Eigene Vorlage mit ersetzten Platzhaltern (über die Seiten-ID)', async () => {
    await openCertTab('TT');
    await select(`cert-card-page-${pageAll}`);
    await openCertificate();
    await expect(p.locator('.wp-certificate-content')).toContainText(`Vorlage: Muster, Max wird 1. in Herren A (${tourneys.TT.name})`, { timeout: 10000 });
  });
});
