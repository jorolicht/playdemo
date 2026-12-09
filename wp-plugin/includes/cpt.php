<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

function tourney_custom_post_type() {
    register_post_type('tourney',
        array(
            'labels'      => array(
                'name'          => 'Tourneys',
                'singular_name' => 'Tourney',
            ),
            'public'              => true,  // Macht ihn grundsätzlich öffentlich
            'publicly_queryable'  => true,  // Erlaubt den Aufruf der URL
            'exclude_from_search' => false, // Erscheint dann auch in der Suche     
            'show_ui'             => true,  // Zeigt das Menü im Backend
            'show_in_menu'        => true,
            'show_in_rest'        => true,  // Wichtig für die API
            'has_archive'         => false,
            'hierarchical'        => true,
            'menu_icon'           => 'dashicons-media-spreadsheet',
            'supports'            => array('title', 'editor', 'custom-fields', 'page-attributes'),
            'capability_type'     => 'post',
            'query_var'           => true,
            'can_export'          => true,
        )
    );
}
// Nur Website: das Embed-Plugin speichert Turniere in der Seite mit dem Shortcode (tourney_has_tourney)
if ( TOURNEY_FWS ) {
    add_action('init', 'tourney_custom_post_type');
}


function tourney_register_custom_meta_fields() {
    $meta_fields = [
        'tourney'       => 'Turniergrunddaten',
        'clubs'         => 'Vereine',
        'players'       => 'Spieler',
        'startdate'     => 'StartDatum',
        'enddate'       => 'EndDatum',
        'ident'         => 'Identifikationsnummer',
        'organizer'     => 'Organisator',
        'clicktt'       => 'ClickTT XML Datei'
    ];

    // Stages 001–128 hinzufügen
    for ($i = 1; $i <= 128; $i++) {
        $key = sprintf('stage%03d', $i);
        $meta_fields[$key] = 'Stage ' . $i;
    }

    // Wettbewerbe 01–64 hinzufügen
    for ($i = 1; $i <= 64; $i++) {
        $key = sprintf('competition%02d', $i);
        $meta_fields[$key] = 'Wettbewerbe ' . $i;
    }    

    foreach ( $meta_fields as $key => $description ) {

        // Hauptfeld
        register_post_meta( 'tourney', tourney_meta_key($key), array(
            'show_in_rest'      => true,
            'single'            => true,
            'type'              => 'string',
            'auth_callback'     => function( $allowed, $meta_key, $object_id ) {
                return tourney_user_can_edit_post( $object_id );
            },
            'sanitize_callback' => null,
            'description'       => $description,
        ) );

        // Shadow Timestamp Feld
        register_post_meta( 'tourney', tourney_meta_key("_{$key}_ts"), array(
            'show_in_rest'      => true,
            'single'            => true,
            'type'              => 'integer',
            'auth_callback'     => function( $allowed, $meta_key, $object_id ) {
                return tourney_user_can_edit_post( $object_id );
            },
            'sanitize_callback' => 'absint',
            'description'       => $description . ' Timestamp',
        ) );
    }
}
if ( TOURNEY_FWS ) {
    add_action( 'rest_api_init', 'tourney_register_custom_meta_fields' );
}


// Umwandeln in einen anderen Beitragstyp (z. B. CPT 'tourney'): nur Website
if ( TOURNEY_FWS ) {
add_action('rest_api_init', function () {
    register_rest_route('tourney/v1', '/convert-to-cpt', [
        'methods' => 'POST',
        'permission_callback' => function () {
            return current_user_can('edit_posts'); // oder strenger!
        },
        'callback' => function ($request) {

            $post_id = $request->get_param('post_id');
            $slug = $request->get_param('slug');
            $target_type = $request->get_param('target_type');

            if (!$post_id && !$slug) {
                return Tourney_Api_Helper::error("missing_params", "post_id oder slug fehlt", "", "", Tourney_Http_Status::BAD_REQUEST);
            }

            if (!$target_type) {
                return Tourney_Api_Helper::error("missing_params", "target_type fehlt", "", "", Tourney_Http_Status::BAD_REQUEST);
            }

            // Find post by slug if no ID provided
            if (!$post_id && $slug) {
                $args = [
                    'name'        => $slug,
                    'post_type'   => ['page', 'post'], // Search in pages and posts
                    'post_status' => 'any',
                    'numberposts' => 1
                ];
                $posts = get_posts($args);
                if (!empty($posts)) {
                    $post_id = $posts[0]->ID;
                }
            }

            if (!$post_id) {
                return Tourney_Api_Helper::error("not_found", __( 'Post not found (invalid ID or slug)', 'joroli-tournament-organizer' ), "", "", Tourney_Http_Status::NOT_FOUND);
            }

            if (!tourney_user_can_edit_post($post_id)) {
                return Tourney_Api_Helper::error("forbidden", "Keine Schreibrechte auf den Post", "", "", Tourney_Http_Status::FORBIDDEN);
            }

            $post = get_post($post_id);

            if (!$post) {
                return Tourney_Api_Helper::error("not_found", __( 'Post not found', 'joroli-tournament-organizer' ), "", "", Tourney_Http_Status::NOT_FOUND);
            }

            // Update
            wp_update_post([
                'ID' => $post_id,
                'post_type' => $target_type
            ]);

            return [
                'success' => true,
                'post_id' => $post_id,
                'new_type' => $target_type
            ];
        }
    ]);
});
}

