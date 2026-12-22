/**
 * Erzeugt die Grafiken für das Plugin-Verzeichnis von WordPress.org in site/wporg/assets/ (SVN-Verzeichnis assets/).
 *
 *   icon-128x128.png, icon-256x256.png       aus wp-plugin/img/pwa-512.png
 *   banner-772x250.png, banner-1544x500.png  aus banner.html
 *   screenshot-1.png … screenshot-6.png      von einer Testinstallation des Embed-Plugins (server/docker/embed)
 *   certbg/<sportart>.jpg                    gezeichnete Urkunden-Hintergründe aus certbg.cjs
 *   screenshot-7.png … screenshot-12.png     Urkunde je Sportart mit diesem Hintergrund (Option --certs)
 *
 * Die Screenshots brauchen eine WordPress-Installation mit dem Embed-Plugin, Website-Sprache Englisch und zwei Seiten
 * mit [tourney]: EMPTY_URL bleibt leer (Startansicht), auf TOURNEY_URL legt das Skript bei Bedarf das Demo-Turnier an.
 * Die Bildunterschriften stehen in wp-plugin/readme.txt unter "== Screenshots ==" (gleiche Reihenfolge).
 *
 * Aufruf (Playwright aus test/e2e):
 *   NODE_PATH=test/e2e/node_modules node site/wporg/make_assets.cjs               # nur Icon und Banner
 *   WP_URL=http://… WP_USER=admin WP_PW=… EMPTY_URL=http://…/start/ TOURNEY_URL=http://…/championship/ \
 *     NODE_PATH=test/e2e/node_modules node site/wporg/make_assets.cjs --screenshots
 *   WP_URL=https://localhost WP_USER=admin WP_PW=… NODE_PATH=test/e2e/node_modules node site/wporg/make_assets.cjs --certs
 *
 * --certs legt in der angegebenen Installation (auch dev) je Sportart ein Turnier an, lädt das Hintergrundbild hoch,
 * wählt ein Design, fotografiert die Urkunde und löscht das Turnier wieder. CERT_SPORTS=CH,DT beschränkt das auf
 * einzelne Sportarten (sonst alle).
 */
const path = require('path');
const { execFileSync } = require('child_process');
const { chromium } = require('playwright');

const certbg = require('./certbg.cjs');

const DIR = __dirname;
const OUT = path.join(DIR, 'assets');
const ROOT = path.join(DIR, '..', '..');

/**
 * Icons per sips (macOS) aus dem PWA-Icon verkleinern.
 */
function makeIcons() {
  for (const size of [128, 256]) {
    execFileSync('sips', ['-z', String(size), String(size), path.join(ROOT, 'wp-plugin/img/pwa-512.png'),
      '--out', path.join(OUT, `icon-${size}x${size}.png`)], { stdio: 'ignore' });
  }
}

/**
 * Banner in einfacher und doppelter Auflösung aus banner.html.
 *
 * @param browser Playwright-Browser
 */
async function makeBanners(browser) {
  for (const scale of [1, 2]) {
    const page = await browser.newPage({ viewport: { width: 772, height: 250 }, deviceScaleFactor: scale });
    await page.goto('file://' + path.join(DIR, 'banner.html'));
    await page.screenshot({ path: path.join(OUT, `banner-${772 * scale}x${250 * scale}.png`) });
    await page.close();
  }
}

/**
 * Screenshots der Testinstallation (siehe Kopfkommentar).
 *
 * @param browser Playwright-Browser
 */
