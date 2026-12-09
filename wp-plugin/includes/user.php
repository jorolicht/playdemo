<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Helper to check if a user (or current user) is an Administrator or Editor/TourneyMaster.
 *
 * @param WP_User|null $user Optional. The user object. Defaults to current logged-in user.
 * @return bool True if Administrator or Editor/TourneyMaster, false otherwise.
 */
function tourney_is_admin_or_editor( $user = null ) {
    if ( ! $user || ! ( $user instanceof WP_User ) ) {
        $user = wp_get_current_user();
    }
    if ( ! $user || ! $user->exists() ) {
        return false;
    }
    $roles = (array) $user->roles;
    return user_can( $user, 'manage_options' ) || 
           user_can( $user, 'edit_others_posts' ) || 
           in_array( 'administrator', $roles, true ) || 
           in_array( 'editor', $roles, true ) || 
           in_array( 'tourney_master', $roles, true );
}

/**
 * Prüft, ob der aktuelle Benutzer Schreibrechte auf eine Seite bzw. ein Turnier hat.
 *
 * Schreibrecht besteht bei WordPress-Recht 'edit_post' für den Post oder, für Benutzer mit
 * 'edit_posts' (z. B. TourneyAdmin), wenn das Turnier unter dem eigenen Parent liegt (Verein, Kurzname bzw.
 * Benutzername, siehe tourney_user_parent_name) oder der Veranstalter des Turniers dem eigenen Veranstalter,
 * Benutzernamen oder der E-Mail-Adresse entspricht (Altbestand). Im Embed-Plugin zählt nur 'edit_post'.
 *
 * @param int $post_id Die WordPress Post-ID.
 * @return bool True, wenn der aktuelle Benutzer den Post bearbeiten darf.
 */
function tourney_user_can_edit_post( $post_id ) {
    $post_id = intval( $post_id );
    if ( $post_id <= 0 || ! is_user_logged_in() ) {
        return false;
    }
    if ( current_user_can( 'edit_post', $post_id ) ) {
        return true;
    }
    // Embed-Plugin: nur das WordPress-Schreibrecht auf die Seite, keine Rechte über Verein bzw. Veranstalter
    if ( ! TOURNEY_FWS || ! current_user_can( 'edit_posts' ) ) {
        return false;
    }
    $user   = wp_get_current_user();
    $parent = (int) get_post_field( 'post_parent', $post_id );
    $own    = sanitize_title( tourney_user_parent_name( $user ) );
    if ( $parent > 0 && $own !== '' && get_post_field( 'post_name', $parent ) === $own ) {
        return true;
    }
    $organizer = get_post_meta( $post_id, 'tourney_organizer', true );
    if ( empty( $organizer ) ) {
        return false;
    }
    $own_org = (string) get_user_meta( $user->ID, 'tourney_organizer', true );
    return in_array( $organizer, array_filter( array( $own_org, $user->user_login, $user->user_email ) ), true );
}

/**
 * REST-Permission-Callback: Schreibrecht auf den im Request (postId bzw. slug) angegebenen Post.
 *
 * @param WP_REST_Request $request Der REST-Request.
 * @return bool True, wenn der aktuelle Benutzer den Post bearbeiten darf.
 */
function tourney_api_can_edit_request_post( WP_REST_Request $request ) {
    $post_id = Tourney_Api_Helper::getPostId( $request );
    if ( ! tourney_user_can_edit_post( $post_id ) ) {
        return false;
    }
    // Archivierte Turniere: nur noch lesen (Administratoren und Redakteure dürfen weiter bearbeiten)
    if ( ! in_array( $request->get_method(), array( 'GET', 'HEAD' ), true ) && tourney_is_archived( $post_id )
         && ! tourney_is_admin_or_editor() ) {
        return new WP_Error( 'tourney_archived', __( 'The tournament is archived and can no longer be edited.', 'joroli-tournament-organizer' ), array( 'status' => 403 ) );
    }
    return true;
}

/**
 * REST-Permission-Callback für öffentliche Lesezugriffe auf ein Turnier (postId bzw. slug im Request).
 *
 * Veröffentlichte Turniere darf jeder lesen (öffentliche Turnierseite). Entwürfe, private oder geplante Posts nur,
 * wer den Post lesen bzw. bearbeiten darf. Ohne postId/slug wird durchgelassen, damit der Callback den fehlenden
 * Parameter mit einer eigenen Fehlermeldung (missing_param) beantwortet.
 *
 * @param WP_REST_Request $request Der REST-Request.
 * @return bool True, wenn der aktuelle Benutzer den Post lesen darf.
 */
function tourney_api_can_read_request_post( WP_REST_Request $request ) {
    $post_id = Tourney_Api_Helper::getPostId( $request );
    if ( ! $post_id ) {
        return true;
    }
    // passwortgeschützte Seite: Turnierdaten erst mit Passwort (Cookie wp-postpass) bzw. für Bearbeiter
    if ( post_password_required( $post_id ) && ! tourney_user_can_edit_post( $post_id ) ) {
        return false;
    }
    if ( get_post_status( $post_id ) === 'publish' ) {
        return true;
    }
    return current_user_can( 'read_post', $post_id ) || tourney_user_can_edit_post( $post_id );
}

