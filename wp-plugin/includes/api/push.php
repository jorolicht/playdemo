<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Push-Benachrichtigungen für Durchsagen (Web Push ohne Fremdbibliothek, includes/webpush.php).
 *
 * - Schlüsselpaar (VAPID) je Installation, beim ersten Gebrauch erzeugt und in der Option `tourney_vapid` gespeichert.
 * - Geräte melden sich je Turnier in „Mein Turnier“ an; gespeichert in der Tabelle `<prefix>tourney_push`
 *   (Push-Adresse des Browsers mit Schlüsseln, Turnier, Sprache, Zeitpunkt).
 * - Beim Senden einer Durchsage (includes/api/announcement.php) gehen Benachrichtigungen an alle Geräte des Turniers;
 *   abgelaufene Anmeldungen (404/410 des Push-Dienstes) werden gelöscht.
 * - Service Worker für Push: <home>/?tourney_push=sw (Inhalt aus includes/push-sw.js), Scope <home>/tourney-push/.
 *
 * REST (öffentlich, Turnier muss veröffentlicht sein):
 * - GET  /tourney/v1/push-key                                → {"publicKey": "..."}
 * - POST /tourney/v1/push-subscribe?postId=<id>    {subscription, lang}
 * - POST /tourney/v1/push-unsubscribe?postId=<id>  {endpoint}
 */

require_once TOURNEY_PLUGIN_PATH . 'includes/webpush.php';

/** Höchstzahl angemeldeter Geräte je Turnier (Schutz vor Missbrauch). */
const TOURNEY_PUSH_MAX_PER_TOURNEY = 5000;

/**
 * Name der Tabelle der Geräte-Anmeldungen.
 *
 * @return string Tabellenname mit Präfix.
 */
function tourney_push_table() {
    global $wpdb;
    return $wpdb->prefix . 'tourney_push';
}

/**
 * Legt die Tabelle an bzw. passt sie an (einmal je Schema-Version, Option tourney_push_db).
 *
 * @return void
 */
function tourney_push_install() {
    if (get_option('tourney_push_db') === '1') {
        return;
    }
    global $wpdb;
    require_once ABSPATH . 'wp-admin/includes/upgrade.php';
    $table = tourney_push_table();
    dbDelta("CREATE TABLE $table (
        id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
        post_id bigint(20) unsigned NOT NULL,
        ep_hash char(40) NOT NULL,
        endpoint varchar(1000) NOT NULL,
        p256dh varchar(255) NOT NULL,
        auth varchar(255) NOT NULL,
        lang varchar(5) NOT NULL DEFAULT 'de',
        created datetime NOT NULL,
        PRIMARY KEY  (id),
        UNIQUE KEY post_ep (post_id,ep_hash)
    ) {$wpdb->get_charset_collate()};");
    update_option('tourney_push_db', '1');
}
add_action('plugins_loaded', 'tourney_push_install');

/**
 * Schlüsselpaar (VAPID) der Installation; wird beim ersten Aufruf erzeugt.
 *
 * @return array{publicKey: string, privateKey: string}
 */
function tourney_push_vapid() {
    $keys = get_option('tourney_vapid');
    if (!is_array($keys) || empty($keys['publicKey']) || empty($keys['privateKey'])) {
        $keys = tourney_webpush_create_keys();
        update_option('tourney_vapid', $keys, false);
    }
    return $keys;
}

/**
 * Liefert den Service Worker für Push aus (?tourney_push=sw) und beendet die Anfrage.
 *
 * @return void
 */
function tourney_push_serve_sw() {
    // phpcs:ignore WordPress.Security.NonceVerification.Recommended -- Abruf des Service Workers durch den Browser, keine Aktion
    if (isset($_GET['tourney_push']) && sanitize_key(wp_unslash($_GET['tourney_push'])) === 'sw') {
        header('Content-Type: application/javascript; charset=utf-8');
        header('Cache-Control: no-cache');
        header('Service-Worker-Allowed: ' . wp_parse_url(home_url('/'), PHP_URL_PATH));
        // phpcs:ignore WordPress.WP.AlternativeFunctions.file_system_operations_readfile -- statische Datei aus dem Plugin-Verzeichnis (Service Worker)
        readfile(TOURNEY_PLUGIN_PATH . 'includes/push-sw.js');
        exit;
    }
}
add_action('init', 'tourney_push_serve_sw', 1);

add_action('rest_api_init', function () {
    register_rest_route('tourney/v1', '/push-key', [
        'methods'             => 'GET',
        'callback'            => fn() => ['publicKey' => tourney_push_vapid()['publicKey']],
        'permission_callback' => '__return_true' // öffentlich: öffentlicher VAPID-Schlüssel
    ]);
    register_rest_route('tourney/v1', '/push-subscribe', [
        'methods'             => 'POST',
        'callback'            => 'tourney_push_subscribe',
        'permission_callback' => '__return_true' // öffentlich: Push-Anmeldung, nur für veröffentlichte Turniere
    ]);
    register_rest_route('tourney/v1', '/push-unsubscribe', [
        'methods'             => 'POST',
        'callback'            => 'tourney_push_unsubscribe',
        'permission_callback' => '__return_true' // öffentlich: Push-Abmeldung über die Push-Adresse des Geräts
    ]);
});

