<?php

/**
 * Suchmaschinen-Optimierung der Website-Variante (TOURNEY_FWS = true).
 *
 * - Seitentitel, Meta-Description, Open Graph, Twitter Card und JSON-LD im <head>
 *   (die Seiten werden vom Scala.js-Client erzeugt, Crawler und Link-Vorschauen sehen nur das Server-HTML)
 * - noindex und Ausschluss aus der Sitemap für Seiten ohne Nutzen für Suchende
 * - keine Benutzer-Sitemap, keine Autorenarchive und keine öffentliche Benutzerliste (verraten Anmeldenamen)
 *
 * Im eingebetteten Betrieb (TOURNEY_FWS = false) bleibt die einbettende Website unberührt (kein Eingriff in
 * <head>, Sitemap, Autorenarchive oder REST-API).
 */

/** Seiten-Slugs, die nicht in Suchmaschinen erscheinen sollen (inkl. Unterseiten; 'registrierung' ist der Slug auf prod). */
const TOURNEY_SEO_NOINDEX_SLUGS = ['login', 'registration', 'registrierung', 'verification', 'template', 'statistik'];

/** Beschreibung der Startseite je Sprache (Meta-Description, Open Graph, JSON-LD). */
const TOURNEY_SEO_HOME_DESCRIPTION = [
    'de' => 'Tischtennis-, Badminton-, Pickleball-, Squash-, Darts- und Schachturniere einfach im Browser organisieren: K.o.-System, Gruppen und Schweizer System frei kombinierbar, lokal dauerhaft kostenlos, in der Cloud mit Spieler-Self-Service und Live-Anzeige.',
    'en' => 'Organize table tennis, badminton, pickleball, squash, darts and chess tournaments easily in your browser: knockout, groups and Swiss system freely combinable, free forever locally, in the cloud with player self-service and live display.',
];

/** Titel der Startseite je Sprache (wie mainView.heroTitle). */
const TOURNEY_SEO_HOME_TITLE = [
    'de' => 'Tischtennis-, Badminton-, Pickleball-, Squash-, Darts- und Schachturniere einfach im Browser organisieren',
    'en' => 'Organize table tennis, badminton, pickleball, squash, darts and chess tournaments easily in your browser',
];

/**
 * Liefert die IDs aller Seiten, die nicht indexiert werden sollen (TOURNEY_SEO_NOINDEX_SLUGS samt Unterseiten).
 *
 * @return int[] Seiten-IDs.
 */
function tourney_seo_noindex_ids() {
    static $ids = null;
    if ($ids !== null) {
        return $ids;
    }
    $ids = [];
    foreach (TOURNEY_SEO_NOINDEX_SLUGS as $slug) {
        $page = get_page_by_path($slug, OBJECT, 'page');
        if ($page) {
            $ids[] = $page->ID;
            foreach (get_pages(['child_of' => $page->ID, 'post_status' => 'publish,private']) as $child) {
                $ids[] = $child->ID;
            }
        }
    }
    return $ids = array_values(array_unique($ids));
}

/**
 * Liest die Grunddaten eines Turniers (Post-Typ tourney) für Titel und Beschreibung.
 *
 * @param int $post_id Turnier-Post-ID.
 * @return array{name:string,organizer:string,start:string,end:string,competitions:string[]} Grunddaten.
 */
function tourney_seo_tourney_data($post_id) {
    $toDate = function ($ymd) {
        $ymd = (string) $ymd;
        return strlen($ymd) === 8 ? substr($ymd, 6, 2) . '.' . substr($ymd, 4, 2) . '.' . substr($ymd, 0, 4) : '';
    };
    $competitions = [];
    for ($i = 1; $i <= 64; $i++) {
        $json = get_post_meta($post_id, tourney_meta_key(sprintf('competition%02d', $i)), true);
        if (!$json) {
            continue;
        }
        $comp = json_decode($json, true);
        if (is_array($comp) && !empty($comp['name']) && empty($comp['deleted'])) {
            $competitions[] = $comp['name'];
        }
    }
    return [
        'name'         => get_the_title($post_id),
        'organizer'    => (string) get_post_meta($post_id, 'tourney_organizer', true),
        'start'        => $toDate(get_post_meta($post_id, 'tourney_startDate', true)),
        'end'          => $toDate(get_post_meta($post_id, 'tourney_endDate', true)),
        'competitions' => $competitions,
    ];
}

