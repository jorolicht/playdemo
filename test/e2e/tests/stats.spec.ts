import { test, expect, Page } from '@playwright/test';
import { ADMIN_STATE } from '../helpers/adminAuth';
import { execSync } from 'child_process';

/**
 * Nutzungsstatistik (tourney/v1/stats-hit, Tabelle wp_tourney_stats, Shortcode [tourney_stats]).
 * Die Zähler liegen in der gemeinsamen Datenbank und werden auch von parallel laufenden Tests erhöht
 * (z. B. Homepage-Aufrufe). Daher werden die Meldungen der eigenen Seite mitgezählt und in der
 * Datenbank nur Zuwächse geprüft; seriell und nur in Chromium.
 */
const WP = 'docker exec wp-cli-instance wp --path=/var/www/html --allow-root';

/** Liest den Zähler eines Ereignisses für einen Tag (Standard heute; 0, wenn keine Zeile existiert). */
function hits(event: string, day = 'CURDATE()'): number {
  const out = execSync(`${WP} db query "SELECT hits FROM wp_tourney_stats WHERE day = ${day} AND event = '${event}'" --skip-column-names`).toString().trim();
  return out ? parseInt(out, 10) : 0;
}

/** Zählt die Statistik-Meldungen (stats-hit) einer Seite je Ereignis. */
function trackBeacons(page: Page): Record<string, number> {
  const sent: Record<string, number> = {};
  page.on('request', req => {
    const m = req.url().match(/\/stats-hit\?e=(\w+)/);
    if (m) sent[m[1]] = (sent[m[1]] || 0) + 1;
  });
  return sent;
}