/** Tage nach Turnierende, ab denen ein Cloud-Turnier archiviert (schreibgeschützt) ist. */
const TOURNEY_ARCHIVE_DAYS = 365;

/**
 * Prüft, ob ein Cloud-Turnier archiviert ist: TOURNEY_ARCHIVE_DAYS Tage nach dem Turnierende (ersatzweise
 * Turnierbeginn), frühestens nach dem Anlegen, solange der Autor keine gültige Vereins-/Verbandslizenz hat. Archivierte
 * Turniere bleiben öffentlich lesbar. Nur auf der Website (TOURNEY_FWS), nicht im Embed-Plugin.
 *
 * @param int $post_id Post-ID des Turniers.
 * @return bool
 */
function tourney_is_archived( $post_id ) {
    $post_id = intval( $post_id );
    if ( ! ( defined( 'TOURNEY_FWS' ) && TOURNEY_FWS ) || $post_id <= 0 || get_post_type( $post_id ) !== 'tourney' ) {
        return false;
    }
    $created = substr( (string) get_post_field( 'post_date', $post_id ), 0, 10 ) ?: wp_date( 'Y-m-d' );
    $end     = intval( get_post_meta( $post_id, 'tourney_endDate', true ) ) ?: intval( get_post_meta( $post_id, 'tourney_startDate', true ) );
    $end_dt  = $end > 19000101 ? DateTime::createFromFormat( 'Ymd', (string) $end ) : false;
    // Frist ab dem späteren Datum: Turnierende bzw. Anlegen (nachträglich angelegte Turniere bleiben 1 Jahr bearbeitbar)
    $base    = $end_dt && $end_dt->format( 'Y-m-d' ) > $created ? $end_dt->format( 'Y-m-d' ) : $created;
    $limit   = ( new DateTime( $base ) )->modify( '+' . TOURNEY_ARCHIVE_DAYS . ' days' )->format( 'Y-m-d' );
    if ( $limit >= wp_date( 'Y-m-d' ) ) {
        return false;
    }
    // Vereinsturnier: Lizenz des Vereins (Parent); außerdem weiterhin die des Anlegenden (Altbestand)
    $parent = (int) get_post_field( 'post_parent', $post_id );
    $club   = $parent > 0 ? tourney_club_license_until( $parent ) : '';
    if ( $club !== '' && $club >= wp_date( 'Y-m-d' ) ) {
        return false;
    }
    return ! tourney_user_license_valid( (int) get_post_field( 'post_author', $post_id ) );
}

/**
 * Registers custom WordPress roles: TourneyAdmin (Subscriber permissions + edit_posts) and TourneyMaster (Editor permissions).
 * Language-independent internal role slugs: 'tourney_admin' and 'tourney_master'.
 */
function tourney_register_custom_roles() {
    $subscriber_role = get_role( 'subscriber' );
    $tourney_admin_caps = $subscriber_role ? $subscriber_role->capabilities : array( 'read' => true );
    $tourney_admin_caps['edit_posts'] = true;

    if ( null === get_role( 'tourney_admin' ) ) {
        add_role( 'tourney_admin', __( 'TourneyAdmin', 'joroli-tournament-organizer' ), $tourney_admin_caps );
    }
    // Jeder Registrierte ist TourneyAdmin: kein upload_files (Mediathek); der Logo-Upload prüft eigene Rechte
    $role = get_role( 'tourney_admin' );
    if ( $role && $role->has_cap( 'upload_files' ) ) {
        $role->remove_cap( 'upload_files' );
    }

    $editor_role = get_role( 'editor' );
    $tourney_master_caps = $editor_role ? $editor_role->capabilities : array(
        'read'               => true,
        'edit_posts'         => true,
        'edit_others_posts'  => true,
        'publish_posts'      => true,
        'read_private_posts' => true,
    );

    if ( null === get_role( 'tourney_master' ) ) {
        add_role( 'tourney_master', __( 'TourneyMaster', 'joroli-tournament-organizer' ), $tourney_master_caps );
    }
}
if ( TOURNEY_FWS ) {
    add_action( 'init', 'tourney_register_custom_roles' );
}

/** Gültigkeit gekaufter Turniere in Jahren (ab Kaufdatum). */
const TOURNEY_CREDIT_VALID_YEARS = 2;

/**
 * Retrieves the UserProfile array structure for a given user ID.
 * Performs automatic legacy migration from 'allowed_tourneys' if 'user_profile' meta is missing/empty.
 *
 * Guthaben wird in Posten ("lots") geführt: je Kauf ein Posten mit Restanzahl und Ablaufdatum (Kaufdatum +
 * TOURNEY_CREDIT_VALID_YEARS). Posten ohne Ablaufdatum gelten unbefristet (Altbestand vor Einführung der Posten,
 * manuelle Gutschriften). "available" ist die Summe der noch gültigen Posten.
 *
 * @param int $user_id The ID of the user.
 * @return array Array with keys: available (int), executed (int), history (array of Purchase arrays),
 *               lots (array of ["remaining" => int, "expires" => "Y-m-d" oder ""])
 */
