<?php

/**
 * Eigene URLs für die statischen Seiten der Website-Variante (TOURNEY_FWS = true), z. B. /impressum/ oder /preise/,
 * englisch unter /en/imprint/ bzw. /en/pricing/ (Sprache siehe includes/fws/lang.php).
 *
 * Eine Rewrite-Regel bildet die Slugs auf die Query-Variable tourney_static ab, ohne WordPress-Seiten anzulegen.
 * Der Inhalt kommt aus pages/<datei>.html (kopiert aus site/content) und steht schon im Server-HTML (SEO);
 * der Client öffnet die Seite beim Start über data-page="static:<seite>" (MainView) und ersetzt den Inhalt.
 * Die Zuordnung Seitenname -> Slug im Client steht in pages.MainView.StaticSlugs.
 */

/**
 * Deutscher Slug => Datei in pages/ (ohne .html; englisch mit Suffix _en), Seitenname im Client (MainView-Parameter),
 * Titel und Beschreibung sowie englischer Slug (/en/<slug>/), Titel und Beschreibung.
 */
const TOURNEY_STATIC_PAGES = [
    'funktionen'  => ['file' => 'funktionen', 'page' => 'funktionen', 'title' => 'Funktionen & Features',
                      'desc' => 'Alle Funktionen von Joroli Turniere: K.o.-System, Gruppen, Jeder gegen Jeden und Schweizer System, Ergebniseingabe per QR-Code, Live-Anzeige und Urkunden.',
                      'en' => ['slug' => 'features', 'title' => 'Features & Functions',
                               'desc' => 'All features of Joroli Tournaments: knockout, groups, round robin and Swiss system, result entry via QR code, live display and certificates.']],
    'preise'      => ['file' => 'pricing', 'page' => 'pricing', 'title' => 'Support & Kosten',
                      'desc' => 'Kosten und Support von Joroli Turniere: lokal im Browser dauerhaft kostenlos, Cloud-Turniere mit Spieler-Self-Service und Live-Anzeige.',
                      'en' => ['slug' => 'pricing', 'title' => 'Support & Pricing',
                               'desc' => 'Pricing and support of Joroli Tournaments: free forever when used locally in the browser, cloud tournaments with player self-service and live display.']],
    'excel'       => ['file' => 'excel', 'page' => 'excel', 'title' => 'Excel-Downloads & Software',
                      'desc' => 'Excel-Vorlagen und Software-Downloads für die Turnierorganisation im Tischtennis.',
                      'en' => ['slug' => 'excel', 'title' => 'Excel Downloads & Software',
                               'desc' => 'Excel templates and software downloads for organizing table tennis tournaments.']],
    'plugin'      => ['file' => 'plugin', 'page' => 'plugin', 'title' => 'WordPress Plugin',
                      'desc' => 'Das WordPress-Plugin von Joroli Turniere: Turniere direkt in die eigene Vereinswebsite einbetten.',
                      'en' => ['slug' => 'plugin', 'title' => 'WordPress Plugin',
                               'desc' => 'The Joroli Tournaments WordPress plugin: embed tournaments directly into your club website.']],
    'historie'    => ['file' => 'history', 'page' => 'history', 'title' => 'Versionshistorie',
                      'desc' => 'Versionshistorie von Joroli Turniere: neue Funktionen und Verbesserungen aller Versionen.',
                      'en' => ['slug' => 'history', 'title' => 'Version History',
                               'desc' => 'Version history of Joroli Tournaments: new features and improvements in every release.']],
    'impressum'   => ['file' => 'impressum', 'page' => 'impressum', 'title' => 'Impressum',
                      'desc' => 'Impressum und Anbieterkennzeichnung von Joroli Turniere.',
                      'en' => ['slug' => 'imprint', 'title' => 'Imprint',
                               'desc' => 'Imprint and legal notice of Joroli Tournaments.']],
    'datenschutz' => ['file' => 'privacy', 'page' => 'privacy', 'title' => 'Datenschutzerklärung',
                      'desc' => 'Datenschutzerklärung von Joroli Turniere: welche Daten verarbeitet werden und welche Rechte Sie haben.',
                      'en' => ['slug' => 'privacy', 'title' => 'Privacy Policy',
                               'desc' => 'Privacy policy of Joroli Tournaments: which data is processed and what rights you have.']],
    'kontakt'     => ['file' => 'contact', 'page' => 'contact', 'title' => 'Kontakt',
                      'desc' => 'Kontakt zu Joroli Turniere: Fragen, Support und Feedback zur Turniersoftware.',
                      'en' => ['slug' => 'contact', 'title' => 'Contact',
                               'desc' => 'Contact Joroli Tournaments: questions, support and feedback on the tournament software.']],
    'hilfe'       => ['file' => 'hilfe', 'page' => 'hilfe', 'title' => 'Hilfe & Benutzerhandbuch',
                      'desc' => 'Benutzerhandbuch von Joroli Turniere: Turnier anlegen, Wettbewerbe, Auslosung, Ergebniseingabe, Urkunden, Online-Anmeldung und „Mein Turnier“ Schritt für Schritt.',
                      'en' => ['slug' => 'help', 'title' => 'Help & User Guide',
                               'desc' => 'Joroli Tournaments user guide: creating tournaments, competitions, draws, result entry, certificates, online registration and “My Tournament” step by step.']],
    'wertung'     => ['file' => 'wertung', 'page' => 'wertung', 'title' => 'Wertungssystem',
                      'desc' => 'Wertungssystem von Joroli Turniere: Satz- und Spielwertung im Tischtennis, Kurzschreibweise, Tabellen und Entscheidungskriterien, Schweizer System und Spielsysteme für Mannschaften.',
                      'en' => ['slug' => 'scoring', 'title' => 'Scoring System',
                               'desc' => 'Joroli Tournaments scoring system: set and match scoring in table tennis, short notation, tables and tie-breakers, Swiss system and team systems.']],
    'agb'         => ['file' => 'gtc', 'page' => 'gtc', 'title' => 'Allgemeine Geschäftsbedingungen',
                      'desc' => 'Allgemeine Geschäftsbedingungen (AGB) von Joroli Turniere.',
                      'en' => ['slug' => 'terms', 'title' => 'Terms and Conditions',
                               'desc' => 'Terms and conditions of Joroli Tournaments.']],
];

