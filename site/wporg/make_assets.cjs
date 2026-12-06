/**
 * Erzeugt die Grafiken für das Plugin-Verzeichnis von WordPress.org in site/wporg/assets/ (SVN-Verzeichnis assets/).
 *
 *   icon-128x128.png, icon-256x256.png       aus wp-plugin/img/pwa-512.png
 *   banner-772x250.png, banner-1544x500.png  aus banner.html
 *   screenshot-1.png … screenshot-6.png      von einer Testinstallation des Embed-Plugins (server/docker/embed)
 *
 * Die Screenshots brauchen eine WordPress-Installation mit dem Embed-Plugin, Website-Sprache Englisch und zwei Seiten
 * mit [tourney]: EMPTY_URL bleibt leer (Startansicht), auf TOURNEY_URL legt das Skript bei Bedarf das Demo-Turnier an.
 * Die Bildunterschriften stehen in wp-plugin/readme.txt unter "== Screenshots ==" (gleiche Reihenfolge).
 *
 * Aufruf (Playwright aus test/e2e):
 *   NODE_PATH=test/e2e/node_modules node site/wporg/make_assets.cjs               # nur Icon und Banner
 *   WP_URL=http://… WP_USER=admin WP_PW=… EMPTY_URL=http://…/start/ TOURNEY_URL=http://…/championship/ \
 *     NODE_PATH=test/e2e/node_modules node site/wporg/make_assets.cjs --screenshots
 */
const path = require('path');
const { execFileSync } = require('child_process');
const { chromium } = require('playwright');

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

(async () => {
  makeIcons();
  const browser = await chromium.launch();
  await makeBanners(browser);
  if (process.argv.includes('--screenshots')) await makeScreenshots(browser);
  await browser.close();
  console.log('Assets in ' + OUT);
})();
