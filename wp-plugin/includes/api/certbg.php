<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Hintergrundbild der Urkunden eines Turniers (Turnier-Administration, Reiter "Urkunden"; Website und Embed-Plugin).
 *
 * Das Bild wird als Anhang des Turnier-Posts gespeichert und in der Post-Meta "tourney_cert_bg" (Attachment-ID)
 * vermerkt. Beim Hochladen wird es neu kodiert (GD): dabei entfallen alle Metadaten wie EXIF mit GPS-Position von
 * Handyfotos; die Ausrichtung aus EXIF wird vorher angewendet. Es wird auf höchstens TOURNEY_CERT_BG_MAX_PX Pixel
 * verkleinert (reicht für A4 mit etwa 170 dpi). Die mitgelieferten Urkunden-Designs legen es blattfüllend hinter den
 * Text; read-aci liefert die Adresse im Feld certBgUrl.
 */

/** Maximale Dateigröße beim Hochladen in Byte (5 MB). */
const TOURNEY_CERT_BG_MAX_BYTES = 5 * 1024 * 1024;

/** Maximale Kantenlänge des gespeicherten Bilds in Pixel. */
const TOURNEY_CERT_BG_MAX_PX = 2000;

/** Erlaubte Bildformate (kein SVG: kann Skripte enthalten). */
const TOURNEY_CERT_BG_MIME_TYPES = ['image/png', 'image/jpeg', 'image/webp'];

add_action('rest_api_init', function () {

    // POST /tourney/v1/cert-bg?postId=<id> - Hintergrundbild hochladen (multipart/form-data, Feld "file"), ersetzt ein vorhandenes
    // DELETE /tourney/v1/cert-bg?postId=<id> - Hintergrundbild entfernen
    register_rest_route('tourney/v1', '/cert-bg', [
        [
            'methods'             => 'POST',
            'callback'            => 'tourney_upload_cert_bg',
            'permission_callback' => 'tourney_api_can_edit_request_post'
        ],
        [
            'methods'             => 'DELETE',
            'callback'            => 'tourney_delete_cert_bg',
            'permission_callback' => 'tourney_api_can_edit_request_post'
        ],
    ]);

    // POST /tourney/v1/cert-bg-copy?postId=<ziel>  Body {"from": <quelle>} - Hintergrundbild eines anderen Turniers
    // übernehmen ("Turnier kopieren"); Schreibrecht auf beide Turniere nötig
    register_rest_route('tourney/v1', '/cert-bg-copy', [
        'methods'             => 'POST',
        'callback'            => 'tourney_copy_cert_bg',
        'permission_callback' => 'tourney_api_can_edit_request_post'
    ]);

});

/**
 * Liefert die Adresse des Hintergrundbilds eines Turniers.
 *
 * @param int $post_id Post-ID des Turniers.
 * @return string URL des Bilds oder "" ohne Bild.
 */
function tourney_cert_bg_url($post_id) {
    $id = intval(get_post_meta($post_id, 'tourney_cert_bg', true));
    if ($id <= 0) {
        return '';
    }
    $url = wp_get_attachment_url($id);
    return $url ? $url : '';
}

/**
 * Löscht das Hintergrundbild eines Turniers (Anhang samt Dateien und Post-Meta).
 *
 * @param int $post_id Post-ID des Turniers.
 * @return void
 */
function tourney_remove_cert_bg($post_id) {
    $id = intval(get_post_meta($post_id, 'tourney_cert_bg', true));
    if ($id > 0) {
        wp_delete_attachment($id, true);
    }
    delete_post_meta($post_id, 'tourney_cert_bg');
}

/**
 * Lädt ein Hintergrundbild hoch: prüft Größe und Format, kodiert es ohne Metadaten neu (Ausrichtung angewendet),
 * verkleinert es auf TOURNEY_CERT_BG_MAX_PX, speichert es als Anhang des Turniers und ersetzt ein vorhandenes.
 *
 * @param WP_REST_Request $request Parameter postId (oder slug), Datei im Feld "file".
 * @return array|WP_REST_Response ["imageUrl" => URL] oder Fehler (certbg_missing, certbg_too_large,
 *                                certbg_type, certbg_save).
 */
