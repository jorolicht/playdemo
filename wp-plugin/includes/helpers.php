<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

if (!class_exists('Tourney_Api_Helper')) {
    class Tourney_Api_Helper {
        public static function error($msgCode, $in1 = "", $in2 = "", $callStack = "", $status = 400) {
            return new WP_REST_Response([
                "msgCode"   => $msgCode,
                "in1"       => (string)$in1,
                "in2"       => (string)$in2,
                "callStack" => (string)$callStack
            ], $status);
        }

        public static function getPostId(WP_REST_Request $request) {
            $post_id = intval($request->get_param('postId'));
            if (!$post_id) {
                $slug = $request->get_param('slug');
                if ($slug) {
                    if (strpos($slug, '/') !== false) {
                        $slug = basename(trim($slug, '/'));
                    }
                    // 1. Try matching by exact post_name (slug)
                    $posts = get_posts([
                        'name'           => $slug,
                        'post_type'      => ['tourney', 'page', 'post'],
                        'post_status'    => 'any',
                        'numberposts'    => 1,
                        'fields'         => 'ids'
                    ]);
                    if (!empty($posts)) {
                        $post_id = $posts[0];
                    } else {
                        // 2. Try matching by exact title
                        $posts = get_posts([
                            'title'          => $slug,
                            'post_type'      => ['tourney', 'page', 'post'],
                            'post_status'    => 'any',
                            'numberposts'    => 1,
                            'fields'         => 'ids'
                        ]);
                        if (!empty($posts)) {
                            $post_id = $posts[0];
                        } else {
                            // 3. Try matching by post_name containing the slug
                            global $wpdb;
                            $escaped_slug = '%' . $wpdb->esc_like($slug) . '%';
                            // phpcs:disable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching -- Fallback-Suche nach Teil des Slugs (LIKE auf post_name), dafür gibt es keine WordPress-Funktion
                            $post_id_val = $wpdb->get_var($wpdb->prepare(
                                "SELECT ID FROM $wpdb->posts WHERE post_type IN ('tourney', 'page', 'post') AND post_status != 'trash' AND post_name LIKE %s LIMIT 1",
                                $escaped_slug
                            ));
                            // phpcs:enable WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching
                            if ($post_id_val) {
                                $post_id = intval($post_id_val);
                            }
                        }
                    }
                }
            }
            return $post_id;
        }
    }
}

if (!class_exists('Tourney_Http_Status')) {
    class Tourney_Http_Status {
        public const OK = 200;
        public const CREATED = 201;
        public const BAD_REQUEST = 400;
        public const UNAUTHORIZED = 401;
        public const FORBIDDEN = 403;
        public const NOT_FOUND = 404;
        public const CONFLICT = 409;
        public const INTERNAL_SERVER_ERROR = 500;
    }
}
/**
 * Einheitliches Fehlerformat der Routen unter tourney/v1 (doc/API.md Abschnitt 14, Stufe 1).
 *
 * Jede Fehlerantwort (Status >= 400) enthält danach beide Formate:
 *  - msgCode, in1, in2, callStack (wie Tourney_Api_Helper::error; der Client übersetzt msgCode),
 *  - code, message, data.status (WordPress-Format, für Skripte und Fremdclients).
 * WordPress-Fehler (WP_Error, permission_callback, ungültige Nonce) erhalten msgCode = code und in1 = message, damit
 * ohne Meldungstext im Client weiterhin der Servertext erscheint. Erfolgsantworten bleiben unverändert.
 *
 * @param mixed            $result  Antwort; bei Batch-Anfragen kann WordPress hier auch ein WP_Error übergeben
 * @param WP_REST_Server   $server  REST-Server
 * @param WP_REST_Request  $request Anfrage
 * @return mixed Antwort (andere Typen als WP_REST_Response unverändert)
 */
