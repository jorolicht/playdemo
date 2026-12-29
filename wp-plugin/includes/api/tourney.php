<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Registriert die REST-API-Endpunkte für die Turnier-Verwaltung.
 */
add_action('rest_api_init', function () {

    // GET /tourney/v1/read - Gibt die Turnierdaten zurück
    register_rest_route('tourney/v1', '/read', [
        'methods' => 'GET',
        'callback' => 'tourney_get_read',
        'permission_callback' => 'tourney_api_can_read_request_post'
    ]);

    // POST /tourney/v1/tourney-sync - Synchronisiert die Turnierdaten
    register_rest_route('tourney/v1', '/tourney-sync', [
        'methods' => 'POST',
        'callback' => 'tourney_sync_tourney',
        'permission_callback' => 'tourney_api_can_edit_request_post'
    ]);

    // GET /tourney/v1/organizers - Gibt alle Parent-Posts (Organisatoren) zurück
    register_rest_route('tourney/v1', '/organizers', [
        'methods' => 'GET',
        'callback' => 'tourney_get_organizers',
        'permission_callback' => '__return_true' // öffentlich: Liste der Veranstalter (nur veröffentlichte Turniere)
    ]);

    // GET /tourney/v1/search - Sucht nach Turnieren
    register_rest_route('tourney/v1', '/search', [
        'methods' => 'GET',
        'callback' => 'tourney_api_search',
        'permission_callback' => '__return_true' // öffentlich: Turniersuche (nur veröffentlichte, private nur für Berechtigte)
    ]);

    // POST /tourney/v1/create
    register_rest_route('tourney/v1', '/create', [
        'methods'  => 'POST',
        'callback' => 'tourney_api_create',
        'permission_callback' => function () { return current_user_can('edit_posts'); }
    ]);

    // GET /tourney/v1/meta-data
    register_rest_route('tourney/v1', '/meta-data', [
        'methods' => 'GET',
        'callback' => 'tourney_get_meta_data',
        'permission_callback' => 'tourney_api_can_read_request_post'
    ]);

    // POST /tourney/v1/meta-data
    register_rest_route('tourney/v1', '/meta-data', [
        'methods' => 'POST',
        'callback' => 'tourney_update_meta_data',
        'permission_callback' => function (WP_REST_Request $request) {
            return tourney_user_can_edit_post(Tourney_Api_Helper::getPostId($request));
        }
    ]);

    // DELETE /tourney/v1/delete
    register_rest_route('tourney/v1', '/delete', [
        'methods' => 'DELETE',
        'callback' => 'tourney_api_delete',
        'permission_callback' => function (WP_REST_Request $request) {
            return tourney_user_can_edit_post(Tourney_Api_Helper::getPostId($request));
        }
    ]);

    // POST /tourney/v1/convert-to-page (nur Website, das Embed-Plugin hat kein CPT 'tourney')
    if (TOURNEY_FWS) register_rest_route('tourney/v1', '/convert-to-page', [
        'methods' => 'POST',
        'callback' => 'tourney_api_convert_to_page',
        'permission_callback' => function (WP_REST_Request $request) {
            return tourney_user_can_edit_post(Tourney_Api_Helper::getPostId($request));
        }
    ]);

    // GET /tourney/v1/read-aci
    register_rest_route('tourney/v1', '/read-aci', [
        'methods' => 'GET',
        'callback' => 'tourney_read_aci',
        'permission_callback' => 'tourney_api_can_read_request_post'
    ]);

    // POST /tourney/v1/save-aci
    register_rest_route('tourney/v1', '/save-aci', [
        'methods' => 'POST',
        'callback' => 'tourney_save_aci',
        'permission_callback' => 'tourney_api_can_edit_request_post'
    ]);

});

/**
 * Wandelt ein Turnier (CPT 'tourney') in eine normale Seite ('page') um.
 */
