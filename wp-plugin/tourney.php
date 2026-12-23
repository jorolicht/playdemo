<?php
/**
 * Plugin Name: Joroli Tournament Organizer
 * Plugin URI: https://joroli.de/en/plugin/
 * Description: Tournament management for table tennis, badminton, pickleball, squash, darts and chess: tournaments, competitions, players and clubs.
 * Version: 1.5.59
 * Requires at least: 6.5
 * Requires PHP: 8.2
 * Author: Robert Lichtenegger
 * Author URI: https://joroli.de
 * License: GPLv2 or later
 * License URI: https://www.gnu.org/licenses/gpl-2.0.html
 * Text Domain: joroli-tournament-organizer
 */

if (!defined('ABSPATH')) {
    exit; // Sicherheitsprüfung
}

// SemVer MAJOR.MINOR.PATCH Versionskonstanten
define('TOURNEY_VERSION', '1.5.59');
define('TOURNEY_DB_VERSION', '1.3.0');

// Define Plugin-Path
define('TOURNEY_PLUGIN_PATH', plugin_dir_path(__FILE__));

// Plugin-Variante (includes/config.php wird beim Build erzeugt):
// TOURNEY_FWS = true  -> Full Web Site mit Plugin-Header/-Footer
// TOURNEY_FWS = false -> eingebettet in das Theme, ohne Plugin-Header/-Footer
if (file_exists(TOURNEY_PLUGIN_PATH . 'includes/config.php')) {
    require_once TOURNEY_PLUGIN_PATH . 'includes/config.php';
}
if (!defined('TOURNEY_FWS')) {
    define('TOURNEY_FWS', true);
}

/**
 * Lädt die mitgelieferten Übersetzungen (languages/joroli-tournament-organizer-<locale>.mo), nur auf der Website (TOURNEY_FWS).
 *
 * Quelltexte sind englisch; das Embed-Plugin bekommt Sprachpakete von translate.wordpress.org (WP_LANG_DIR).
 *
 * @return void
 */
function tourney_load_textdomain() {
    // phpcs:ignore PluginCheck.CodeAnalysis.DiscouragedFunctions.load_plugin_textdomainFound -- nur Website: mitgelieferte Übersetzungen (das Embed-Plugin bekommt sie von translate.wordpress.org)
    load_plugin_textdomain('joroli-tournament-organizer', false, dirname(plugin_basename(__FILE__)) . '/languages');
}
if ( TOURNEY_FWS ) {
    add_action('init', 'tourney_load_textdomain');
}

/**
 * Plugin activation hook.
 *
 * Initialisiert Schema- und Versions-Optionen bei der Aktivierung des Plugins.
 * Führt bei Bedarf Upgrades aus.
 *
 * @return void
 */
function tourney_activate() {
    $installed_db_ver = get_option('tourney_db_version');
    if ($installed_db_ver === false) {
        add_option('tourney_db_version', TOURNEY_DB_VERSION);
    } elseif (version_compare($installed_db_ver, TOURNEY_DB_VERSION, '<')) {
        tourney_upgrade_db($installed_db_ver, TOURNEY_DB_VERSION);
        update_option('tourney_db_version', TOURNEY_DB_VERSION);
    }
    update_option('tourney_version', TOURNEY_VERSION);
}
register_activation_hook(__FILE__, 'tourney_activate');

/**
 * Führt Versionsprüfungen und eventuelle DB-Migrationen beim Laden der Plugins durch.
 *
 * @return void
 */
function tourney_check_version() {
    $installed_db_ver = get_option('tourney_db_version');
    if ($installed_db_ver && version_compare($installed_db_ver, TOURNEY_DB_VERSION, '<')) {
        tourney_upgrade_db($installed_db_ver, TOURNEY_DB_VERSION);
        update_option('tourney_db_version', TOURNEY_DB_VERSION);
    } elseif ($installed_db_ver === false) {
        // Falls Option noch fehlt (z. B. Plugin wurde vor Hook-Implementierung aktiviert)
        update_option('tourney_db_version', TOURNEY_DB_VERSION);
    }
    if (get_option('tourney_version') !== TOURNEY_VERSION) {
        update_option('tourney_version', TOURNEY_VERSION);
    }
}
add_action('plugins_loaded', 'tourney_check_version');

/**
 * Führt schrittweise Upgrades / Migrationen der Datenbank durch.
 *
 * @param string $from_version Bisherige Version.
 * @param string $to_version   Neue Zielversion.
 * @return void
 */