/**
 * Ist die Push-Adresse eine Adresse eines bekannten Push-Dienstes der Browser-Hersteller?
 *
 * Nur HTTPS und nur diese Hosts (bzw. ihre Unterdomains), damit der Server beim Versand keine beliebigen Adressen
 * (z. B. im internen Netz) aufruft: Google (Chrome, Edge auf Android, Opera, Samsung), Mozilla (Firefox), Apple (Safari),
 * Microsoft (Edge). Erweiterbar mit dem Filter `tourney_push_hosts`.
 *
 * @param string $endpoint Push-Adresse des Browsers.
 * @return bool
 */
function tourney_push_endpoint_allowed($endpoint) {
    $parts = wp_parse_url((string) $endpoint);
    if (!is_array($parts) || ($parts['scheme'] ?? '') !== 'https' || empty($parts['host']) || isset($parts['port']) || isset($parts['user'])) {
        return false;
    }
    $host  = strtolower($parts['host']);
    $hosts = apply_filters('tourney_push_hosts', ['fcm.googleapis.com', 'push.services.mozilla.com', 'push.apple.com', 'notify.windows.com']);
    foreach ((array) $hosts as $allowed) {
        $allowed = strtolower((string) $allowed);
        if ($host === $allowed || substr($host, -strlen('.' . $allowed)) === '.' . $allowed) {
            return true;
        }
    }
    return false;
}

/**
 * Prüft, ob die Post-ID ein veröffentlichtes Turnier ist.
 *
 * @param int $post_id Post-ID.
 * @return bool
 */
function tourney_push_is_tourney($post_id) {
    $post = $post_id ? get_post($post_id) : null;
    return $post && tourney_has_tourney($post->ID) && $post->post_status === 'publish' && !post_password_required($post);
}

/**
 * POST push-subscribe: meldet ein Gerät für die Durchsagen eines Turniers an (erneute Anmeldung aktualisiert).
 *
 * @param WP_REST_Request $request Parameter postId; Body {"subscription": {"endpoint", "keys": {"p256dh", "auth"}}, "lang"}.
 * @return array|WP_REST_Response {"subscribed": true} oder Fehler.
 */
function tourney_push_subscribe(WP_REST_Request $request) {
    global $wpdb;
    $post_id  = Tourney_Api_Helper::getPostId($request);
    $body     = json_decode($request->get_body(), true);
    $sub      = is_array($body) && is_array($body['subscription'] ?? null) ? $body['subscription'] : [];
    $endpoint = strval($sub['endpoint'] ?? '');
    $p256dh   = strval($sub['keys']['p256dh'] ?? '');
    $auth     = strval($sub['keys']['auth'] ?? '');
    $lang     = ($body['lang'] ?? '') === 'en' ? 'en' : 'de';
    if (!tourney_push_is_tourney($post_id)) {
        return Tourney_Api_Helper::error("not_found", "Tourney not found", "", "tourney_push_subscribe", Tourney_Http_Status::NOT_FOUND);
    }
    if (!tourney_push_endpoint_allowed($endpoint) || strlen($endpoint) > 1000
        || !preg_match('/^[A-Za-z0-9_-]{20,200}={0,2}$/', $p256dh) || !preg_match('/^[A-Za-z0-9_-]{8,100}={0,2}$/', $auth)) {
        return Tourney_Api_Helper::error("invalid_param", "Invalid subscription", "", "tourney_push_subscribe", Tourney_Http_Status::BAD_REQUEST);
    }
    $table = tourney_push_table();
    // phpcs:disable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, PluginCheck.Security.DirectDB.UnescapedDBParameter -- eigene Tabelle des Plugins (Name aus $wpdb->prefix), Werte über prepare()
    $count = (int) $wpdb->get_var($wpdb->prepare("SELECT COUNT(*) FROM $table WHERE post_id = %d", $post_id));
    // phpcs:enable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, PluginCheck.Security.DirectDB.UnescapedDBParameter
    if ($count >= TOURNEY_PUSH_MAX_PER_TOURNEY) {
        return Tourney_Api_Helper::error("limit", "Too many subscriptions", "", "tourney_push_subscribe", 429);
    }
    // phpcs:disable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, PluginCheck.Security.DirectDB.UnescapedDBParameter -- eigene Tabelle des Plugins (Name aus $wpdb->prefix), Werte über prepare()
    $wpdb->replace($table, [
        'post_id' => $post_id, 'ep_hash' => sha1($endpoint), 'endpoint' => $endpoint,
        'p256dh' => $p256dh, 'auth' => $auth, 'lang' => $lang, 'created' => current_time('mysql'),
    ], ['%d', '%s', '%s', '%s', '%s', '%s', '%s']);
    // phpcs:enable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, PluginCheck.Security.DirectDB.UnescapedDBParameter
    return ["subscribed" => true];
}