function tourney_get_user_profile( $user_id ) {
    $meta = get_user_meta( $user_id, 'tourney_user_profile', true );
    if ( empty( $meta ) ) {
        $meta = get_user_meta( $user_id, 'tourney_UserProfile', true );
    }
    return tourney_normalize_profile( $meta );
}

/**
 * Wandelt gespeicherte Kontingent-Daten (Array oder JSON) in die Struktur available/executed/history/lots um
 * (gemeinsam für Benutzer- und Vereinskontingent).
 *
 * @param mixed $meta Gespeicherter Wert.
 * @return array Array with keys: available, executed, history, lots.
 */
function tourney_normalize_profile( $meta ) {
    $profile = null;
    if ( is_array( $meta ) ) {
        $profile = $meta;
    } elseif ( is_string( $meta ) && ! empty( $meta ) ) {
        $decoded = json_decode( $meta, true );
        if ( is_array( $decoded ) ) {
            $profile = $decoded;
        }
    }

    if ( ! is_array( $profile ) ) {
        $profile = array(
            'available' => 0,
            'executed'  => 0,
            'history'   => array(),
        );
    }

    $clean_history = array();
    if ( isset( $profile['history'] ) && is_array( $profile['history'] ) ) {
        foreach ( $profile['history'] as $item ) {
            if ( is_array( $item ) ) {
                $clean_history[] = array(
                    'date'  => isset( $item['date'] ) ? (string) $item['date'] : '',
                    'count' => isset( $item['count'] ) ? intval( $item['count'] ) : 0,
                    'price' => isset( $item['price'] ) ? floatval( $item['price'] ) : 0.0,
                );
            }
        }
    }

    // Altbestand ohne Posten: bisheriges Guthaben als ein unbefristeter Posten
    if ( isset( $profile['lots'] ) && is_array( $profile['lots'] ) ) {
        $lots = tourney_clean_credit_lots( $profile['lots'] );
    } else {
        $legacy = isset( $profile['available'] ) ? max( 0, intval( $profile['available'] ) ) : 0;
        $lots   = $legacy > 0 ? array( array( 'remaining' => $legacy, 'expires' => '' ) ) : array();
    }

    return array(
        'available' => tourney_credit_available( $lots ),
        'executed'  => isset( $profile['executed'] ) ? max( 0, intval( $profile['executed'] ) ) : 0,
        'history'   => $clean_history,
        'lots'      => $lots,
    );
}

/**
 * Bereinigt Guthabenposten: nur Posten mit Restanzahl > 0, Ablaufdatum "Y-m-d" oder "".
 *
 * @param array $lots Posten.
 * @return array Bereinigte Posten.
 */
function tourney_clean_credit_lots( array $lots ) {
    $clean = array();
    foreach ( $lots as $lot ) {
        if ( ! is_array( $lot ) ) {
            continue;
        }
        $remaining = max( 0, intval( $lot['remaining'] ?? 0 ) );
        $expires   = (string) ( $lot['expires'] ?? '' );
        if ( $remaining > 0 && ( $expires === '' || preg_match( '/^\d{4}-\d{2}-\d{2}$/', $expires ) ) ) {
            $clean[] = array( 'remaining' => $remaining, 'expires' => $expires );
        }
    }
    return $clean;
}

/**
 * Prüft, ob ein Guthabenposten heute noch gültig ist.
 *
 * @param array $lot Posten.
 * @return bool true ohne Ablaufdatum oder wenn das Ablaufdatum heute oder später ist.
 */
function tourney_credit_lot_valid( array $lot ) {
    return $lot['expires'] === '' || $lot['expires'] >= wp_date( 'Y-m-d' );
}

/**
 * Summe der gültigen Guthabenposten.
 *
 * @param array $lots Posten.
 * @return int Verfügbare Turniere.
 */
function tourney_credit_available( array $lots ) {
    $sum = 0;
    foreach ( $lots as $lot ) {
        if ( tourney_credit_lot_valid( $lot ) ) {
            $sum += $lot['remaining'];
        }
    }
    return $sum;
}

/**
 * Bucht 1 Turnier aus dem am frühesten ablaufenden gültigen Posten ab (unbefristete Posten zuletzt).
 *
 * @param array $lots Posten (wird verändert).
 * @return string|false Ablaufdatum des belasteten Postens ("" = unbefristet) oder false ohne gültiges Guthaben.
 */
function tourney_credit_take( array &$lots ) {
    $best = -1;
    foreach ( $lots as $i => $lot ) {
        if ( $lot['remaining'] < 1 || ! tourney_credit_lot_valid( $lot ) ) {
            continue;
        }
        if ( $best < 0 ) {
            $best = $i;
            continue;
        }
        $b = $lots[ $best ]['expires'];
        $e = $lot['expires'];
        if ( $b === '' && $e !== '' || ( $e !== '' && $b !== '' && $e < $b ) ) {
            $best = $i;
        }
    }
    if ( $best < 0 ) {
        return false;
    }
    $lots[ $best ]['remaining'] -= 1;
    return $lots[ $best ]['expires'];
}