async function makeScreenshots(browser) {
  const { WP_URL, WP_USER = 'admin', WP_PW, EMPTY_URL, TOURNEY_URL } = process.env;
  if (!WP_URL || !WP_PW || !EMPTY_URL || !TOURNEY_URL) throw new Error('WP_URL, WP_PW, EMPTY_URL und TOURNEY_URL setzen');
  const opts = { locale: 'en-US', viewport: { width: 1280, height: 860 } };
  const app = '.tourney-spa-root';
  const shot = async (page, n, sel = app) => {
    const box = await page.locator(sel).boundingBox();
    await page.screenshot({ path: path.join(OUT, `screenshot-${n}.png`), fullPage: true,
      clip: { x: 0, y: box.y, width: 1280, height: Math.min(box.height, 900) } });
  };
  const nav = async (page, name, param = '') => { await page.evaluate(([n, p]) => appLoadPage(n, p), [name, param]); await page.waitForTimeout(2500); };

  // angemeldet als Administrator
  const ctx = await browser.newContext(opts);
  const page = await ctx.newPage();
  await page.goto(WP_URL + '/wp-login.php');
  await page.fill('#user_login', WP_USER); await page.fill('#user_pass', WP_PW); await page.click('#wp-submit');
  await page.waitForLoadState('networkidle');

  // 1 Startansicht einer leeren Seite
  await page.goto(EMPTY_URL); await page.waitForSelector('#PureView_BtnDemo');
  await shot(page, 1);

  // 2 Verwaltung des Turniers (Demo-Turnier wird bei Bedarf in der Seite angelegt)
  await page.goto(TOURNEY_URL); await page.waitForTimeout(3000);
  if (await page.locator('#PureView_BtnDemo').count()) { await page.click('#PureView_BtnDemo'); await page.waitForTimeout(5000); }
  await page.waitForSelector('[id^="TourneyInfo_"]');
  await shot(page, 2);

  // 3 Tabelle der Gruppe (Jeder gegen Jeden), 4 K.-o.-Baum
  for (const [n, stage] of [[3, 'Vorrunde'], [4, 'Endrunde']]) {
    await nav(page, 'CompetitionInfo', '1');
    await page.locator('#Main_AppWrapper button, #Main_AppWrapper a').filter({ hasText: new RegExp('^' + stage + '$') }).first().click();
    await page.waitForTimeout(2500);
    await nav(page, 'StageResult');
    await shot(page, n);
  }

  // 6 Einstellungsseite (Turnstile)
  await page.goto(WP_URL + '/wp-admin/options-general.php?page=tourney');
  await page.screenshot({ path: path.join(OUT, 'screenshot-6.png') });
  await ctx.close();

  // 5 öffentliche Ansicht für Besucher
  const anon = await browser.newContext(opts);
  const pub = await anon.newPage();
  await pub.goto(TOURNEY_URL); await pub.waitForTimeout(4000);
  await shot(pub, 5);
  await anon.close();
}

/** Urkunden je Sportart: [Nr., Sportart, Design, Turnier, Name|Wettbewerb|Platz] (Reihenfolge wie in readme.txt). */
const CERTS = [
  [7,  'TT', 'classic', 'Riverside Table Tennis Open', 'Emma Wilson|Women\'s Singles|1'],
  [8,  'BD', 'modern',  'Spring Badminton Cup',        'Lukas Becker / Mia Schulz|Mixed Doubles|1'],
  [9,  'PB', 'classic', 'Lakeside Pickleball Classic', 'Olivia Brown|Women\'s Singles 3.5|2'],
  [10, 'SQ', 'modern',  'Autumn Squash Open',          'Noah Clark|Men\'s Open|1'],
  [11, 'DT', 'classic', 'Friday Night Darts',          'Jack Turner|501 Singles|1'],
  [12, 'CH', 'modern',  'City Chess Open',             'Anna Novak|Open|1'],
].filter(([, sport]) => !process.env.CERT_SPORTS || process.env.CERT_SPORTS.split(',').includes(sport));

/**
 * Rendert die Hintergründe aus certbg.cjs als JPG nach certbg/.
 *
 * @param browser Playwright-Browser
 */
async function makeCertBackgrounds(browser) {
  const page = await browser.newPage({ viewport: { width: certbg.W, height: certbg.H } });
  for (const [, sport] of CERTS) {
    await page.setContent(`<html><body style="margin:0">${certbg[sport]()}</body></html>`);
    await page.screenshot({ path: path.join(DIR, 'certbg', `${sport.toLowerCase()}.jpg`), type: 'jpeg', quality: 85 });
  }
  await page.close();
}

