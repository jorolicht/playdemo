<?php
/**
 * Hallenplan eines Turniers (Turnier-Administration, Reiter "Hallenplan"; nur Website, siehe doc/HallPlan.md).
 *
 * Das Hallenbild wird als Anhang des Turnier-Posts gespeichert und in der Post-Meta "tourney_hallplan"
 * (Attachment-ID) vermerkt. Beim Hochladen wird es neu kodiert (GD): dabei entfallen alle Metadaten wie EXIF mit
 * GPS-Position von Handyfotos; die Ausrichtung aus EXIF wird vorher angewendet. Es wird auf höchstens
 * TOURNEY_HALLPLAN_MAX_PX Pixel verkleinert. Die Tische (Nummer und Position) stehen im ACI (Feld hallPlan) und werden
 * über save-aci gespeichert; read-aci ergänzt hallPlan.imageUrl.
 */

/** Maximale Dateigröße beim Hochladen in Byte (5 MB). */
const TOURNEY_HALLPLAN_MAX_BYTES = 5 * 1024 * 1024;

/** Maximale Kantenlänge des gespeicherten Bilds in Pixel. */
const TOURNEY_HALLPLAN_MAX_PX = 1600;

/** Erlaubte Bildformate (kein SVG: kann Skripte enthalten). */
const TOURNEY_HALLPLAN_MIME_TYPES = ['image/png', 'image/jpeg', 'image/webp'];

add_action('rest_api_init', function () {

    // POST /tourney/v1/hall-plan?postId=<id> - Hallenbild hochladen (multipart/form-data, Feld "file"), ersetzt ein vorhandenes
    // DELETE /tourney/v1/hall-plan?postId=<id> - Hallenbild entfernen (die Tische im ACI bleiben)
    register_rest_route('tourney/v1', '/hall-plan', [
        [
            'methods'             => 'POST',
            'callback'            => 'tourney_upload_hallplan',
            'permission_callback' => 'tourney_api_can_edit_request_post'
        ],
        [
            'methods'             => 'DELETE',
            'callback'            => 'tourney_delete_hallplan',
            'permission_callback' => 'tourney_api_can_edit_request_post'
        ],
    ]);

});

/**
 * Liefert die Adresse des Hallenbilds eines Turniers.
 *
 * @param int $post_id Post-ID des Turniers.
 * @return string URL des Bilds oder "" ohne Bild.
 */
function tourney_hallplan_url($post_id) {
    $id = intval(get_post_meta($post_id, 'tourney_hallplan', true));
    if ($id <= 0) {
        return '';
    }
    $url = wp_get_attachment_url($id);
    return $url ? $url : '';
}

/**
 * Löscht das Hallenbild eines Turniers (Anhang samt Dateien und Post-Meta).
 *
 * @param int $post_id Post-ID des Turniers.
 * @return void
 */
function tourney_remove_hallplan($post_id) {
    $id = intval(get_post_meta($post_id, 'tourney_hallplan', true));
    if ($id > 0) {
        wp_delete_attachment($id, true);
    }
    delete_post_meta($post_id, 'tourney_hallplan');
}

/**
 * Lädt ein Hallenbild hoch: prüft Größe und Format, kodiert es ohne Metadaten neu (Ausrichtung angewendet),
 * verkleinert es auf TOURNEY_HALLPLAN_MAX_PX, speichert es als Anhang des Turniers und ersetzt ein vorhandenes.
 *
 * @param WP_REST_Request $request Parameter postId (oder slug), Datei im Feld "file".
 * @return array|WP_REST_Response ["imageUrl" => URL] oder Fehler (hallplan_missing, hallplan_too_large,
 *                                hallplan_type, hallplan_save).
 */
