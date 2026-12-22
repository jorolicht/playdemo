<?php
/**
 * Demo-Turnier in der Cloud (Website-Variante): ohne Kontingent, aber eingeschränkt (siehe doc/AccountMgmt.md).
 *
 * Gegen Missbrauch als kostenloses echtes Turnier:
 * - Anlegen mit create?demo=1: kein Kontingent, Post-Meta _demo = 1, höchstens ein Demo-Turnier je Konto (ein
 *   vorhandenes wird gelöscht), automatisches Löschen nach TOURNEY_DEMO_DAYS Tagen (täglicher Cron).
 * - Nach der Einrichtung (Client ruft demo-lock auf, spätestens nach TOURNEY_DEMO_SETUP_SECONDS) sind Turnierdaten,
 *   Vereine, Spieler, Einstellungen, Logo und Online-Anmeldung gesperrt; Wettbewerbe, Stages, Ergebnisse und
 *   Durchsagen bleiben änderbar, damit sich die Funktionen ausprobieren lassen.
 * - Nicht in der Suche, noindex, nicht in der Sitemap.
 * Administratoren und Redakteure sind von der Sperre ausgenommen.
 */

/** Tage, nach denen ein Demo-Turnier gelöscht wird. */
const TOURNEY_DEMO_DAYS = 7;

/** Sekunden für die Einrichtung (Import der Demo-Daten), danach gesperrt. */
const TOURNEY_DEMO_SETUP_SECONDS = 600;

/** Schreibende Routen, die im Demo-Turnier nach der Einrichtung gesperrt sind. */
const TOURNEY_DEMO_LOCKED_ROUTES = array(
    '/tourney/v1/tourney-sync',
    '/tourney/v1/clubs-sync',
    '/tourney/v1/players-sync',
    '/tourney/v1/meta-data',
    '/tourney/v1/save-aci',
    '/tourney/v1/logo',
    '/tourney/v1/logo-copy',
    '/tourney/v1/cert-bg',
    '/tourney/v1/cert-bg-copy',
    '/tourney/v1/hall-plan',
    '/tourney/v1/waitlist-notify',
    '/tourney/v1/public-register',
);

/** true während create?demo=1 den Turnier-Post anlegt (kein Kontingent prüfen bzw. abbuchen). */
$GLOBALS['tourney_demo_insert'] = false;

/**
 * Ist der Post ein Demo-Turnier?
 *
 * @param int $post_id Post-ID.
 * @return bool
 */
function tourney_is_demo( $post_id ) {
    return $post_id > 0 && get_post_meta( $post_id, '_tourney_demo', true ) === '1';
}

/**
 * Ist das Demo-Turnier gesperrt (Einrichtung abgeschlossen oder Frist abgelaufen)?
 *
 * @param int $post_id Post-ID.
 * @return bool
 */
function tourney_demo_locked( $post_id ) {
    if ( ! tourney_is_demo( $post_id ) ) {
        return false;
    }
    return get_post_meta( $post_id, '_tourney_demo_locked', true ) === '1'
        || time() > intval( get_post_meta( $post_id, '_tourney_demo_setup_until', true ) );
}

/**
 * Markiert einen neu angelegten Post als Demo-Turnier und löscht ein früheres Demo-Turnier desselben Kontos.
 *
 * @param int $post_id Neuer Turnier-Post.
 * @param int $user_id Anlegender.
 * @return void
 */
function tourney_demo_mark( $post_id, $user_id ) {
    $old = get_posts( array(
        'post_type'      => 'tourney',
        'author'         => $user_id,
        'meta_key'       => '_tourney_demo',
        'meta_value'     => '1',
        'post_status'    => 'any',
        'posts_per_page' => -1,
        'fields'         => 'ids',
        'post__not_in'   => array( $post_id ),
    ) );
    foreach ( $old as $id ) {
        wp_delete_post( $id, true );
    }
    update_post_meta( $post_id, '_tourney_demo', '1' );
    update_post_meta( $post_id, '_tourney_demo_expires', time() + TOURNEY_DEMO_DAYS * DAY_IN_SECONDS );
    update_post_meta( $post_id, '_tourney_demo_setup_until', time() + TOURNEY_DEMO_SETUP_SECONDS );
    delete_post_meta( $post_id, '_tourney_demo_locked' );
}

