import { test, expect, Page } from '@playwright/test';
import { execSync } from 'child_process';

/**
 * UseCase 45: Anmeldung mit Google (wp-plugin/includes/fws/google.php, Website-Variante).
 *
 * Google selbst lässt sich nicht automatisiert bedienen: Die Weiterleitung zu accounts.google.com wird abgefangen und
 * direkt mit einem Test-Code ("test:<base64url(Claims)>") auf die Callback-Adresse zurückgeleitet. Test-Codes werden
 * nur auf Dev (TOURNEY_MAILCATCHER) angenommen; Dev läuft mit der Platzhalter-Client-ID aus server/docker/dev/.env.
 */
const WP = 'docker exec wp-cli-instance wp --path=/var/www/html --allow-root';
const CLIENT_ID = 'dev-test.apps.googleusercontent.com';
const stamp = Date.now();
const created: string[] = [];

type Claims = Record<string, unknown>;

/** Führt wp-cli aus und liefert die Ausgabe. */
function wp(args: string): string {
  return execSync(`${WP} ${args}`).toString().trim();
}

/** Benutzer-ID zur E-Mail-Adresse (leer, wenn nicht vorhanden). */
function userId(email: string): string {
  try { return execSync(`${WP} user get ${email} --field=ID`, { stdio: ['ignore', 'pipe', 'ignore'] }).toString().trim(); } catch { return ''; }
}

/**
 * Simuliert Google: Die Anfrage an auth/google/start wird an den Server weitergereicht (state-Cookie, Weiterleitung
 * zu Google); statt zu Google geht es mit Code und state direkt auf die Callback-Adresse aus der Weiterleitung.
 * (Abgefangen wird start, nicht accounts.google.com: page.route sieht Folge-Anfragen von Weiterleitungen nicht immer.)
 *
 * @param claims Claims des ID-Tokens; nonce wird aus der Weiterleitung übernommen, sofern nicht gesetzt.
 * @param mode   "code" (Anmeldung) oder "error" (Abbruch auf der Google-Seite).
 * @returns Funktion, die die Weiterleitungs-URL zu Google liefert.
 */
async function fakeGoogle(page: Page, claims: Claims, mode: 'code' | 'error' = 'code'): Promise<() => URL> {
  let seen: URL | undefined;
  await page.unrouteAll();
  await page.route(/\/wp-json\/tourney\/v1\/auth\/google\/start/, async route => {
    const res = await route.fetch({ maxRedirects: 0 });
    const u = new URL(res.headers()['location']);
    seen = u;
    const state = u.searchParams.get('state')!;
    await page.context().addCookies([{ name: 'tourney_g_state', value: state, url: new URL(route.request().url()).origin }]);
    const cb = new URL(u.searchParams.get('redirect_uri')!);
    cb.searchParams.set('state', state);
    if (mode === 'error') cb.searchParams.set('error', 'access_denied');
    else {
      const full = { iss: 'https://accounts.google.com', aud: CLIENT_ID, exp: Math.floor(Date.now() / 1000) + 600,
                     email_verified: true, nonce: u.searchParams.get('nonce'), ...claims };
      cb.searchParams.set('code', 'test:' + Buffer.from(JSON.stringify(full)).toString('base64url'));
    }
    await route.fulfill({ status: 302, headers: { location: cb.toString() } });
  });
  return () => seen!;
}

/** Klickt auf der Anmeldung „Mit Google anmelden“ und wartet auf die Rückkehr. */
async function googleLogin(page: Page) {
  await page.goto('/login/');
  await page.locator('[data-testid="google-login"]').click();
  await page.waitForURL(u => !u.pathname.includes('/wp-json/'), { timeout: 15000 });
  await page.waitForLoadState('networkidle');
}

/** Angemeldet? (Kontoinfo auf der Anmeldeseite) */
async function isLoggedIn(page: Page): Promise<boolean> {
  await page.goto('/login/');
  await page.waitForLoadState('networkidle');
  return await page.getByText('Angemeldet als:').isVisible();
}