function tourney_upload_hallplan(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    $files = $request->get_file_params();
    $file  = $files['file'] ?? null;
    if (!$file || !empty($file['error']) || empty($file['tmp_name'])) {
        return Tourney_Api_Helper::error("hallplan_missing", "No file uploaded", "", "tourney_upload_hallplan", Tourney_Http_Status::BAD_REQUEST);
    }
    if (intval($file['size']) > TOURNEY_HALLPLAN_MAX_BYTES) {
        return Tourney_Api_Helper::error("hallplan_too_large", "File larger than 5 MB", "", "tourney_upload_hallplan", Tourney_Http_Status::BAD_REQUEST);
    }
    // Format anhand des Inhalts prüfen, nicht nur anhand der Endung
    $check = wp_check_filetype_and_ext($file['tmp_name'], $file['name']);
    $info  = @getimagesize($file['tmp_name']);
    if (empty($check['type']) || !in_array($check['type'], TOURNEY_HALLPLAN_MIME_TYPES, true)
        || !$info || !in_array($info['mime'], TOURNEY_HALLPLAN_MIME_TYPES, true)) {
        return Tourney_Api_Helper::error("hallplan_type", "Only PNG, JPG or WebP allowed", "", "tourney_upload_hallplan", Tourney_Http_Status::BAD_REQUEST);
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
        return Tourney_Api_Helper::error("hallplan_save", $editor->get_error_message(), "", "tourney_upload_hallplan", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }
    if (method_exists($editor, 'maybe_exif_rotate')) {
        $editor->maybe_exif_rotate();   // Ausrichtung von Handyfotos übernehmen, bevor EXIF entfällt
    }
    $size = $editor->get_size();
    if ($size['width'] > TOURNEY_HALLPLAN_MAX_PX || $size['height'] > TOURNEY_HALLPLAN_MAX_PX) {
        $editor->resize(TOURNEY_HALLPLAN_MAX_PX, TOURNEY_HALLPLAN_MAX_PX, false);
    }
    $ext    = ['image/png' => 'png', 'image/jpeg' => 'jpg', 'image/webp' => 'webp'][$mime];
    $dir    = wp_upload_dir();
    $target = trailingslashit($dir['path']) . wp_unique_filename($dir['path'], 'hallenplan-' . $post_id . '.' . $ext);
    $saved  = $editor->save($target, $mime);
    remove_filter('wp_image_editors', $only_gd);
    if (is_wp_error($saved)) {
        return Tourney_Api_Helper::error("hallplan_save", $saved->get_error_message(), "", "tourney_upload_hallplan", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }

    $attachment_id = wp_insert_attachment([
        'post_mime_type' => $mime,
        'post_title'     => 'Hallenplan ' . get_the_title($post_id),
        'post_status'    => 'inherit',
    ], $saved['path'], $post_id);
    if (is_wp_error($attachment_id) || !$attachment_id) {
        @unlink($saved['path']);
        return Tourney_Api_Helper::error("hallplan_save", "Attachment failed", "", "tourney_upload_hallplan", Tourney_Http_Status::INTERNAL_SERVER_ERROR);
    }
    wp_update_attachment_metadata($attachment_id, wp_generate_attachment_metadata($attachment_id, $saved['path']));

    // Vorhandenes Bild ersetzen
    tourney_remove_hallplan($post_id);
    update_post_meta($post_id, 'tourney_hallplan', $attachment_id);

    return ["imageUrl" => tourney_hallplan_url($post_id)];
}

/**
 * Entfernt das Hallenbild eines Turniers.
 *
 * @param WP_REST_Request $request Parameter postId (oder slug).
 * @return array|WP_REST_Response ["success" => true] oder Fehler.
 */
function tourney_delete_hallplan(WP_REST_Request $request) {
    $post_id = Tourney_Api_Helper::getPostId($request);
    if (!$post_id) {
        return Tourney_Api_Helper::error("missing_param", "Post ID or Slug missing", "", "", Tourney_Http_Status::BAD_REQUEST);
    }
    tourney_remove_hallplan($post_id);
    return ["success" => true];
}

/**
 * Löscht das Hallenbild, wenn das Turnier endgültig gelöscht wird.
 *
 * @param int $post_id Post-ID.
 * @return void
 */
function tourney_hallplan_delete_post($post_id) {
    if (intval(get_post_meta($post_id, 'tourney_hallplan', true)) > 0) {
        tourney_remove_hallplan($post_id);
    }
}
add_action('before_delete_post', 'tourney_hallplan_delete_post');
