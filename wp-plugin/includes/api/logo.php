<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Eigenes Logo eines Turniers (Turnier-Administration, Reiter "Homepage").
 *
 * Das Logo wird in der WordPress-Mediathek als Anhang des Turnier-Posts gespeichert, beim Hochladen auf höchstens
 * TOURNEY_LOGO_MAX_PX Pixel Kantenlänge verkleinert und in der Post-Meta "tourney_logo" (Attachment-ID) vermerkt.
 * Ein neues Logo ersetzt das alte, beim endgültigen Löschen des Turniers wird es mit gelöscht.
 * Angezeigt wird es auf der Turnierseite (TourneyWelcome) und auf den Urkunden; der Client erhält die Adresse
 * über read-aci (Feld logoUrl, siehe tourney_read_aci).
 */

/** Maximale Dateigröße beim Hochladen in Byte (2 MB). */
const TOURNEY_LOGO_MAX_BYTES = 2 * 1024 * 1024;

/** Maximale Kantenlänge des gespeicherten Logos in Pixel. */
const TOURNEY_LOGO_MAX_PX = 400;

/** Erlaubte Bildformate (kein SVG: kann Skripte enthalten). */
const TOURNEY_LOGO_MIME_TYPES = ['image/png', 'image/jpeg', 'image/webp'];

add_action('rest_api_init', function () {

    // POST /tourney/v1/logo?postId=<id> - Logo hochladen (multipart/form-data, Feld "file"), ersetzt ein vorhandenes
    // DELETE /tourney/v1/logo?postId=<id> - Logo entfernen
    register_rest_route('tourney/v1', '/logo', [
        [
            'methods'             => 'POST',
            'callback'            => 'tourney_upload_logo',
            'permission_callback' => 'tourney_api_can_edit_request_post'
        ],
        [
            'methods'             => 'DELETE',
            'callback'            => 'tourney_delete_logo',
            'permission_callback' => 'tourney_api_can_edit_request_post'
        ],
    ]);

    // POST /tourney/v1/logo-copy?postId=<ziel>  Body {"from": <quelle>} - Logo eines anderen Turniers übernehmen
    // ("Turnier kopieren"); Schreibrecht auf beide Turniere nötig
    register_rest_route('tourney/v1', '/logo-copy', [
        'methods'             => 'POST',
        'callback'            => 'tourney_copy_logo',
        'permission_callback' => 'tourney_api_can_edit_request_post'
    ]);

});

/**
 * Liefert die Adresse des Logos eines Turniers.
 *
 * @param int $post_id Post-ID des Turniers.
 * @return string URL des Logos oder "" ohne Logo.
 */
function tourney_logo_url($post_id) {
    $id = intval(get_post_meta($post_id, 'tourney_logo', true));
    if ($id <= 0) {
        return '';
    }
    $url = wp_get_attachment_url($id);
    return $url ? $url : '';
}

/**
 * Löscht das Logo eines Turniers (Anhang samt Dateien und Post-Meta).
 *
 * @param int $post_id Post-ID des Turniers.
 * @return void
 */
function tourney_remove_logo($post_id) {
    $id = intval(get_post_meta($post_id, 'tourney_logo', true));
    if ($id > 0) {
        wp_delete_attachment($id, true);
    }
    delete_post_meta($post_id, 'tourney_logo');
}

/**
 * Lädt ein Logo hoch: prüft Größe und Format, speichert es als Anhang des Turniers, verkleinert es auf
 * TOURNEY_LOGO_MAX_PX und ersetzt ein vorhandenes Logo.
 *
 * @param WP_REST_Request $request Parameter postId (oder slug), Datei im Feld "file".
 * @return array|WP_REST_Response ["logoUrl" => URL] oder Fehler (logo_missing, logo_too_large, logo_type, logo_save).
 */
