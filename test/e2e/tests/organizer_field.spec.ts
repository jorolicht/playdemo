import { test, expect, Page } from '@playwright/test';
import { execSync } from 'child_process';

/**
 * UseCase 47: Rechte eines Turnier-Admins begrenzen (wp-plugin/includes/user.php, includes/api/user.php, tourney.php).
 *
 * Der Organizer eines Benutzers bestimmt das Schreibrecht auf Turniere (tourney_user_can_edit_post); setzen darf ihn nur
 * der Administrator. Ein Turnier-Admin hat edit_posts und upload_files, darf aber auf der Website weder wp-admin noch die
 * schreibende WordPress-Standard-API (/wp/v2) nutzen; die alten Endpunkte save-json/get-json gibt es nicht mehr.
 */
const WP = 'docker exec wp-cli-instance wp --path=/var/www/html --allow-root';
const stamp = Date.now();
const LOGIN = `orgtest${stamp}`;
const EMAIL = `orgtest_${stamp}@example.com`;
const PW = 'OrgTest12345';
const ORG = 'Eigener Verein';
const created: string[] = [];
let uid = '';

/** Führt wp-cli aus und liefert die Ausgabe. */
function wp(args: string): string {
  return execSync(`${WP} ${args}`).toString().trim();
}

/** Meldet den Turnier-Admin über wp-login.php an. */
async function login(page: Page) {
  await page.goto('/wp-login.php');
  await page.locator('#user_login').fill(LOGIN);
  await page.locator('#user_pass').fill(PW);
  await page.locator('#wp-submit').click();
  await page.waitForLoadState('networkidle');
}

test.describe('UseCase 47: Rechte eines Turnier-Admins begrenzen', () => {
  test.describe.configure({ mode: 'serial' });
  test.use({ serviceWorkers: 'block' });
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (wp-cli, Testkonten)');

  test.beforeAll(() => {
    uid = wp(`user create ${LOGIN} ${EMAIL} --role=tourney_admin --user_pass=${PW} --porcelain`);
    created.push(uid);
    wp(`user meta update ${uid} tourney_status active`);
    wp(`user meta update ${uid} tourney_organizer "${ORG}"`);
  });

  test.afterAll(() => {
    for (const id of created) wp(`user delete ${id} --yes`);
  });

  test('TC-ORG-01 [🌐]: Turnier-Admin kann den Organizer im Profil nicht ändern; wp-admin leitet auf die Startseite', async ({ page }) => {
    // Speichern des Profils als Turnier-Admin (wie wp-admin/profile.php) mit fremdem Verein
    wp(`eval 'wp_set_current_user(${uid}); $_POST["organizer"] = "Fremder Verein"; tourney_save_custom_user_profile_fields(${uid});'`);
    expect(wp(`user meta get ${uid} tourney_organizer`)).toBe(ORG);

    await login(page);
    await page.goto('/wp-admin/profile.php');
    expect(new URL(page.url()).pathname).toBe('/');
  });

  test('TC-ORG-02 [🌐]: Registrierung übernimmt keinen Organizer aus der Anfrage', async ({ request }) => {
    const email = `orgreg_${stamp}@example.com`;
    const r = await request.post('/wp-json/tourney/v1/auth/register', {
      data: { email, password: PW, organizer: 'Fremder Verein', turnstileToken: 'XXXX.DUMMY.TOKEN.XXXX' },
    });
    expect(r.status()).toBe(200);
    const id = String((await r.json()).user_id);
    created.push(id);
    expect(wp(`user meta list ${id} --keys=organizer --format=count`)).toBe('0');
  });

  test('TC-ORG-03 [🌐]: Turnier-Admin: keine Beiträge/Medien über /wp/v2, kein save-json; Lesen über /wp/v2 geht', async ({ page }) => {
    await login(page);
    await page.goto('/');
    const nonce = await page.locator('#Main_ParamId').getAttribute('data-nonce');
    expect(nonce).toBeTruthy();
    const hdrs = { 'X-WP-Nonce': nonce! };

    expect((await (await page.request.get('/wp-json/tourney/v1/user/', { headers: hdrs })).json()).username).toBe(LOGIN);   // angemeldet
    expect((await page.request.post('/wp-json/wp/v2/posts', { headers: hdrs, data: { title: 'Spam', status: 'draft' } })).status()).toBe(403);
    expect((await page.request.post('/wp-json/wp/v2/media', {
      headers: { ...hdrs, 'Content-Disposition': 'attachment; filename="x.txt"', 'Content-Type': 'text/plain' }, data: 'x',
    })).status()).toBe(403);
    expect((await page.request.post('/wp-json/tourney/v1/save-json/irgendwas/person', { headers: hdrs, data: { inhalt: { person: { name: 'x' } } } })).status()).toBe(404);
    expect((await page.request.get('/wp-json/wp/v2/pages?per_page=1', { headers: hdrs })).status()).toBe(200);
  });

  test('TC-ORG-04 [🌐]: XML-RPC abgeschaltet: xmlrpc.php antwortet mit 403 (auch system.multicall), kein Pingback-Header, kein RSD-Link', async ({ request }) => {
    const body = '<?xml version="1.0"?><methodCall><methodName>system.multicall</methodName><params><param><value><array><data>'
      + '<value><struct><member><name>methodName</name><value><string>wp.getUsersBlogs</string></value></member>'
      + '<member><name>params</name><value><array><data><value><string>admin</string></value><value><string>x</string></value></data></array></value></member>'
      + '</struct></value></data></array></value></param></params></methodCall>';
    const post = await request.post('/xmlrpc.php', { headers: { 'Content-Type': 'text/xml' }, data: body });
    expect(post.status()).toBe(403);
    expect(await post.text()).not.toContain('methodResponse');
    expect((await request.get('/xmlrpc.php')).status()).toBe(403);
    const home = await request.get('/');
    expect(home.headers()['x-pingback']).toBeUndefined();
    expect(await home.text()).not.toContain('EditURI');
  });
});