/**
 * Saves the UserProfile structure for a given user ID as a JSON-encoded string.
 *
 * Wurde "available" vom Aufrufer geändert (Administrator, Management-Konsole), wird die Differenz als
 * unbefristeter Posten gutgeschrieben bzw. von den gültigen Posten abgebucht.
 *
 * @param int   $user_id The ID of the user.
 * @param array $profile Array containing available, executed, history and lots.
 * @return bool True on success.
 */
function tourney_update_user_profile( $user_id, array $profile ) {
    $json_string = wp_json_encode( tourney_clean_profile( $profile ) );
    update_user_meta( $user_id, 'tourney_user_profile', $json_string );
    update_user_meta( $user_id, 'tourney_UserProfile', $json_string );
    return true;
}

/**
 * Bereinigt ein Kontingent vor dem Speichern (gemeinsam für Benutzer- und Vereinskontingent).
 *
 * Wurde "available" vom Aufrufer geändert, wird die Differenz als unbefristeter Posten gutgeschrieben bzw. von den
 * gültigen Posten abgebucht.
 *
 * @param array $profile Array containing available, executed, history and lots.
 * @return array Bereinigtes Kontingent.
 */
function tourney_clean_profile( array $profile ) {
    $lots = tourney_clean_credit_lots( isset( $profile['lots'] ) && is_array( $profile['lots'] ) ? $profile['lots'] : array() );
    if ( isset( $profile['available'] ) ) {
        $delta = max( 0, intval( $profile['available'] ) ) - tourney_credit_available( $lots );
        if ( $delta > 0 ) {
            $lots[] = array( 'remaining' => $delta, 'expires' => '' );
        }
        for ( $i = 0; $i < -$delta; $i++ ) {
            if ( tourney_credit_take( $lots ) === false ) {
                break;
            }
        }
        $lots = tourney_clean_credit_lots( $lots );
    }

    return array(
        'available' => tourney_credit_available( $lots ),
        'executed'  => isset( $profile['executed'] ) ? max( 0, intval( $profile['executed'] ) ) : 0,
        'history'   => isset( $profile['history'] ) && is_array( $profile['history'] ) ? array_values( $profile['history'] ) : array(),
        'lots'      => array_values( $lots ),
    );
}

/**
 * Adds a purchase to the user's history and a credit lot valid for TOURNEY_CREDIT_VALID_YEARS years.
 *
 * @param int         $user_id The ID of the user.
 * @param int         $count   Number of tournaments bought.
 * @param float       $price   Purchase price.
 * @param string|null $date    Format yyyymmddhhmm. Defaults to current date/time.
 * @return array The updated UserProfile.
 */
function tourney_user_profile_add_purchase( $user_id, $count, $price = 0.0, $date = null ) {
    $count = max( 1, intval( $count ) );
    $price = floatval( $price );
    if ( empty( $date ) ) {
        $date = gmdate( 'YmdHi' );
    }

    $profile = tourney_get_user_profile( $user_id );
    $bought  = DateTime::createFromFormat( 'YmdHi', substr( (string) $date, 0, 12 ) ) ?: new DateTime();
    $profile['lots'][] = array(
        'remaining' => $count,
        'expires'   => $bought->modify( '+' . TOURNEY_CREDIT_VALID_YEARS . ' years' )->format( 'Y-m-d' ),
    );
    unset( $profile['available'] );   // Guthaben ergibt sich aus den Posten

    $profile['history'][] = array(
        'date'  => (string) $date,
        'count' => $count,
        'price' => $price,
    );
    tourney_update_user_profile( $user_id, $profile );
    return tourney_get_user_profile( $user_id );
}

/**
 * Reserviert 1 Turnier vom Guthaben (beim Anlegen eines Cloud-Turniers) und zählt es als durchgeführt.
 *
 * @param int $user_id The ID of the user.
 * @return string|false Ablaufdatum des belasteten Postens ("" = unbefristet) oder false ohne gültiges Guthaben.
 */
function tourney_user_reserve_tournament( $user_id ) {
    $profile = tourney_get_user_profile( $user_id );
    $expires = tourney_credit_take( $profile['lots'] );
    if ( $expires === false ) {
        return false;
    }
    unset( $profile['available'] );
    $profile['executed'] += 1;
    tourney_update_user_profile( $user_id, $profile );
    return $expires;
}

/**
 * Gibt ein reserviertes Turnier zurück (Turnier ohne Ergebnis gelöscht).
 *
 * @param int    $user_id The ID of the user.
 * @param string $expires Ablaufdatum des ursprünglich belasteten Postens ("" = unbefristet).
 * @return void
 */
function tourney_user_refund_tournament( $user_id, $expires ) {
    $profile = tourney_get_user_profile( $user_id );
    $profile['lots'][] = array( 'remaining' => 1, 'expires' => (string) $expires );
    unset( $profile['available'] );
    $profile['executed'] = max( 0, $profile['executed'] - 1 );
    tourney_update_user_profile( $user_id, $profile );
}

/**
 * Executes a tournament for a user (Reservierung, siehe tourney_user_reserve_tournament).
 *
 * @param int $user_id The ID of the user.
 * @return bool True if successfully reserved, false without valid credit.
 */