/**
 * Seitentitel: Startseite mit Kurzbeschreibung, sonst WordPress-Standard ("Seite – Website").
 *
 * @param array $parts Titelbestandteile von WordPress.
 * @return array Angepasste Titelbestandteile.
 */
function tourney_seo_title_parts($parts) {
    if (is_front_page() || tourney_is_en_home()) {
        $parts = ['title' => TOURNEY_SEO_HOME_TITLE[tourney_lang()], 'site' => tourney_site_name()];
    }
    return $parts;
}

/**
 * Prüft, ob die aktuelle Seite nicht indexiert werden soll (Slug-Liste, Statistik-Shortcode oder englische
 * Fassung einer statischen Seite mit Kennzeichen noindex).
 *
 * @return bool True für noindex-Seiten.
 */
function tourney_seo_is_noindex() {
    $static = tourney_static_current();
    if ($static) {
        return $static['lang'] === 'en' && !empty($static['noindex']);
    }
    if (!is_singular()) {
        return false;
    }
    $post = get_queried_object();
    return in_array($post->ID, tourney_seo_noindex_ids(), true) || has_shortcode($post->post_content, 'tourney_stats')
        || (function_exists('tourney_is_demo') && tourney_is_demo($post->ID));   // Demo-Turnier (includes/fws/demo.php)
}

/**
 * Gibt Meta-Description, Open Graph, Twitter Card und JSON-LD für die aktuelle Seite aus.
 *
 * @return void
 */
function tourney_seo_head() {
    if (is_404() || tourney_seo_is_noindex()) {
        return;
    }
    $site  = tourney_site_name();
    $url   = is_singular() ? get_permalink() : home_url('/');
    $title = wp_get_document_title();
    $type  = 'website';
    $lang  = tourney_lang();
    $desc  = TOURNEY_SEO_HOME_DESCRIPTION[$lang];
    $jsonld = [];

    $static = tourney_static_current();
    if ($static) {
        // Statische Seite (includes/fws/static-pages.php): WordPress gibt dafür keine Canonical-URL aus
        $url  = tourney_static_url($static['de'], $static['lang']);
        $desc = $static['desc'];
        echo '<link rel="canonical" href="' . esc_url($url) . '" />' . "\n";
    } elseif (is_singular('tourney')) {
        $t     = tourney_seo_tourney_data(get_queried_object_id());
        $type  = 'article';
        $date  = $t['start'] && $t['end'] && $t['start'] !== $t['end'] ? $t['start'] . ' – ' . $t['end'] : $t['start'];
        $desc  = $t['name'] . ($date ? " am $date" : '') . ($t['organizer'] ? ', Veranstalter ' . $t['organizer'] : '') . '.';
        if ($t['competitions']) {
            $desc .= ' Wettbewerbe: ' . implode(', ', $t['competitions']) . '.';
        }
        $desc .= ' Auslosung und Ergebnisse live bei Joroli Turniere.';
    } elseif (is_front_page() || tourney_is_en_home()) {
        if (tourney_is_en_home()) {
            // Englische Startseite (includes/fws/lang.php): kein WordPress-Beitrag, daher eigene Canonical-URL
            $url = home_url('/en/');
            echo '<link rel="canonical" href="' . esc_url($url) . '" />' . "\n";
        }
        $sameAs = array_values(array_filter([getenv('SOCIAL_FACEBOOK_URL'), getenv('SOCIAL_X_URL'), getenv('SOCIAL_INSTAGRAM_URL')]));
        $jsonld[] = [
            '@context'            => 'https://schema.org',
            '@type'               => 'WebApplication',
            'name'                => tourney_site_name(),
            'url'                 => $url,
            'description'         => $desc,
            'applicationCategory' => 'SportsApplication',
            'operatingSystem'     => 'Web',
            'inLanguage'          => ['de', 'en'],
            'offers'              => ['@type' => 'Offer', 'price' => '0', 'priceCurrency' => 'EUR'],
        ];
        $jsonld[] = array_filter([
            '@context' => 'https://schema.org',
            '@type'    => 'Organization',
            'name'     => $site,
            'url'      => home_url('/'),
            'logo'     => plugins_url('img/logo.png', TOURNEY_PLUGIN_PATH . 'tourney.php'),
            'sameAs'   => $sameAs ?: null,
        ]);
    }
    $desc  = wp_strip_all_tags($desc);
    $desc  = mb_strlen($desc) > 160 ? mb_substr($desc, 0, 157) . '…' : $desc;
    $image = plugins_url('img/og-image.jpg', TOURNEY_PLUGIN_PATH . 'tourney.php');

    $meta = [
        ['name', 'description', $desc],
        ['property', 'og:type', $type],
        ['property', 'og:site_name', $site],
        ['property', 'og:locale', $lang === 'en' ? 'en_GB' : 'de_DE'],
        ['property', 'og:title', $title],
        ['property', 'og:description', $desc],
        ['property', 'og:url', $url],
        ['property', 'og:image', $image],
        ['property', 'og:image:width', '1200'],
        ['property', 'og:image:height', '630'],
        ['name', 'twitter:card', 'summary_large_image'],
        ['name', 'twitter:title', $title],
        ['name', 'twitter:description', $desc],
        ['name', 'twitter:image', $image],
    ];
    foreach ($meta as [$attr, $key, $value]) {
        echo '<meta ' . $attr . '="' . esc_attr($key) . '" content="' . esc_attr($value) . '" />' . "\n";
    }
    foreach ($jsonld as $data) {
        echo '<script type="application/ld+json">' . wp_json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES) . '</script>' . "\n";
    }
}