function tourney_upgrade_db($from_version, $to_version) {
    if (version_compare($from_version, '1.3.0', '<')) {
        tourney_migrate_meta_prefix();
        tourney_migrate_unmatched_purchases_file();
    }
    if (defined('WP_DEBUG') && WP_DEBUG) {
        error_log(sprintf('Tourney DB upgraded from %s to %s', $from_version, $to_version)); // phpcs:ignore WordPress.PHP.DevelopmentFunctions.error_log_error_log -- nur mit WP_DEBUG
    }
}

/**
 * Migration 1.3.0: Meta-Namen bekommen das Präfix tourney_ (bzw. _tourney_ für versteckte Meta), siehe tourney_meta_key().
 *
 * - Post-Meta nur an Turnieren: Beiträge vom Typ `tourney` (Website) und Seiten mit Turnierdaten (Meta `basic`,
 *   Embed-Plugin); gleichnamige Meta anderer Plugins an anderen Beiträgen bleiben unberührt.
 * - Benutzer-Meta der Website (Veranstalter, Kontingent, Payhip) nur bei TOURNEY_FWS; die Meta mit dem früheren Präfix
 *   pd_ (Kurzname, Status, Passkeys …) überall.
 * Daten werden nur umbenannt, nicht gelöscht.
 *
 * @return void
 */
function tourney_migrate_meta_prefix() {
    global $wpdb;
    // phpcs:disable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching -- einmalige Umbenennung von Meta-Schlüsseln, dafür gibt es keine WordPress-Funktion
    $ids = array_unique(array_map('intval', array_merge(
        $wpdb->get_col("SELECT ID FROM {$wpdb->posts} WHERE post_type = 'tourney'"),
        $wpdb->get_col("SELECT DISTINCT post_id FROM {$wpdb->postmeta} WHERE meta_key = 'basic'")
    )));
    $names = '^(basic|basic_ts|clubs|clubs_ts|players|players_ts|announcements|aci|clicktt|organizer|category|startDate|endDate|ident|club_license_until|club_profile|competition[0-9]{2}|stage[0-9]{3})$';
    $hidden = '^_(counter_decremented|credit_expires|credit_owner|demo|demo_expires|demo_locked|demo_setup_until|has_results|competition[0-9]{2}_ts|stage[0-9]{3}_ts)$';
    foreach (array_chunk($ids, 500) as $chunk) {
        $placeholders = implode(',', array_fill(0, count($chunk), '%d'));
        // phpcs:disable WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.PreparedSQLPlaceholders.UnfinishedPrepare -- Platzhalter %d je ID, Werte über prepare()
        $wpdb->query($wpdb->prepare("UPDATE {$wpdb->postmeta} SET meta_key = CONCAT('tourney_', meta_key) WHERE post_id IN ($placeholders) AND meta_key REGEXP %s", array_merge($chunk, [$names])));
        $wpdb->query($wpdb->prepare("UPDATE {$wpdb->postmeta} SET meta_key = CONCAT('_tourney_', SUBSTRING(meta_key, 2)) WHERE post_id IN ($placeholders) AND meta_key REGEXP %s", array_merge($chunk, [$hidden])));
        // phpcs:enable WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.PreparedSQLPlaceholders.UnfinishedPrepare
    }
    $wpdb->query("UPDATE {$wpdb->usermeta} SET meta_key = CONCAT('tourney_', SUBSTRING(meta_key, 4)) WHERE meta_key LIKE 'pd\\_%'");
    if (TOURNEY_FWS) {
        $wpdb->query("UPDATE {$wpdb->usermeta} SET meta_key = CONCAT('tourney_', meta_key) WHERE meta_key IN ('organizer', 'user_profile', 'UserProfile', 'payhip_kauf_status', 'payhip_last_purchase_date')");
    }
    // phpcs:enable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching
    wp_cache_flush();
}

// Update-sichere mehrsprachige Dialoge für WP-Members.
add_filter( 'wpmem_default_msgs', 'tourney_multilingual_registration_msgs' );

