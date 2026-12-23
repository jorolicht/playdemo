import { test, expect } from '@playwright/test';

/**
 * UseCase 31: Hilfe & Benutzerhandbuch (site/content/hilfe.html und hilfe_en.html, Screenshots aus test/e2e/docs).
 */
test.describe('UseCase 31: Hilfe & Benutzerhandbuch', () => {

  test('TC-HELP-01 [🌐]: Menüpunkt „Hilfe“ öffnet das Handbuch mit Inhaltsverzeichnis und allen Bildern', async ({ page }) => {
    await page.goto('/');
    await page.locator('#navbarMain a.nav-link', { hasText: /^Hilfe$/ }).click();
    await expect(page).toHaveURL(/\/hilfe\/$/);
    const toc = page.locator('.hlp-toc a');
    await expect(toc).toHaveCount(19);
    // jeder Eintrag des Inhaltsverzeichnisses hat ein Ziel
    for (const href of await toc.evaluateAll(as => as.map(a => (a as HTMLAnchorElement).getAttribute('href')))) {
      await expect(page.locator(href!), href!).toHaveCount(1);
    }
    // alle Screenshots geladen
    const imgs = page.locator('.hlp-fig img');
    await expect(imgs).toHaveCount(20);
    for (const img of await imgs.all()) {
      await img.scrollIntoViewIfNeeded();
      await expect.poll(() => img.evaluate((el: HTMLImageElement) => el.complete ? el.naturalWidth : 0)).toBeGreaterThan(0);
    }
  });

  test('TC-HELP-04 [🌐]: Abschnitt 1 empfiehlt mobiles Internet für die Halle (deutsch und englisch)', async ({ request }) => {
    for (const [url, head, router] of [['/hilfe/', 'Internet in der Halle', 'Mobiler Router (LTE/5G)'], ['/en/help/', 'Internet in the hall', 'Mobile router (LTE/5G)']]) {
      const html = await (await request.get(url)).text();
      expect(html, url).toContain(head);
      expect(html, url).toContain(router);
    }
  });

  test('TC-HELP-05 [🌐]: Abschnitt 18 „Sportarten“ mit Übersicht aller Sportarten und Schach-Details (deutsch und englisch)', async ({ request }) => {
    for (const [url, rows, texts] of [
      ['/hilfe/', ['Tischtennis', 'Badminton', 'Pickleball', 'Squash', 'Darts', 'Schach'], ['18. Sportarten', 'ClickTT (nur Tischtennis)', 'Halbpunkt-Freilos', 'Bh-1', '„TRF-Datei“', 'Berger-Tabellen']],
      ['/en/help/', ['Table tennis', 'Badminton', 'Pickleball', 'Squash', 'Darts', 'Chess'], ['18. Sports', 'ClickTT (table tennis only)', 'half-point bye', 'Bh-1', '“TRF File”', 'Berger tables']],
    ] as const) {
      const html = await (await request.get(url)).text();
      const table = html.match(/data-testid="hlp-sports-table">([\s\S]*?)<\/table>/)?.[1] ?? '';
      for (const r of rows) expect(table, `${url} ${r}`).toContain(`<td>${r}</td>`);
      for (const t of texts) expect(html, `${url} ${t}`).toContain(t);
      expect(html, url).toContain('id="sportarten"');
      expect(html, url).toContain('id="schach"');
    }
  });

  test('TC-HELP-02 [🌐]: /hilfe/ und /en/help/ indexierbar, per hreflang verknüpft und in der Sitemap', async ({ request }) => {
    for (const [url, title, other] of [['/hilfe/', 'Hilfe &amp; Benutzerhandbuch', '/en/help/'], ['/en/help/', 'Help &amp; User Guide', '/hilfe/']]) {
      const res = await request.get(url);
      expect(res.status(), url).toBe(200);
      const html = await res.text();
      expect(html, url).toContain(title);
      expect(html, url).not.toMatch(/<meta name=.robots. content=.[^']*noindex/);
      expect(html, url).toMatch(new RegExp(`rel="canonical" href="[^"]*${url}"`));
      expect(html, url).toMatch(new RegExp(`hreflang="[a-z-]+" href="[^"]*${other}"`));
    }
    const sitemap = await (await request.get('/wp-sitemap-tourneystatic-1.xml')).text();
    expect(sitemap).toMatch(/<loc>[^<]*\/hilfe\/<\/loc>/);
    expect(sitemap).toMatch(/<loc>[^<]*\/en\/help\/<\/loc>/);
  });

  test('TC-HELP-03 [🌐]: Englische Fassung mit englischen Screenshots', async ({ page }) => {
    await page.goto('/en/help/');
    await page.waitForLoadState('networkidle');   // Seite und Übersetzung werden nacheinander geladen (zweites Rendern)
    await expect(page.locator('.hlp-toc a')).toHaveCount(19);
    const imgs = page.locator('.hlp-fig img');
    await expect(imgs).toHaveCount(20);
    for (const img of await imgs.all()) {
      expect(await img.getAttribute('src')).toContain('/pages/help/');
      await img.scrollIntoViewIfNeeded();
      await expect.poll(() => img.evaluate((el: HTMLImageElement) => el.complete ? el.naturalWidth : 0)).toBeGreaterThan(0);
    }
  });
});