function tourney_api_convert_to_page(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    $post = get_post($post_id);
    if (!$post || $post->post_type !== 'tourney') {
        return Tourney_Api_Helper::error("invalid_type", __( 'Post does not exist or is not a tournament', 'joroli-tournament-organizer' ), "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    // Post in eine Seite umwandeln und aus der Turnier-Hierarchie lösen
    $result = wp_update_post([
        'ID'          => $post_id,
        'post_type'   => 'page',
        'post_parent' => 0
    ]);

    if (is_wp_error($result)) {
        return Tourney_Api_Helper::error("update_failed", $result->get_error_message(), "", "", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }

    return [
        'success'  => true,
        'new_type' => 'page',
        'post_id'  => $post_id
    ];
}

/**
 * Entfernt alle Turnier-Metadaten (inkl. Vereine, Spieler, Wettbewerbe und Runden) von einem Post.
 *
 * @param int $post_id Die WordPress Post-ID.
 * @return void
 */
function tourney_clear_post_meta($post_id) {
    $keys = ['basic', 'basic_ts', 'startDate', 'endDate', 'ident', 'category', 'organizer', 'clicktt', 'aci', 'clubs', 'clubs_ts', 'players', 'players_ts'];
    foreach ($keys as $k) {
        delete_post_meta($post_id, tourney_meta_key($k));
    }
    for ($i = 1; $i <= 64; $i++) {
        $ck = sprintf('competition%02d', $i);
        delete_post_meta($post_id, tourney_meta_key($ck));
        delete_post_meta($post_id, tourney_meta_key("_{$ck}_ts"));
    }
    for ($i = 1; $i <= 128; $i++) {
        $sk = sprintf('stage%03d', $i);
        delete_post_meta($post_id, tourney_meta_key($sk));
        delete_post_meta($post_id, tourney_meta_key("_{$sk}_ts"));
    }
}

/**
 * Löscht ein Turnier unwiderruflich (oder entfernt die Turnierdaten aus der Seite im pure-Modus).
 */
function tourney_api_delete(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    if (!tourney_has_tourney($post_id)) {
        return Tourney_Api_Helper::error("invalid_type", "Post is not a tournament", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    // Eingebettetes Plugin: Turnierdaten aus der Seite entfernen, Seite selbst bleibt erhalten
    if (!TOURNEY_FWS) {
        tourney_clear_post_meta($post_id);
        return ['success' => true];
    }

    // Unwiderruflich löschen
    $result = wp_delete_post($post_id, true);

    if (!$result) {
        return Tourney_Api_Helper::error("delete_failed", __( 'Could not delete the tournament', 'joroli-tournament-organizer' ), "", "", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }

    return ['success' => true];
}

/**
 * Hilfsfunktion zum Abrufen des Organisators mit Fallback.
 */
function tourney_get_organizer_fallback($post_id) {
    $organizer = get_post_meta($post_id, 'tourney_organizer', true);
    if (!empty($organizer)) {
        return $organizer;
    }
    
    $post = get_post($post_id);
    if (!$post) return '';
    
    $author_id = $post->post_author;
    $user_org = get_user_meta($author_id, 'tourney_organizer', true);
    if (!empty($user_org)) {
        return $user_org;
    }
    
    $user_data = get_userdata($author_id);
    if ($user_data) {
        return !empty($user_data->display_name) ? $user_data->display_name : $user_data->user_login;
    }
    
    return '';
}

/**
 * Gibt die speziellen Meta-Felder zurück.
 */
function tourney_get_meta_data(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    
    return [
        'startDate' => get_post_meta($post_id, 'tourney_startDate', true),
        'endDate'   => get_post_meta($post_id, 'tourney_endDate', true),
        'ident'     => get_post_meta($post_id, 'tourney_ident', true),
        'category'  => get_post_meta($post_id, 'tourney_category', true),
        'organizer' => tourney_get_organizer_fallback($post_id),
        'clicktt'   => get_post_meta($post_id, 'tourney_clicktt', true),
    ];
}

/**
 * Aktualisiert die speziellen Meta-Felder.
 */
function tourney_update_meta_data(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    $params = $request->get_json_params();
    
    if (isset($params['startDate'])) update_post_meta($post_id, 'tourney_startDate', intval($params['startDate']));
    if (isset($params['endDate']))   update_post_meta($post_id, 'tourney_endDate',   intval($params['endDate']));
    if (isset($params['ident']))     update_post_meta($post_id, 'tourney_ident',     sanitize_text_field($params['ident']));
    if (isset($params['category']))  update_post_meta($post_id, 'tourney_category',  sanitize_text_field($params['category']));
    if (isset($params['organizer'])) update_post_meta($post_id, 'tourney_organizer', sanitize_text_field($params['organizer']));
    if (isset($params['clicktt']))   update_post_meta($post_id, 'tourney_clicktt',   $params['clicktt']);
    
    return ['success' => true];
}

/**
 * Gibt eine Liste aller Organisatoren (Parent-Posts) zurück.
 */
function tourney_get_organizers(WP_REST_Request $request) {
    $parents = get_posts([
        'post_type'      => 'tourney',
        'post_parent'    => 0,
        'post_status'    => 'publish',
        'posts_per_page' => -1,
        'orderby'        => 'title',
        'order'          => 'ASC'
    ]);

    $result = [];
    foreach ($parents as $parent) {
        // Zähle Kinder
        $children = get_posts([
            'post_type'   => 'tourney',
            'post_parent' => $parent->ID,
            'post_status' => 'publish',
            'posts_per_page' => -1,
            'fields'      => 'ids'
        ]);

        $result[] = [
            'id'    => $parent->ID,
            'title' => $parent->post_title,
            'slug'  => $parent->post_name,
            'count' => count($children)
        ];
    }

    return $result;
}

/**
 * Gibt die Turnierdaten für eine bestimmte Post-ID zurück.
 */
function tourney_get_read(WP_REST_Request $request)
{
    $post_id = Tourney_Api_Helper::getPostId($request);
    $meta = 'basic';

    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    $meta_ver = $meta . "_ts";
    $version = intval(get_post_meta($post_id, tourney_meta_key($meta_ver), true));

    $tourney_json = get_post_meta($post_id, tourney_meta_key($meta), true);
    $tourney = $tourney_json ? json_decode($tourney_json, true) : null;
    
    // Migration & Consistency: Ensure wpId and organizer are correct and legacy id is removed
    if ($tourney && $meta === 'basic') {
        $tourney['wpId'] = intval($post_id);
        if (isset($tourney['id'])) unset($tourney['id']);
        
        if (empty($tourney['organizer'])) {
            $tourney['organizer'] = tourney_get_organizer_fallback($post_id);
        }
        
        $clicktt_val = get_post_meta($post_id, 'tourney_clicktt', true);
        $tourney['clicktt'] = !empty($clicktt_val) ? $clicktt_val : ($tourney['clicktt'] ?? '');
        
        $post = get_post($post_id);
        if ($post) {
            if ($post->post_parent) {
                $parent_slug = 'unbekannt';
                $parent_post = get_post($post->post_parent);
                if ($parent_post) {
                    $parent_slug = $parent_post->post_name;
                }
                $tourney['slug'] = "tourney/" . $parent_slug . "/" . $post->post_name;
            } else {
                $tourney['slug'] = "tourney/" . $post->post_name;
            }
        }
    }

    return [
        "version" => $version,
        "tourney" => $tourney
    ];
}

/**
 * Synchronisiert die Turnierdaten mit globalem optimistic locking.
 */
function tourney_sync_tourney(WP_REST_Request $request)
{
    $post_id = Tourney_Api_Helper::getPostId($request);
    $meta = 'basic';

    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    if (!tourney_user_can_edit_post($post_id)) {
        return Tourney_Api_Helper::error("auth_required", __( 'You must be logged in to perform this action.', 'joroli-tournament-organizer' ), "", "tourney_sync_tourney", Tourney_Http_Status::UNAUTHORIZED);
    }

    $body = json_decode((string) $request->get_body(), true);

    if (!$body) {
        return Tourney_Api_Helper::error("invalid_body", "Invalid JSON", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    $client_ver = intval($body["version"] ?? 0);
    $new_tourney = $body["tourney"] ?? null;
    
    $meta_ver = $meta . "_ts";
    $stored_ver = intval(get_post_meta($post_id, tourney_meta_key($meta_ver), true));

    // 🔒 Optimistic locking Check
    if ($stored_ver !== 0 && $client_ver !== $stored_ver) {
        return Tourney_Api_Helper::error(
            "version_mismatch", 
            "Tournament data has been modified by another user.", 
            "Stored Version: $stored_ver, Sent Version: $client_ver", 
            "tourney_sync_tourney", 
            Tourney_Http_Status::CONFLICT
        );
    }

    // Neue Version
    $next_ver = $stored_ver + 1;

    // 💾 Speichern
    if ($new_tourney) {
        if ($meta === 'basic') {
            if (isset($new_tourney['clicktt'])) {
                update_post_meta($post_id, 'tourney_clicktt', wp_slash($new_tourney['clicktt']));
                unset($new_tourney['clicktt']);
            }
        }
        update_post_meta($post_id, tourney_meta_key($meta), wp_slash(wp_json_encode($new_tourney, JSON_UNESCAPED_UNICODE)));
        
        // Index meta fields for searching if this is the basic meta
        if ($meta === 'basic') {
            // 1. Seitentitel synchronisieren (nur Website; im Embed-Plugin behält die Seite ihren Titel)
            if (TOURNEY_FWS && !empty($new_tourney['name'])) {
                wp_update_post([
                    'ID'         => $post_id,
                    'post_title' => $new_tourney['name']
                ]);
            }

            // 2. Einzelne Metafelder für Abfragen synchronisieren
            if (isset($new_tourney['startDate'])) {
                update_post_meta($post_id, 'tourney_startDate', intval($new_tourney['startDate']));
            }
            if (isset($new_tourney['endDate'])) {
                update_post_meta($post_id, 'tourney_endDate', intval($new_tourney['endDate']));
            }
            if (isset($new_tourney['ident'])) {
                update_post_meta($post_id, 'tourney_ident', sanitize_text_field($new_tourney['ident']));
            }
            if (isset($new_tourney['category'])) {
                update_post_meta($post_id, 'tourney_category', sanitize_text_field($new_tourney['category']));
            }
            if (isset($new_tourney['clicktt'])) {
                update_post_meta($post_id, 'tourney_clicktt', $new_tourney['clicktt']);
            }

            // Organizer Logik
            $organizer = $new_tourney['organizer'] ?? '';
            if (empty($organizer)) {
                $author_id = get_post_field('post_author', $post_id);
                $organizer = get_user_meta($author_id, 'tourney_organizer', true);
            }
            update_post_meta($post_id, 'tourney_organizer', sanitize_text_field($organizer));
        }
    } else {
        delete_post_meta($post_id, tourney_meta_key($meta));
    }
    update_post_meta($post_id, tourney_meta_key($meta_ver), $next_ver);

    return [
        "version" => $next_ver
    ];
}

/**
 * Erstellt ein neues Turnier (CPT 'tourney') mit einem vorgegebenen Slug
 * oder speichert das Turnier direkt in eine bestehende Seite (im 'pure'-Modus).
 *
 * @param WP_REST_Request $request
 * @return array|WP_REST_Response
 */
function tourney_api_create(WP_REST_Request $request) {
    if (!current_user_can('edit_posts')) {
        return Tourney_Api_Helper::error("auth_required", __( 'You must be logged in to perform this action.', 'joroli-tournament-organizer' ), "", "tourney_api_create", Tourney_Http_Status::UNAUTHORIZED);
    }

    $body = json_decode($request->get_body(), true);

    if (empty($body)) {
        return Tourney_Api_Helper::error("missing_payload", __( 'A JSON payload is required.', 'joroli-tournament-organizer' ), "", "tourney_api_create", Tourney_Http_Status::BAD_REQUEST);
    }

    $tourney_name = $body['name'] ?? '';
    $start_date   = $body['startDate'] ?? '';
    $ident        = $body['ident'] ?? '';

    if (empty($tourney_name) || empty($start_date)) {
        return Tourney_Api_Helper::error("missing_params", __( 'Name and start date are required.', 'joroli-tournament-organizer' ), "", "tourney_api_create", Tourney_Http_Status::BAD_REQUEST);
    }

    $current_user = wp_get_current_user();
    $username = ($current_user && $current_user->exists()) ? $current_user->user_login : '';
    $organizer = ($current_user && $current_user->exists()) ? get_user_meta($current_user->ID, 'tourney_organizer', true) : '';

    // Prüfen, ob im 'pure'-Modus direkt in eine bestehende Seite gespeichert werden soll
    $target_page_id = intval($request->get_param('pageId'));
    // Embed-Plugin: Turniere nur in der Seite mit dem Shortcode (kein Kontingent, keine Vereinsordner)
    if (!TOURNEY_FWS && $target_page_id <= 0) {
        return Tourney_Api_Helper::error("missing_params", __( 'The target page is missing.', 'joroli-tournament-organizer' ), "", "tourney_api_create", Tourney_Http_Status::BAD_REQUEST);
    }
    if ($target_page_id > 0) {
        $existing_page = get_post($target_page_id);
        if (!$existing_page) {
            return Tourney_Api_Helper::error("post_not_found", __( 'Target page not found.', 'joroli-tournament-organizer' ), "", "tourney_api_create", Tourney_Http_Status::NOT_FOUND);
        }
        if (!tourney_user_can_edit_post($target_page_id)) {
            return Tourney_Api_Helper::error("forbidden", __( 'No write permission for the target page.', 'joroli-tournament-organizer' ), "", "tourney_api_create", Tourney_Http_Status::FORBIDDEN);
        }

        // Die Seite behält ihren Typ (und damit Adresse, Startseite, Menüeinträge); das Turnier steht in ihren
        // Metadaten (tourney_has_tourney); das CPT 'tourney' gibt es im Embed-Plugin nicht.

        $result_id = $target_page_id;
        $parent_id = intval($existing_page->post_parent);
        $action    = 'created';

        // Bestehende Turnier-Metadaten auf dieser Seite bereinigen
        tourney_clear_post_meta($result_id);

        // Seitentitel aktualisieren (nur Website; im Embed-Plugin behält die Seite ihren Titel, z. B. für Menü und Startseite)
        if (TOURNEY_FWS) {
            wp_update_post([
                'ID'         => $result_id,
                'post_title' => $tourney_name,
            ]);
        }

        if ($existing_page->post_type !== 'tourney') {
            $full_slug = get_page_uri($existing_page);   // Pfad der Seite, z. B. "verein/turnier"
        } elseif ($parent_id > 0) {
            $parent_post = get_post($parent_id);
            $p_slug = $parent_post ? $parent_post->post_name : 'unbekannt';
            $full_slug = "tourney/" . $p_slug . "/" . $existing_page->post_name;
        } else {
            $full_slug = "tourney/" . $existing_page->post_name;
        }
    } else {
        // overwrite=1: ein bestehendes Turnier mit gleichem Slug wird neu befüllt statt abgelehnt
        $overwrite = $request->get_param('overwrite') === '1';

        // Check UserProfile available count limit for TourneyAdmin / Author / Subscriber
        // (gilt nur für neue Posts; beim Überschreiben wird erst nach der Existenzprüfung entschieden)
        // Kontingent bzw. Lizenz des Inhabers: Verein bei Mitgliedern, sonst der Benutzer; Demo-Turnier (demo=1, nur
        // Website) ohne Kontingent, dafür eingeschränkt (includes/fws/demo.php)
        $is_demo = defined('TOURNEY_FWS') && TOURNEY_FWS && $request->get_param('demo') === '1' && function_exists('tourney_demo_mark');
        $limit_reached = !$is_demo && !tourney_user_can_create_tourney($current_user);
        $limit_error = Tourney_Api_Helper::error(
            "tourney_limit_reached",
            __( 'No tournament quota available: buy quota or have it unlocked by your club.', 'joroli-tournament-organizer' ),
            "",
            "tourney_api_create",
            Tourney_Http_Status::FORBIDDEN
        );
        if ($limit_reached && !$overwrite) {
            return $limit_error;
        }

        // Parent: Verein > Kurzname > Benutzername (ältere Konten) > 'admin'
        $parent_base = ($current_user && $current_user->exists()) ? tourney_user_parent_name($current_user) : 'admin';
        $parent_slug = sanitize_title($parent_base);
        $parent_title = $parent_base;

        $parent_id = 0;

        $existing_parents = get_posts([
            'name'           => $parent_slug,
            'post_type'      => 'tourney',
            'post_parent'    => 0,
            'post_status'    => 'any',
            'posts_per_page' => 1,
        ]);

        if (!empty($existing_parents)) {
            $parent_id = $existing_parents[0]->ID;
        } else {
            $parent_id = wp_insert_post([
                'post_title'  => $parent_title,
                'post_name'   => $parent_slug,
                'post_type'   => 'tourney',
                'post_status' => 'publish',
            ]);
        }

        // Generiere den Turnier-Slug aus Datum und Name oder nutze den übergebenen Slug
        $turnier_slug = !empty($body['slug']) ? sanitize_title($body['slug']) : sanitize_title($start_date . '-' . $tourney_name);

        // Prüfen, ob bereits ein Turnier mit diesem Slug unter diesem Parent existiert
        $existing_posts = get_posts([
            'name'           => $turnier_slug,
            'post_type'      => 'tourney',
            'post_parent'    => $parent_id,
            'post_status'    => 'any',
            'posts_per_page' => 1,
        ]);

        if (!empty($existing_posts) && !$overwrite) {
            return Tourney_Api_Helper::error("tourney_already_exists", __( 'A tournament with this name already exists.', 'joroli-tournament-organizer' ), "", "tourney_api_create", Tourney_Http_Status::CONFLICT);
        }

        if (!empty($existing_posts)) {
            $result_id = $existing_posts[0]->ID;
            if (!tourney_user_can_edit_post($result_id)) {
                return Tourney_Api_Helper::error("forbidden", __( 'No write permission for the existing tournament.', 'joroli-tournament-organizer' ), "", "tourney_api_create", Tourney_Http_Status::FORBIDDEN);
            }
            // Bestehende Turnier-Metadaten bereinigen und Titel aktualisieren
            tourney_clear_post_meta($result_id);
            wp_update_post([
                'ID'         => $result_id,
                'post_title' => $tourney_name,
            ]);
            $action    = 'created';
            $full_slug = "tourney/" . $parent_slug . "/" . $turnier_slug;
        } else {
            if ($limit_reached) {
                return $limit_error;
            }

            $post_data = [
                'post_title'   => $tourney_name,
                'post_name'    => $turnier_slug,
                'post_parent'  => $parent_id,
                'post_content' => '[tourney]',
                'post_type'    => 'tourney',
                'post_status'  => 'publish',
            ];

            // Neu erstellen (Demo: ohne Prüfung und Abbuchung von Kontingent, siehe cpt.php)
            $GLOBALS['tourney_demo_insert'] = $is_demo;
            $result_id = wp_insert_post($post_data);
            $GLOBALS['tourney_demo_insert'] = false;
            $action = 'created';

            if (is_wp_error($result_id)) {
                return Tourney_Api_Helper::error("db_error", $result_id->get_error_message(), "", "tourney_api_create_tourney", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
            }

            // Full hierarchical slug for the response and stored basic meta
            $full_slug = "tourney/" . $parent_slug . "/" . $turnier_slug;
        }
        if ($is_demo) {
            tourney_demo_mark($result_id, $current_user->ID);
        }
    }

    // Aktualisiere die ID und den Slug im Body, damit sie im initialen 'basic' Stand vorhanden sind
    $body['wpId'] = $result_id;
    $body['slug'] = $full_slug;

    // Speichere den gesamten Payload als initialen Stand in 'basic'
    update_post_meta($result_id, 'tourney_basic', wp_slash(wp_json_encode($body, JSON_UNESCAPED_UNICODE)));
    
    // Index meta fields for searching
    update_post_meta($result_id, 'tourney_startDate', intval($start_date));
    // Veranstalter (Anzeige): wie eingegeben, sonst Verein, Kurzname bzw. Benutzername
    $org_meta = trim((string) ($body['organizer'] ?? ''));
    if ($org_meta === '' && $current_user && $current_user->exists()) {
        $org_meta = tourney_user_parent_name($current_user);
    }
    update_post_meta($result_id, 'tourney_organizer', sanitize_text_field($org_meta));
    if (isset($body['endDate'])) {
        update_post_meta($result_id, 'tourney_endDate', intval($body['endDate']));
    }
    if (isset($body['category'])) {
        update_post_meta($result_id, 'tourney_category', sanitize_text_field($body['category']));
    }

    // Initialisiere Version auf 1, falls neu
    if ($action === 'created') {
        update_post_meta($result_id, 'tourney_basic_ts', 1);
    }

    // Setze ident Metafield
    if (!empty($ident)) {
        update_post_meta($result_id, 'tourney_ident', $ident);
    }

    // Setze clicktt Metafield
    if (isset($body['clicktt'])) {
        update_post_meta($result_id, 'tourney_clicktt', $body['clicktt']);
    }

    return [
        'success'  => true,
        'action'   => $action,
        'pageId'   => $result_id,
        'parentId' => $parent_id,
        'username' => $username,
        'organizer'=> $organizer,
        'slug'     => $full_slug,
        'version'  => intval(get_post_meta($result_id, 'tourney_basic_ts', true))
    ];
}

/**
 * Sportarten eines Turniers für die Suche.
 *
 * Maßgeblich sind die Kategorien der nicht gelöschten Wettbewerbe (ein Turnier kann mehrere Sportarten haben);
 * ohne Wettbewerbe die Kategorie des Turniers. Eine leere Kategorie (Altdaten vor den Sportarten) zählt als
 * Tischtennis, "UNKNOWN" (andere Sportart) bleibt "UNKNOWN".
 *
 * @param int $post_id ID des Turniers
 * @return string[] Kennungen der Sportarten, z. B. ["TT", "CH"]
 */
function tourney_search_sports($post_id) {
    $norm = function ($cat) {
        $cat = strtoupper(trim((string) $cat));
        return $cat === '' ? 'TT' : $cat;
    };
    $sports = [];
    for ($i = 1; $i <= 64; $i++) {
        $val = get_post_meta($post_id, tourney_meta_key(sprintf('competition%02d', $i)), true);
        if (!$val) continue;
        $comp = json_decode($val, true);
        if (!is_array($comp) || !empty($comp['deleted'])) continue;
        $sports[$norm($comp['category'] ?? '')] = true;
    }
    if (empty($sports)) {
        $sports[$norm(get_post_meta($post_id, 'tourney_category', true))] = true;
    }
    return array_keys($sports);
}

/**
 * Sucht nach Turnieren basierend auf verschiedenen Kriterien.
 *
 * Parameter: q (Titel), organizer, dateFrom (yyyymmdd), order (ASC|DESC), type (all|tourney|competition)
 * und sport (Kennung der Sportart, z. B. "CH"; leer = alle Sportarten).
 */
function tourney_api_search(WP_REST_Request $request) {
    $q          = $request->get_param('q');
    $organizer  = $request->get_param('organizer');
    $date_from  = $request->get_param('dateFrom');
    $order      = strtoupper($request->get_param('order') ?? 'DESC');
    $type_param = strtolower($request->get_param('type') ?? 'all');
    $sport      = strtoupper(preg_replace('/[^A-Za-z]/', '', (string) ($request->get_param('sport') ?? '')));

    $args = [
        'post_type'      => 'tourney',
        'post_status'    => ['publish', 'private'],
        'perm'           => 'readable', // private Turniere nur für Autor bzw. Benutzer mit read_private_posts
        'posts_per_page' => -1, // Wir holen alle und filtern/limitieren in PHP für maximale Kompatibilität
        'post_parent__not_in' => [0],
        'has_password'   => false, // passwortgeschützte Turniere nicht in der öffentlichen Suche
        'orderby'        => 'date',
        'order'          => 'DESC',
        // Demo-Turniere nicht in der Suche (includes/fws/demo.php)
        'meta_query'     => [['key' => '_tourney_demo', 'compare' => 'NOT EXISTS']],
    ];

    if (!empty($q)) {
        $args['s'] = $q;
    }

    $query = new WP_Query($args);
    $posts = $query->posts;

    $results = [];
    foreach ($posts as $post) {
        $start_date = get_post_meta($post->ID, 'tourney_startDate', true);
        $org_meta   = tourney_get_organizer_fallback($post->ID);
        
        $basic_json = get_post_meta($post->ID, 'tourney_basic', true);
        $basic = $basic_json ? json_decode($basic_json, true) : null;
        
        // Fallbacks für Altdaten aus dem JSON
        if (empty($start_date) && $basic && isset($basic['startDate'])) {
            $start_date = $basic['startDate'];
        }

        $start_date_int = intval($start_date);

        // 1. Filter: Nur Turniere mit gültigem Startdatum (> 0)
        if ($start_date_int <= 0) {
            continue;
        }

        // 2. Filter: Startdatum ab (falls angegeben)
        if (!empty($date_from) && $start_date_int < intval($date_from)) {
            continue;
        }

        // 3. Filter: Organisator (falls angegeben)
        if (!empty($organizer) && stripos($org_meta, $organizer) === false) {
            continue;
        }

        // 4. Filter: Sportart (falls angegeben)
        if ($sport !== '' && !in_array($sport, tourney_search_sports($post->ID), true)) {
            continue;
        }

        $ident = (is_array($basic) && isset($basic['ident'])) ? $basic['ident'] : '';
        $is_simple = ($ident === 'SIMPLE');
        $status = (is_array($basic) && isset($basic['status']) && is_string($basic['status'])) ? $basic['status'] : 'Active';

        if ($is_simple) {
            // Standalone Competition (Single Wettbewerb)
            if ($type_param === 'all' || $type_param === 'competition') {
                $results[] = [
                    'id'         => intval($post->ID),
                    'name'       => strval($post->post_title),
                    'organizer'  => strval($org_meta),
                    'startDate'  => $start_date_int,
                    'status'     => strval($status),
                    'slug'       => strval($post->post_name),
                    'resultType' => 'competition',
                    'compId'     => 1,
                    'tourneyId'  => intval($post->ID)
                ];
            }
        } else {
            // Full Tournament (Turnier)
            if ($type_param === 'all' || $type_param === 'tourney') {
                $results[] = [
                    'id'         => intval($post->ID),
                    'name'       => strval($post->post_title),
                    'organizer'  => strval($org_meta),
                    'startDate'  => $start_date_int,
                    'status'     => strval($status),
                    'slug'       => strval($post->post_name),
                    'resultType' => 'tourney',
                    'compId'     => null,
                    'tourneyId'  => intval($post->ID)
                ];
            }
        }
    }

    // 5. Sortierung in PHP
    usort($results, function($a, $b) use ($order) {
        if ($a['startDate'] == $b['startDate']) return 0;
        if ($order === 'ASC') {
            return ($a['startDate'] < $b['startDate']) ? -1 : 1;
        } else {
            return ($a['startDate'] > $b['startDate']) ? -1 : 1;
        }
    });

    // 6. Limitierung auf 100 Ergebnisse
    return array_slice($results, 0, 100);
}

/**
 * Reads ACI configuration JSON from post metadata.
 */
function tourney_read_aci(WP_REST_Request $request)
{
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    
    $aci_json = get_post_meta($post_id, 'tourney_aci', true);
    if (!$aci_json || !is_string($aci_json) || trim($aci_json) === '') {
        $aci_json = '{}';
    }
    
    $aci = json_decode($aci_json, false);
    if (!is_object($aci)) {
        $aci = new stdClass();
    }
    // Logo des Turniers (Mediathek, siehe includes/api/logo.php) und Archivstatus; werden nicht im ACI gespeichert
    $aci->logoUrl = tourney_logo_url($post_id);
    // Hintergrundbild der Urkunden (Mediathek, siehe includes/api/certbg.php); wird nicht im ACI gespeichert
    $aci->certBgUrl = tourney_cert_bg_url($post_id);
    $aci->archived = tourney_is_archived($post_id);
    // Schreibrecht des angemeldeten Benutzers (gleiche Prüfung wie bei Schreibzugriffen); der Client blendet damit
    // Administration und Bearbeiten ein, statt es aus dem Veranstalter-Text abzuleiten
    $aci->canEdit = tourney_user_can_edit_post($post_id);
    // Hallenbild (includes/fws/hallplan.php, nur Website): Adresse im Hallenplan ergänzen
    $hall_url = function_exists('tourney_hallplan_url') ? tourney_hallplan_url($post_id) : '';
    if (isset($aci->hallPlan) && is_object($aci->hallPlan)) {
        $aci->hallPlan->imageUrl = $hall_url;
    } elseif ($hall_url !== '') {
        $aci->hallPlan = (object) ['tables' => [], 'imageUrl' => $hall_url];
    }
    
    return new WP_REST_Response($aci, 200);
}

/**
 * Saves ACI configuration JSON to post metadata.
 */
function tourney_save_aci(WP_REST_Request $request)
{
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    
    $body = $request->get_body();
    $aci = json_decode($body, true);
    if (json_last_error() !== JSON_ERROR_NONE) {
        return Tourney_Api_Helper::error("invalid_json", "Invalid JSON payload", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    // logoUrl und certBgUrl ergeben sich aus den Anhängen (tourney_logo_url, tourney_cert_bg_url) und werden nicht gespeichert
    if (is_array($aci)) {
        unset($aci['logoUrl'], $aci['certBgUrl'], $aci['archived'], $aci['canEdit']);
        if (isset($aci['hallPlan']) && is_array($aci['hallPlan'])) {
            unset($aci['hallPlan']['imageUrl']);   // ergibt sich aus dem Anhang (tourney_hallplan_url)
        }
        // Schalter der Funktionen: leere Map nicht speichern (json_decode/json_encode machten aus {} ein [])
        if (array_key_exists('features', $aci) && (!is_array($aci['features']) || empty($aci['features']))) {
            unset($aci['features']);
        }
    }
    
    update_post_meta($post_id, 'tourney_aci', wp_slash(json_encode($aci, JSON_UNESCAPED_UNICODE)));
    return new WP_REST_Response(array('success' => true), 200);
}