test.describe('UseCase 45: Anmeldung mit Google', () => {
  test.describe.configure({ mode: 'serial' });
  test.use({ locale: 'de-DE', serviceWorkers: 'block' });   // Service Worker (PWA) umgeht page.route
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (wp-cli, Testkonten)');

  test.afterAll(() => {
    for (const email of created) {
      const id = userId(email);
      if (id) wp(`user delete ${id} --yes`);
    }
  });

  test('TC-GL-01 [🌐]: Button auf Anmeldung und Registrierung; kein Google-Script; Weiterleitung mit PKCE', async ({ page }) => {
    const googleRequests: string[] = [];
    // nur die eigene Seite (das iframe von Payhip lädt jQuery von ajax.googleapis.com, unabhängig vom Google-Login)
    page.on('request', r => { if (r.frame() === page.mainFrame() && /google|gstatic/.test(new URL(r.url()).hostname)) googleRequests.push(r.url()); });
    await page.goto('/login/');
    await expect(page.locator('[data-testid="google-login"]')).toContainText('Mit Google anmelden');
    await page.locator('a', { hasText: 'Jetzt registrieren' }).click();
    await expect(page.locator('[data-testid="google-login"]')).toContainText('Mit Google registrieren');
    await page.waitForTimeout(2000);             // kein networkidle: Turnstile (bei Bedarf geladen) bleibt aktiv
    expect(googleRequests).toEqual([]);          // beim Seitenaufruf keine Verbindung zu Google

    const seen = await fakeGoogle(page, { sub: `none-${stamp}`, email: `none_${stamp}@example.com` }, 'error');
    await page.locator('[data-testid="google-login"]').click();
    await expect(page.locator('#LoginErrorAlert')).toContainText('abgebrochen', { timeout: 15000 });
    expect(page.url()).not.toContain('tourney_google');
    const u = seen();
    expect(u.searchParams.get('client_id')).toBe(CLIENT_ID);
    expect(u.searchParams.get('redirect_uri')).toMatch(/\/wp-json\/tourney\/v1\/auth\/google\/callback$/);
    expect(u.searchParams.get('scope')).toBe('openid email profile');
    expect(u.searchParams.get('code_challenge_method')).toBe('S256');
    expect(u.searchParams.get('state')?.length).toBeGreaterThan(20);
  });

  test('TC-GL-02 [🌐]: Neues Konto über Google (Turnier-Admin, aktiv, Name übernommen, Kurzname vergeben); erneute Anmeldung über die Google-Kennung', async ({ page }) => {
    const email = `gnew_${stamp}@example.com`;
    created.push(email);
    await fakeGoogle(page, { sub: `sub-new-${stamp}`, email, given_name: 'Greta', family_name: 'Googleson' });
    await googleLogin(page);
    expect(new URL(page.url()).pathname).toBe('/');
    expect(await isLoggedIn(page)).toBe(true);

    const id = userId(email);
    expect(id).not.toBe('');
    expect(wp(`user get ${id} --field=roles`)).toBe('tourney_admin');
    expect(wp(`user meta get ${id} tourney_shortname`)).toMatch(/^t-[a-hj-km-np-z2-9]{8}$/);   // automatisch vergebener Kurzname
    expect(wp(`user meta get ${id} tourney_status`)).toBe('active');
    expect(wp(`user meta get ${id} tourney_google_sub`)).toBe(`sub-new-${stamp}`);
    expect(wp(`user meta get ${id} first_name`)).toBe('Greta');

    // gleiche Kennung, geänderte Google-Adresse: dasselbe Konto, kein neues
    await page.context().clearCookies();
    await fakeGoogle(page, { sub: `sub-new-${stamp}`, email: `gnew_changed_${stamp}@example.com` });
    await googleLogin(page);
    expect(await isLoggedIn(page)).toBe(true);
    expect(userId(`gnew_changed_${stamp}@example.com`)).toBe('');
  });

  test('TC-GL-03 [🌐]: Bestehendes Konto mit gleicher Adresse wird verknüpft (offene Bestätigung erledigt); fremde Kennung abgewiesen', async ({ page }) => {
    const email = `gexist_${stamp}@example.com`;
    created.push(email);
    const id = wp(`user create gexist${stamp} ${email} --role=subscriber --porcelain`);
    wp(`user meta update ${id} tourney_status email_pending`);

    await fakeGoogle(page, { sub: `sub-exist-${stamp}`, email });
    await googleLogin(page);
    expect(await isLoggedIn(page)).toBe(true);
    expect(wp(`user meta get ${id} tourney_status`)).toBe('active');
    expect(wp(`user meta get ${id} tourney_google_sub`)).toBe(`sub-exist-${stamp}`);

    // anderes Google-Konto mit derselben Adresse: abgewiesen
    await page.context().clearCookies();
    await fakeGoogle(page, { sub: `sub-other-${stamp}`, email });
    await googleLogin(page);
    await expect(page.locator('#LoginErrorAlert')).toContainText('fehlgeschlagen');
    expect(await isLoggedIn(page)).toBe(false);
  });

  test('TC-GL-04 [🌐]: Nicht freigeschaltetes Veranstalter-Konto bleibt gesperrt', async ({ page }) => {
    const email = `gorg_${stamp}@example.com`;
    created.push(email);
    const id = wp(`user create gorg${stamp} ${email} --role=tourney_admin --porcelain`);
    wp(`user meta update ${id} tourney_status organizer_pending`);
    await fakeGoogle(page, { sub: `sub-org-${stamp}`, email });
    await googleLogin(page);
    await expect(page.locator('#LoginErrorAlert')).toContainText('noch nicht vom Administrator freigeschaltet');
    expect(page.url()).not.toContain('tourney_google');
    expect(await isLoggedIn(page)).toBe(false);
  });

  test('TC-GL-05 [🌐]: Server prüft state-Cookie, nonce, Zielgruppe (aud) und bestätigte Adresse', async ({ page }) => {
    const email = `gbad_${stamp}@example.com`;
    created.push(email);
    for (const bad of [{ nonce: 'falsch' }, { aud: 'fremd.apps.googleusercontent.com' }, { email_verified: false }]) {
      await page.context().clearCookies();
      await fakeGoogle(page, { sub: `sub-bad-${stamp}`, email, ...bad });
      await googleLogin(page);
      await expect(page.locator('#LoginErrorAlert')).toContainText('fehlgeschlagen');
    }
    expect(userId(email)).toBe('');

    // Callback ohne state-Cookie (z. B. untergeschobener Link): abgelaufen
    await page.context().clearCookies();
    const r = await page.request.get('/wp-json/tourney/v1/auth/google/callback?state=abc&code=test:x', { maxRedirects: 0 });
    expect(r.status()).toBe(302);
    expect(r.headers()['location']).toContain('tourney_google=expired');
  });
});