function tourney_multilingual_registration_msgs( $msgs ) {
    // Sprache ermitteln (Polylang / WPML / WordPress Default)
    if ( function_exists('pll_current_language') ) {
        $lang = pll_current_language();
    } elseif ( defined('ICL_LANGUAGE_CODE') ) {
        $lang = ICL_LANGUAGE_CODE;
    } else {
        $lang = substr(get_locale(), 0, 2); // Nimmt z.B. "de" aus "de_DE"
    }

    // Sprachweichen
    switch ( $lang ) {
        case 'en':
            $msgs['register_success'] = 'Congratulations! Your registration was successful.<br /><br />You can now log in using your Passkey or the credentials sent to you.';
            $msgs['msg_username_exists'] = 'Sorry, that username is already taken.';
            break;

        case 'de':
        default:
            $msgs['register_success'] = 'Herzlichen Glückwunsch! Deine Registrierung war erfolgreich.<br /><br />Du kannst dich jetzt mit deinem Passkey oder deinen Zugangsdaten anmelden.';
            $msgs['msg_username_exists'] = 'Dieser Benutzername ist leider schon vergeben.';
            break;
    }

    return $msgs;
}


// Load required files
require_once TOURNEY_PLUGIN_PATH . 'includes/user.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/organizer.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/cpt.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/user.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/player.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/waitlist.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/announcement.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/push.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/club.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/tourney.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/competition.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/stage.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/changelog.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/logo.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/certbg.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/api/stats.php';
require_once TOURNEY_PLUGIN_PATH . 'includes/helpers.php';
if (!TOURNEY_FWS && is_admin()) {
    require_once TOURNEY_PLUGIN_PATH . 'includes/admin.php'; // Einstellungsseite (Turnstile)
}

// Nur Full Web Site (turnier-service.info): includes/fws/ fehlt im Embed-ZIP (APP_FWS=false, packageWpPlugin).
// Einstellungsseite, Statistik-Mail, SEO, statische Seiten, Sprachfassungen, Payhip-Webhook (Turnier-Kontingent),
// Anmeldung mit Google, Hallenplan, Demo-Turniere, Offline-App (PWA)
if (TOURNEY_FWS) {
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/settings.php';
    // Eigene Konten: Passkeys und Passwort-Reset (im Embed-Plugin meldet man sich über WordPress an)
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/webauthn.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/password.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/stats-mail.php';
    register_deactivation_hook(__FILE__, 'tourney_stats_mail_unschedule');
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/seo.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/home-static.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/static-pages.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/lang.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/payhip.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/google.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/hallplan.php';
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/demo.php';
    register_deactivation_hook(__FILE__, 'tourney_demo_unschedule');
    require_once TOURNEY_PLUGIN_PATH . 'includes/fws/pwa.php';
}


/**
 * Renders the shortcode for the "tourney" application/plugin.
 *
 * This function retrieves the necessary URLs and a nonce for secure communication
 * and then generates the HTML output for the application's front-end. It outputs
 * a container for the application and a script tag that initializes the main
 * JavaScript application with the required data.
 *
 * The shortcode `[tourney]` embeds the application; on the website (TOURNEY_FWS) `[tourney page="login"]`
 * (login, register, verify) opens a specific page directly. The embed plugin has no attributes. The start view is
 * derived from TOURNEY_FWS, the WordPress homepage and the user's edit rights.
 *
 * @param array $atts Shortcode attributes.
 * @return string The complete HTML output for the shortcode.
 */
