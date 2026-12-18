import { test, expect } from '@playwright/test';
import { UserRegistrationPage } from '../pages/UserRegistrationPage';
import { LoginPage } from '../pages/LoginPage';
import { MailcatcherHelper } from '../helpers/MailcatcherHelper';
import { execSync } from 'child_process';

test.describe('UseCase 11: Automatische Benutzer-Registrierung via Mailcatcher (UserRegistration & VerifyAccount)', () => {
  test.describe.configure({ mode: 'serial' });
  // Erwartet deutsche Texte (Registrierungs- und Bestätigungsseite haben keine eigene Sprach-URL)
  test.use({ locale: 'de-DE' });

  let regPage: UserRegistrationPage;
  let loginPage: LoginPage;
  const createdUserIds: string[] = [];

  test.beforeEach(async ({ page }) => {
    regPage = new UserRegistrationPage(page);
    loginPage = new LoginPage(page);
    page.on('dialog', async dialog => {
      await dialog.accept();
    });
    await page.context().clearCookies();
    await MailcatcherHelper.clearMessages();
  });

  test.afterAll(async () => {
    // Cleanup created test users from WordPress DB
    for (const uid of createdUserIds) {
      try {
        execSync(`docker exec wp-cli-instance wp user delete ${uid} --yes --path=/var/www/html --allow-root 2>/dev/null`);
      } catch (e) {
        // Ignore cleanup error
      }
    }
  });

  test('TC-REG-01 [🌐]: Mailcatcher REST-API ist erreichbar und einsatzbereit', async () => {
    const msgs = await MailcatcherHelper.getMessages();
    expect(Array.isArray(msgs)).toBe(true);
  });

  test('TC-REG-02 [🌐]: Passwortbasierte Registrierung, Empfang der Aktivierungsmail in Mailcatcher, Verifizierung & Login', async ({ page }) => {
    const timestamp = Date.now();
    const testEmail = `testuser_${timestamp}@example.com`;
    const testPassword = 'Password1234!';

    // 1. Registrierungsseite aufrufen
    await regPage.goto();

    // 2. Registrierungsformular ausfüllen (mit Passwort, normaler Benutzer)
    await regPage.register({
      email: testEmail,
      password: testPassword
    });

    // 3. Bestätigungsansicht nach Registrierung prüfen
    await expect(regPage.successView).toBeVisible({ timeout: 10000 });
    await expect(page.locator('text=Registrierung fast abgeschlossen')).toBeVisible();

    // 4. Aktivierungs-E-Mail aus Mailcatcher abfangen
    const mail = await MailcatcherHelper.waitForMessage(testEmail, 15000);
    expect(mail.subject).toContain('Bitte E-Mail-Adresse bestätigen');
    expect(mail.plainBody.toLowerCase()).toContain(testEmail.split('@')[0].toLowerCase());

    // 5. Verifizierungs-URL aus der Mail extrahieren
    const verifyUrl = MailcatcherHelper.extractVerificationUrl(mail.plainBody);
    expect(verifyUrl).not.toBeNull();

    // User-ID für späteren Cleanup merken
    const uidMatch = verifyUrl!.match(/uid=(\d+)/);
    if (uidMatch) {
      createdUserIds.push(uidMatch[1]);
    }

    // 6. Verifizierungslink im Browser aufrufen
    await page.goto(verifyUrl!);
    await page.waitForLoadState('domcontentloaded');

    // 7. Prüfen, dass Verifizierung erfolgreich war
    const verifyView = page.locator('.verify-account-view');
    await expect(verifyView).toBeVisible({ timeout: 10000 });
    await expect(page.locator('h2:has-text("Erfolgreich!")')).toBeVisible();
    await expect(page.locator('text=E-Mail erfolgreich bestätigt')).toBeVisible();

    // 8. Zur Login-Seite navigieren: User ist nach erfolgreicher Verifizierung bereits eingeloggt
    await loginPage.goto();
    await expect(loginPage.logoutBtn).toBeVisible({ timeout: 8000 });

    // Zur vollständigen Prüfung der Anmeldedaten: Logout & regulärer Login mit Passwort
    await loginPage.logout();
    await loginPage.goto();
    await loginPage.login(testEmail, testPassword);
    await expect(loginPage.successAlert).toBeVisible({ timeout: 10000 });
    await page.waitForURL('**/', { timeout: 10000 });
    await expect(page.locator('#Main_NavbarId')).toContainText(testEmail.split('@')[0], { ignoreCase: true, timeout: 10000 });
  });

  test('TC-REG-03 [🌐]: Passwortlose Registrierung, E-Mail-Empfang und Aktivierung via Verifizierungslink', async ({ page }) => {
    const timestamp = Date.now();
    const testEmail = `testpassless_${timestamp}@example.com`;

    // 1. Registrierungsseite aufrufen
    await regPage.goto();

    // 2. Passwortlos registrieren (Checkbox bleibt aktiv)
    await regPage.register({
      email: testEmail
    });

    // 3. Bestätigungsansicht
    await expect(regPage.successView).toBeVisible({ timeout: 10000 });

    // 4. E-Mail in Mailcatcher abfangen
    const mail = await MailcatcherHelper.waitForMessage(testEmail, 15000);
    expect(mail.subject).toContain('Bitte E-Mail-Adresse bestätigen');

    const verifyUrl = MailcatcherHelper.extractVerificationUrl(mail.plainBody);
    expect(verifyUrl).not.toBeNull();

    const uidMatch = verifyUrl!.match(/uid=(\d+)/);
    if (uidMatch) {
      createdUserIds.push(uidMatch[1]);
    }

    // 5. Verifizierungslink aufrufen
    await page.goto(verifyUrl!);
    await page.waitForLoadState('domcontentloaded');

    // 6. Bestätigungsmeldung verifizieren
    await expect(page.locator('.verify-account-view')).toBeVisible({ timeout: 10000 });
    await expect(page.locator('h2:has-text("Erfolgreich!")')).toBeVisible();
  });

  test('TC-REG-04 [🌐]: Registrierung legt Turnier-Admin mit automatisch vergebenem Kurznamen an (Kontingent 0, keine Freigabe nötig)', async ({ page }) => {
    const timestamp = Date.now();
    const testEmail = `testadmin_${timestamp}@example.com`;

    // 1. Kein Haken „Turniere verwalten“, kein Feld Veranstalter oder Kurzname
    await regPage.goto();
    await expect(page.locator('input[id*="IsAdminCheck"]')).toHaveCount(0);
    await expect(page.locator('input[id*="OrganizerId"]')).toHaveCount(0);
    await expect(page.locator('input[id*="ShortnameId"]')).toHaveCount(0);

    // 2. Registrieren, Mail bestätigen
    await regPage.register({ email: testEmail, password: 'Password1234!' });
    await expect(regPage.successView).toBeVisible({ timeout: 10000 });
    const mail = await MailcatcherHelper.waitForMessage(testEmail, 15000);
    const verifyUrl = MailcatcherHelper.extractVerificationUrl(mail.plainBody)!;
    const uid = verifyUrl.match(/uid=(\d+)/)![1];
    createdUserIds.push(uid);
    await page.goto(verifyUrl);
    await expect(page.locator('.verify-account-view')).toBeVisible({ timeout: 10000 });
    await expect(page.locator('text=E-Mail erfolgreich bestätigt')).toBeVisible();

    const wp = (args: string) => execSync(`docker exec wp-cli-instance wp --path=/var/www/html --allow-root ${args}`).toString().trim();
    expect(wp(`user get ${uid} --field=roles`)).toBe('tourney_admin');
    expect(wp(`user meta get ${uid} tourney_status`)).toBe('active');
    // neutraler Code, keine Teile der E-Mail-Adresse
    const short = wp(`user meta get ${uid} tourney_shortname`);
    expect(short).toMatch(/^t-[a-hj-km-np-z2-9]{8}$/);
    expect(short).not.toContain('testadmin');
  });

  test('TC-REG-05 [🌐]: Passwortlose Registrierung mit Passkey nach An- und Abmelden im selben Tab (gültiger Nonce)', async ({ page, browserName }) => {
    test.skip(browserName !== 'chromium', 'Virtueller WebAuthn-Authenticator nur in Chromium (CDP)');
    const adminUser = process.env.TOURNEY_ADMIN_USER;
    const adminPassword = process.env.TOURNEY_ADMIN_PASSWORD;
    test.skip(!adminUser || !adminPassword, 'TOURNEY_ADMIN_USER/TOURNEY_ADMIN_PASSWORD nicht gesetzt');

    const dialogs: string[] = [];
    page.on('dialog', dialog => { dialogs.push(dialog.message()); });

    // Virtueller Authenticator beantwortet navigator.credentials.create() automatisch
    const cdp = await page.context().newCDPSession(page);
    await cdp.send('WebAuthn.enable');
    await cdp.send('WebAuthn.addVirtualAuthenticator', {
      options: {
        protocol: 'ctap2', transport: 'internal', hasResidentKey: true,
        hasUserVerification: true, isUserVerified: true, automaticPresenceSimulation: true,
      },
    });

    // 1. An- und abmelden ohne Neuladen: der Client übernimmt die Nonces aus den Login-/Logout-Antworten
    await loginPage.goto();
    await loginPage.login(adminUser!, adminPassword!);
    await expect(loginPage.successAlert).toBeVisible({ timeout: 10000 });
    const navLogout = page.locator('#Navbar_DoLogoutId');
    await expect(navLogout).toBeAttached({ timeout: 10000 });
    await navLogout.dispatchEvent('click'); // Abmelden über das Benutzermenü der Navbar
    await expect(page.locator('#Navbar_DoLogoutId')).toHaveCount(0, { timeout: 10000 });

    // 2. Im selben Tab zur Registrierung wechseln und passwortlos registrieren
    await page.evaluate(() => (window as any).appLoadPage('UserRegistration', ''));
    await expect(regPage.emailInput).toBeVisible({ timeout: 10000 });
    const testEmail = `testpasskey_${Date.now()}@example.com`;
    await regPage.register({ email: testEmail });
    await expect(regPage.successView).toBeVisible({ timeout: 15000 });

    // 3. Kein Fehlerdialog (vorher: "Fehler beim Registrieren des Passkeys: ... rest_cookie_invalid_nonce")
    expect(dialogs.filter(m => m.includes('Fehler'))).toEqual([]);
    await expect(page.locator('#DlgMsgbox_ModalId')).toHaveCount(0); // Fehlerdialog (DlgMsgbox.showError)

    // 4. Passkey ist beim neuen Benutzer gespeichert
    const mail = await MailcatcherHelper.waitForMessage(testEmail, 15000);
    const uid = MailcatcherHelper.extractVerificationUrl(mail.plainBody)!.match(/uid=(\d+)/)![1];
    createdUserIds.push(uid);
    const keys = execSync(`docker exec wp-cli-instance wp user meta get ${uid} tourney_webauthn_keys --path=/var/www/html --allow-root`).toString();
    expect(keys.trim()).not.toBe('');
  });

  test('TC-REG-07 [🌐]: Anmeldung mit Passkey erst nach bestätigter E-Mail-Adresse', async ({ page, browserName }) => {
    test.skip(browserName !== 'chromium', 'Virtueller WebAuthn-Authenticator nur in Chromium (CDP)');

    // Virtueller Authenticator beantwortet navigator.credentials.create()/get() automatisch
    const cdp = await page.context().newCDPSession(page);
    await cdp.send('WebAuthn.enable');
    await cdp.send('WebAuthn.addVirtualAuthenticator', {
      options: {
        protocol: 'ctap2', transport: 'internal', hasResidentKey: true,
        hasUserVerification: true, isUserVerified: true, automaticPresenceSimulation: true,
      },
    });

    // 1. Passwortlos registrieren (Passkey wird bei der Registrierung gespeichert)
    const testEmail = `testpending_${Date.now()}@example.com`;
    await regPage.goto();
    await regPage.register({ email: testEmail });
    await expect(regPage.successView).toBeVisible({ timeout: 15000 });
    const mail = await MailcatcherHelper.waitForMessage(testEmail, 15000);
    const verifyUrl = MailcatcherHelper.extractVerificationUrl(mail.plainBody)!;
    createdUserIds.push(verifyUrl.match(/uid=(\d+)/)![1]);

    // 2. Anmeldung mit Passkey vor der Bestätigung: 403 pending_email, nicht angemeldet
    await page.context().clearCookies();
    await loginPage.goto();
    let resp = page.waitForResponse(r => r.url().includes('/auth/webauthn/login') && r.request().method() === 'POST');
    await loginPage.passkeyBtn.click();
    const denied = await resp;
    expect(denied.status()).toBe(403);
    expect((await denied.json()).code).toBe('pending_email');
    expect((await page.context().cookies()).some(c => c.name.startsWith('wordpress_logged_in'))).toBe(false);

    // 3. E-Mail-Adresse bestätigen, danach abmelden und erneut mit Passkey anmelden
    await page.goto(verifyUrl);
    await expect(page.locator('.verify-account-view')).toBeVisible({ timeout: 10000 });
    await page.context().clearCookies();
    await loginPage.goto();
    resp = page.waitForResponse(r => r.url().includes('/auth/webauthn/login') && r.request().method() === 'POST');
    await loginPage.passkeyBtn.click();
    expect((await resp).status()).toBe(200);
    expect((await page.context().cookies()).some(c => c.name.startsWith('wordpress_logged_in'))).toBe(true);
  });

  test('TC-REG-06 [🌐]: Registrierung in der englischen Oberfläche: Bestätigungsmail auf Englisch', async ({ browser }) => {
    const ctx = await browser.newContext({ ignoreHTTPSErrors: true, locale: 'en-US' });
    await ctx.addInitScript(() => localStorage.setItem('tourney_lang', 'en'));   // Seite ohne eigene Sprach-URL
    const page = await ctx.newPage();
    const testEmail = `testuser_en_${Date.now()}@example.com`;
    const reg = new UserRegistrationPage(page);
    await reg.goto();
    await reg.register({ email: testEmail, password: 'Password1234!' });
    await expect(reg.successView).toBeVisible({ timeout: 10000 });
    const mail = await MailcatcherHelper.waitForMessage(testEmail, 15000);
    expect(mail.subject).toContain('Please confirm your email address');
    expect(mail.plainBody).toContain('thank you for registering');
    const verifyUrl = MailcatcherHelper.extractVerificationUrl(mail.plainBody);
    expect(verifyUrl).not.toBeNull();
    const uid = verifyUrl!.match(/uid=(\d+)/);
    if (uid) createdUserIds.push(uid[1]);
    // Sprache am Konto gespeichert (spätere Mails, z. B. Passwort zurücksetzen über WordPress, ebenfalls englisch)
    const locale = execSync(`docker exec wp-cli-instance wp --path=/var/www/html --allow-root user meta get ${uid![1]} locale`).toString().trim();
    expect(locale).toBe('en_US');
    await ctx.close();
  });
});