/**
 * Sperrt schreibende Aufrufe auf gesperrte Demo-Turniere (außer für Administratoren und Redakteure).
 *
 * @param mixed           $result  Bisheriges Ergebnis (null = weiter).
 * @param WP_REST_Server  $server  REST-Server.
 * @param WP_REST_Request $request Anfrage.
 * @return mixed WP_Error bei gesperrtem Aufruf, sonst $result.
 */
function tourney_demo_block_writes( $result, $server, $request ) {
    if ( $result !== null || in_array( $request->get_method(), array( 'GET', 'HEAD', 'OPTIONS' ), true )
         || ! in_array( $request->get_route(), TOURNEY_DEMO_LOCKED_ROUTES, true ) ) {
        return $result;
    }
    $post_id = Tourney_Api_Helper::getPostId( $request );
    if ( tourney_demo_locked( $post_id ) && ! tourney_is_admin_or_editor() ) {
        return Tourney_Api_Helper::error( 'demo_locked', 'Im Demo-Turnier können Turnierdaten, Vereine und Spieler nicht geändert werden.', '', 'tourney_demo_block_writes', Tourney_Http_Status::FORBIDDEN );
    }
    return $result;
}
add_filter( 'rest_pre_dispatch', 'tourney_demo_block_writes', 9, 3 );

add_action( 'rest_api_init', function () {
    // POST demo-lock?postId=…: Einrichtung abgeschlossen, Demo-Turnier sperren
    register_rest_route( 'tourney/v1', '/demo-lock', array(
        'methods'             => 'POST',
        'callback'            => function ( WP_REST_Request $request ) {
            $post_id = Tourney_Api_Helper::getPostId( $request );
            if ( ! tourney_is_demo( $post_id ) ) {
                return Tourney_Api_Helper::error( 'not_demo', 'Kein Demo-Turnier.', '', 'tourney_demo_lock', Tourney_Http_Status::BAD_REQUEST );
            }
            update_post_meta( $post_id, '_tourney_demo_locked', '1' );
            return array( 'success' => true );
        },
        'permission_callback' => 'tourney_api_can_edit_request_post',
    ) );
} );

/**
 * Löscht abgelaufene Demo-Turniere (täglicher Cron).
 *
 * @return int Anzahl gelöschter Turniere.
 */
function tourney_demo_cleanup() {
    $ids = get_posts( array(
        'post_type'      => 'tourney',
        'meta_query'     => array(
            array( 'key' => '_tourney_demo', 'value' => '1' ),
            array( 'key' => '_tourney_demo_expires', 'value' => time(), 'compare' => '<', 'type' => 'NUMERIC' ),
        ),
        'post_status'    => 'any',
        'posts_per_page' => -1,
        'fields'         => 'ids',
    ) );
    foreach ( $ids as $id ) {
        wp_delete_post( $id, true );
    }
    return count( $ids );
}
add_action( 'tourney_demo_cleanup', 'tourney_demo_cleanup' );
add_action( 'init', function () {
    if ( ! wp_next_scheduled( 'tourney_demo_cleanup' ) ) {
        wp_schedule_event( time() + HOUR_IN_SECONDS, 'daily', 'tourney_demo_cleanup' );
    }
} );

/**
 * Entfernt den Cron beim Deaktivieren des Plugins.
 *
 * @return void
 */
function tourney_demo_unschedule() {
    wp_clear_scheduled_hook( 'tourney_demo_cleanup' );
}