/**
 * Setzt noindex für Seiten ohne Nutzen für Suchende (Anmeldung, Registrierung, Vorlagen, Statistik).
 *
 * @param array $robots Robots-Direktiven von WordPress.
 * @return array Angepasste Direktiven.
 */
function tourney_seo_robots($robots) {
    if (tourney_seo_is_noindex()) {
        $robots['noindex'] = true;
        $robots['follow']  = true;
    }
    return $robots;
}

/**
 * Nimmt die noindex-Seiten aus der Sitemap.
 *
 * @param array  $args      WP_Query-Argumente der Sitemap.
 * @param string $post_type Post-Typ der Sitemap.
 * @return array Angepasste Argumente.
 */
function tourney_seo_sitemap_query($args, $post_type) {
    if ($post_type === 'page') {
        $args['post__not_in'] = array_merge($args['post__not_in'] ?? [], tourney_seo_noindex_ids());
    }
    if ($post_type === 'tourney') {
        $args['meta_query'] = array_merge($args['meta_query'] ?? [], [['key' => '_tourney_demo', 'compare' => 'NOT EXISTS']]);
    }
    return $args;
}

/**
 * Leitet Autorenarchive (auch ?author=N) auf die Startseite um, damit keine Anmeldenamen sichtbar werden.
 *
 * @return void
 */
function tourney_seo_redirect_author() {
    if (is_author()) {
        wp_safe_redirect(home_url('/'), 301);
        exit;
    }
}

/**
 * Entfernt die öffentliche Benutzerliste der REST-API (/wp/v2/users) für nicht angemeldete Besucher.
 *
 * @param array $endpoints Registrierte REST-Endpunkte.
 * @return array Endpunkte ohne Benutzer-Routen.
 */
function tourney_seo_rest_endpoints($endpoints) {
    if (!is_user_logged_in()) {
        unset($endpoints['/wp/v2/users'], $endpoints['/wp/v2/users/(?P<id>[\d]+)']);
    }
    return $endpoints;
}

if (TOURNEY_FWS) {
    add_filter('document_title_parts', 'tourney_seo_title_parts');
    add_action('wp_head', 'tourney_seo_head', 2);
    add_filter('wp_robots', 'tourney_seo_robots');
    add_filter('wp_sitemaps_posts_query_args', 'tourney_seo_sitemap_query', 10, 2);
    add_filter('wp_sitemaps_add_provider', fn($provider, $name) => $name === 'users' ? false : $provider, 10, 2);
    add_action('template_redirect', 'tourney_seo_redirect_author', 1); // vor redirect_canonical, das ?author=N sonst auf /author/<name>/ umleitet
    add_filter('rest_endpoints', 'tourney_seo_rest_endpoints');
}
