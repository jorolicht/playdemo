import { MainViewPage, chooseDemoSport } from '../pages/MainViewPage';
import { test, expect, request as pwRequest, APIRequestContext, Page } from '@playwright/test';
import { execSync } from 'child_process';
import zlib from 'zlib';
import crypto from 'crypto';
import { MailcatcherHelper } from '../helpers/MailcatcherHelper';

/**
 * UseCase 48: Kontoverwaltung mit Vereinen (doc/AccountMgmt.md, wp-plugin/includes/organizer.php).
 *
 * - Jedes Konto ist Turnier-Admin mit Kontingent 0; ohne Kontingent erscheint ein Hinweis statt eines Fehlers.
 * - Vereins-Admin (tourney_org_master) nimmt Turnier-Admins ohne Verein auf und entfernt eigene Mitglieder; das eigene
 *   Kontingent geht beim Beitritt auf den Verein über, Turniere werden beim Verein gebucht.
 * - Käufe (Payhip) gehen an den Verein bzw. das eigene Konto; Spielerkonten werden dabei Turnier-Admin.
 * - Kurzname (mind. 8 Zeichen, eindeutig) ist die Adresse der Turniere ohne Verein; nach dem Google-Login wird er beim
 *   ersten Turnier abgefragt.
 * - Umbenennen eines Vereins (Administrator) stellt Mitglieder und Turniere um und leitet alte Adressen weiter.
 *
 * Konten und Vereine werden per wp-cli angelegt und am Ende gelöscht.
 */
const WP = 'docker exec wp-cli-instance wp --path=/var/www/html --allow-root';
const stamp = `${Date.now()}${Math.floor(Math.random() * 100)}`;
/** Turnierdatum in 30 Tagen (YYYY-MM-DD); die App lehnt ein Startdatum in der Vergangenheit ab. */
const futureDay = new Date(Date.now() + 30 * 86400000).toISOString().slice(0, 10);
const PW = `Am-${stamp}-Pw`;
const CLUB = `AM Verein ${stamp}`;
const CLUB2 = `AM Andere ${stamp}`;
const users: string[] = [];
const clubs: string[] = [CLUB, CLUB2, `AM Neu ${stamp}`];

/** Führt wp-cli aus und liefert die Ausgabe. */
function wp(args: string): string {
  return execSync(`${WP} ${args}`, { stdio: ['ignore', 'pipe', 'pipe'] }).toString().trim();
}

/** Führt PHP im WordPress-Kontext aus (base64, damit Anführungszeichen keine Rolle spielen). */
function php(code: string): string {
  return wp(`eval 'eval(base64_decode("${Buffer.from(code).toString('base64')}"));'`);
}

interface User { id: string; login: string; email: string }

/** Signatur des Payhip-Webhooks: SHA-256 des API-Schlüssels (Dev-Platzhalter aus server/docker/dev/.env). */
const PAYHIP_SIG = crypto.createHash('sha256').update(process.env.WP_PAYHIP_API_KEY ?? 'dev-payhip-key').digest('hex');

/** Legt ein aktives Konto an; optional Kurzname, Verein, Vereins-Admin und eigenes Kontingent. */
function mkUser(name: string, o: { role?: string; shortname?: string; club?: string; master?: boolean; avail?: number; needsShortname?: boolean } = {}): User {
  const login = `am${name}${stamp}`;
  const email = `${login}@example.com`;
  const id = wp(`user create ${login} ${email} --role=${o.role ?? 'tourney_admin'} --user_pass=${PW} --porcelain`);
  users.push(id);
  wp(`user meta update ${id} tourney_status active`);
  if (o.avail) php(`tourney_user_profile_add_purchase(${id}, ${o.avail}, 0);`);
  if (o.shortname) {
    php(`tourney_user_set_shortname(${id}, "${o.shortname}");`);
    clubs.push(o.shortname);   // Seite des Veranstalters (Titel = Kurzname) samt Turnieren in afterAll löschen
  }
  if (o.club) php(`tourney_user_set_club(${id}, "${o.club}");`);
  if (o.master) wp(`user meta update ${id} tourney_org_master 1`);
  if (o.needsShortname) wp(`user meta update ${id} tourney_needs_shortname 1`);
  return { id, login, email };
}

/** Kontingent des Vereins. */
function clubAvail(name: string): number {
  return Number(php(`echo tourney_club_get_profile(tourney_club_post("${name}")->ID)["available"];`));
}

/** Eigenes Kontingent eines Benutzers. */
function ownAvail(u: User): number {
  return Number(php(`echo tourney_get_user_profile(${u.id})["available"];`));
}

/** Meldet ein Konto über die REST-API an und liefert Aufrufe mit Nonce. */
async function api(u: User, baseURL: string) {
  const ctx: APIRequestContext = await pwRequest.newContext({ baseURL, ignoreHTTPSErrors: true });
  const r = await ctx.post('/wp-json/tourney/v1/auth/login', { data: { email: u.email, password: PW } });
  expect(r.status()).toBe(200);
  const headers = { 'X-WP-Nonce': (await r.json()).nonce };
  return {
    ctx,
    get: (p: string) => ctx.get(`/wp-json/tourney/v1/${p}`, { headers }),
    post: (p: string, data: unknown) => ctx.post(`/wp-json/tourney/v1/${p}`, { headers, data }),
    create: (name: string) => ctx.post('/wp-json/tourney/v1/create', { headers, data: { name, startDate: 20261212, organizer: '' } }),
  };
}