function tourney_render($atts) {

    // Website: [tourney page="login|register|verify"] öffnet eine bestimmte Seite; das Embed-Plugin kennt keine
    // Attribute (Anmeldung über WordPress)
    $atts = TOURNEY_FWS ? shortcode_atts( array(
        'page' => '',      // optional page parameter for more specific views (login, register, verify)
    ), $atts ) : array( 'page' => '' );

    $dataUrl = plugins_url('data/', __FILE__);
    $imgUrl  = plugins_url('img/', __FILE__);
    $playUrl = get_option('tourney_server_url', get_option('tourney_url', ''));
    $pageId  = get_the_ID();
    $homeUrl = home_url();
    $nonce   = wp_create_nonce('wp_rest');

    $post = get_post($pageId);
    $slug = $post ? $post->post_name : '';

    // URL Parameter 
    // phpcs:disable WordPress.Security.NonceVerification.Recommended -- URL-Parameter nur für die Anzeige (Log-Stufe, Turnier), keine Aktion
    $logLevel  = isset($_GET['logLevel']) ? sanitize_key(wp_unslash($_GET['logLevel'])) : 'debug';
    $tourney   = (TOURNEY_FWS && isset($_GET['tourney'])) ? sanitize_title(wp_unslash($_GET['tourney'])) : '';
    // phpcs:enable WordPress.Security.NonceVerification.Recommended
    $isHome    = is_front_page() || (TOURNEY_FWS && tourney_is_en_home());

    // Statische Seite (/impressum/, /preise/ …, includes/fws/static-pages.php): Client öffnet sie über data-page
    $staticPage = TOURNEY_FWS ? tourney_static_current() : null;
    if ($staticPage) {
        $atts['page'] = 'static:' . $staticPage['page'];
        $pageId = 0;
        $post   = null;
        $slug   = '';
    } elseif (TOURNEY_FWS && tourney_is_app()) {
        // Offline-App /app/ (includes/fws/pwa.php): Client öffnet pages.AppView
        $atts['page'] = 'app';
        $isHome = false;
        $pageId = 0;
        $post   = null;
        $slug   = '';
    } elseif ($isHome && !is_front_page()) {
        // Englische Startseite /en/: wie die Startseite behandeln (Seitenzustand, Statistik)
        $pageId = (int) get_option('page_on_front');
        $post   = get_post($pageId);
        $slug   = $post ? $post->post_name : '';
    }
    // Sprache aus der URL für Startseite und statische Seiten (includes/fws/lang.php), sonst entscheidet der Client
    $pageLang = (TOURNEY_FWS && ($isHome || $staticPage)) ? tourney_lang() : '';

    // Check request URI path to see if a tournament permalink URL was called (e.g. /tourney/organizer/slug/)
    $uriPath  = trim((string) wp_parse_url(esc_url_raw(wp_unslash($_SERVER['REQUEST_URI'] ?? '')), PHP_URL_PATH), '/');
    $segments = array_values(array_filter(explode('/', $uriPath)));
    if (TOURNEY_FWS && count($segments) >= 2 && $segments[0] === 'tourney') {
        $tourney = end($segments);
    } elseif ($post && tourney_has_tourney($post->ID)) {
        $tourney = $slug;
    }

    // Schreibrecht auf die Seite, die das Turnier enthält (bei ?tourney=<slug> der Turnier-Post selbst)
    $editPostId = $pageId;
    if ($tourney !== '' && $tourney !== $slug) {
        $found = get_posts(array(
            'name'        => $tourney,
            'post_type'   => 'tourney',
            'post_status' => 'any',
            'numberposts' => 1,
            'fields'      => 'ids',
        ));
        $editPostId = !empty($found) ? $found[0] : 0;
    }
    // archivierte Turniere: für Turnierleiter nur noch lesbar (öffentliche Ansicht)
    $canEdit = tourney_user_can_edit_post($editPostId)
        && !(tourney_is_archived($editPostId) && !tourney_is_admin_or_editor());

    // Turnstile lädt der Client erst bei Bedarf (Registrierung, Captcha nach Fehlversuchen, öffentliche Anmeldung)
    $turnstile_key = tourney_turnstile('key');
    // Embed-Plugin: Link „Anmelden“ für nicht angemeldete Besucher (WordPress-Login mit Rücksprung auf die Seite)
    $loginUrl = (!TOURNEY_FWS && !is_user_logged_in()) ? wp_login_url((string) get_permalink()) : '';

    $output = '<div class="tourney-spa-root alignfull">';
    $output .= '<span id="Main_ParamId" 
        data-version="' . esc_attr(TOURNEY_VERSION) . '" 
        data-page="' . esc_attr($atts['page']) . '" 
        data-slug="' . esc_attr($slug) . '"
        data-posttype="' . esc_attr($post ? (tourney_has_tourney($post->ID) ? 'tourney' : $post->post_type) : '') . '"
        data-pageurl="' . esc_url(TOURNEY_FWS || !$post ? '' : (string) get_permalink($post)) . '"
        data-dataurl="' . esc_url($dataUrl) . '" 
        data-imgurl="' . esc_url($imgUrl) . '" 
        data-homeurl="' . esc_url($homeUrl) . '" 
        data-playurl="' . esc_url($playUrl) . '" 
        data-nonce="' . esc_attr($nonce) . '" 
        data-pageid="' . esc_attr($pageId) . '" 
        data-turnstilesitekey="' . esc_attr($turnstile_key) . '"
        data-socialfacebook="' . esc_url(getenv('SOCIAL_FACEBOOK_URL') ?: '') . '"
        data-socialx="' . esc_url(getenv('SOCIAL_X_URL') ?: '') . '"
        data-socialinstagram="' . esc_url(getenv('SOCIAL_INSTAGRAM_URL') ?: '') . '"
        data-fws="' . (TOURNEY_FWS ? '1' : '0') . '"
        data-googlelogin="' . (function_exists('tourney_google_enabled') && tourney_google_enabled() ? '1' : '0') . '"
        data-ishome="' . ($isHome ? '1' : '0') . '"
        data-lang="' . esc_attr($pageLang) . '"
        data-canedit="' . ($canEdit ? '1' : '0') . '"
        data-loginurl="' . esc_url($loginUrl) . '"
        data-legacyurl="' . esc_url(TOURNEY_FWS ? (getenv('TOURNEY_LEGACY_URL') ?: '') : '') . '"
        data-loglevel="' . esc_attr($logLevel) . '"
        data-tourney="' . esc_attr($tourney) . '"
    ></span>';   
   
    $output .= '<span id="Main_NavbarId"></span>';
    $output .= '<span id="Main_ContextHeaderId"></span>';
    // Website-Variante: Wrapper füllt den Rest des Fensters unter Navbar/Kontextleiste (.tourney-spa-root, siehe
    // tourney_render_direct_blank_page), nicht ein volles Fenster zusätzlich
    $wrapperClass = TOURNEY_FWS ? 'd-flex flex-column flex-grow-1' : 'd-flex flex-column';
    $output .= '<div id="Main_AppWrapper" class="' . esc_attr($wrapperClass) . '">';
    $output .= '   <div id="Main_ContentId" class="flex-grow-1">';
    // Startseite bzw. statische Seiten der Website-Variante: Inhalt schon im HTML (SEO), der Client ersetzt ihn beim Start
    if ($staticPage) {
        $homeHtml = tourney_static_html($staticPage);
    } else {
        $homeHtml = (TOURNEY_FWS && $isHome && $tourney === '' && empty($atts['page'])) ? tourney_home_static_html() : '';
    }
    $output .= $homeHtml !== '' ? $homeHtml : '      <div class="d-flex mt-5 justify-content-center"><span>' . esc_html__( 'Loading…', 'joroli-tournament-organizer' ) . '</span></div>';
    $output .= '   </div>';
    $output .= '   <span id="Main_FooterId"></span>';
    $output .= '</div>';
    $output .= '<span id="Footer_ConsoleClickId" data-command=""></span>';
    $output .= '<span id="Main_DynContentId"></span>';
    $output .= '</div>';

    return $output;
}
add_shortcode('tourney', 'tourney_render');