add_action('rest_api_init', function () {
    // Registriert das Feld 'translations' für Seiten (page) und Beiträge (post)
    // Falls du Custom Post Types hast, erweitere das Array, z.B. ['page', 'post', 'turnier']
    register_rest_field(['page', 'post'], 'translations', [
        'get_callback' => function ($post_array) {
            $post_id = $post_array['id'];
            
            // Prüfen, ob Polylang aktiv ist und die Funktion existiert
            if (function_exists('pll_get_post_translations')) {
                // Gibt ein Array zurück: ['de' => 123, 'en' => 456]
                return pll_get_post_translations($post_id);
            }
            
            return null;
        },
        'schema' => [
            'description' => __('Polylang translations IDs mapping.', 'joroli-tournament-organizer'),
            'type'        => 'object',
        ],
    ]);
});

/**
 * Validates that an Author / TurnierAdmin has remaining allowed tournaments before post insertion in WP Admin.
 *
 * @param array $data    An array of slashed, sanitized, and processed post data.
 * @param array $postarr An array of sanitized (and raw) post data.
 * @return array Processed post data.
 */
function tourney_check_author_creation_limit( $data, $postarr ) {
    // Nur Turniere (mit Parent); Vereins- bzw. Parent-Posts und Demo-Turniere verbrauchen kein Kontingent
    if ( isset( $data['post_type'] ) && $data['post_type'] === 'tourney' && empty( $postarr['ID'] ) && ! empty( $data['post_parent'] )
         && empty( $GLOBALS['tourney_demo_insert'] ) ) {
        if ( isset( $data['post_status'] ) && $data['post_status'] === 'auto-draft' ) {
            return $data;
        }

        $user_id = get_current_user_id();
        if ( ! $user_id ) {
            return $data;
        }

        $user = get_userdata( $user_id );
        if ( ! $user ) {
            return $data;
        }

        // Kontingent bzw. Lizenz des Inhabers (Verein bei Mitgliedern, sonst der Benutzer)
        if ( ! tourney_user_can_create_tourney( $user ) ) {
            wp_die(
                esc_html__( 'You have no tournaments left (available = 0). Please buy more tournaments on the pricing page.', 'joroli-tournament-organizer' ),
                esc_html__( 'Tournament cannot be created', 'joroli-tournament-organizer' ),
                array( 'response' => 403, 'back_link' => true )
            );
        }
    }
    return $data;
}
// Turnier-Kontingent (UserProfile) nur bei Full Web Site
if ( TOURNEY_FWS ) {
    add_filter( 'wp_insert_post_data', 'tourney_check_author_creation_limit', 10, 2 );
}

/**
 * Decrements the UserProfile available counter and increments executed when a new tourney is created by an Author or TourneyAdmin.
 *
 * @param int     $post_id Post ID.
 * @param WP_Post $post    Post object.
 * @param bool    $update  Whether this is an existing post being updated.
 */
function tourney_decrement_author_creation_counter( $post_id, $post, $update ) {
    if ( $update || ! $post || $post->post_type !== 'tourney' || $post->post_parent == 0 ) {
        return;
    }

    if ( wp_is_post_revision( $post_id ) || $post->post_status === 'auto-draft' ) {
        return;
    }

    if ( get_post_meta( $post_id, '_tourney_counter_decremented', true ) || ! empty( $GLOBALS['tourney_demo_insert'] ) ) {
        return;   // bereits gebucht bzw. Demo-Turnier (kein Kontingent)
    }

    $author_id = $post->post_author;
    if ( ! $author_id ) {
        return;
    }

    $user = get_userdata( $author_id );
    if ( ! $user ) {
        return;
    }

    $is_admin_or_editor = tourney_is_admin_or_editor( $user );
    $owner              = tourney_booking_owner( $author_id );   // Verein bei Mitgliedern, sonst der Anlegende

    // Mit gültiger Lizenz wird kein Guthaben verbraucht
    if ( ! $is_admin_or_editor && ! tourney_owner_license_valid( $owner ) ) {
        $expires = tourney_owner_reserve_tournament( $owner );
        if ( $expires !== false ) {
            update_post_meta( $post_id, '_tourney_counter_decremented', 1 );
            update_post_meta( $post_id, '_tourney_credit_expires', $expires );
            update_post_meta( $post_id, '_tourney_credit_owner', tourney_owner_key( $owner ) );
        }
    }
}

/**
 * Gibt das reservierte Turnier zurück, wenn ein Turnier ohne eingetragenes Ergebnis endgültig gelöscht wird
 * (Ausprobieren verbraucht kein Guthaben). Ergebnisse vermerkt tourney_sync_stages in "_has_results".
 *
 * @param int $post_id Post-ID.
 * @return void
 */
function tourney_refund_unused_tourney( $post_id ) {
    if ( get_post_type( $post_id ) !== 'tourney' || ! get_post_meta( $post_id, '_tourney_counter_decremented', true )
         || get_post_meta( $post_id, '_tourney_has_results', true ) ) {
        return;
    }
    $author_id = (int) get_post_field( 'post_author', $post_id );
    $owner     = tourney_owner_from_key( (string) get_post_meta( $post_id, '_tourney_credit_owner', true ), $author_id );
    if ( $owner['id'] > 0 ) {
        tourney_owner_refund_tournament( $owner, (string) get_post_meta( $post_id, '_tourney_credit_expires', true ) );
    }
    delete_post_meta( $post_id, '_tourney_counter_decremented' );
}
if ( TOURNEY_FWS ) {
    add_action( 'before_delete_post', 'tourney_refund_unused_tourney' );
}
if ( TOURNEY_FWS ) {
    add_action( 'wp_insert_post', 'tourney_decrement_author_creation_counter', 10, 3 );
}