/**
 * Liefert die statische Seite der aktuellen Anfrage in der Sprache der URL.
 *
 * @return array|null Eintrag aus TOURNEY_STATIC_PAGES mit Titel/Beschreibung/Datei der Sprache, ergänzt um
 *                    'slug' (Slug der URL), 'de' (deutscher Slug) und 'lang', oder null.
 */
function tourney_static_current() {
    $slug = get_query_var('tourney_static');
    if (!$slug) {
        return null;
    }
    if (tourney_lang() === 'en') {
        foreach (TOURNEY_STATIC_PAGES as $de => $page) {
            if ($page['en']['slug'] === $slug) {
                return array_merge($page, $page['en'], ['de' => $de, 'lang' => 'en', 'file' => $page['file'] . '_en']);
            }
        }
        return null;
    }
    return isset(TOURNEY_STATIC_PAGES[$slug]) ? TOURNEY_STATIC_PAGES[$slug] + ['slug' => $slug, 'de' => $slug, 'lang' => 'de'] : null;
}

/**
 * URL einer statischen Seite in einer Sprache.
 *
 * @param string $de   Deutscher Slug (Schlüssel in TOURNEY_STATIC_PAGES).
 * @param string $lang 'de' oder 'en'.
 * @return string Absolute URL, z. B. https://…/impressum/ bzw. https://…/en/imprint/.
 */
/**
 * Prüft, ob die englische Fassung einer statischen Seite nicht indexiert werden soll (Kennzeichen "noindex",
 * z. B. solange sie nur ein Platzhalter ist): dann noindex, kein Eintrag in der Sitemap und keine hreflang-Verweise.
 *
 * @param string $de Deutscher Slug (Schlüssel in TOURNEY_STATIC_PAGES).
 * @return bool
 */
function tourney_static_en_noindex($de) {
    return !empty(TOURNEY_STATIC_PAGES[$de]['en']['noindex']);
}

/**
 * URL einer statischen Seite in einer Sprache.
 *
 * @param string $de   Deutscher Slug (Schlüssel in TOURNEY_STATIC_PAGES).
 * @param string $lang Sprache ("de" oder "en").
 * @return string Absolute URL.
 */
function tourney_static_url($de, $lang) {
    return $lang === 'en' ? home_url('/en/' . TOURNEY_STATIC_PAGES[$de]['en']['slug'] . '/') : home_url("/$de/");
}