/**
 * Konfiguriert PHPMailer für MailCatcher im Docker-Netzwerk.
 * Nur in der Dev-Umgebung (TOURNEY_MAILCATCHER in wp-config.php, gesetzt über server/docker/dev/docker-compose.yml);
 * sonst bleibt der Mailversand (z. B. WP Mail SMTP) unverändert.
 *
 * @param PHPMailer $phpmailer Das PHPMailer-Instanz-Objekt.
 */
if (defined('TOURNEY_MAILCATCHER') && TOURNEY_MAILCATCHER) {
    add_action('phpmailer_init', function($phpmailer) {
        $phpmailer->isSMTP();
        $phpmailer->Host = 'mailcatcher'; // Hostname im Docker-Netzwerk
        $phpmailer->Port = 1025;
        $phpmailer->SMTPAuth = false;
        $phpmailer->SMTPSecure = '';
        $phpmailer->SMTPAutoTLS = false;
    }, 99999);
}

/**
 * Verhindert, dass WordPress den [tourney] Shortcode in <p>-Tags einschließt,
 * da dieser Block-Elemente (div) generiert, was zu invalidem HTML (stray </p>) führt.
 * Dieser Filter läuft bei Priorität 12 (nach do_shortcode), um die generierten Container sauber zu säubern.
 */
function tourney_unautop_shortcode($content) {
    if (false === strpos($content, 'tourney-spa-root')) {
        return $content;
    }
    // Entfernt umgebende <p>-Tags um die tourney-spa-root Division
    $content = preg_replace('/<p>\s*(<div class="tourney-spa-root".*?<\/div>)\s*<\/p>/is', '$1', $content);
    return $content;
}
add_filter('the_content', 'tourney_unautop_shortcode', 12);


/**
 * Nutzt die aktuelle Seite das leere Template der Website (TOURNEY_FWS, alle Frontend-Seiten außer der Statistik
 * mit [tourney_stats])?
 *
 * @return bool
 */
function tourney_uses_blank_template() {
    $post = is_singular() ? get_queried_object() : null;
    return TOURNEY_FWS && ! ( $post instanceof WP_Post && has_shortcode( $post->post_content, 'tourney_stats' ) );
}