function tourney_user_profile_execute_tournament( $user_id ) {
    return tourney_user_reserve_tournament( $user_id ) !== false;
}

/**
 * Datum, bis zu dem die Vereins- bzw. Verbandslizenz eines Benutzers gilt.
 *
 * @param int $user_id The ID of the user.
 * @return string "Y-m-d" oder "" ohne Lizenz.
 */
function tourney_user_license_until( $user_id ) {
    $until = (string) get_user_meta( $user_id, 'tourney_license_until', true );
    return preg_match( '/^\d{4}-\d{2}-\d{2}$/', $until ) ? $until : '';
}

/**
 * Prüft, ob die Lizenz eines Benutzers heute gilt (Turniere ohne Guthaben anlegen, keine Archivfrist).
 *
 * @param int $user_id The ID of the user.
 * @return bool
 */
function tourney_user_license_valid( $user_id ) {
    $until = tourney_user_license_until( $user_id );
    return $until !== '' && $until >= wp_date( 'Y-m-d' );
}

/**
 * Setzt bzw. entfernt ("") die Lizenz eines Benutzers.
 *
 * @param int    $user_id The ID of the user.
 * @param string $until   "Y-m-d" oder "".
 * @return void
 */
function tourney_user_set_license( $user_id, $until ) {
    $until = trim( (string) $until );
    if ( preg_match( '/^\d{4}-\d{2}-\d{2}$/', $until ) ) {
        update_user_meta( $user_id, 'tourney_license_until', $until );
    } elseif ( $until === '' ) {
        delete_user_meta( $user_id, 'tourney_license_until' );
    }
}

/**
 * Function to retrieve the remaining available tournaments count for a user.
 *
 * @param int $user_id The ID of the user.
 * @return int The number of available tournaments.
 */
function tourney_get_user_allowed_tourneys( $user_id ) {
    $profile = tourney_get_user_profile( $user_id );
    return $profile['available'];
}

/**
 * Adds custom user profile fields to the 'Edit User' and 'Your Profile' screens.
 *
 * @param WP_User $user The WP_User object.
 */
