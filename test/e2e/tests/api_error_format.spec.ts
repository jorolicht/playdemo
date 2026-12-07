import { test, expect, request as pwRequest } from '@playwright/test';
import { execSync } from 'child_process';
import { ADMIN_STATE, ADMIN_USER } from '../helpers/adminAuth';

/**
 * Einheitliches Fehlerformat der REST-API (doc/API.md Abschnitt 14, Stufe 1; Filter tourney_rest_unify_error in
 * wp-plugin/includes/helpers.php): jede Fehlerantwort unter tourney/v1 enthält msgCode/in1/in2/callStack und
 * code/message/data.status; WordPress-Fehler erhalten msgCode = code und in1 = message. Andere Routen unverändert.
 */

/** Setzt die Zähler fehlgeschlagener Anmeldungen zurück (wie user_login_ratelimit.spec.ts). */
function resetLoginFailures(): void {
  const wp = 'docker exec wp-cli-instance wp --path=/var/www/html --allow-root';
  try {
    const rows: { name: string }[] = JSON.parse(
      execSync(`${wp} transient list --search='tourney_login_*' --fields=name --format=json`).toString() || '[]');
    for (const { name } of rows) execSync(`${wp} transient delete ${name}`);
  } catch { /* ohne lokale Docker-Umgebung nicht möglich */ }
}

/** Prüft, dass eine Antwort beide Fehlerformate enthält. */
async function expectUnified(res: any, status: number, code: string): Promise<any> {
  expect(res.status()).toBe(status);
  const j = await res.json();
  expect(j.msgCode).toBe(code);
  expect(j.code).toBe(code);
  expect(j.data?.status).toBe(status);
  for (const k of ['in1', 'in2', 'callStack', 'message']) expect(typeof j[k], k).toBe('string');
  return j;
}

test.describe('API: einheitliches Fehlerformat', () => {
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur einmal (reine API-Aufrufe)');

  test('TC-API-ERR-01 [🌐]: ApiHelper-Fehler erhält die WordPress-Felder', async ({ request }) => {
    const j = await expectUnified(await request.get('/wp-json/tourney/v1/read-aci'), 400, 'missing_param');
    expect(j.message).toBe(j.in1);
  });

  test('TC-API-ERR-02 [🌐]: WP_Error (falsche Anmeldung) erhält msgCode und in1 = message', async ({ request }) => {
    try {
      const j = await expectUnified(await request.post('/wp-json/tourney/v1/auth/login',
        { data: { email: 'niemand@example.com', password: 'falsch12345' } }), 403, 'login_failed');
      expect(j.in1).toBe(j.message);
      expect(j.in1).not.toBe('');
    } finally { resetLoginFailures(); }
  });

  test('TC-API-ERR-03 [🌐]: permission_callback ohne Anmeldung (rest_forbidden)', async ({ request }) => {
    await expectUnified(await request.post('/wp-json/tourney/v1/save-aci?postId=1', { data: {} }), 401, 'rest_forbidden');
  });

  test('TC-API-ERR-04 [👤]: Angemeldet mit ungültiger Nonce (rest_cookie_invalid_nonce)', async ({ baseURL }) => {
    test.skip(!ADMIN_USER, 'WP_ADMIN_USER nicht gesetzt');
    const ctx = await pwRequest.newContext({ baseURL, ignoreHTTPSErrors: true, storageState: ADMIN_STATE });
    try {
      await expectUnified(await ctx.post('/wp-json/tourney/v1/save-aci?postId=1',
        { data: {}, headers: { 'X-WP-Nonce': 'ungueltig' } }), 403, 'rest_cookie_invalid_nonce');
    } finally { await ctx.dispose(); }
  });

  test('TC-API-ERR-05 [🌐]: Routen außerhalb von tourney/v1 bleiben unverändert', async ({ request }) => {
    const res = await request.get('/wp-json/wp/v2/users/999999');
    expect(res.status()).toBeGreaterThanOrEqual(400);
    const j = await res.json();
    expect(j.code).toBeTruthy();
    expect(j.msgCode).toBeUndefined();
  });
});