/**
 * 2. Das leere Template erzwingen, bei Full Web Site (TOURNEY_FWS = true) für alle Frontend-Seiten:
 *    es erscheinen keine WordPress-Header/-Footer, nur die vom Scala.js-Client erzeugten.
 *    Eingebettet (TOURNEY_FWS = false) bleiben Theme-Header und -Footer erhalten.
 *    Ausnahme: Seiten mit dem Shortcode [tourney_stats] (Statistik) nutzen das Theme-Template.
 *
 * @param string $template Pfad des von WordPress gewählten Templates.
 * @return string Unverändertes Template im eingebetteten Betrieb bzw. auf der Statistik-Seite.
 */
function tourney_force_blank_template( $template ) {
    if ( tourney_uses_blank_template() ) {
        tourney_render_direct_blank_page();
        exit;
    }
    return $template;
}
add_filter( 'template_include', 'tourney_force_blank_template', 999 );

/**
 * Blendet bei Full Web Site (TOURNEY_FWS = true) die WordPress-Admin-Leiste im Frontend aus,
 * außer für WordPress-Administratoren.
 *
 * @param bool $show Ob WordPress die Admin-Leiste anzeigen würde.
 * @return bool True, wenn die Admin-Leiste angezeigt werden soll.
 */
function tourney_admin_bar_only_for_admins( $show ) {
    if ( TOURNEY_FWS && ! in_array( 'administrator', (array) wp_get_current_user()->roles, true ) ) {
        return false;
    }
    return $show;
}
add_filter( 'show_admin_bar', 'tourney_admin_bar_only_for_admins' );

/**
 * Website (TOURNEY_FWS): wp-admin nur für Administrator und Redakteur; alle anderen (z. B. TourneyAdmin) werden auf die
 * Startseite umgeleitet. admin-ajax.php und admin-post.php bleiben erreichbar.
 *
 * Grund: TourneyAdmin hat edit_posts und upload_files (für die App); ohne Sperre könnte jedes Konto über wp-admin
 * Beiträge entwerfen und Dateien in die Mediathek laden.
 *
 * @return void
 */
function tourney_block_wp_admin() {
    if ( ! TOURNEY_FWS || wp_doing_ajax() || ! is_user_logged_in() || tourney_is_admin_or_editor() ) {
        return;
    }
    if ( basename( sanitize_text_field( wp_unslash( $_SERVER['SCRIPT_NAME'] ?? '' ) ) ) === 'admin-post.php' ) {
        return;
    }
    wp_safe_redirect( home_url( '/' ) );
    exit;
}
add_action( 'admin_init', 'tourney_block_wp_admin' );

/**
 * Website (TOURNEY_FWS): schreibende Aufrufe der WordPress-Standard-API (/wp/v2/…, z. B. posts, media, users) nur für
 * Administrator und Redakteur. Die App liest /wp/v2 nur (GET) und schreibt über tourney/v1 mit eigener Rechteprüfung.
 *
 * @param mixed           $result  Bisheriges Ergebnis (null = weiter).
 * @param WP_REST_Server  $server  REST-Server.
 * @param WP_REST_Request $request Anfrage.
 * @return mixed WP_Error bei gesperrtem Aufruf, sonst $result.
 */
function tourney_block_wp_v2_writes( $result, $server, $request ) {
    if ( ! TOURNEY_FWS || $result !== null || in_array( $request->get_method(), array( 'GET', 'HEAD', 'OPTIONS' ), true ) ) {
        return $result;
    }
    if ( str_starts_with( $request->get_route(), '/wp/v2/' ) && ! tourney_is_admin_or_editor() ) {
        return new WP_Error( 'rest_forbidden', 'Keine Berechtigung.', array( 'status' => 403 ) );
    }
    return $result;
}
add_filter( 'rest_pre_dispatch', 'tourney_block_wp_v2_writes', 10, 3 );

/**
 * Website (TOURNEY_FWS): XML-RPC abschalten. Die App nutzt es nicht; xmlrpc.php wird aber für Passwort-Raten
 * (system.multicall) und Pingback-Missbrauch angegriffen. Aufrufe von xmlrpc.php enden mit 403, Pingback-Header und
 * RSD-Link entfallen. Das Embed-Plugin auf fremden Websites lässt XML-RPC unverändert (z. B. Jetpack, WordPress-App).
 *
 * @return void
 */
function tourney_disable_xmlrpc() {
    if ( ! TOURNEY_FWS ) {
        return;
    }
    add_filter( 'xmlrpc_enabled', '__return_false' );
    add_filter( 'xmlrpc_methods', '__return_empty_array' );
    add_filter( 'wp_headers', function ( $headers ) {
        unset( $headers['X-Pingback'] );
        return $headers;
    } );
    remove_action( 'wp_head', 'rsd_link' );
    if ( defined( 'XMLRPC_REQUEST' ) && XMLRPC_REQUEST ) {
        status_header( 403 );
        header( 'Content-Type: text/plain; charset=utf-8' );
        esc_html_e( 'XML-RPC is disabled.', 'joroli-tournament-organizer' );
        exit;
    }
}
add_action( 'plugins_loaded', 'tourney_disable_xmlrpc' );