/**
 * Registriert die Rewrite-Regel und schreibt die Regeln neu, wenn sich die Slug-Liste geändert hat
 * (gemerkt in Option tourney_static_rules; flush_rewrite_rules ist teuer und läuft daher nur einmal).
 *
 * @return void
 */
function tourney_static_rewrite() {
    $slugs   = implode('|', array_keys(TOURNEY_STATIC_PAGES));
    $enSlugs = implode('|', array_map(fn($page) => $page['en']['slug'], TOURNEY_STATIC_PAGES));
    add_rewrite_rule("^($slugs)/?$", 'index.php?tourney_static=$matches[1]', 'top');
    add_rewrite_rule("^en/($enSlugs)/?$", 'index.php?tourney_lang=en&tourney_static=$matches[1]', 'top');
    if (get_option('tourney_static_rules') !== "$slugs;$enSlugs") {
        flush_rewrite_rules(false);
        update_option('tourney_static_rules', "$slugs;$enSlugs");
    }
}

/**
 * Verhindert die 404-Behandlung für statische Seiten (kein WordPress-Beitrag passt zur Anfrage).
 *
 * @param bool $preempt Bisheriger Wert.
 * @return bool True für statische Seiten.
 */
function tourney_static_pre_404($preempt) {
    return tourney_static_current() ? true : $preempt;
}

/**
 * Erzeugt das HTML einer statischen Seite für #Main_ContentId, im Aufbau wie MainView/PageContent.scala.html.
 *
 * @param array $page Eintrag aus tourney_static_current().
 * @return string HTML oder leerer String, wenn die Datei fehlt.
 */
function tourney_static_html($page) {
    $file = TOURNEY_PLUGIN_PATH . 'pages/' . $page['file'] . '.html';
    if (!file_exists($file)) {
        return '';
    }
    return '<div class="container mt-4 mb-5"><div class="card shadow-lg border-0 overflow-hidden">'
         . '<div class="card-header bg-white border-0 pt-4 px-md-5"><h1 class="display-5 fw-bold text-primary mb-0">' . esc_html($page['title']) . '</h1></div>'
         . '<div class="card-body p-md-5 pt-3"><div class="wp-content-body lh-lg">' . file_get_contents($file) . '</div></div>'
         . '</div></div>';
}

/**
 * Seitentitel der statischen Seiten ("Impressum – Website").
 *
 * @param array $parts Titelbestandteile von WordPress.
 * @return array Angepasste Titelbestandteile.
 */
function tourney_static_title_parts($parts) {
    $page = tourney_static_current();
    return $page ? ['title' => $page['title'], 'site' => tourney_site_name()] : $parts;
}

/**
 * Registriert den Sitemap-Provider für die statischen Seiten (wp-sitemap-tourneystatic-1.xml).
 *
 * @return void
 */
function tourney_static_sitemap() {
    if (!class_exists('WP_Sitemaps_Provider')) {
        return;
    }
    /** Sitemap der statischen Seiten; lastmod ist das Änderungsdatum der Datei. */
    $provider = new class extends WP_Sitemaps_Provider {
        public function __construct() {
            $this->name        = 'tourneystatic';
            $this->object_type = 'tourneystatic';
        }
        public function get_url_list($page_num, $object_subtype = '') {
            $list = [];
            foreach (TOURNEY_STATIC_PAGES as $slug => $page) {
                foreach (['de' => '', 'en' => '_en'] as $lang => $suffix) {
                    if ($lang === 'en' && tourney_static_en_noindex($slug)) {
                        continue;
                    }
                    $file  = TOURNEY_PLUGIN_PATH . 'pages/' . $page['file'] . $suffix . '.html';
                    $entry = ['loc' => tourney_static_url($slug, $lang)];
                    if (file_exists($file)) {
                        $entry['lastmod'] = gmdate('c', filemtime($file));
                    }
                    $list[] = $entry;
                }
            }
            return $list;
        }
        public function get_max_num_pages($object_subtype = '') {
            return 1;
        }
    };
    wp_register_sitemap_provider('tourneystatic', $provider);
}

if (TOURNEY_FWS) {
    add_action('init', 'tourney_static_rewrite');
    add_filter('query_vars', fn($vars) => array_merge($vars, ['tourney_static']));
    add_filter('pre_handle_404', 'tourney_static_pre_404');
    add_filter('redirect_canonical', fn($redirect) => tourney_static_current() ? false : $redirect);
    add_filter('document_title_parts', 'tourney_static_title_parts', 20);
    add_action('init', 'tourney_static_sitemap');
}