function tourney_add_custom_user_profile_fields( $user ) {
    $current_user = wp_get_current_user();
    $can_edit_counter = tourney_is_admin_or_editor( $current_user );
    // Kontingent und Lizenz des Inhabers: Verein bei Mitgliedern, sonst der Benutzer
    $owner   = tourney_credit_owner( $user->ID );
    $profile = tourney_owner_get_profile( $owner );
    $org     = (string) get_user_meta( $user->ID, 'tourney_organizer', true );
    ?>
    <h3><?php esc_html_e( 'Additional profile information (UserProfile)', 'joroli-tournament-organizer' ); ?></h3>

    <table class="form-table">
        <tr>
            <th><label for="organizer"><?php esc_html_e( 'Organizer/club', 'joroli-tournament-organizer' ); ?></label></th>
            <td>
                <?php if ( $can_edit_counter ) : ?>
                    <input type="text" name="organizer" id="organizer" list="tourney_clubs" value="<?php echo esc_attr( $org ); ?>" class="regular-text" autocomplete="off" />
                    <datalist id="tourney_clubs">
                        <?php foreach ( tourney_clubs_list() as $c ) : ?>
                            <option value="<?php echo esc_attr( $c['name'] ); ?>"></option>
                        <?php endforeach; ?>
                    </datalist><br />
                    <span class="description"><?php esc_html_e( 'Choose a club from the list (fixed spelling); a new name creates a new club. Empty = no club. Clubs can only be renamed in the app (management).', 'joroli-tournament-organizer' ); ?></span>
                <?php else : ?>
                    <input type="text" id="organizer" value="<?php echo esc_attr( $org ); ?>" class="regular-text" disabled="disabled" /><br />
                    <span class="description"><?php esc_html_e( 'Set by the administrator or club admin (determines which tournaments you may edit).', 'joroli-tournament-organizer' ); ?></span>
                <?php endif; ?>
            </td>
        </tr>
        <tr>
            <th><label for="tourney_org_master"><?php esc_html_e( 'Organizer/club master', 'joroli-tournament-organizer' ); ?></label></th>
            <td>
                <input type="checkbox" name="tourney_org_master" id="tourney_org_master" value="1" <?php checked( get_user_meta( $user->ID, 'tourney_org_master', true ), '1' ); ?> <?php disabled( ! $can_edit_counter ); ?> />
                <span class="description"><?php esc_html_e( 'Club admin: may add tournament admins to or remove them from their own club (only with organizer/club).', 'joroli-tournament-organizer' ); ?></span>
            </td>
        </tr>
        <tr>
            <th><label for="tourney_shortname"><?php esc_html_e( 'Short name', 'joroli-tournament-organizer' ); ?></label></th>
            <td>
                <input type="text" <?php echo $can_edit_counter ? 'name="tourney_shortname"' : 'disabled="disabled"'; ?> id="tourney_shortname" value="<?php echo esc_attr( get_user_meta( $user->ID, 'tourney_shortname', true ) ); ?>" class="regular-text" /><br />
                <span class="description"><?php esc_html_e( 'Address of tournaments without a club (at least 8 characters, unique). Only the administrator can change it; existing tournaments keep their previous address.', 'joroli-tournament-organizer' ); ?></span>
            </td>
        </tr>
        <?php if ( $owner['type'] === 'club' ) : ?>
        <tr>
            <th><?php esc_html_e( 'Quota', 'joroli-tournament-organizer' ); ?></th>
            <td><span class="description"><?php echo esc_html( sprintf( /* translators: %s: club name */ __( 'The following details apply to the club “%s” (shared quota and license).', 'joroli-tournament-organizer' ), $owner['name'] ) ); ?></span></td>
        </tr>
        <?php endif; ?>
        <tr>
            <th><label for="user_profile_available"><?php esc_html_e( 'Available tournaments (available)', 'joroli-tournament-organizer' ); ?></label></th>
            <td>
                <?php if ( $can_edit_counter ) : ?>
                    <input type="number" min="0" name="user_profile_available" id="user_profile_available" value="<?php echo esc_attr( $profile['available'] ); ?>" class="regular-text" />
                    <input type="hidden" name="user_profile_available_orig" value="<?php echo esc_attr( $profile['available'] ); ?>" /><br />
                    <span class="description"><?php esc_html_e( 'Number of tournaments this user can still create.', 'joroli-tournament-organizer' ); ?></span>
                <?php else : ?>
                    <input type="number" id="user_profile_available" value="<?php echo esc_attr( $profile['available'] ); ?>" class="regular-text" disabled="disabled" /><br />
                    <span class="description"><?php esc_html_e( 'Number of new tournaments you can still create.', 'joroli-tournament-organizer' ); ?></span>
                <?php endif; ?>
            </td>
        </tr>
        <tr>
            <th><label for="user_profile_executed"><?php esc_html_e( 'Tournaments held (executed)', 'joroli-tournament-organizer' ); ?></label></th>
            <td>
                <?php if ( $can_edit_counter ) : ?>
                    <input type="number" min="0" name="user_profile_executed" id="user_profile_executed" value="<?php echo esc_attr( $profile['executed'] ); ?>" class="regular-text" />
                    <input type="hidden" name="user_profile_executed_orig" value="<?php echo esc_attr( $profile['executed'] ); ?>" /><br />
                    <span class="description"><?php esc_html_e( 'Number of tournaments the user has already held.', 'joroli-tournament-organizer' ); ?></span>
                <?php else : ?>
                    <input type="number" id="user_profile_executed" value="<?php echo esc_attr( $profile['executed'] ); ?>" class="regular-text" disabled="disabled" /><br />
                <?php endif; ?>
            </td>
        </tr>
        <tr>
            <th><?php esc_html_e( 'Credit (valid until)', 'joroli-tournament-organizer' ); ?></th>
            <td>
                <?php if ( ! empty( $profile['lots'] ) ) : ?>
                    <table class="widefat striped" style="max-width: 400px;">
                        <thead><tr><th><?php esc_html_e( 'Tournaments', 'joroli-tournament-organizer' ); ?></th><th><?php esc_html_e( 'valid until', 'joroli-tournament-organizer' ); ?></th></tr></thead>
                        <tbody>
                            <?php foreach ( $profile['lots'] as $lot ) : ?>
                                <tr<?php echo tourney_credit_lot_valid( $lot ) ? '' : ' style="opacity:.5"'; ?>>
                                    <td><?php echo esc_html( $lot['remaining'] ); ?></td>
                                    <td><?php echo esc_html( $lot['expires'] === '' ? __( 'unlimited', 'joroli-tournament-organizer' ) : wp_date( 'd.m.Y', strtotime( $lot['expires'] ) ) ); ?><?php echo tourney_credit_lot_valid( $lot ) ? '' : ' (' . esc_html__( 'expired', 'joroli-tournament-organizer' ) . ')'; ?></td>
                                </tr>
                            <?php endforeach; ?>
                        </tbody>
                    </table>
                <?php else : ?>
                    <span class="description"><?php esc_html_e( 'No credit.', 'joroli-tournament-organizer' ); ?></span>
                <?php endif; ?>
                <span class="description"><?php esc_html_e( 'Purchased tournaments are valid for 2 years from purchase; manually credited ones without time limit.', 'joroli-tournament-organizer' ); ?></span>
            </td>
        </tr>
        <tr>
            <th><label for="tourney_license_until"><?php esc_html_e( 'Club/association license valid until', 'joroli-tournament-organizer' ); ?></label></th>
            <td>
                <?php $license_until = tourney_owner_license_until( $owner ); ?>
                <?php if ( $can_edit_counter ) : ?>
                    <input type="date" name="tourney_license_until" id="tourney_license_until" value="<?php echo esc_attr( $license_until ); ?>" />
                    <input type="hidden" name="tourney_license_until_orig" value="<?php echo esc_attr( $license_until ); ?>" /><br />
                    <span class="description"><?php esc_html_e( 'While the license is valid: create tournaments without credit, no archive deadline. Empty = no license.', 'joroli-tournament-organizer' ); ?></span>
                <?php else : ?>
                    <input type="date" id="tourney_license_until" value="<?php echo esc_attr( $license_until ); ?>" disabled="disabled" />
                <?php endif; ?>
            </td>
        </tr>
        <tr>
            <th><?php esc_html_e( 'Purchase history (history)', 'joroli-tournament-organizer' ); ?></th>
            <td>
                <?php if ( ! empty( $profile['history'] ) ) : ?>
                    <table class="widefat striped" style="max-width: 600px;">
                        <thead>
                            <tr>
                                <th><?php esc_html_e( 'Date (yyyymmddhhmm)', 'joroli-tournament-organizer' ); ?></th>
                                <th><?php esc_html_e( 'Count', 'joroli-tournament-organizer' ); ?></th>
                                <th><?php esc_html_e( 'Price (€)', 'joroli-tournament-organizer' ); ?></th>
                            </tr>
                        </thead>
                        <tbody>
                            <?php foreach ( $profile['history'] as $item ) : ?>
                                <tr>
                                    <td><?php echo esc_html( $item['date'] ?? '' ); ?></td>
                                    <td><?php echo esc_html( $item['count'] ?? 0 ); ?></td>
                                    <td><?php echo esc_html( number_format( floatval( $item['price'] ?? 0 ), 2, ',', '.' ) ); ?> €</td>
                                </tr>
                            <?php endforeach; ?>
                        </tbody>
                    </table>
                <?php else : ?>
                    <span class="description"><?php esc_html_e( 'No purchases.', 'joroli-tournament-organizer' ); ?></span>
                <?php endif; ?>
            </td>
        </tr>
    </table>
    <?php
}
// Zusätzliche Profil-Informationen (UserProfile) nur bei Full Web Site
if ( TOURNEY_FWS ) {
    add_action( 'show_user_profile', 'tourney_add_custom_user_profile_fields' );
    add_action( 'edit_user_profile', 'tourney_add_custom_user_profile_fields' );
}