/**
 * 3. Das nackte HTML-Gerüst inklusive App-Root ausgeben
 */
function tourney_render_direct_blank_page() {
    ?>
    <!DOCTYPE html>
    <html <?php language_attributes(); ?>>
    <head>
        <meta charset="<?php bloginfo( 'charset' ); ?>">
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <?php 
        // Lädt Header-Metas und CSS-Dateien
        wp_head(); 
        ?>
    </head>
    <body <?php body_class(); ?>>
        <?php 
        // phpcs:ignore WordPress.Security.EscapeOutput.OutputNotEscaped -- tourney_render() escaped alle dynamischen Werte selbst (esc_attr/esc_url), sonst nur Konstanten bzw. statisches HTML aus dem Plugin
        echo tourney_render( tourney_shortcode_atts_of_current_post() );
        wp_footer(); 
        ?>
    </body>
    </html>
    <?php
}


/**
 * Liest die Attribute des ersten [tourney]-Shortcodes im aktuell angezeigten Post
 * (z. B. page="login"), damit sie auch auf der leeren Seite gelten.
 *
 * @return array Shortcode-Attribute oder leeres Array, wenn kein Shortcode vorhanden ist.
 */
function tourney_shortcode_atts_of_current_post() {
    $post = is_singular() ? get_queried_object() : null;
    if ( $post instanceof WP_Post && preg_match( '/' . get_shortcode_regex( array( 'tourney' ) ) . '/', $post->post_content, $m ) ) {
        $atts = shortcode_parse_atts( $m[3] );
        return is_array( $atts ) ? $atts : array();
    }
    return array();
}


/**
 * Enqueues scripts and styles for the plugin's front-end.
 *
 * This function is hooked to the 'wp_enqueue_scripts' action. It registers
 * and enqueues several external and local assets to ensure the plugin's
 * functionality and styling are available on the front-end.
 *
 * It includes:
 * - Bootstrap 5 CSS and JavaScript from a CDN.
 * - Bootstrap Icons CSS from a CDN.
 * - A custom CSS file located in the plugin's 'css' directory.
 * - A custom JavaScript file located in the plugin's 'js' directory.
 *
 * Note: The scripts are configured to be loaded in the document head (the 'false'
 * parameter), not the footer.
 *
 * @return void
 */
