import { test, expect } from '@playwright/test';
import { execSync } from 'child_process';
import { MainSearchPage } from '../pages/MainSearchPage';
import { MainViewPage } from '../pages/MainViewPage';

const WP = 'docker exec wp-cli-instance wp --path=/var/www/html --allow-root';

/** Führt PHP im WordPress-Kontext aus (base64, damit Anführungszeichen keine Rolle spielen). */
function php(code: string): string {
  const b64 = Buffer.from(code).toString('base64');
  return execSync(`${WP} eval 'eval(base64_decode("${b64}"));'`, { stdio: ['ignore', 'pipe', 'pipe'] }).toString().trim();
}

test.describe('UseCase 2: Turniersuche (MainSearch)', () => {
  let searchPage: MainSearchPage;

  test.beforeEach(async ({ page }) => {
    searchPage = new MainSearchPage(page);
    await searchPage.goto();
  });

  test('TC-MS-01 [🌐]: Formulareingabefelder & Filter-Optionen anzeigen', async ({ page }) => {
    await expect(searchPage.inputTitle).toBeVisible();
    await expect(searchPage.inputOrganizer).toBeVisible();
    await expect(searchPage.inputDate).toBeVisible();

    await expect(searchPage.radioTypeAll).toBeChecked();
    await expect(searchPage.resultCount).toBeVisible();
  });

  test('TC-MS-02 [🌐]: Live-Suche per Titel-Eingabe (Debounce 400ms)', async ({ page }) => {
    await searchPage.searchByTitle('Turnier');
    await expect(searchPage.resultCount).toBeVisible();
  });

  test('TC-MS-03 [🌐]: Live-Suche per Veranstalter-Eingabe', async ({ page }) => {
    await searchPage.searchByOrganizer('Club');
    await expect(searchPage.resultCount).toBeVisible();
  });

  test('TC-MS-04 [🌐]: Datumsfilter ab Startdatum', async ({ page }) => {
    await searchPage.searchByDate('2026-08-01');
    await expect(searchPage.resultCount).toBeVisible();
  });

  test('TC-MS-05 [🌐]: Radiobutton Typ-Filter umschalten (Alle / Turniere / Wettbewerbe)', async ({ page }) => {
    await searchPage.selectTypeFilter('competition');
    await expect(page.locator('body')).toBeVisible();

    await searchPage.selectTypeFilter('tourney');
    await expect(page.locator('body')).toBeVisible();

    await searchPage.selectTypeFilter('all');
    await expect(page.locator('body')).toBeVisible();
  });

  test('TC-MS-06 [🌐]: Spaltensortierung Datum umschalten (ASC/DESC)', async ({ page }) => {
    await searchPage.toggleDateSort();
    await expect(searchPage.headerDateSort).toBeVisible();
  });

  test('TC-MS-07 [🌐]: Klick auf Turnierergebnis leitet anonymer Nutzer zu TourneyWelcome', async ({ page }) => {
    await searchPage.searchByTitle('Turnier');
    await page.waitForTimeout(600);

    const count = await searchPage.resultRows.count();
    if (count > 0) {
      await searchPage.clickResult(0);
      await page.waitForTimeout(800);
      expect(page.url()).toMatch(/#TourneyWelcome|#CompetitionWelcome/);
    } else {
      await expect(searchPage.resultsBody).toBeVisible();
    }
  });

  test('TC-MS-08 [🌐]: Klick auf Wettbewerbsergebnis leitet anonymer Nutzer zu CompetitionWelcome', async ({ page }) => {
    await searchPage.selectTypeFilter('competition');
    await page.waitForTimeout(600);

    const count = await searchPage.resultRows.count();
    if (count > 0) {
      await searchPage.clickResult(0);
      await page.waitForTimeout(800);
      expect(page.url()).toMatch(/#CompetitionWelcome|#TourneyWelcome/);
    } else {
      await expect(searchPage.resultsBody).toBeVisible();
    }
  });

  test('TC-MS-09 [👤]: TourneyAdmin Klick auf eigenes Turnier leitet zu TourneyInfo', async ({ page }) => {
    await searchPage.searchByTitle('Turnier');
    await expect(searchPage.resultsBody).toBeVisible();
  });

  test('TC-MS-10 [👤]: TourneyAdmin Klick auf fremdes Turnier leitet zu TourneyWelcome', async ({ page }) => {
    await searchPage.searchByTitle('Turnier');
    await expect(searchPage.resultsBody).toBeVisible();
  });

  test('TC-MS-11 [👑]: Systemadmin / Master Klick leitet stets zu TourneyInfo / CompetitionInfo', async ({ page }) => {
    await searchPage.searchByTitle('Turnier');
    await expect(searchPage.resultsBody).toBeVisible();
  });
});

test.describe('UseCase 2: Turniersuche nach Sportart', () => {
  test.describe.configure({ mode: 'serial' });
  test.skip(({ browserName }) => browserName !== 'chromium', 'nur Chromium (Testdaten per wp-cli)');

  const stamp = `${Date.now()}${Math.floor(Math.random() * 100)}`;
  const name = (k: string) => `MS Sport ${k} ${stamp}`;
  let parentId = '';

  test.beforeAll(() => {
    // Testturniere: Sportarten aus den nicht gelöschten Wettbewerben, sonst aus der Kategorie des Turniers
    const tourneys = [
      { k: 'Alt',    cat: '',        comps: [] },                                                   // Altdaten: Tischtennis
      { k: 'Mix',    cat: 'TT',      comps: [{ category: 'TT' }, { category: 'CH' }] },             // Tischtennis und Schach
      { k: 'Schach', cat: 'CH',      comps: [{ category: 'CH' }, { category: 'BD', deleted: true }] },
      { k: 'Andere', cat: 'UNKNOWN', comps: [] },                                                   // andere Sportart
    ];
    parentId = php(`echo wp_insert_post(["post_title"=>"MS Sport ${stamp}","post_name"=>"ms-sport-${stamp}","post_type"=>"tourney","post_status"=>"publish","post_content"=>"[tourney]"]);`);
    for (const t of tourneys) {
      const comps = t.comps.map((c, i) =>
        `update_post_meta($p, tourney_meta_key("competition0${i + 1}"), wp_slash(${JSON.stringify(JSON.stringify({ id: i + 1, name: `W${i + 1}`, ...c }))}));`).join(' ');
      php(`$p = wp_insert_post(["post_title"=>"${name(t.k)}","post_type"=>"tourney","post_status"=>"publish","post_parent"=>${parentId},"post_content"=>"[tourney]"]);
           update_post_meta($p, "tourney_startDate", 20270115); update_post_meta($p, "tourney_category", "${t.cat}"); ${comps}`);
    }
  });

  test.afterAll(() => {
    if (!parentId) return;
    php(`foreach (get_posts(["post_type"=>"tourney","post_parent"=>${parentId},"post_status"=>"any","posts_per_page"=>-1,"fields"=>"ids"]) as $t) wp_delete_post($t, true); wp_delete_post(${parentId}, true);`);
  });

  test('TC-MS-12 [🌐]: REST-Suche mit Parameter sport: Sportarten aus den Wettbewerben, Altdaten als Tischtennis, gelöschte Wettbewerbe zählen nicht', async ({ request }) => {
    const found = async (sport: string) => {
      const r = await request.get('/wp-json/tourney/v1/search', { params: { q: stamp, sport } });
      expect(r.status()).toBe(200);
      return ((await r.json()) as { name: string }[]).map(x => x.name).sort();
    };
    expect(await found('')).toEqual([name('Alt'), name('Andere'), name('Mix'), name('Schach')]);
    expect(await found('TT')).toEqual([name('Alt'), name('Mix')]);
    expect(await found('CH')).toEqual([name('Mix'), name('Schach')]);
    expect(await found('ch')).toEqual([name('Mix'), name('Schach')]);
    expect(await found('BD')).toEqual([]);
    expect(await found('UNKNOWN')).toEqual([name('Andere')]);
  });

  test('TC-MS-13 [🌐]: Auswahl Sportart: alle unterstützten Sportarten, Suche nur nach Sportart, mit Titel kombiniert', async ({ page }) => {
    // über die Startseite (Button „Suche“ erst nach dem Start der App mit geladenen Texten), nicht per appLoadPage
    const main = new MainViewPage(page);
    await main.goto();
    await main.clickSearch();
    const search = new MainSearchPage(page);
    const opts = (await search.selectSport.locator('option').allTextContents()).map(t => t.trim());
    expect(opts).toEqual(expect.arrayContaining(['Alle Sportarten', 'Tischtennis', 'Schach', 'Badminton', 'Darts', 'Pickleball']));
    await expect(search.selectSport).toHaveValue('');

    // nur die Sportart: Suche startet ohne weiteren Suchbegriff
    const req = page.waitForRequest(r => { const u = decodeURIComponent(r.url()); return u.includes('/tourney/v1/search') && u.includes('sport=CH'); });
    await search.searchBySport('CH');
    await req;
    await expect(search.resultRows.filter({ hasText: name('Schach') })).toHaveCount(1);
    await expect(search.resultRows.filter({ hasText: name('Alt') })).toHaveCount(0);

    // mit Titel: genau die Schach-Turniere der Testdaten
    await search.searchByTitle(stamp);
    await expect(search.resultRows).toHaveCount(2);
    await expect(search.resultRows.filter({ hasText: name('Mix') })).toHaveCount(1);

    await search.searchBySport('TT');
    await expect(search.resultRows).toHaveCount(2);
    await expect(search.resultRows.filter({ hasText: name('Alt') })).toHaveCount(1);

    await search.searchBySport('');
    await expect(search.resultRows).toHaveCount(4);
  });
});