/**
 * Saves the custom user profile fields.
 *
 * @param int $user_id The ID of the user being saved.
 */
function tourney_save_custom_user_profile_fields( $user_id ) {
    // phpcs:disable WordPress.Security.NonceVerification.Missing -- Nonce (update-user_<id>) prüft WordPress vor personal_options_update/edit_user_profile_update
    if ( ! current_user_can( 'edit_user', $user_id ) ) {
        return false;
    }

    if ( tourney_is_admin_or_editor() ) {
        // Organizer bestimmt das Schreibrecht auf Turniere (tourney_user_can_edit_post): nur Administrator/Redakteur
        $club_changed = false;
        if ( isset( $_POST['organizer'] ) ) {
            $organizer = sanitize_text_field( wp_unslash( $_POST['organizer'] ) );
            if ( $organizer !== (string) get_user_meta( $user_id, 'tourney_organizer', true ) ) {
                $club_changed = tourney_user_set_club( $user_id, $organizer );
            }
        }
        ! empty( $_POST['tourney_org_master'] ) && get_user_meta( $user_id, 'tourney_organizer', true ) !== ''
            ? update_user_meta( $user_id, 'tourney_org_master', '1' )
            : delete_user_meta( $user_id, 'tourney_org_master' );
        if ( isset( $_POST['tourney_shortname'] ) ) {
            $short = trim( sanitize_text_field( wp_unslash( $_POST['tourney_shortname'] ) ) );
            if ( $short !== (string) get_user_meta( $user_id, 'tourney_shortname', true ) && $short !== '' && tourney_shortname_error( $short, $user_id ) === '' ) {
                tourney_user_set_shortname( $user_id, $short );
            }
        }
        if ( $club_changed ) {
            return;   // mitgeschickte Kontingent-Werte gehörten zum bisherigen Inhaber
        }
        // Kontingent und Lizenz nur als Änderung gegenüber dem Stand beim Öffnen der Seite übernehmen (*_orig)
        $post   = wp_unslash( $_POST );
        $values = array();
        foreach ( array( 'available', 'executed' ) as $key ) {
            foreach ( array( '', '_orig' ) as $suffix ) {
                if ( isset( $post[ 'user_profile_' . $key . $suffix ] ) ) {
                    $values[ $key . $suffix ] = $post[ 'user_profile_' . $key . $suffix ];
                }
            }
        }
        if ( ! isset( $values['available'] ) && isset( $post['allowed_tourneys'] ) ) {
            $values['available'] = $post['allowed_tourneys'];
        }
        foreach ( array( 'tourney_license_until' => 'license_until', 'tourney_license_until_orig' => 'license_until_orig' ) as $field => $key ) {
            if ( isset( $post[ $field ] ) ) {
                $values[ $key ] = $post[ $field ];
            }
        }
        tourney_owner_apply_edit( tourney_credit_owner( $user_id ), $values );
    }
    // phpcs:enable WordPress.Security.NonceVerification.Missing
}
if ( TOURNEY_FWS ) {
    add_action( 'personal_options_update', 'tourney_save_custom_user_profile_fields' );
    add_action( 'edit_user_profile_update', 'tourney_save_custom_user_profile_fields' );
}

/**
 * Function to retrieve the custom field for display outside the admin.
 *
 * @param int $user_id The ID of the user.
 * @return string The organization name, or an empty string if not set.
 */