function tourney_upload_cert_bg(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    $files = $request->get_file_params();
    $file  = $files['file'] ?? null;
    if (!$file || !empty($file['error']) || empty($file['tmp_name'])) {
        return Tourney_Api_Helper::error("certbg_missing", "No file uploaded", "", "tourney_upload_cert_bg", Tourney_Http_Status::BAD_REQUEST);
    }
    if (intval($file['size']) > TOURNEY_CERT_BG_MAX_BYTES) {
        return Tourney_Api_Helper::error("certbg_too_large", "File larger than 5 MB", "", "tourney_upload_cert_bg", Tourney_Http_Status::BAD_REQUEST);
    }
    // Format anhand des Inhalts prüfen, nicht nur anhand der Endung; erst getimagesize (still), denn
    // wp_check_filetype_and_ext gibt bei kaputten Bildern eine PHP-Notice aus (exif_imagetype)
    $info  = @getimagesize($file['tmp_name']);
    $check = ($info && in_array($info['mime'], TOURNEY_CERT_BG_MIME_TYPES, true))
        ? wp_check_filetype_and_ext($file['tmp_name'], $file['name']) : [];
    if (empty($check['type']) || !in_array($check['type'], TOURNEY_CERT_BG_MIME_TYPES, true)) {
        return Tourney_Api_Helper::error("certbg_type", "Only PNG, JPG or WebP allowed", "", "tourney_upload_cert_bg", Tourney_Http_Status::BAD_REQUEST);
    }
    $mime = $info['mime'];

    require_once ABSPATH . 'wp-admin/includes/file.php';
    require_once ABSPATH . 'wp-admin/includes/media.php';
    require_once ABSPATH . 'wp-admin/includes/image.php';

    // Neu kodieren mit GD: GD übernimmt keine Metadaten (EXIF, GPS), Imagick unter Umständen schon
    $only_gd = function () { return ['WP_Image_Editor_GD']; };
    add_filter('wp_image_editors', $only_gd);
    $editor = wp_get_image_editor($file['tmp_name']);
    if (is_wp_error($editor)) {
        remove_filter('wp_image_editors', $only_gd);
        return Tourney_Api_Helper::error("certbg_save", $editor->get_error_message(), "", "tourney_upload_cert_bg", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }
    if (method_exists($editor, 'maybe_exif_rotate')) {
        $editor->maybe_exif_rotate();   // Ausrichtung von Handyfotos übernehmen, bevor EXIF entfällt
    }
    $size = $editor->get_size();
    if ($size['width'] > TOURNEY_CERT_BG_MAX_PX || $size['height'] > TOURNEY_CERT_BG_MAX_PX) {
        $editor->resize(TOURNEY_CERT_BG_MAX_PX, TOURNEY_CERT_BG_MAX_PX, false);
    }
    $ext    = ['image/png' => 'png', 'image/jpeg' => 'jpg', 'image/webp' => 'webp'][$mime];
    $dir    = wp_upload_dir();
    $target = trailingslashit($dir['path']) . wp_unique_filename($dir['path'], 'urkunde-hintergrund-' . $post_id . '.' . $ext);
    $saved  = $editor->save($target, $mime);
    remove_filter('wp_image_editors', $only_gd);
    if (is_wp_error($saved)) {
        return Tourney_Api_Helper::error("certbg_save", $saved->get_error_message(), "", "tourney_upload_cert_bg", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }

    $attachment_id = wp_insert_attachment([
        'post_mime_type' => $mime,
        'post_title'     => 'Urkunde Hintergrund ' . get_the_title($post_id),
        'post_status'    => 'inherit',
    ], $saved['path'], $post_id);
    if (is_wp_error($attachment_id) || !$attachment_id) {
        @unlink($saved['path']);
        return Tourney_Api_Helper::error("certbg_save", "Attachment failed", "", "tourney_upload_cert_bg", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }
    wp_update_attachment_metadata($attachment_id, wp_generate_attachment_metadata($attachment_id, $saved['path']));

    // Vorhandenes Bild ersetzen
    tourney_remove_cert_bg($post_id);
    update_post_meta($post_id, 'tourney_cert_bg', $attachment_id);

    return ["imageUrl" => tourney_cert_bg_url($post_id)];
}

/**
 * Entfernt das Hintergrundbild eines Turniers.
 *
 * @param WP_REST_Request $request Parameter postId (oder slug).
 * @return array|WP_REST_Response ["success" => true] oder Fehler.
 */
function tourney_delete_cert_bg(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    tourney_remove_cert_bg($post_id);
    return ["success" => true];
}

/**
 * Löscht das Hintergrundbild, wenn das Turnier endgültig gelöscht wird.
 *
 * @param int $post_id Post-ID.
 * @return void
 */
function tourney_cert_bg_delete_post($post_id) {
    if (intval(get_post_meta($post_id, 'tourney_cert_bg', true)) > 0) {
        tourney_remove_cert_bg($post_id);
    }
}
add_action('before_delete_post', 'tourney_cert_bg_delete_post');

/**
 * Übernimmt das Hintergrundbild eines anderen Turniers als eigenen Anhang ("Turnier kopieren"). Die Datei wird
 * kopiert (sie ist bereits neu kodiert), damit beide Turniere ihr Bild unabhängig ändern oder löschen können.
 *
 * @param WP_REST_Request $request Parameter postId (Ziel), Body {"from": Post-ID der Quelle}.
 * @return array|WP_REST_Response ["imageUrl" => URL] (leer, wenn die Quelle kein Bild hat) oder Fehler.
 */
function tourney_copy_cert_bg(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    $body    = json_decode($request->get_body(), true);
    $from    = intval(is_array($body) ? ($body['from'] ?? 0) : 0);
    if (!$post_id || $from <= 0) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or source missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    if (!tourney_user_can_edit_post($from)) {
        return Tourney_Api_Helper::error("forbidden", "No access to the source tournament", "", "tourney_copy_cert_bg", Tourney_Http_Status::FORBIDDEN);
    }
    $src_id = intval(get_post_meta($from, 'tourney_cert_bg', true));
    $path   = $src_id > 0 ? get_attached_file($src_id) : '';
    if (!$path || !file_exists($path)) {
        return ["imageUrl" => ""];
    }

    $ext    = strtolower(pathinfo($path, PATHINFO_EXTENSION));
    $upload = wp_upload_bits('urkunde-hintergrund-' . $post_id . '.' . $ext, null, file_get_contents($path));
    if (!empty($upload['error'])) {
        return Tourney_Api_Helper::error("certbg_save", $upload['error'], "", "tourney_copy_cert_bg", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }
    $type = wp_check_filetype($upload['file']);
    $attachment_id = wp_insert_attachment([
        'post_mime_type' => $type['type'],
        'post_title'     => 'Urkunde Hintergrund ' . get_the_title($post_id),
        'post_status'    => 'inherit',
    ], $upload['file'], $post_id);
    if (is_wp_error($attachment_id) || !$attachment_id) {
        @unlink($upload['file']);
        return Tourney_Api_Helper::error("certbg_save", "Attachment failed", "", "tourney_copy_cert_bg", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }
    require_once ABSPATH . 'wp-admin/includes/image.php';   // wp_generate_attachment_metadata()
    wp_update_attachment_metadata($attachment_id, wp_generate_attachment_metadata($attachment_id, $upload['file']));

    tourney_remove_cert_bg($post_id);
    update_post_meta($post_id, 'tourney_cert_bg', $attachment_id);
    return ["imageUrl" => tourney_cert_bg_url($post_id)];
}