function tourney_rest_unify_error($result, $server, $request) {
    if (!($result instanceof WP_REST_Response) || !($request instanceof WP_REST_Request)) {
        return $result;
    }
    if (strpos((string) $request->get_route(), '/tourney/v1/') !== 0) {
        return $result;
    }
    $status = (int) $result->get_status();
    $data   = $result->get_data();
    if ($status < 400 || !is_array($data)) {
        return $result;
    }
    if (isset($data['msgCode'])) {
        // Tourney_Api_Helper::error: WordPress-Felder ergänzen
        $data += [
            'code'    => (string) $data['msgCode'],
            'message' => (string) ($data['in1'] ?? ''),
            'data'    => ['status' => $status],
        ];
    } elseif (isset($data['code'])) {
        // WP_Error bzw. Fehler von WordPress selbst: Felder des Clients ergänzen
        $data += [
            'msgCode'   => (string) $data['code'],
            'in1'       => (string) ($data['message'] ?? ''),
            'in2'       => '',
            'callStack' => '',
        ];
    } else {
        return $result;
    }
    $result->set_data($data);
    return $result;
}
add_filter('rest_post_dispatch', 'tourney_rest_unify_error', 20, 3);

/**
 * Gespeicherter Name eines Meta-Werts des Plugins: Präfix tourney_ bzw. _tourney_ für versteckte Meta (mit "_").
 * Bereits präfixierte Namen bleiben unverändert. Beispiele: basic → tourney_basic, competition01 → tourney_competition01,
 * _competition01_ts → _tourney_competition01_ts.
 *
 * @param string $name Name ohne Präfix (wie in den Turnierdaten und der REST-Schnittstelle).
 * @return string Meta-Schlüssel in der Datenbank.
 */
function tourney_meta_key( $name ) {
    $name = (string) $name;
    if ( strpos( $name, 'tourney_' ) === 0 || strpos( $name, '_tourney_' ) === 0 ) {
        return $name;
    }
    return ( $name !== '' && $name[0] === '_' ) ? '_tourney_' . substr( $name, 1 ) : 'tourney_' . $name;
}

/**
 * Enthält der Post ein Turnier?
 *
 * Website: Beiträge vom Typ `tourney`. Embed-Plugin (ohne CPT `tourney`): Seiten bzw. Beiträge mit dem Shortcode, in
 * denen ein Turnier gespeichert ist (Meta `basic`); sie behalten ihren Typ und damit ihre Adresse.
 *
 * @param int $post_id Post-ID.
 * @return bool
 */
function tourney_has_tourney( $post_id ) {
    $post_id = intval( $post_id );
    if ( $post_id <= 0 ) {
        return false;
    }
    return TOURNEY_FWS ? get_post_type( $post_id ) === 'tourney' : metadata_exists( 'post', $post_id, 'tourney_basic' );
}

/**
 * Schlüssel für Cloudflare Turnstile.
 *
 * Reihenfolge: Einstellungsseite des Plugins (`tourney_turnstile_*`), Plugin „Simple Cloudflare Turnstile“
 * (`cfturnstile_*`), Umgebungsvariable (`TURNSTILE_SITEKEY`/`TURNSTILE_SECRET`). Der erste nicht leere Wert gilt.
 *
 * @param string $which 'key' (Site-Key, öffentlich) oder 'secret' (geheimer Schlüssel).
 * @return string Schlüssel oder leerer String, wenn Turnstile nicht eingerichtet ist.
 */
function tourney_turnstile( $which ) {
    $env = $which === 'secret' ? 'TURNSTILE_SECRET' : 'TURNSTILE_SITEKEY';
    foreach ( array( get_option( 'tourney_turnstile_' . $which ), get_option( 'cfturnstile_' . $which ), getenv( $env ) ) as $value ) {
        if ( is_string( $value ) && trim( $value ) !== '' ) {
            return trim( $value );
        }
    }
    return '';
}

/**
 * IP-Adresse des aufrufenden Clients (REMOTE_ADDR), bereinigt und auf ein gültiges IP-Format geprüft.
 *
 * Verwendet für Begrenzungen je IP (Passwort vergessen, Statistik) und für die Prüfung von Cloudflare Turnstile.
 *
 * @return string IPv4- bzw. IPv6-Adresse oder leerer String.
 */
function tourney_client_ip() {
    $ip = isset( $_SERVER['REMOTE_ADDR'] ) ? sanitize_text_field( wp_unslash( $_SERVER['REMOTE_ADDR'] ) ) : '';
    return filter_var( $ip, FILTER_VALIDATE_IP ) ? $ip : '';
}