test.describe('Nutzungsstatistik', () => {
  test.describe.configure({ mode: 'serial' });

  test.beforeEach(async ({ browserName }) => {
    test.skip(browserName !== 'chromium', 'Zähler in gemeinsamer Datenbank');
    // Rate-Limit-Transients zurücksetzen (alle Tests laufen von derselben IP-Adresse)
    execSync(`${WP} eval 'global $wpdb; $wpdb->query("DELETE FROM {$wpdb->options} WHERE option_name LIKE \\"_transient%tourney_stats_ip_%\\"");'`);
  });

  test('TC-STAT-01 [🌐]: Homepage-Aufruf zählt einmal pro Browsersitzung', async ({ browser }) => {
    const before = hits('home');
    const ctx1 = await browser.newContext();
    const page1 = await ctx1.newPage();
    const sent1 = trackBeacons(page1);
    await page1.goto('/');
    await expect(page1.locator('#MainView_BtnDemo')).toBeVisible({ timeout: 15000 });
    await expect.poll(() => sent1.home).toBe(1);
    await expect.poll(() => hits('home')).toBeGreaterThanOrEqual(before + 1);

    // Neu laden in derselben Sitzung meldet nicht erneut
    await page1.reload();
    await expect(page1.locator('#MainView_BtnDemo')).toBeVisible({ timeout: 15000 });
    await page1.waitForTimeout(1000);
    expect(sent1.home).toBe(1);
    await ctx1.close();

    // Neue Browsersitzung meldet wieder
    const ctx2 = await browser.newContext();
    const page2 = await ctx2.newPage();
    const sent2 = trackBeacons(page2);
    await page2.goto('/');
    await expect.poll(() => sent2.home).toBe(1);
    await ctx2.close();
  });

  test('TC-STAT-02 [🌐]: Klicks auf Demo, Turnier anlegen und Wettbewerb starten werden gezählt', async ({ browser }) => {
    // Je Button eine frische Sitzung, da die App nach dem Start beim erneuten Aufruf das Turnier wiederherstellt
    for (const [btn, event] of [['BtnDemo', 'demo'], ['BtnOption1', 'tourney'], ['BtnOption2', 'comp']]) {
      const before = hits(event);
      const ctx = await browser.newContext();
      const page = await ctx.newPage();
      const sent = trackBeacons(page);
      await page.goto('/');
      const button = page.locator(`#MainView_${btn}`);
      await expect(button).toBeVisible({ timeout: 15000 });
      await button.click();
      await expect.poll(() => sent[event]).toBe(1);
      await expect.poll(() => hits(event)).toBeGreaterThanOrEqual(before + 1);
      await ctx.close();
    }
  });

  test('TC-STAT-03 [🌐]: Unbekannte Ereignisse und Bots werden ignoriert', async ({ request }) => {
    expect((await request.post('/wp-json/tourney/v1/stats-hit?e=bogus')).status()).toBe(204);
    expect(hits('bogus')).toBe(0);
    // Bot-Meldung darf den heutigen Zähler nicht ändern
    const before = hits('tourney');
    expect((await request.post('/wp-json/tourney/v1/stats-hit?e=tourney', { headers: { 'User-Agent': 'Googlebot/2.1' } })).status()).toBe(204);
    expect(hits('tourney')).toBe(before);
  });

  test('TC-STAT-04 [👑]: Shortcode zeigt Tages- und Wochentabelle nur für Administratoren', async () => {
    // Testwert an einem Tag im 30-Tage-Fenster setzen und danach den alten Wert wiederherstellen
    const day = '(CURDATE() - INTERVAL 20 DAY)';
    const old = hits('demo', day);
    execSync(`${WP} db query "REPLACE INTO wp_tourney_stats VALUES (${day}, 'demo', 4711)"`);
    try {
      const render = (user: number, week: boolean) => execSync(
        `${WP} eval 'wp_set_current_user(${user}); ${week ? '$_GET["stats"] = "week"; ' : ''}echo do_shortcode("[tourney_stats]");'`).toString();
      const dayHtml = render(1, false);
      expect((dayHtml.match(/<tr>/g) || []).length).toBe(32); // Kopf + 30 Tage + Summe
      expect(dayHtml).toContain('>4711</td>');
      expect(render(1, true)).toMatch(/KW \d{2}\/\d{4}/);
      expect(render(0, false).trim()).toBe('');
    } finally {
      execSync(`${WP} db query "${old ? `REPLACE INTO wp_tourney_stats VALUES (${day}, 'demo', ${old})` : `DELETE FROM wp_tourney_stats WHERE day = ${day} AND event = 'demo'`}"`);
    }
  });

  test('TC-STAT-05 [👑]: WordPress-Seite mit [tourney_stats] zeigt die Statistik im Theme (auch bei FWS)', async ({ page, browser }) => {
    const adminUser = process.env.WP_ADMIN_USER;
    const adminPassword = process.env.WP_ADMIN_PASSWORD;
    test.skip(!adminUser || !adminPassword, 'WP_ADMIN_USER/WP_ADMIN_PASSWORD nicht gesetzt (Rolle administrator)');
    // Private Testseite mit dem Shortcode anlegen
    const id = execSync(`${WP} post create --post_type=page --post_title=StatistikTest --post_status=private --post_content='[tourney_stats]' --porcelain`).toString().trim();
    try {
      // Anonym: private Seite nicht sichtbar
      await page.goto(`/?page_id=${id}`);
      await expect(page.locator('.tourney-stats')).toHaveCount(0);

      // angemeldet als Administrator (gemeinsamer Zustand aus auth.setup.ts)
      const admin = await browser.newContext({ ignoreHTTPSErrors: true, storageState: ADMIN_STATE });
      const ap = await admin.newPage();
      await ap.goto(`/?page_id=${id}`);
      await expect(ap.locator('.tourney-stats table')).toBeVisible({ timeout: 10000 });
      await ap.locator('.tourney-stats a', { hasText: 'Pro Woche' }).click();
      await expect(ap.locator('.tourney-stats td').first()).toContainText('KW');
      await admin.close();
    } finally {
      execSync(`${WP} post delete ${id} --force`);
    }
  });
  test('TC-STAT-06 [🌐]: Neues lokales Turnier meldet „local“, Demo nicht', async ({ browser }) => {
    const before = hits('local');
    const ctx = await browser.newContext();
    const page = await ctx.newPage();
    const sent = trackBeacons(page);
    await page.goto('/');
    await page.locator('#MainView_BtnOption1').click();
    await expect(page.locator('#tn-name')).toBeVisible({ timeout: 10000 });
    const day = new Date(Date.now() + 5 * 86400000).toISOString().split('T')[0];
    await page.locator('#tn-name').fill(`Lokal-Statistik ${Date.now() % 100000}`);
    await page.locator('#tn-start').fill(day);
    await page.locator('#tn-end').fill(day);
    await page.locator('#TourneyNew_BtnSave').click();
    await expect.poll(() => sent.local).toBe(1);
    await expect.poll(() => hits('local')).toBeGreaterThanOrEqual(before + 1);
    await ctx.close();

    // Demo (lokal im Browser) zählt nicht als neues lokales Turnier
    const ctx2 = await browser.newContext();
    const page2 = await ctx2.newPage();
    const sent2 = trackBeacons(page2);
    await page2.goto('/');
    await page2.locator('#MainView_BtnDemo').click();
    await expect.poll(() => sent2.demo).toBe(1);
    await page2.waitForTimeout(3000);
    expect(sent2.local).toBeUndefined();
    await ctx2.close();
  });

  test('TC-STAT-07 [👑]: Statistik-Mail zählt neue Benutzer, Cloud-Turniere (ohne Vereine, Demos) und lokale Turniere', async () => {
    const run = (cmd: string) => execSync(`${WP} ${cmd}`).toString().trim();
    const y = run(`eval 'echo (new DateTimeImmutable("yesterday", wp_timezone()))->format("Y-m-d");'`);
    const counts = () => JSON.parse(run(`eval 'echo json_encode(tourney_stats_mail_new_counts("${y}", "${y}"));'`));
    const before = counts();
    const oldLocal = hits('local', `'${y}'`);
    const stamp = Date.now() % 1000000;
    const ids: string[] = [];
    let user = '';
    try {
      const yUtc = run(`eval 'echo (new DateTimeImmutable("${y} 12:00:00", wp_timezone()))->setTimezone(new DateTimeZone("UTC"))->format("Y-m-d H:i:s");'`);
      user = run(`user create statstest${stamp} statstest${stamp}@example.com --user_registered="${yUtc}" --porcelain`);
      const club = run(`post create --post_type=tourney --post_status=private --post_title=StatClub${stamp} --post_date="${y} 12:00:00" --porcelain`);
      ids.push(club);
      ids.push(run(`post create --post_type=tourney --post_status=private --post_parent=${club} --post_title=StatTourney${stamp} --post_date="${y} 12:00:00" --porcelain`));
      const demo = run(`post create --post_type=tourney --post_status=private --post_parent=${club} --post_title=StatDemo${stamp} --post_date="${y} 12:00:00" --porcelain`);
      ids.push(demo);
      run(`post meta add ${demo} _tourney_demo 1`);
      run(`db query "REPLACE INTO wp_tourney_stats VALUES ('${y}', 'local', ${oldLocal + 5})"`);

      const after = counts();
      expect(after.users).toBe(before.users + 1);
      expect(after.cloud).toBe(before.cloud + 1);   // nur das Turnier, nicht Verein und Demo
      expect(after.local).toBe(before.local + 5);

      const html = run(`eval '[$s, $h] = tourney_stats_mail_content(); echo $h;'`);
      expect(html).toContain('<b>Neu</b>');
      for (const head of ['Benutzer', 'Cloud-Turniere', 'Lokale Turniere']) expect(html).toContain(`>${head}</th>`);
      expect(html).toMatch(new RegExp(`Gestern[^<]*</td><td[^>]*>${after.users}</td><td[^>]*>${after.cloud}</td><td[^>]*>${after.local}</td>`));
    } finally {
      for (const id of ids.reverse()) run(`post delete ${id} --force`);
      if (user) run(`user delete ${user} --yes`);
      run(`db query "${oldLocal ? `REPLACE INTO wp_tourney_stats VALUES ('${y}', 'local', ${oldLocal})` : `DELETE FROM wp_tourney_stats WHERE day = '${y}' AND event = 'local'`}"`);
    }
  });
});