/** Meldet ein Konto im Browser an (Anmeldeseite der App). */
async function uiLogin(page: Page, u: User) {
  await page.goto('/login/');
  await page.locator('input[id*="LoginId"]').fill(u.email);
  await page.locator('input[id*="PasswordId"]').fill(PW);
  await page.locator('button[id*="BtnLogin"]').click();
  await page.waitForURL(url => !url.pathname.startsWith('/login'), { timeout: 10000 });
  await page.waitForLoadState('networkidle');
}

/** Kleines gültiges PNG (1×1). */
function png(): Buffer {
  const crc = (b: Buffer) => { let c = ~0; for (const x of b) { c ^= x; for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xEDB88320 & -(c & 1)); } return ~c >>> 0; };
  const chunk = (type: string, data: Buffer) => {
    const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
    const td = Buffer.concat([Buffer.from(type), data]);
    const c = Buffer.alloc(4); c.writeUInt32BE(crc(td));
    return Buffer.concat([len, td, c]);
  };
  const ihdr = Buffer.from([0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0]);
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(Buffer.from([0, 255, 0, 0]))), chunk('IEND', Buffer.alloc(0))]);
}

test.describe('UseCase 48: Kontoverwaltung mit Vereinen', () => {
  test.describe.configure({ mode: 'serial' });
  test.use({ locale: 'de-DE', serviceWorkers: 'block' });
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (wp-cli, Testkonten)');

  test.afterAll(() => {
    for (const id of users) { try { wp(`user delete ${id} --yes`); } catch { /* bereits gelöscht */ } }
    php(`foreach (${JSON.stringify(clubs)} as $n) { $c = tourney_club_post($n); if ($c) { foreach (get_posts(["post_type"=>"tourney","post_parent"=>$c->ID,"post_status"=>"any","posts_per_page"=>-1,"fields"=>"ids"]) as $t) wp_delete_post($t, true); wp_delete_post($c->ID, true); } }
         $m = (array) get_option("tourney_club_redirects", []); foreach (array_keys($m) as $k) if (strpos($k, "${stamp}") !== false) unset($m[$k]); update_option("tourney_club_redirects", $m, false);`);
  });

  test('TC-AM-01 [🌐]: Ohne Kontingent: Anlegen abgelehnt, in der App Hinweis „Kontingent kaufen oder vom Verein freischalten lassen“', async ({ page, baseURL }) => {
    const u = mkUser('zero', { shortname: `amzero${stamp}` });
    const a = await api(u, baseURL!);
    const r = await a.create(`AM Zero ${stamp}`);
    expect(r.status()).toBe(403);
    expect((await r.json()).msgCode).toBe('tourney_limit_reached');
    expect((await (await a.get('user/')).json()).can_create).toBe(false);

    await uiLogin(page, u);
    await page.evaluate(() => (window as any).appLoadPage('TourneyNew', ''));
    await page.locator('#tn-name').fill(`AM Zero UI ${stamp}`);
    await expect(page.locator('#tn-organizer')).toHaveValue(`amzero${stamp}`);   // Kurzname als Veranstalter vorgeschlagen
    await page.locator('#tn-start').fill(futureDay);
    await page.locator('#tn-end').fill(futureDay);
    await page.locator('button[id*="TourneyNew_BtnSave"]').first().click();
    const dlg = page.locator('#DlgMsgbox_ModalId');
    await expect(dlg).toBeVisible({ timeout: 10000 });
    await expect(dlg).toContainText('Hinweis');
    await expect(dlg).toContainText('Kontingent kaufen oder vom Verein freischalten lassen');
    await dlg.getByRole('button', { name: 'Zu den Preisen' }).click();
    await expect(page).toHaveURL(/\/preise\//, { timeout: 10000 });
  });

  test('TC-AM-02 [🌐]: Vereins-Admin nimmt Turnier-Admin auf (Kontingent geht auf den Verein über) und entfernt ihn; fremde Konten abgewiesen', async ({ baseURL }) => {
    const master = mkUser('master', { club: CLUB, master: true });
    const b = mkUser('memb', { shortname: `ammemb${stamp}`, avail: 2 });
    const other = mkUser('other', { club: CLUB2 });
    const subscriber = mkUser('subs', { role: 'subscriber' });
    const m = await api(master, baseURL!);
    const ab = await api(b, baseURL!);
    const ao = await api(other, baseURL!);

    // Kein Vereins-Admin: kein Zugriff
    expect((await ab.get('org/members')).status()).toBe(403);
    expect((await ao.post('org/member', { email: b.email, action: 'add' })).status()).toBe(403);

    // Abgewiesen mit derselben Antwort: fremdes Vereinsmitglied, Spielerkonto, unbekannte Adresse, Administrator
    for (const email of [other.email, subscriber.email, `unbekannt_${stamp}@example.com`]) {
      const r = await m.post('org/member', { email, action: 'add' });
      expect(r.status()).toBe(400);
      expect((await r.json()).msgCode).toBe('member_not_possible');
    }

    // Aufnehmen: eigenes Kontingent (2) geht auf den Verein über
    const add = await m.post('org/member', { email: b.email, action: 'add' });
    expect(add.status()).toBe(200);
    expect((await add.json()).members.map((x: any) => x.email)).toContain(b.email);
    expect(wp(`user meta get ${b.id} tourney_organizer`)).toBe(CLUB);
    expect(clubAvail(CLUB)).toBe(2);
    expect(ownAvail(b)).toBe(0);
    const mail = await MailcatcherHelper.waitForMessage(b.email, 15000);   // Benachrichtigung mit Hinweis auf das Kontingent
    expect(mail.subject).toContain('Aufnahme');
    expect(mail.plainBody).toContain('2 Turniere');

    // Mitglied legt ein Turnier unter dem Verein an, gebucht beim Verein
    const info = await (await ab.get('user/')).json();
    expect(info.quota_owner).toBe('club');
    expect(info.allowed_tourneys).toBe(2);
    const cr = await ab.create(`AM Vereinsturnier ${stamp}`);
    expect(cr.status()).toBe(200);
    const created = await cr.json();
    expect(created.slug).toContain(`/am-verein-${stamp}/`);
    expect(clubAvail(CLUB)).toBe(1);
    expect(wp(`post meta get ${created.pageId} _tourney_credit_owner`)).toMatch(/^club:\d+$/);

    // Vereins-Admin darf das Turnier des Mitglieds bearbeiten, ein fremder Verein nicht
    expect((await m.post(`meta-data?postId=${created.pageId}`, { ident: 'AM' })).status()).toBe(200);
    expect((await ao.post(`meta-data?postId=${created.pageId}`, { ident: 'X' })).status()).toBe(403);

    // Sich selbst (Vereins-Admin) nicht entfernen; Mitglied entfernen: kein Schreibrecht mehr, nichts geht zurück
    expect((await m.post('org/member', { email: master.email, action: 'remove' })).status()).toBe(400);
    expect((await m.post('org/member', { email: b.email, action: 'remove' })).status()).toBe(200);
    expect(wp(`user meta list ${b.id} --keys=organizer --format=count`)).toBe('0');
    expect((await ab.post(`meta-data?postId=${created.pageId}`, { ident: 'B' })).status()).toBe(403);
    expect(ownAvail(b)).toBe(0);
    expect(clubAvail(CLUB)).toBe(1);
  });

  test('TC-AM-03 [🌐]: Kauf über Payhip nur mit gültiger Signatur und Typ „paid“; Spielerkonto wird Turnier-Admin (eigenes Kontingent), Kauf eines Mitglieds geht an den Verein', async ({ request }) => {
    const s = mkUser('buyer', { role: 'subscriber' });
    const hook = (form: Record<string, string>) => request.post('/wp-json/payhip/v1/webhook', { form });

    // Ohne bzw. mit falscher Signatur: abgelehnt, nichts gutgeschrieben
    expect((await hook({ email: s.email, tourneys: '3', type: 'paid' })).status()).toBe(403);
    expect((await hook({ email: s.email, tourneys: '3', type: 'paid', signature: 'falsch' })).status()).toBe(403);
    // Andere Ereignisse (z. B. Erstattung) werden ignoriert
    expect((await hook({ email: s.email, tourneys: '3', type: 'refunded', signature: PAYHIP_SIG })).status()).toBe(200);
    expect(ownAvail(s)).toBe(0);
    expect(wp(`user get ${s.id} --field=roles`)).toBe('subscriber');

    expect((await hook({ email: s.email, tourneys: '3', price: '9.90', type: 'paid', signature: PAYHIP_SIG })).status()).toBe(200);
    expect(wp(`user get ${s.id} --field=roles`)).toBe('tourney_admin');
    expect(ownAvail(s)).toBe(3);

    const member = mkUser('buymemb', { club: CLUB });
    const before = clubAvail(CLUB);
    expect((await hook({ email: member.email, tourneys: '5', price: '19.90', type: 'paid', signature: PAYHIP_SIG })).status()).toBe(200);
    expect(clubAvail(CLUB)).toBe(before + 5);
    expect(ownAvail(member)).toBe(0);

    // Webhook wie von Payhip (JSON, Produkte in "items"): 5er-Paket (GynIk) zählt 5, Menge 2 beim Einzelturnier 2
    const json = (data: any) => request.post('/wp-json/payhip/v1/webhook', { data });
    const buyer = mkUser('buypack', { role: 'subscriber' });
    expect((await json({ email: buyer.email, price: 0, type: 'paid', signature: PAYHIP_SIG,
      items: [{ product_key: 'GynIk', product_name: '5er-Paket', quantity: '1', used_coupon: true }] })).status()).toBe(200);
    expect(ownAvail(buyer)).toBe(5);
    expect((await json({ email: buyer.email, price: 1980, type: 'paid', signature: PAYHIP_SIG,
      items: [{ product_key: '7Fnpb', product_name: 'Einzelturnier', quantity: '2' }] })).status()).toBe(200);
    expect(ownAvail(buyer)).toBe(7);
    // Unbekanntes Produkt: Anzahl aus dem Namen
    expect((await json({ email: buyer.email, type: 'paid', signature: PAYHIP_SIG,
      items: [{ product_key: 'xxxxx', product_name: '10er-Paket', quantity: 1 }] })).status()).toBe(200);
    expect(ownAvail(buyer)).toBe(17);
  });

  test('TC-AM-04 [🌐]: Kurzname: älteres Google-Konto ohne Kurzname bekommt beim ersten Turnier einen neutralen Code; Änderung nur durch den Administrator', async ({ baseURL }) => {
    const g = mkUser('goog', { needsShortname: true, avail: 1 });
    const a = await api(g, baseURL!);
    const cr = await a.create(`AM Google ${stamp}`);
    expect(cr.status()).toBe(200);
    const short = wp(`user meta get ${g.id} tourney_shortname`);
    expect(short).toMatch(/^t-[a-hj-km-np-z2-9]{8}$/);
    expect((await cr.json()).slug).toContain(`/${short}/`);
    expect((await a.post('auth/shortname', { name: `amanders${stamp}` })).status()).toBe(404);   // kein Endpunkt mehr

    // Administrator (Prüfung): zu kurz, vergeben (Kurzname, Benutzername, Verein)
    const taken = mkUser('taken', { shortname: `amtaken${stamp}` });
    expect(php(`echo tourney_shortname_error("kurz", ${g.id});`)).toBe('shortname_short');
    expect(php(`echo tourney_shortname_error("amtaken${stamp}", ${g.id});`)).toBe('shortname_taken');
    expect(php(`echo tourney_shortname_error("${taken.login}", ${g.id});`)).toBe('shortname_taken');
    expect(php(`echo tourney_shortname_error("${CLUB}", ${g.id});`)).toBe('shortname_taken');
  });

  test('TC-AM-06 [🌐]: Umbenennen eines Vereins: Mitglieder und Turniere umgestellt, alte Adresse leitet weiter', async ({ request }) => {
    const mem = mkUser('ren', { club: CLUB2, avail: 0 });
    php(`tourney_club_update_profile(tourney_club_post("${CLUB2}")->ID, ["available" => 1]);`);
    const tid = php(`wp_set_current_user(${mem.id}); $p = wp_insert_post(["post_title"=>"AM Rename","post_name"=>"am-rename-${stamp}","post_parent"=>tourney_club_post("${CLUB2}")->ID,"post_type"=>"tourney","post_status"=>"publish","post_content"=>"[tourney]"]); update_post_meta($p, "tourney_organizer", "${CLUB2}"); echo $p;`);
    const NEW = `AM Neu ${stamp}`;
    expect(php(`var_export(tourney_rename_club(tourney_club_post("${CLUB2}")->ID, "${NEW}"));`)).toBe('true');
    expect(wp(`user meta get ${mem.id} tourney_organizer`)).toBe(NEW);
    expect(wp(`post meta get ${tid} tourney_organizer`)).toBe(NEW);
    const r = await request.get(`/tourney/am-andere-${stamp}/am-rename-${stamp}/`, { maxRedirects: 0 });
    expect(r.status()).toBe(301);
    expect(r.headers()['location']).toContain(`/tourney/am-neu-${stamp}/am-rename-${stamp}/`);
    clubs.push(NEW);
  });

  test('TC-AM-07 [🌐]: Vereinslizenz verhindert die Archivierung von Vereinsturnieren', async () => {
    const tid = php(`$c = tourney_club_post("${CLUB}"); $p = wp_insert_post(["post_title"=>"AM Archiv","post_name"=>"am-archiv-${stamp}","post_parent"=>$c->ID,"post_type"=>"tourney","post_status"=>"publish","post_date"=>"2020-01-01 10:00:00"]); update_post_meta($p, "tourney_endDate", 20200101); echo $p;`);
    expect(php(`var_export(tourney_is_archived(${tid}));`)).toBe('true');
    php(`tourney_club_set_license(tourney_club_post("${CLUB}")->ID, "${new Date().getFullYear() + 1}-12-31");`);
    expect(php(`var_export(tourney_is_archived(${tid}));`)).toBe('false');
    php(`tourney_club_set_license(tourney_club_post("${CLUB}")->ID, "");`);
  });

  test('TC-AM-08 [🌐]: Turnier-Admin ohne upload_files kann das Logo seines Turniers hochladen', async ({ baseURL }) => {
    expect(wp('cap list tourney_admin')).not.toContain('upload_files');
    const u = mkUser('logo', { shortname: `amlogo${stamp}`, avail: 1 });
    const a = await api(u, baseURL!);
    const cr = await (await a.create(`AM Logo ${stamp}`)).json();
    const login = await a.ctx.post('/wp-json/tourney/v1/auth/login', { data: { email: u.email, password: PW } });
    const nonce = (await login.json()).nonce;
    const up = await a.ctx.post(`/wp-json/tourney/v1/logo?postId=${cr.pageId}`, {
      headers: { 'X-WP-Nonce': nonce }, multipart: { file: { name: 'logo.png', mimeType: 'image/png', buffer: png() } },
    });
    expect(up.status()).toBe(200);
    // Mediathek über /wp/v2/media bleibt gesperrt
    const media = await a.ctx.post('/wp-json/wp/v2/media', { headers: { 'X-WP-Nonce': nonce, 'Content-Disposition': 'attachment; filename="x.png"', 'Content-Type': 'image/png' }, data: png() });
    expect(media.status()).toBe(403);
  });

  test('TC-AM-09 [🌐]: Seite „Mein Verein“: Mitglied über die E-Mail aufnehmen und entfernen', async ({ page }) => {
    const master = mkUser('uimaster', { club: CLUB, master: true });
    const cand = mkUser('uicand', { shortname: `amuicand${stamp}` });
    page.on('dialog', d => d.accept());
    await uiLogin(page, master);
    await page.locator('#userDropdown').click();
    await page.locator('#navbarMyClub').click();
    const view = page.locator('[data-testid="myclub"]');
    await expect(view).toContainText(CLUB, { timeout: 10000 });
    await page.locator('[data-testid="myclub-email"]').fill(cand.email);
    await page.locator('[data-testid="myclub-add"]').click();
    await expect(page.locator('[data-testid="myclub-msg"]')).toContainText('wurde aufgenommen', { timeout: 10000 });
    const row = page.locator(`tr[data-email="${cand.email}"]`);
    await expect(row).toBeVisible();
    await expect(page.locator(`tr[data-email="${master.email}"]`)).toContainText('Vereins-Admin');
    await row.locator('[data-testid="myclub-remove"]').click();
    await expect(page.locator('[data-testid="myclub-msg"]')).toContainText('wurde entfernt', { timeout: 10000 });
    await expect(row).toHaveCount(0);
  });

  test('TC-AM-10 [🌐]: Management: Administrator setzt Verein, Vereins-Admin und Kurzname; Vereine mit Kontingent', async ({ page }) => {
    const admin = mkUser('admin', { role: 'administrator' });
    const u = mkUser('mgmt', { shortname: `ammgmt${stamp}`, avail: 4 });
    await uiLogin(page, admin);
    await page.evaluate(() => (window as any).appLoadPage('Management', ''));
    await page.locator('#mgmt-user-search-input').fill(u.login);
    await page.locator('button[id*="Management_BtnSearchUser"]').click();
    await page.locator('#mgmt-users-list-container button', { hasText: u.login }).click();
    await expect(page.locator('#mgmt-shortname-input')).toHaveValue(`ammgmt${stamp}`);
    await page.locator('#mgmt-club-input').fill(CLUB);
    await page.locator('#mgmt-master-check').check();
    await page.locator('button[id*="Management_BtnSaveUserProfile"]').click();
    await expect(page.locator('#mgmt-status-alert')).toContainText('erfolgreich gespeichert', { timeout: 10000 });
    await expect(page.locator('[data-testid="mgmt-owner-hint"]')).toContainText(CLUB);
    expect(wp(`user meta get ${u.id} tourney_organizer`)).toBe(CLUB);
    expect(wp(`user meta get ${u.id} tourney_org_master`)).toBe('1');
    expect(ownAvail(u)).toBe(0);   // Kontingent auf den Verein übertragen
    await expect(page.locator(`[data-testid="mgmt-clubs"] tr[data-club="am-verein-${stamp}"]`)).toBeVisible();
  });

  test('TC-AM-14 [🌐]: Kauf in anderem Tab: beim Zurückkehren in den Tab gilt das neue Kontingent ohne Neuladen', async ({ page }) => {
    const u = mkUser('refresh', { shortname: `amrefresh${stamp}` });
    await uiLogin(page, u);
    const dlg = page.locator('#DlgMsgbox_ModalId');
    await page.locator('#MainView_BtnOption1').click();
    await expect(dlg).toContainText('Kontingent kaufen oder vom Verein freischalten lassen', { timeout: 10000 });
    await page.locator('#BoxButton_Cancel, #DlgMsgbox_ModalId .btn-close').first().click();
    await expect(dlg).toBeHidden();

    // Kauf (wie Payhip-Webhook) und Rückkehr in den Tab nach mehr als einer Minute
    php(`tourney_user_profile_add_purchase(${u.id}, 5, 34.90);`);
    const user = page.waitForResponse(r => r.url().includes('/wp-json/tourney/v1/user'));
    await page.evaluate(() => {
      const now = Date.now(); Date.now = () => now + 61000;   // Mindestabstand überspringen
      document.dispatchEvent(new Event('visibilitychange'));
    });
    await user;
    await page.locator('#MainView_BtnOption1').click();
    await expect(page.locator('#tn-name')).toBeVisible({ timeout: 10000 });   // Formular statt Hinweis
  });

  test('TC-AM-15 [🌐]: WordPress-Profil: Speichern übernimmt nur Änderungen, ein Kauf zwischen Öffnen und Speichern bleibt erhalten', async ({ page }) => {
    const admin = mkUser('wpadm', { role: 'administrator' });
    const u = mkUser('wpprof', { shortname: `amwpprof${stamp}` });
    await uiLogin(page, admin);
    const avail = page.locator('#user_profile_available');
    const save = page.locator('#submit');

    // Seite offen, dann Kauf von 5; Speichern ohne Änderung lässt die 5 stehen
    await page.goto(`/wp-admin/user-edit.php?user_id=${u.id}`);
    await expect(avail).toHaveValue('0');
    php(`tourney_user_profile_add_purchase(${u.id}, 5, 34.90);`);
    await save.click();
    await expect(page.locator('#message, .notice-success').first()).toBeVisible({ timeout: 10000 });
    expect(ownAvail(u)).toBe(5);

    // Seite offen (5), Kauf von 5, Administrator setzt 5 → 7 (+2): Ergebnis 12
    await page.goto(`/wp-admin/user-edit.php?user_id=${u.id}`);
    await expect(avail).toHaveValue('5');
    php(`tourney_user_profile_add_purchase(${u.id}, 5, 34.90);`);
    await avail.fill('7');
    await save.click();
    await expect(page.locator('#message, .notice-success').first()).toBeVisible({ timeout: 10000 });
    expect(ownAvail(u)).toBe(12);
  });

  test('TC-AM-16 [🌐]: Management: Speichern übernimmt nur Änderungen, ein Kauf während die Seite offen ist bleibt erhalten (Benutzer und Verein)', async ({ page }) => {
    const admin = mkUser('mgadm', { role: 'administrator' });
    const u = mkUser('mgbuy', { shortname: `ammgbuy${stamp}` });
    const member = mkUser('mgmemb', { club: CLUB });
    await uiLogin(page, admin);
    await page.evaluate(() => (window as any).appLoadPage('Management', ''));
    await page.locator('#mgmt-user-search-input').fill(u.login);
    await page.locator('button[id*="Management_BtnSearchUser"]').click();
    await page.locator('#mgmt-users-list-container button', { hasText: u.login }).click();
    const avail = page.locator('#mgmt-available-input');
    await expect(avail).toHaveValue('0');

    // Kauf von 5 bei offener Seite, Eingabe 0 → 2: Ergebnis 7
    php(`tourney_user_profile_add_purchase(${u.id}, 5, 34.90);`);
    await avail.fill('2');
    await page.locator('button[id*="Management_BtnSaveUserProfile"]').click();
    await expect(page.locator('#mgmt-status-alert')).toContainText('erfolgreich gespeichert', { timeout: 10000 });
    expect(ownAvail(u)).toBe(7);
    await expect(avail).toHaveValue('7');

    // Verein: Zeile geladen, dann Kauf eines Mitglieds (+5); Speichern ohne Änderung lässt ihn stehen
    const row = page.locator(`[data-testid="mgmt-clubs"] tr[data-club="am-verein-${stamp}"]`);
    await expect(row).toBeVisible({ timeout: 10000 });
    const before = clubAvail(CLUB);
    php(`tourney_purchase_for_user(${member.id}, 5, 34.90);`);
    await row.locator('[id^="mgmt-club-save-"]').click();
    await expect(page.locator('#mgmt-status-alert')).toContainText('gespeichert', { timeout: 10000 });
    expect(clubAvail(CLUB)).toBe(before + 5);
  });

  test('TC-AM-11 [🌐]: Ohne Kontingent: Hinweis gleich bei „Ganzes Turnier“ und „Wettbewerb starten“; „Demo starten“ legt ein Demo-Turnier ohne Kontingent an', async ({ page, request }) => {
    const u = mkUser('demo', { shortname: `amdemo${stamp}` });
    await uiLogin(page, u);
    const dlg = page.locator('#DlgMsgbox_ModalId');
    for (const btn of ['#MainView_BtnOption1', '#MainView_BtnOption2']) {
      await page.goto('/');
      await page.locator(btn).click();
      await expect(dlg).toContainText('Kontingent kaufen oder vom Verein freischalten lassen', { timeout: 10000 });
      await expect(page.locator('#tn-name')).toHaveCount(0);   // kein Formular
    }

    await page.goto('/');
    await page.locator('#MainView_BtnDemo').click();
    await chooseDemoSport(page);
    await expect(page.locator('body')).toContainText('Demo', { timeout: 20000 });
    await expect.poll(() => php(`echo count(get_posts(["post_type"=>"tourney","author"=>${u.id},"meta_key"=>"_tourney_demo","meta_value"=>"1","post_status"=>"any","fields"=>"ids"]));`), { timeout: 20000 }).toBe('1');
    const demoId = php(`echo get_posts(["post_type"=>"tourney","author"=>${u.id},"meta_key"=>"_tourney_demo","meta_value"=>"1","post_status"=>"any","fields"=>"ids"])[0];`);
    await expect.poll(() => php(`echo get_post_meta(${demoId}, "_tourney_demo_locked", true);`), { timeout: 20000 }).toBe('1');
    expect(ownAvail(u)).toBe(0);
    expect(php(`echo tourney_get_user_profile(${u.id})["executed"];`)).toBe('0');   // nichts gebucht

    // Gesperrt: Turnierdaten, Spieler, Vereine; erlaubt: Stages (Ergebnisse)
    const a = await api(u, test.info().project.use.baseURL!);
    for (const route of ['players-sync', 'clubs-sync', 'tourney-sync', 'meta-data']) {
      const r = await a.post(`${route}?postId=${demoId}`, {});
      expect(r.status(), route).toBe(403);
      expect((await r.json()).msgCode, route).toBe('demo_locked');
    }
    expect((await (await a.post(`stages-sync?postId=${demoId}`, {})).json()).msgCode).not.toBe('demo_locked');
    // Durchsagen lassen sich im Demo-Turnier ausprobieren
    expect((await a.post(`announcements?postId=${demoId}`, { text: 'Demo-Durchsage' })).status()).toBe(200);

    // Nicht in der Suche, noindex
    const slug = wp(`post get ${demoId} --field=post_name`);
    const found = await (await request.get(`/wp-json/tourney/v1/search?q=Demo`)).json();
    expect(JSON.stringify(found)).not.toContain(`"id":${demoId}`);
    const link = php(`echo get_permalink(${demoId});`);
    expect(await (await request.get(link)).text()).toMatch(/<meta name=['"]robots['"][^>]*noindex/);

    // Ein zweites Demo-Turnier ersetzt das erste; abgelaufene werden gelöscht
    const second = php(`$p = wp_insert_post(["post_title"=>"AM Demo 2","post_name"=>"am-demo2-${stamp}","post_parent"=>wp_get_post_parent_id(${demoId}),"post_type"=>"tourney","post_status"=>"publish","post_author"=>${u.id}]); tourney_demo_mark($p, ${u.id}); echo $p;`);
    expect(php(`echo get_post(${demoId}) ? 1 : 0;`)).toBe('0');
    php(`update_post_meta(${second}, "_tourney_demo_expires", time() - 10); tourney_demo_cleanup();`);
    expect(php(`echo get_post(${second}) ? 1 : 0;`)).toBe('0');
    expect(slug).not.toBe('');
  });

  test('TC-AM-12 [🌐]: Neues Konto über Google: neutraler Kurzname automatisch, keine Abfrage', async ({ page }) => {
    const email = `amgnew_${stamp}@example.com`;
    await page.route(/\/wp-json\/tourney\/v1\/auth\/google\/start/, async route => {
      const res = await route.fetch({ maxRedirects: 0 });
      const u = new URL(res.headers()['location']);
      const state = u.searchParams.get('state')!;
      await page.context().addCookies([{ name: 'tourney_g_state', value: state, url: new URL(route.request().url()).origin }]);
      const cb = new URL(u.searchParams.get('redirect_uri')!);
      cb.searchParams.set('state', state);
      const claims = { iss: 'https://accounts.google.com', aud: 'dev-test.apps.googleusercontent.com', exp: Math.floor(Date.now() / 1000) + 600,
                       email_verified: true, nonce: u.searchParams.get('nonce'), sub: `am-${stamp}`, email };
      cb.searchParams.set('code', 'test:' + Buffer.from(JSON.stringify(claims)).toString('base64url'));
      await route.fulfill({ status: 302, headers: { location: cb.toString() } });
    });
    await page.goto('/login/');
    await page.locator('[data-testid="google-login"]').click();
    await page.waitForURL(u => !u.pathname.includes('/wp-json/'), { timeout: 15000 });
    await page.waitForLoadState('networkidle');
    const id = wp(`user get ${email} --field=ID`);
    users.push(id);
    expect(wp(`user meta get ${id} tourney_shortname`)).toMatch(/^t-[a-hj-km-np-z2-9]{8}$/);
    await page.waitForTimeout(1000);
    await expect(page.locator('#DlgMsgbox_ModalId')).not.toBeVisible();   // keine Abfrage
  });

  test('TC-AM-13 [🌐]: Früheres Testturnier (Payhip TFtlu) wird nicht mehr gutgeschrieben; Preisseite ohne Testturnier', async ({ page, request }) => {
    const s = mkUser('tftlu', { shortname: `amtftlu${stamp}` });
    const r = await request.post('/wp-json/payhip/v1/webhook', { form: { email: s.email, tourneys: '1', type: 'paid', signature: PAYHIP_SIG, product_key: 'TFtlu', product_name: 'Testturnier' } });
    expect(r.status()).toBe(200);
    expect(ownAvail(s)).toBe(0);
    await page.goto('/preise/');
    await expect(page.locator('a[href*="TFtlu"]')).toHaveCount(0);
    await expect(page.locator('body')).not.toContainText('Kostenlos testen');
  });

  test('TC-AM-17 [🌐]: Neues Cloud-Turnier steht sofort oben in „Meine Turniere“ (auch bei schon drei Einträgen)', async ({ page }) => {
    const u = mkUser('recent', { shortname: `amrecent${stamp}`, avail: 1 });
    await uiLogin(page, u);
    // drei ältere Einträge (Liste zeigt höchstens drei)
    await page.evaluate(() => localStorage.setItem('App.recent_tourneys', JSON.stringify(
      [1, 2, 3].map(i => ({ kind: 'cloud', key: `alt-${i}`, name: `Altes Turnier ${i}`, ts: i })))));
    await page.evaluate(() => (window as any).appLoadPage('TourneyNew', ''));
    const name = `AM Recent ${stamp}`;
    await page.locator('#tn-name').fill(name);
    await page.locator('#tn-start').fill(futureDay);
    await page.locator('#tn-end').fill(futureDay);
    await page.locator('button[id*="TourneyNew_BtnSave"]').first().click();
    await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 15000 });   // Turnierübersicht

    // ohne Neuladen: Menü zeigt das neue Turnier als ersten Eintrag
    await page.locator('#myTourneysDropdown').click();
    const items = page.locator('a.recent-tourney');
    await expect(items).toHaveCount(3);
    await expect(items.first()).toContainText(name);
    // nach Neuladen weiterhin
    await page.reload();
    await page.locator('#myTourneysDropdown').click();
    await expect(page.locator('a.recent-tourney').first()).toContainText(name, { timeout: 10000 });

    // aufräumen: Turnier löschen
    const slug = await page.evaluate(() => sessionStorage.getItem('tourney_slug') || localStorage.getItem('tourney_slug') || '');
    expect(slug).not.toBe('');
    const del = await page.evaluate(async (slug: string) => {
      const el = document.getElementById('Main_ParamId')!;
      const home = (el.dataset.homeurl || '').replace(/\/$/, '');
      const r = await fetch(`${home}/wp-json/tourney/v1/delete?slug=${encodeURIComponent(slug.split('/').filter(x => x).pop()!)}`,
        { method: 'DELETE', credentials: 'include', headers: { 'X-WP-Nonce': el.dataset.nonce || '' } });
      return r.status;
    }, slug);
    expect(del).toBe(200);
  });

  test('TC-AM-18 [🌐]: Neuer einzelner Cloud-Wettbewerb öffnet die Wettbewerbsseite und steht sofort oben in „Meine Turniere“', async ({ page }) => {
    const u = mkUser('recentc', { shortname: `amrecentc${stamp}`, avail: 1 });
    await uiLogin(page, u);
    await page.evaluate(() => localStorage.setItem('App.recent_tourneys', JSON.stringify(
      [1, 2, 3].map(i => ({ kind: 'cloud', key: `alt-${i}`, name: `Altes Turnier ${i}`, ts: i })))));
    await page.evaluate(() => (window as any).appLoadPage('CompetitionNew', ''));
    const name = `AM Wettbewerb ${stamp}`;
    await page.locator('input[id*="CompetitionNew_CompNameId"]').fill(name);
    const created = page.waitForResponse(r => r.url().includes('/tourney/v1/create'));
    await page.locator('button[id*="CompetitionNew_BtnSave"]').click();
    expect((await created).status()).toBe(200);
    await expect(page.locator('.card-header', { hasText: `Wettbewerb: ${name}` })).toBeVisible({ timeout: 15000 });

    await page.locator('#myTourneysDropdown').click();
    const first = page.locator('a.recent-tourney').first();
    await expect(first).toContainText(name);
    await expect(first.locator('i.bi-cloud')).toHaveCount(1);
  });

  /**
   * Verschiebt das geöffnete lokale Turnier als angemeldeter Turnier-Admin in die Cloud und prüft das Kontextmenü
   * direkt danach und nach erneutem Öffnen (Neuladen, „Meine Turniere“). Schreibrecht kommt vom Server (read-aci
   * canEdit), nicht aus dem Veranstalter, der weder Verein noch Kurzname des Kontos ist.
   */
  async function moveToCloudAndCheck(page: Page, u: User) {
    await uiLogin(page, u);
    await page.locator('#myTourneysDropdown').click();
    await page.locator('a.recent-tourney:has(i.bi-laptop)').click();
    await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 15000 });
    const dialogs: string[] = [];
    page.on('dialog', d => { dialogs.push(d.message()); d.accept(); });
    await page.locator('#myTourneysDropdown').click();
    const created = page.waitForResponse(r => r.url().includes('/tourney/v1/create'));
    await page.locator('a[id*="MoveToCloudId"]').click();
    expect((await created).status()).toBe(200);
    // abgeschlossen erst mit der Erfolgsmeldung (danach ist das Turnier als Cloud-Turnier geöffnet)
    await expect.poll(() => dialogs.length, { timeout: 15000 }).toBe(2);
    expect(dialogs[1]).toContain('erfolgreich in die Cloud verschoben');
    await expect(page.locator('a.badge:has(i.bi-link-45deg)')).toBeVisible({ timeout: 10000 });   // Link zur Turnierseite = Cloud
    const menu = page.locator('[data-testid="context-menu"]');
    await expect(menu.getByRole('button', { name: /Administration/ })).toBeVisible({ timeout: 15000 });
    await expect(menu.getByRole('button', { name: /Anmeldung/ })).toBeEnabled();

    await page.reload();
    await expect(page.locator('nav')).toContainText(u.login, { timeout: 15000 });   // App fertig gestartet
    await page.locator('#myTourneysDropdown').click();
    await page.locator('a.recent-tourney:has(i.bi-cloud)').first().click();
    await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 15000 });
    expect(dialogs.filter(d => d.includes('Berechtigung'))).toEqual([]);
    await expect(menu.getByRole('button', { name: /Administration/ })).toBeVisible({ timeout: 15000 });
    await expect(menu.getByRole('button', { name: /Anmeldung/ })).toBeEnabled();
  }

  test('TC-AM-19 [🌐]: Lokales Turnier mit fremdem Veranstalter in die Cloud verschoben: Administration und Anmeldung verfügbar', async ({ page }) => {
    const u = mkUser('move', { shortname: `ammove${stamp}`, avail: 1 });
    // ohne Anmeldung lokal anlegen, Veranstalter frei eingetippt (passt nicht zu Konto/Kurzname)
    await page.goto('/');
    await page.locator('#MainView_BtnOption1').click();             // „Ganzes Turnier“: ohne Anmeldung lokal
    await expect(page.locator('#tn-name')).toBeVisible({ timeout: 10000 });
    await page.locator('#tn-name').fill(`AM Verschieben ${stamp}`);
    await page.locator('#tn-organizer').fill('Irgendein Verein');
    await page.locator('#tn-start').fill(futureDay);
    await page.locator('#tn-end').fill(futureDay);
    await page.locator('button[id*="TourneyNew_BtnSave"]').first().click();
    await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 15000 });
    await moveToCloudAndCheck(page, u);
  });

  test('TC-AM-20 [🌐]: Lokale Demo als Turnier-Admin in die Cloud verschoben: Administration verfügbar', async ({ page }) => {
    const u = mkUser('movedemo', { shortname: `ammovedemo${stamp}`, avail: 1 });
    const main = new MainViewPage(page);
    await main.goto();
    await main.startDemo();                                          // ohne Anmeldung: lokale Demo
    await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 15000 });
    await moveToCloudAndCheck(page, u);
  });
});

