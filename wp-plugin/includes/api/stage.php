<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Registriert die REST-API-Endpunkte für die Stages-Verwaltung.
 */
add_action('rest_api_init', function () {

    // GET /tourney/v1/stages - Gibt eine Liste aller Stages zurück
    register_rest_route('tourney/v1', '/stages', [
        'methods' => 'GET',
        'callback' => 'tourney_get_stages',
        'permission_callback' => 'tourney_api_can_read_request_post'
    ]);

    // POST /tourney/v1/stages-sync - Synchronisiert die Stages
    register_rest_route('tourney/v1', '/stages-sync', [
        'methods' => 'POST',
        'callback' => 'tourney_sync_stages',
        'permission_callback' => 'tourney_api_can_edit_request_post'
    ]);

});

/**
 * Gibt alle Stages für eine bestimmte Post-ID zurück.
 */
function tourney_get_stages(WP_REST_Request $request)
{
    $post_id = Tourney_Api_Helper::getPostId($request);

    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    $stages = [];
    
    // Stages 001–128 auslesen
    for ($i = 1; $i <= 128; $i++) {
        $key = sprintf('stage%03d', $i);
        $val = get_post_meta($post_id, tourney_meta_key($key), true);
        if ($val) {
            $stage = json_decode($val, true);
            if ($stage) {
                $stages[] = $stage;
            }
        }
    }

    return [
        "stages" => $stages
    ];
}

/**
 * Synchronisiert die Stages-Daten mit optimistic locking via Version-Counter.
 *
 * Body: {"events": [Stage, ...], "bases": {"<id>": <Version>, ...}, "log": [{"id": <StageId>, "text": "..."}, ...]}
 * - bases (optional): Version, auf der die Änderung beruht; weicht die gespeicherte Version ab, hat ein anderer
 *   Bearbeiter die Stage inzwischen gespeichert → 409 version_mismatch, der Client führt die Änderungen zusammen.
 * - log (optional): Texte für das Änderungsprotokoll.
 */
function tourney_sync_stages(WP_REST_Request $request)
{
    $post_id = Tourney_Api_Helper::getPostId($request);

    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    $body = json_decode($request->get_body(), true);

    if (!$body) {
        return Tourney_Api_Helper::error("invalid_body", "Invalid JSON", "", "", Tourney_Http_Status::BAD_REQUEST);
    }

    $events = $body["events"] ?? [];
    // Multiuser: Version, auf der die Änderung des Clients beruht (Stage-ID => Version beim Laden/letzten Speichern)
    $bases = is_array($body["bases"] ?? null) ? $body["bases"] : [];

    // 🔒 Optimistic locking Check vorab für alle Events
    foreach ($events as $stage) {
        if (!isset($stage["id"])) continue;

        $id = intval($stage["id"]);
        if ($id < 1 || $id > 128) continue;

        $key = sprintf('stage%03d', $id);
        $meta_ver = "_{$key}_ts"; // Wir nutzen das Feld für die Version

        $stored_ver = intval(get_post_meta($post_id, tourney_meta_key($meta_ver), true));
        $client_ver = intval($stage["version"] ?? 0);

        // Optimistic Locking:
        // Mit Basisversion: die Stage darf seit dem Laden durch den Client nicht verändert worden sein.
        // Ohne Basisversion (ältere Clients, Import): Client-Version >= gespeicherte Version.
        $conflict = array_key_exists((string)$id, $bases)
            ? $stored_ver !== intval($bases[(string)$id])
            : $client_ver < $stored_ver;
        if ($conflict) {
            return Tourney_Api_Helper::error(
                "version_mismatch", 
                "Stage $id has been modified by another user.", 
                "Stored Version: $stored_ver, Sent Version: $client_ver", 
                "tourney_sync_stages", 
                Tourney_Http_Status::CONFLICT
            );
        }
    }

    // Wenn alle Checks bestanden, dann speichern
    foreach ($events as $stage) {
        if (!isset($stage["id"])) continue;
        
        $id = intval($stage["id"]);
        if ($id < 1 || $id > 128) continue;
        
        $key = sprintf('stage%03d', $id);
        $meta_ver = "_{$key}_ts";
        
        $client_ver = intval($stage["version"]);
        
        // Speichern der Stage als JSON
        update_post_meta($post_id, tourney_meta_key($key), wp_slash(wp_json_encode($stage, JSON_UNESCAPED_UNICODE)));
        update_post_meta($post_id, tourney_meta_key($meta_ver), $client_ver);
    }

    // Erstes Ergebnis vermerken: Turniere mit Ergebnis geben beim Löschen kein Guthaben zurück (cpt.php)
    if (!get_post_meta($post_id, '_tourney_has_results', true) && tourney_stages_have_results($events)) {
        update_post_meta($post_id, '_tourney_has_results', 1);
    }

    // Änderungsprotokoll (Ergebnisse), siehe includes/api/changelog.php
    tourney_changelog_add($post_id, 'stage', $body["log"] ?? []);

    return [
        "success" => true
    ];
}

/**
 * Prüft, ob in Stages mindestens ein Spiel mit Ergebnis steht (Status FIN = 2 oder DRAW = 4; Freilose zählen nicht).
 * Die Spiele liegen kodiert vor ("content", Felder durch "^" getrennt); die Position des Status hängt vom
 * Format ab (siehe MEntry im Client): Gruppe/Jeder gegen jeden 13, K.-o. 11, Schweizer System 9.
 *
 * @param array $stages Stages (wie in stages-sync).
 * @return bool
 */
function tourney_stages_have_results($stages) {
    $pos = ['GR' => 13, 'RR' => 13, 'KO' => 11, 'SW' => 9];
    foreach ((array) $stages as $stage) {
        foreach ((array) ($stage['matches'] ?? []) as $m) {
            $idx = $pos[$m['stageFormat'] ?? ''] ?? null;
            if ($idx === null || !isset($m['content'])) continue;
            $f = explode('^', (string) $m['content']);
            $status = intval($f[$idx] ?? -99);
            if ($status === 2 || $status === 4) return true;
        }
    }
    return false;
}
