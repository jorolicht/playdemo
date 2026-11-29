import { test, expect } from '@playwright/test';

/**
 * UseCase 46: Keine Verbindung zu Drittanbietern beim Seitenaufruf (Datenschutzerklärung, Abschnitt Cookies).
 *
 * Bootstrap, Bootstrap Icons und qrcodejs kommen aus wp-plugin/lib, die Schrift der Play-Seiten aus
 * server/public/fonts; Payhip ist nur als Link eingebunden, Turnstile wird erst bei Bedarf geladen.
 */
test.describe('UseCase 46: Keine Drittanbieter beim Seitenaufruf', () => {
  test.use({ serviceWorkers: 'block' });

  test('TC-DS-01 [🌐]: Startseite, Anmeldung, Preise und Datenschutz ohne Anfragen an fremde Hosts und ohne fremde Cookies', async ({ page, baseURL }) => {
    const own = new URL(baseURL!).hostname;
    const foreign = new Set<string>();
    page.on('request', r => {
      const u = new URL(r.url());
      if (u.protocol.startsWith('http') && u.hostname !== own) foreign.add(`${u.hostname} (${r.url().slice(0, 80)})`);
    });
    for (const path of ['/', '/login/', '/preise/', '/datenschutz/', '/en/pricing/']) {
      await page.goto(path);
      await page.waitForLoadState('networkidle');
      // Icons und Bootstrap-JS lokal geladen
      expect(await page.evaluate(() => typeof (window as any).bootstrap)).toBe('object');
    }
    expect([...foreign]).toEqual([]);
    expect((await page.context().cookies()).filter(c => !c.domain.includes(own))).toEqual([]);
  });

  test('TC-DS-02 [🌐]: Kauf-Buttons sind einfache Links zu Payhip (neuer Tab, kein payhip.js)', async ({ page }) => {
    await page.goto('/preise/');
    const buy = page.locator('a[href^="https://payhip.com/b/"]');
    await expect(buy).toHaveCount(2);   // Einzelturnier, 5er-Paket (kein kostenloses Testturnier mehr)
    for (const a of await buy.all()) await expect(a).toHaveAttribute('target', '_blank');
    expect(await page.locator('script[src*="payhip"]').count()).toBe(0);
  });
});