/**
 * Screenshots der Urkunden je Sportart (siehe Kopfkommentar).
 *
 * @param browser Playwright-Browser
 */
async function makeCertScreenshots(browser) {
  const { WP_URL, WP_USER = 'admin', WP_PW } = process.env;
  if (!WP_URL || !WP_PW) throw new Error('WP_URL und WP_PW setzen');
  const ctx = await browser.newContext({ locale: 'en-US', viewport: { width: 1000, height: 1200 }, ignoreHTTPSErrors: true });
  const page = await ctx.newPage();
  await page.goto(WP_URL + '/wp-login.php');
  await page.fill('#user_login', WP_USER); await page.fill('#user_pass', WP_PW); await page.click('#wp-submit');
  await page.waitForLoadState('networkidle');
  await page.goto(WP_URL + '/'); await page.waitForSelector('#Main_ParamId', { state: 'attached' });

  // REST-Aufruf im Seitenkontext (Cookie und Nonce)
  const api = (method, route, body) => page.evaluate(async ([method, route, body]) => {
    const el = document.getElementById('Main_ParamId');
    const r = await fetch(`${el.dataset.homeurl.replace(/\/$/, '')}/wp-json/tourney/v1/${route}`, {
      method, credentials: 'include', body: body === undefined ? undefined : JSON.stringify(body),
      headers: { 'Content-Type': 'application/json', 'X-WP-Nonce': el.dataset.nonce || '' } });
    return r.json();
  }, [method, route, body]);

  const d = new Date(Date.now() + 30 * 86400000);
  const day = d.getFullYear() * 10000 + (d.getMonth() + 1) * 100 + d.getDate();
  for (const [n, sport, design, name, param] of CERTS) {
    const res = await api('POST', 'create', { wpId: 0, name, organizer: 'Sports Club', startDate: day, endDate: day, ident: '',
      category: sport, clubs: [], players: [], competitions: [], stages: [], address: null });
    if (!res.slug) throw new Error(`create ${sport}: ${JSON.stringify(res)}`);
    try {
      await page.goto(`${WP_URL}/${res.slug}/`);
      await page.waitForFunction(() => typeof appLoadPage === 'function');
      await page.waitForSelector('[id^="TourneyInfo_"]', { timeout: 20000 });
      await page.evaluate(() => appLoadPage('TourneyAdmin', 'CERT'));
      await page.locator('#cert-bg-file').setInputFiles(path.join(DIR, 'certbg', `${sport.toLowerCase()}.jpg`));
      await page.waitForSelector('#cert-bg-preview', { state: 'visible', timeout: 15000 });
      page.once('dialog', dlg => dlg.accept());
      await page.locator(`[data-testid="cert-card-${design}"] button.btn-outline-primary`).click();
      await page.waitForSelector(`[data-testid="cert-card-${design}"] .badge`);
      await page.evaluate(p => appLoadPage('Certificate', p), param);
      await page.waitForSelector(`[data-testid="cert-design-${design}"]`);
      await page.addStyleTag({ content: '.certificate-container .d-print-none { display: none !important; }' });
      await page.waitForTimeout(1000);   // Hintergrundbild laden
      await page.locator('.certificate-container').screenshot({ path: path.join(OUT, `screenshot-${n}.png`) });
    } finally {
      await api('DELETE', `delete?postId=${res.pageId}`);
    }
  }
  await ctx.close();
}

(async () => {
  if (process.argv.includes('--certs')) {
    const browser = await chromium.launch();
    await makeCertBackgrounds(browser);
    await makeCertScreenshots(browser);
    await browser.close();
    console.log('Urkunden in ' + OUT);
    return;
  }
  makeIcons();
  const browser = await chromium.launch();
  await makeBanners(browser);
  if (process.argv.includes('--screenshots')) await makeScreenshots(browser);
  await browser.close();
  console.log('Assets in ' + OUT);
})();