function tourney_get_user_organizer_field( $user_id ) {
    return get_user_meta( $user_id, 'tourney_organizer', true );
}

/**
 * Normalisiert einen Eintrag eines Kaufs ohne passendes Konto.
 *
 * @param array $entry Eintrag mit 'email', 'count', 'price', 'date', 'product_name'.
 * @return array|null Bereinigter Eintrag oder null ohne E-Mail-Adresse.
 */
function tourney_clean_unmatched_purchase( $entry ) {
    if ( ! is_array( $entry ) || empty( $entry['email'] ) ) {
        return null;
    }
    return array(
        'email'        => strtolower( sanitize_email( $entry['email'] ) ),
        'count'        => max( 1, intval( $entry['count'] ?? 1 ) ),
        'price'        => floatval( $entry['price'] ?? 0 ),
        'date'         => (string) ( $entry['date'] ?? gmdate( 'YmdHi' ) ),
        'product_name' => sanitize_text_field( $entry['product_name'] ?? '' ),
    );
}

/**
 * Liest alle Käufe ohne passendes Konto (Option tourney_unmatched_purchases, nicht automatisch geladen).
 *
 * @return array Liste von ['email' => …, 'count' => …, 'price' => …, 'date' => …, 'product_name' => …].
 */
function tourney_get_unmatched_purchases() {
    $stored = get_option( 'tourney_unmatched_purchases', array() );
    return array_values( array_filter( array_map( 'tourney_clean_unmatched_purchase', is_array( $stored ) ? $stored : array() ) ) );
}

/**
 * Speichert einen Kauf ohne passendes Konto (Payhip-Webhook mit unbekannter E-Mail-Adresse).
 *
 * @param string      $email        E-Mail-Adresse des Käufers.
 * @param int         $count        Anzahl Turniere.
 * @param float       $price        Preis.
 * @param string|null $date         Kaufdatum (JJJJMMTTHHMM), Standard: jetzt.
 * @param string      $product_name Produktname.
 * @return bool
 */
function tourney_add_unmatched_purchase( $email, $count, $price = 0.0, $date = null, $product_name = '' ) {
    $entries   = tourney_get_unmatched_purchases();
    $entries[] = array( 'email' => $email, 'count' => $count, 'price' => $price, 'date' => $date ?: gmdate( 'YmdHi' ), 'product_name' => $product_name );
    return tourney_save_unmatched_purchases( $entries );
}

/**
 * Ersetzt die gespeicherten Käufe ohne passendes Konto.
 *
 * @param array $entries Einträge (siehe tourney_get_unmatched_purchases()).
 * @return bool
 */
function tourney_save_unmatched_purchases( array $entries ) {
    $clean = array_values( array_filter( array_map( 'tourney_clean_unmatched_purchase', $entries ) ) );
    update_option( 'tourney_unmatched_purchases', $clean, false );
    return true;
}

/**
 * Migration 1.3.0: übernimmt die frühere, öffentlich erreichbare Protokolldatei
 * (uploads/tourney_unmatched_purchases.log, eine JSON-Zeile je Kauf) in die Option und löscht die Datei.
 *
 * @return void
 */
function tourney_migrate_unmatched_purchases_file() {
    $file = trailingslashit( wp_upload_dir()['basedir'] ) . 'tourney_unmatched_purchases.log';
    if ( ! file_exists( $file ) ) {
        return;
    }
    $entries = tourney_get_unmatched_purchases();
    foreach ( preg_split( '/\R/', (string) file_get_contents( $file ) ) as $line ) {
        $decoded = json_decode( trim( $line ), true );
        if ( is_array( $decoded ) ) {
            $entries[] = $decoded;
        }
    }
    tourney_save_unmatched_purchases( $entries );
    wp_delete_file( $file );
}

/**
 * Schritt 2: Automatische Zuweisung bei Neuregistrierung (user_register Hook)
 * Checks the stored unmatched purchases when a new user registers and assigns them.
 *
 * @param int $user_id The ID of the newly registered user.
 */
function tourney_assign_unmatched_purchases_on_register( $user_id ) {
    $user = get_userdata( $user_id );
    if ( ! $user || empty( $user->user_email ) ) {
        return;
    }

    $email = strtolower( trim( $user->user_email ) );
    $all_entries = tourney_get_unmatched_purchases();
    if ( empty( $all_entries ) ) {
        return;
    }

    $remaining_entries = array();
    $assigned_count = 0;

    foreach ( $all_entries as $entry ) {
        if ( strtolower( trim( $entry['email'] ) ) === $email ) {
            tourney_user_profile_add_purchase( $user_id, $entry['count'], $entry['price'], $entry['date'] );
            $assigned_count++;
        } else {
            $remaining_entries[] = $entry;
        }
    }

    if ( $assigned_count > 0 ) {
        tourney_save_unmatched_purchases( $remaining_entries );
        update_user_meta( $user_id, 'tourney_payhip_kauf_status', 'aktiv' );
        update_user_meta( $user_id, 'tourney_payhip_last_purchase_date', current_time( 'mysql' ) );
    }
}
if ( TOURNEY_FWS ) {
    add_action( 'user_register', 'tourney_assign_unmatched_purchases_on_register' );
}