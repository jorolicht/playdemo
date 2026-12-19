import { test, expect, Browser, BrowserContext, Page } from '@playwright/test';
import { execSync } from 'child_process';

/**
 * UseCase 59: Anzeige des Kontingents für Turnier-Admins (Navbar-Benutzermenü, „Mein Verein“; Global.quotaText).
 *
 * Ein Testbenutzer mit Rolle tourney_admin (per wp-cli angelegt):
 *   - ohne Guthaben: „Keine Turniere verfügbar“ und Link „Turniere kaufen“
 *   - nach einem Kauf: verfügbare Turniere mit Ablaufdatum, beim Öffnen des Menüs ohne Neuladen aktualisiert
 *   - als Vereins-Admin: Kontingent des Vereins in Navbar und auf „Mein Verein“ (Posten, Käufe)
 */

const WP = 'docker exec wp-cli-instance wp --path=/var/www/html --allow-root';
const LOGIN = `qdtest${Date.now() % 100000}`;
const PASS = `Pw-${Date.now()}-x`;
const CLUB = `QD Verein ${Date.now() % 100000}`;

/** Führt wp-cli aus und liefert die Ausgabe. */
function wp(args: string): string {
  return execSync(`${WP} ${args}`).toString().trim();
}

/** "JJJJ-MM-TT" als "TT.MM.JJJJ" (Datumsformat der deutschen Oberfläche). */
function de(ymd: string): string {
  const [y, m, d] = ymd.split('-');
  return `${d}.${m}.${y}`;
}

test.describe.configure({ mode: 'serial' });

test.describe('UseCase 59: Anzeige des Kontingents', () => {
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (wp-cli)');

  let userId = 0;
  let ctx: BrowserContext;
  let page: Page;

  /** Öffnet das Benutzermenü und liefert den Text der Kontingent-Zeile. */
  async function quotaLine(): Promise<string> {
    await page.locator('#userDropdown').click();
    const line = page.getByTestId('navbar-quota');
    await expect(line).toBeVisible();
    return (await line.innerText()).trim();
  }

  test.beforeAll(async ({ browser }: { browser: Browser }) => {
    userId = Number(wp(`user create ${LOGIN} ${LOGIN}@example.com --role=tourney_admin --user_pass='${PASS}' --porcelain`));
    ctx = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'de-DE' });
    page = await ctx.newPage();
    await page.goto('/login/');
    await page.locator('input[id*="LoginId"]').fill(`${LOGIN}@example.com`);
    await page.locator('input[id*="PasswordId"]').fill(PASS);
    await page.locator('button[id*="BtnLogin"]').click();
    await expect.poll(async () => (await ctx.cookies()).some(c => c.name.startsWith('wordpress_logged_in')), { timeout: 10000 }).toBe(true);
    await page.goto('/');
  });

  test.afterAll(async () => {
    if (userId) { try { wp(`user delete ${userId} --yes`); } catch { /* ignore */ } }
    try {
      const club = wp(`post list --post_type=tourney --post_status=any --name="${CLUB.toLowerCase().replace(/ /g, '-')}" --field=ID`);
      if (club) wp(`post delete ${club} --force`);
    } catch { /* ignore */ }
    await ctx?.close();
  });

  test('TC-QD-01 [👤]: Ohne Guthaben: „Keine Turniere verfügbar“ und Link „Turniere kaufen“', async () => {
    expect(await quotaLine()).toContain('Keine Turniere verfügbar');
    await expect(page.getByTestId('navbar-quota-buy')).toBeVisible();
  });

  test('TC-QD-02 [👤]: Nach einem Kauf: verfügbare Turniere mit Ablaufdatum, beim Öffnen des Menüs aktualisiert', async () => {
    await page.keyboard.press('Escape');
    wp(`eval 'tourney_user_profile_add_purchase(${userId}, 3, 0.0);'`);
    const expires = wp(`eval 'echo tourney_get_user_profile(${userId})["lots"][0]["expires"];'`);
    // ohne Neuladen: das Menü lädt das Kontingent beim Öffnen neu
    await page.locator('#userDropdown').click();
    await expect(page.getByTestId('navbar-quota-text')).toHaveText(`Verfügbare Turniere: 3, gültig bis ${de(expires)}`);
    // nach dem Neuladen kein Kauf-Link mehr
    await page.reload();
    await quotaLine();
    await expect(page.getByTestId('navbar-quota-buy')).toHaveCount(0);
  });

  test('TC-QD-03 [👤]: Vereins-Admin: Kontingent des Vereins in der Navbar und auf „Mein Verein“', async () => {
    wp(`user meta update ${userId} tourney_organizer "${CLUB}"`);
    wp(`user meta update ${userId} tourney_org_master 1`);
    wp(`eval 'tourney_purchase_for_user(${userId}, 5, 0.0);'`);   // legt den Verein an und bucht dort
    await page.reload();
    const line = await quotaLine();
    expect(line).toContain('Verfügbare Turniere: 5');
    expect(line).toContain(`Kontingent des Vereins ${CLUB}`);

    await page.locator('#navbarMyClub').click();
    await expect(page.getByTestId('myclub-quota-text')).toContainText('Verfügbare Turniere: 5');
    await expect(page.getByTestId('myclub-lots').locator('tbody tr')).toHaveCount(1);
    await expect(page.getByTestId('myclub-lots').locator('tbody tr').first()).toContainText('5');
    await expect(page.getByTestId('myclub-history').locator('tr')).toHaveCount(1);
  });
});
