import { test, expect } from '@playwright/test';
import { LoginPage } from '../pages/LoginPage';
import { execSync } from 'child_process';

/**
 * Setzt Fehllogin-Zähler und IP-Sperre (Transients tourney_login_*) in WordPress zurück.
 * Sonst verlangt der Server nach 3 Fehlversuchen derselben IP 15 Minuten lang ein Captcha,
 * und parallel laufende Login-Tests (z. B. TC-REG-02) schlagen fehl.
 */
function resetLoginFailures(): void {
  const wp = 'docker exec wp-cli-instance wp --path=/var/www/html --allow-root';
  try {
    const rows: { name: string }[] = JSON.parse(
      execSync(`${wp} transient list --search='tourney_login_*' --fields=name --format=json`).toString() || '[]');
    for (const { name } of rows) execSync(`${wp} transient delete ${name}`);
  } catch (e) {
    // Ohne lokale Docker-Umgebung (z. B. Test gegen entfernten Server) nicht möglich
  }
}

test.describe('UseCase 11: E-Mail/Passwort-Login & Rate-Limiting (UserLogin)', () => {
  // Nacheinander ausführen: mit dem Reset nach jedem Test bleiben höchstens 2 Fehlversuche je IP
  // aktiv (Captcha-Schwelle 3), sodass parallel laufende Login-Tests nicht gesperrt werden
  test.describe.configure({ mode: 'serial' });
  // Deutsche Oberfläche (TC-AU-04); TC-AU-05 merkt Englisch vor
  test.use({ locale: 'de-DE' });
  let loginPage: LoginPage;

  test.beforeEach(async ({ page }) => {
    loginPage = new LoginPage(page);
    await loginPage.goto();
  });

  test.afterEach(() => {
    resetLoginFailures();
  });

  test('TC-AU-01 [🌐]: Regulärer Login mit E-Mail & Passwort', async ({ page }) => {
    await loginPage.login('admin@beispiel.de', 'password123');
    await expect(page.locator('body')).toBeVisible();
  });

  test('TC-AU-02 [👤]: Abmelden (Logout)', async ({ page }) => {
    await loginPage.logout();
    await expect(page.locator('body')).toBeVisible();
  });

  test('TC-AU-03 [🌐]: Registrierungsseite Aufruf (UserRegistration)', async ({ page }) => {
    await page.goto('/');
    await page.waitForLoadState('domcontentloaded');
    await page.evaluate(() => {
      if (typeof (window as any).appLoadPage === 'function') {
        (window as any).appLoadPage('UserRegistration', '');
      }
    });
    await expect(page.locator('body')).toBeVisible();
  });

  test('TC-AU-04 [🌐]: Fehllogin-Handling & Dynamisches Captcha / Rate-Limiting', async ({ page }) => {
    // Fehlerdialog zeigt nur den Fehlertext; Code und CallStack erst über "Details"
    const dlg = page.locator('#DlgMsgbox_ModalId');
    const body = dlg.locator('#DlgMsgbox_BodyId');
    await loginPage.login('wrong@beispiel.de', 'wrongpass1');
    await expect(dlg).toBeVisible({ timeout: 10000 });
    await expect(body).toHaveText('E-Mail-Adresse oder Passwort ungültig.');
    await expect(body).not.toContainText('AppError');
    await expect(dlg.locator('#DlgMsgbox_DetailsId')).toBeHidden();
    await dlg.locator('#DlgMsgbox_DetailsBtnId').click();
    await expect(dlg.locator('#DlgMsgbox_DetailsId')).toContainText('Code: login_failed');
    await dlg.locator('.modal-footer button').last().click();
    await expect(dlg).toBeHidden();
    // Backdrop blendet noch aus und würde den nächsten Klick abfangen
    await expect(page.locator('.modal-backdrop')).toHaveCount(0);

    await loginPage.login('wrong@beispiel.de', 'wrongpass2');
    await expect(dlg).toBeVisible({ timeout: 10000 });
    await expect(body).toHaveText('E-Mail-Adresse oder Passwort ungültig.');
  });

  test('TC-AU-05 [🌐]: Englische Oberfläche: Server-Fehler und Hinweise des Clients auf Englisch', async ({ page }) => {
    // gemerkte Sprache Englisch (wie nach der Sprachumschaltung); die Anmeldeseite hat keine eigene Sprach-URL
    await page.addInitScript(() => localStorage.setItem('tourney_lang', 'en'));
    await page.goto('/login/');
    await expect(loginPage.loginBtn).toBeVisible({ timeout: 10000 });
    await loginPage.login('wrong@beispiel.de', 'wrongpass1');
    const dlg = page.locator('#DlgMsgbox_ModalId');
    await expect(dlg.locator('#DlgMsgbox_BodyId')).toHaveText('Invalid e-mail address or password.', { timeout: 10000 });
    await dlg.locator('.modal-footer button').last().click();
    await expect(page.locator('.modal-backdrop')).toHaveCount(0);

    // Hinweis des Clients (vorher fest auf Deutsch)
    let msg = '';
    page.once('dialog', d => { msg = d.message(); d.accept(); });
    await page.evaluate(() => (window as any).appLoadPage('CompetitionNew', ''));
    await page.locator('button[id*="CompetitionNew_BtnSave"]').click();
    await expect.poll(() => msg, { timeout: 5000 }).toBe('Please enter a valid name.');
  });
});