/**
 * POST push-unsubscribe: meldet ein Gerät von den Durchsagen eines Turniers ab.
 *
 * @param WP_REST_Request $request Parameter postId; Body {"endpoint": "..."}.
 * @return array {"subscribed": false}
 */
function tourney_push_unsubscribe(WP_REST_Request $request) {
    global $wpdb;
    $post_id  = Tourney_Api_Helper::getPostId($request);
    $body     = json_decode($request->get_body(), true);
    $endpoint = strval(is_array($body) ? ($body['endpoint'] ?? '') : '');
    if ($post_id && $endpoint !== '') {
        // phpcs:ignore WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching -- eigene Tabelle des Plugins, Werte über Formatangaben
        $wpdb->delete(tourney_push_table(), ['post_id' => $post_id, 'ep_hash' => sha1($endpoint)], ['%d', '%s']);
    }
    return ["subscribed" => false];
}

/**
 * Löscht alle Geräte-Anmeldungen eines Turniers (z. B. beim Löschen des Turniers).
 *
 * @param int $post_id Post-ID.
 * @return void
 */
function tourney_push_delete_for_post($post_id) {
    global $wpdb;
    // phpcs:ignore WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching -- eigene Tabelle des Plugins, Werte über Formatangaben
    $wpdb->delete(tourney_push_table(), ['post_id' => intval($post_id)], ['%d']);
}
add_action('before_delete_post', 'tourney_push_delete_for_post');

/**
 * Schickt eine Durchsage als Push-Benachrichtigung an alle Geräte des Turniers.
 *
 * Fehler beim Versand brechen das Speichern der Durchsage nicht ab; abgelaufene Anmeldungen werden gelöscht.
 *
 * @param int   $post_id Post-ID des Turniers.
 * @param array $entry   Durchsage {"id", "text", "ts"}.
 * @return array{sent: int, removed: int} Anzahl erfolgreich zugestellter und gelöschter Anmeldungen.
 */
function tourney_push_announcement($post_id, array $entry) {
    global $wpdb;
    $table = tourney_push_table();
    // phpcs:disable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, PluginCheck.Security.DirectDB.UnescapedDBParameter -- eigene Tabelle des Plugins (Name aus $wpdb->prefix), Werte über prepare()
    $subs  = $wpdb->get_results($wpdb->prepare("SELECT id, endpoint, p256dh, auth, lang FROM $table WHERE post_id = %d", $post_id), ARRAY_A);
    // phpcs:enable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, PluginCheck.Security.DirectDB.UnescapedDBParameter
    // nur Adressen bekannter Push-Dienste (auch für Anmeldungen aus früheren Versionen)
    $subs = array_filter((array) $subs, fn($s) => tourney_push_endpoint_allowed($s['endpoint']));
    if (empty($subs)) {
        return ['sent' => 0, 'removed' => 0];
    }
    $keys = tourney_push_vapid();
    $sent = 0;
    $removed = 0;
    try {
        $payload = wp_json_encode([
            'title' => html_entity_decode(get_the_title($post_id), ENT_QUOTES, 'UTF-8'),
            'body'  => $entry['text'],
            'url'   => get_permalink($post_id) . '#mein-turnier',
            'tag'   => 'ann-' . $post_id,
            'postId'=> intval($post_id),
            'icon'  => plugins_url('img/pwa-192.png', TOURNEY_PLUGIN_PATH . 'tourney.php'),
        ], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
        $status = tourney_webpush_send(
            $subs,
            $payload,
            ['subject' => home_url('/'), 'publicKey' => $keys['publicKey'], 'privateKey' => $keys['privateKey']],
            ['ttl' => 3600, 'urgency' => 'high', 'topic' => substr(preg_replace('/[^A-Za-z0-9_-]/', '', 'ann' . $entry['id']), 0, 32), 'timeout' => 10]
        );
        foreach ($status as $i => $code) {
            if ($code >= 200 && $code < 300) {
                $sent++;
            } elseif ($code === 404 || $code === 410) {
                // abgelaufene Anmeldung (Push-Dienst kennt das Gerät nicht mehr)
                // phpcs:ignore WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching -- eigene Tabelle des Plugins, Werte über Formatangaben
                $wpdb->delete($table, ['post_id' => $post_id, 'ep_hash' => sha1($subs[$i]['endpoint'])], ['%d', '%s']);
                $removed++;
            }
        }
    } catch (\Throwable $e) {
        if (defined('WP_DEBUG') && WP_DEBUG) {
            error_log('tourney_push_announcement: ' . $e->getMessage()); // phpcs:ignore WordPress.PHP.DevelopmentFunctions.error_log_error_log -- nur mit WP_DEBUG
        }
    }
    return ['sent' => $sent, 'removed' => $removed];
}
