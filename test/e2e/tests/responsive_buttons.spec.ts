import { test, expect, Page } from '@playwright/test';
import { MainViewPage } from '../pages/MainViewPage';

/**
 * Layout: Bei schmalem Fenster brechen die rechts ausgerichteten Buttons um, statt über den Rand hinauszuragen –
 * Untermenü der Kopfleiste (comps.ContextHeader: Anmeldung, Spieler, Ergebnisse, Administration) und Kopf der
 * Turnierübersicht (pages.TourneyInfo: ClickTT, Kopieren, Bearbeiten, Löschen, Speichern/Verlassen).
 */

/** Buttons, die nicht vollständig im Fenster liegen (Text der Buttons), und Breite des Dokuments. */
async function clipped(page: Page, selector: string) {
  return await page.evaluate((sel) => {
    const w = document.documentElement.clientWidth;
    const out = [...document.querySelectorAll(sel)]
      .filter(e => (e as HTMLElement).offsetParent !== null)
      .map(e => ({ text: (e.textContent || '').trim(), r: e.getBoundingClientRect() }))
      .filter(b => b.r.left < -1 || b.r.right > w + 1)
      .map(b => `${b.text} (${Math.round(b.r.left)}–${Math.round(b.r.right)} von ${w})`);
    return { out, scroll: document.documentElement.scrollWidth - w };
  }, selector);
}

test.describe('Layout: Buttons bei schmalem Fenster', () => {
  for (const width of [1280, 992, 768, 576, 400]) {
    test(`TC-LAY-01 [👤]: Breite ${width}px – Untermenü und Kopf der Turnierübersicht vollständig sichtbar`, async ({ page }) => {
      await page.setViewportSize({ width, height: 900 });
      const main = new MainViewPage(page);
      await main.goto();
      await main.startDemo();
      await expect(page.locator('[data-testid="tourney-actions"]')).toBeVisible({ timeout: 10000 });
      await expect(page.locator('[data-testid="context-menu"] button').first()).toBeVisible();

      const menu = await clipped(page, '[data-testid="context-menu"] button');
      expect(menu.out, 'Untermenü').toEqual([]);
      const actions = await clipped(page, '[data-testid="tourney-actions"] > button, [data-testid="tourney-actions"] > .dropdown > button');
      expect(actions.out, 'Turnierübersicht').toEqual([]);
      expect(actions.scroll, 'kein seitliches Scrollen').toBeLessThanOrEqual(1);
    });
  }
});