function tourney_upload_logo(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    $files = $request->get_file_params();
    $file  = $files['file'] ?? null;
    if (!$file || !empty($file['error']) || empty($file['tmp_name'])) {
        return Tourney_Api_Helper::error("logo_missing", "No file uploaded", "", "tourney_upload_logo", Tourney_Http_Status::BAD_REQUEST);
    }
    if (intval($file['size']) > TOURNEY_LOGO_MAX_BYTES) {
        return Tourney_Api_Helper::error("logo_too_large", "File larger than 2 MB", "", "tourney_upload_logo", Tourney_Http_Status::BAD_REQUEST);
    }
    // Format anhand des Inhalts prüfen, nicht nur anhand der Endung
    $check = wp_check_filetype_and_ext($file['tmp_name'], $file['name']);
    $info  = @getimagesize($file['tmp_name']);
    if (empty($check['type']) || !in_array($check['type'], TOURNEY_LOGO_MIME_TYPES, true)
        || !$info || !in_array($info['mime'], TOURNEY_LOGO_MIME_TYPES, true)) {
        return Tourney_Api_Helper::error("logo_type", "Only PNG, JPG or WebP allowed", "", "tourney_upload_logo", Tourney_Http_Status::BAD_REQUEST);
    }

    require_once ABSPATH . 'wp-admin/includes/file.php';
    require_once ABSPATH . 'wp-admin/includes/media.php';
    require_once ABSPATH . 'wp-admin/includes/image.php';

    $_FILES['tourney_logo'] = $file;
    $attachment_id = media_handle_upload('tourney_logo', $post_id, ['post_title' => 'Logo ' . get_the_title($post_id)]);
    if (is_wp_error($attachment_id)) {
        return Tourney_Api_Helper::error("logo_save", $attachment_id->get_error_message(), "", "tourney_upload_logo", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }

    // Auf höchstens TOURNEY_LOGO_MAX_PX verkleinern (Seitenverhältnis bleibt erhalten) und Metadaten neu erzeugen
    $path   = get_attached_file($attachment_id);
    $editor = wp_get_image_editor($path);
    if (!is_wp_error($editor)) {
        $size = $editor->get_size();
        if ($size['width'] > TOURNEY_LOGO_MAX_PX || $size['height'] > TOURNEY_LOGO_MAX_PX) {
            $editor->resize(TOURNEY_LOGO_MAX_PX, TOURNEY_LOGO_MAX_PX, false);
            $editor->save($path);
        }
    }
    wp_update_attachment_metadata($attachment_id, wp_generate_attachment_metadata($attachment_id, $path));

    // Vorhandenes Logo ersetzen
    tourney_remove_logo($post_id);
    update_post_meta($post_id, 'tourney_logo', $attachment_id);

    return ["logoUrl" => tourney_logo_url($post_id)];
}

/**
 * Entfernt das Logo eines Turniers.
 *
 * @param WP_REST_Request $request Parameter postId (oder slug).
 * @return array|WP_REST_Response ["success" => true] oder Fehler.
 */
function tourney_delete_logo(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    tourney_remove_logo($post_id);
    return ["success" => true];
}

/**
 * Löscht das Logo, wenn das Turnier endgültig gelöscht wird.
 *
 * @param int $post_id Post-ID.
 * @return void
 */
function tourney_logo_delete_post($post_id) {
    if (intval(get_post_meta($post_id, 'tourney_logo', true)) > 0) {
        tourney_remove_logo($post_id);
    }
}
add_action('before_delete_post', 'tourney_logo_delete_post');

/**
 * Übernimmt das Logo eines anderen Turniers als eigenen Anhang ("Turnier kopieren"). Die Datei wird kopiert,
 * damit beide Turniere ihr Logo unabhängig ändern oder löschen können.
 *
 * @param WP_REST_Request $request Parameter postId (Ziel), Body {"from": Post-ID der Quelle}.
 * @return array|WP_REST_Response ["logoUrl" => URL] (leer, wenn die Quelle kein Logo hat) oder Fehler.
 */
function tourney_copy_logo(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    $body    = json_decode($request->get_body(), true);
    $from    = intval(is_array($body) ? ($body['from'] ?? 0) : 0);
    if (!$post_id || $from <= 0) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or source missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    if (!tourney_user_can_edit_post($from)) {
        return Tourney_Api_Helper::error("forbidden", "No access to the source tournament", "", "tourney_copy_logo", Tourney_Http_Status::FORBIDDEN);
    }
    $src_id = intval(get_post_meta($from, 'tourney_logo', true));
    $path   = $src_id > 0 ? get_attached_file($src_id) : '';
    if (!$path || !file_exists($path)) {
        return ["logoUrl" => ""];
    }

    $upload = wp_upload_bits(basename($path), null, file_get_contents($path));
    if (!empty($upload['error'])) {
        return Tourney_Api_Helper::error("logo_save", $upload['error'], "", "tourney_copy_logo", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }
    $type = wp_check_filetype($upload['file']);
    $attachment_id = wp_insert_attachment([
        'post_mime_type' => $type['type'],
        'post_title'     => 'Logo ' . get_the_title($post_id),
        'post_status'    => 'inherit',
    ], $upload['file'], $post_id);
    if (is_wp_error($attachment_id) || !$attachment_id) {
        return Tourney_Api_Helper::error("logo_save", "Attachment failed", "", "tourney_copy_logo", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }
    require_once ABSPATH . 'wp-admin/includes/image.php';   // wp_generate_attachment_metadata()
    wp_update_attachment_metadata($attachment_id, wp_generate_attachment_metadata($attachment_id, $upload['file']));

    tourney_remove_logo($post_id);
    update_post_meta($post_id, 'tourney_logo', $attachment_id);
    return ["logoUrl" => tourney_logo_url($post_id)];
}