function tourney_enqueue_scripts_styles() {
    // Embed-Plugin: nur auf Seiten mit dem Shortcode [tourney], damit alle anderen Seiten des Themes unverändert bleiben
    if ( ! TOURNEY_FWS ) {
        $post = is_singular() ? get_queried_object() : null;
        if ( ! ( $post instanceof WP_Post && has_shortcode( $post->post_content, 'tourney' ) ) ) {
            return;
        }
    }

    // Basis-Stylesheet der Website (Seiteninhalt ausblenden, Theme-Header/-Seitenleiste); nicht im Embed-Plugin
    if ( TOURNEY_FWS ) {
        $style_css_path = TOURNEY_PLUGIN_PATH . 'css/style.css';
        $style_ver      = file_exists($style_css_path) ? filemtime($style_css_path) : TOURNEY_VERSION;
        wp_enqueue_style(
            'tourney-base',
            plugin_dir_url( __FILE__ ) . 'css/style.css',
            array(),
            $style_ver
        );
    }

    // Bibliotheken lokal aus dem Plugin (lib/), keine Verbindung zu einem CDN beim Seitenaufruf
    $lib = plugin_dir_url( __FILE__ ) . 'lib/';
    // Embed-Plugin: Bootstrap und main.css auf die App beschränkt (css/*.scoped.css, erzeugt von build.sbt scopeCss),
    // damit Bootstrap Reboot nicht Schrift und Links von Theme-Header und -Footer ändert
    $scoped = ! TOURNEY_FWS && file_exists( TOURNEY_PLUGIN_PATH . 'css/bootstrap.scoped.css' );
    if ( $scoped ) {
        wp_enqueue_style( 'tourney-bootstrap', plugin_dir_url( __FILE__ ) . 'css/bootstrap.scoped.css', array(), '5.3.9-' . filemtime( TOURNEY_PLUGIN_PATH . 'css/bootstrap.scoped.css' ) );
    } else {
        wp_enqueue_style( 'tourney-bootstrap', $lib . 'bootstrap/bootstrap.min.css', array(), '5.3.9' );
    }
    wp_enqueue_style( 'tourney-bootstrap-icons', $lib . 'bootstrap-icons/bootstrap-icons.min.css', array(), '1.11.3' );
    wp_enqueue_script( 'tourney-bootstrap', $lib . 'bootstrap/bootstrap.bundle.min.js', array(), '5.3.9', false );
    // Payhip: kein Script (es lädt auf jeder Seite ein iframe mit Cookies); die Kaufbuttons sind einfache Links

    // Tourney-Haupt-Stylesheet mit Cache-Busting
    $main_file     = $scoped ? 'css/main.scoped.css' : 'css/main.css';
    $main_css_path = TOURNEY_PLUGIN_PATH . $main_file;
    $main_ver      = file_exists($main_css_path) ? filemtime($main_css_path) : TOURNEY_VERSION;
    wp_enqueue_style( 'tourney_style', plugin_dir_url(__FILE__) . $main_file, array(), $main_ver);

    // Leeres Template der Website: App füllt das Fenster (Inline-CSS zum Stylesheet der App)
    if ( tourney_uses_blank_template() ) {
        wp_add_inline_style( 'tourney_style', '    /* Nur das Fenster scrollt: overflow-x nur auf html (auf body würde body zum eigenen Scrollbereich und mit
       der Admin-Leiste entstünden zwei senkrechte Scrollbalken), keine feste Höhe für html/body */
    html {
        margin: 0;
        padding: 0;
        overflow-x: hidden;
    }
    body {
        margin: 0;
        padding: 0;
    }
    /* App (Navbar, Kontextleiste, Inhalt, Footer) füllt genau das Fenster abzüglich der WordPress-Admin-Leiste;
       der Inhalt nimmt den Rest, der Footer steht bei kurzen Seiten am unteren Fensterrand */
    .tourney-spa-root {
        display: flex;
        flex-direction: column;
        min-height: calc(100vh - var(--wp-admin--admin-bar--height, 0px));
    }' );
    }

    // Scala.js-Client (ES-Modul) und Startmodul, das ihn mit den data-Attributen von #Main_ParamId startet; nur wo
    // [tourney] ausgegeben wird (Website: leeres Template, Embed-Plugin: Seite mit dem Shortcode, siehe oben)
    if ( TOURNEY_FWS && ! tourney_uses_blank_template() ) {
        return;
    }
    $js_path = TOURNEY_PLUGIN_PATH . 'js/main.js';
    wp_register_script_module( 'tourney-main', plugins_url( 'js/main.js', __FILE__ ), array(), file_exists( $js_path ) ? (string) filemtime( $js_path ) : TOURNEY_VERSION );
    wp_enqueue_script_module( 'tourney-start', plugins_url( 'includes/start.js', __FILE__ ), array( 'tourney-main' ), TOURNEY_VERSION );
}
add_action('wp_enqueue_scripts', 'tourney_enqueue_scripts_styles');


/**
 * Allows the uploading of JSON files in WordPress.
 *
 * This function adds the 'application/json' MIME type to the list of allowed
 * file types for uploads. By default, WordPress does not permit the upload
 * of .json files for security reasons. This filter is necessary for plugins or themes
 * that need to handle JSON data via the media uploader.
 *
 * @param array $mimes An associative array of allowed MIME types and their extensions.
 * @return array The updated associative array of allowed MIME types.
 */
function tourney_allow_json_mime_type( $mimes ) {
    $mimes['json'] = 'application/json';
    return $mimes;
}
// Nur Full Web Site; das Embed-Plugin lädt nur Bilder hoch (Logo) und erweitert die Upload-Typen fremder Websites nicht
if ( TOURNEY_FWS ) {
    add_filter( 'upload_mimes', 'tourney_allow_json_mime_type' );
}

/**
 * Enable 'lang' parameter for Polylang in WP REST API (Free version workaround).
 * Allows fetching pages/posts by specific language using ?lang=XX.
 */
function tourney_polylang_rest_query_filter($args, $request) {
    $lang = $request->get_param('lang');
    if (!empty($lang)) {
        $args['lang'] = $lang;
    }
    return $args;
}
add_filter('rest_post_query', 'tourney_polylang_rest_query_filter', 10, 2);
add_filter('rest_page_query', 'tourney_polylang_rest_query_filter', 10, 2);
add_filter('rest_tourney_query', 'tourney_polylang_rest_query_filter', 10, 2);




