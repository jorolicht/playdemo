import { test, expect, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * UseCase 7: Anwesenheit am Turniertag (PlayerRegistration, Menü „Teilnahme“: alle bzw. keiner nimmt teil).
 * „anwesend“ entspricht dem Haken „Teilnahme“; ausgelost werden nur Teilnehmer mit Haken. Lokales Demo-Turnier.
 */

/** Öffnet die Anmeldung eines Demo-Wettbewerbs. */
async function openRegistration(page: Page, comp: string) {
  const main = new MainViewPage(page);
  await main.goto();
  await main.startDemo();
  await page.locator('tr', { hasText: comp }).locator('.comp-link').click();
  await page.evaluate(() => (window as any).appLoadPage('PlayerRegistration', ''));
  await expect(page.locator('[data-testid="participation-menu"]')).toBeVisible({ timeout: 10000 });
}

/** Zähler „aktiv / gesamt“ der Anmeldung. */
const counter = (page: Page) => page.locator('.stats-box .fw-bold.text-primary').first();

test.describe('UseCase 7: Anwesenheit (Teilnahme gesammelt setzen)', () => {

  test('TC-PL-08 [👤]: „Alle nehmen teil“; „Keiner nimmt teil“ (mit Rückfrage), dann Anwesende abhaken', async ({ page }) => {
    await openRegistration(page, 'B-Klasse Damen Einzel');
    const total = (await counter(page).textContent())!.split('/')[1].trim();
    const menu = page.locator('[data-testid="participation-menu"] button.dropdown-toggle');

    // click-TT-Import: anfangs nimmt keiner teil; alle nehmen teil
    await expect(counter(page)).toHaveText(`0 / ${total}`);
    await menu.click();
    await page.locator('[id^="PlayerRegistration_BtnAllActive"]').click();
    await expect(counter(page)).toHaveText(`${total} / ${total}`);

    // „Keiner“: Rückfrage ablehnen ändert nichts
    page.once('dialog', d => d.dismiss());
    await menu.click();
    await page.locator('[id^="PlayerRegistration_BtnNoneActive"]').click();
    await expect(counter(page)).toHaveText(`${total} / ${total}`);

    // Rückfrage bestätigen: keiner nimmt teil
    let question = '';
    page.once('dialog', d => { question = d.message(); d.accept(); });
    await menu.click();
    await page.locator('[id^="PlayerRegistration_BtnNoneActive"]').click();
    await expect(counter(page)).toHaveText(`0 / ${total}`);
    expect(question).toContain(`Teilnahme für alle ${total} Meldungen`);

    // Anwesende einzeln abhaken
    const boxes = page.locator('input[id^="PlayerRegistration_IdCheckActive"]');
    await boxes.nth(0).check();
    await expect(counter(page)).toHaveText(`1 / ${total}`);
    await boxes.nth(1).check();
    await expect(counter(page)).toHaveText(`2 / ${total}`);
  });

  test('TC-PL-09 [👤]: Nach der Auslosung ist das Menü „Teilnahme“ gesperrt', async ({ page }) => {
    await openRegistration(page, 'S-Klasse Herren Einzel');
    await expect(page.locator('[data-testid="participation-menu"] button.dropdown-toggle')).toBeDisabled();
  });
});
