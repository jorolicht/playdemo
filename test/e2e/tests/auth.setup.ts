import { test as setup, expect } from '@playwright/test';
import { ADMIN_STATE, ADMIN_USER, ADMIN_PASS } from '../helpers/adminAuth';

/**
 * Meldet den Administrator (WP_ADMIN_USER) einmal je Testlauf an und speichert den Zustand (Cookies) in ADMIN_STATE.
 * Die Specs öffnen ihre Admin-Kontexte mit diesem Zustand, statt sich jeweils selbst anzumelden. Grund: WordPress
 * schreibt bei jeder Anmeldung die gesamte Sitzungsliste (user_meta session_tokens) neu; parallele Anmeldungen
 * desselben Benutzers überschrieben sich gegenseitig, und Tests verloren zufällig ihre Sitzung (401).
 *
 * Ohne Zugangsdaten wird ein leerer Zustand geschrieben; die betroffenen Specs überspringen sich dann selbst.
 */
setup('Administrator anmelden', async ({ page }) => {
  if (!ADMIN_USER || !ADMIN_PASS) {
    await page.context().storageState({ path: ADMIN_STATE });
    return;
  }
  await page.goto('/login/');
  await page.locator('input[id*="LoginId"]').fill(ADMIN_USER);
  await page.locator('input[id*="PasswordId"]').fill(ADMIN_PASS);
  await page.locator('button[id*="BtnLogin"]').click();
  await expect.poll(async () => (await page.context().cookies()).some(c => c.name.startsWith('wordpress_logged_in')),
                    { timeout: 15000 }).toBe(true);
  await page.context().storageState({ path: ADMIN_STATE });
});
