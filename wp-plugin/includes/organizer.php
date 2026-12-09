<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Vereine, Vereins-Admins, Kurznamen und gemeinsames Kontingent (Website-Variante, siehe doc/AccountMgmt.md).
 *
 * - Verein: Parent-Post (Typ tourney, post_parent 0) mit Titel = Name des Vereins; Benutzer-Meta `organizer` eines
 *   Mitglieds ist dieser Name. Vereinskontingent (`club_profile`) und Vereinslizenz (`club_license_until`) liegen als
 *   Post-Meta am Vereins-Post.
 * - Vereins-Admin: Benutzer-Meta `tourney_org_master` = '1' (setzt nur der Administrator); darf bei Turnier-Admins ohne
 *   Verein den eigenen Verein eintragen und bei eigenen Mitgliedern wieder löschen.
 * - Kurzname: Benutzer-Meta `tourney_shortname`, neutraler Code (t-xxxxxxxx), automatisch bei Registrierung bzw. erstem
 *   Google-Login vergeben (keine Personendaten in der URL, keine Vereinsnamen); Parent der Turniere ohne Verein.
 *   Ändern nur durch den Administrator (mind. 8 Zeichen, eindeutig).
 * - Kontingent-Inhaber ("owner"): Verein, wenn der Benutzer einen Organizer hat, sonst der Benutzer selbst.
 */

/** Mindestlänge eines Kurznamens. */
const TOURNEY_SHORTNAME_MIN = 8;

// ---------------------------------------------------------------------------------------------------------------
// Vereine
// ---------------------------------------------------------------------------------------------------------------

/**
 * Vereins-Post (Parent-Post) zu einem Namen.
 *
 * @param string $name   Name des Vereins (Organizer).
 * @param bool   $create true: anlegen, falls nicht vorhanden.
 * @return WP_Post|null
 */
function tourney_club_post( $name, $create = false ) {
    $name = trim( (string) $name );
    $slug = sanitize_title( $name );
    if ( $slug === '' ) {
        return null;
    }
    $found = get_posts( array(
        'name'           => $slug,
        'post_type'      => 'tourney',
        'post_parent'    => 0,
        'post_status'    => 'any',
        'posts_per_page' => 1,
    ) );
    if ( $found ) {
        return $found[0];
    }
    if ( ! $create ) {
        return null;
    }
    $id = wp_insert_post( array(
        'post_title'  => $name,
        'post_name'   => $slug,
        'post_type'   => 'tourney',
        'post_status' => 'publish',
    ) );
    return is_wp_error( $id ) || ! $id ? null : get_post( $id );
}

/**
 * Alle Vereine (Parent-Posts), nach Namen sortiert.
 *
 * @return array Liste von ['id' => int, 'name' => string, 'slug' => string].
 */
function tourney_clubs_list() {
    $posts = get_posts( array(
        'post_type'      => 'tourney',
        'post_parent'    => 0,
        'post_status'    => 'any',
        'posts_per_page' => -1,
        'orderby'        => 'title',
        'order'          => 'ASC',
    ) );
    $list = array();
    foreach ( $posts as $p ) {
        if ( tourney_slug_is_user_parent( $p->post_name ) ) {
            continue;   // Parent eines Benutzers (Benutzername bzw. Kurzname), kein Verein
        }
        $list[] = array( 'id' => (int) $p->ID, 'name' => (string) $p->post_title, 'slug' => (string) $p->post_name );
    }
    return $list;
}

/**
 * Gehört ein Parent-Slug einem Benutzer (Benutzername, Nicename oder Kurzname)?
 *
 * @param string $slug Slug.
 * @return bool
 */
function tourney_slug_is_user_parent( $slug ) {
    return (bool) ( get_users( array( 'meta_key' => 'tourney_shortname_slug', 'meta_value' => $slug, 'number' => 1, 'fields' => 'ID' ) )
        || get_user_by( 'login', $slug ) || get_user_by( 'slug', $slug ) );
}

/**
 * Ist der Benutzer Vereins-Admin (Haken gesetzt und Verein eingetragen)?
 *
 * @param int $user_id Benutzer-ID.
 * @return bool
 */
function tourney_user_is_org_master( $user_id ) {
    return get_user_meta( $user_id, 'tourney_org_master', true ) === '1'
        && (string) get_user_meta( $user_id, 'tourney_organizer', true ) !== '';
}

/**
 * Trägt einen Benutzer in einen Verein ein bzw. aus ("").
 *
 * Beim Beitritt (vorher kein Verein) geht das eigene Kontingent auf den Verein über; beim Austritt geht nichts zurück.
 *
 * @param int    $user_id Benutzer-ID.
 * @param string $name    Name des Vereins oder "".
 * @return bool false, wenn der Vereins-Post nicht angelegt werden konnte bzw. der Name als Kurzname oder Benutzername
 *              vergeben ist.
 */
function tourney_user_set_club( $user_id, $name ) {
    $name   = trim( (string) $name );
    $before = (string) get_user_meta( $user_id, 'tourney_organizer', true );
    if ( $name === '' ) {
        delete_user_meta( $user_id, 'tourney_organizer' );
        delete_user_meta( $user_id, 'tourney_org_master' );
        return true;
    }
    // Name darf nicht Kurzname oder Benutzername eines Benutzers sein: dessen Turniere liegen unter diesem Parent
    if ( tourney_slug_is_user_parent( sanitize_title( $name ) ) ) {
        return false;
    }
    $club = tourney_club_post( $name, true );
    if ( ! $club ) {
        return false;
    }
    update_user_meta( $user_id, 'tourney_organizer', $club->post_title );
    if ( $before === '' ) {
        tourney_transfer_credit_to_club( $user_id, $club->ID );
    }
    return true;
}

/**
 * Überträgt das gültige Kontingent eines Benutzers auf einen Verein (Beitritt).
 *
 * @param int $user_id Benutzer-ID.
 * @param int $club_id Vereins-Post.
 * @return int Anzahl übertragener Turniere.
 */
function tourney_transfer_credit_to_club( $user_id, $club_id ) {
    $user = tourney_get_user_profile( $user_id );
    $lots = array_values( array_filter( $user['lots'], 'tourney_credit_lot_valid' ) );
    $sum  = tourney_credit_available( $lots );
    if ( $sum <= 0 ) {
        return 0;
    }
    $club = tourney_club_get_profile( $club_id );
    $club['lots']      = array_merge( $club['lots'], $lots );
    $club['history'][] = array( 'date' => gmdate( 'YmdHi' ), 'count' => $sum, 'price' => 0.0 );
    unset( $club['available'] );
    tourney_club_update_profile( $club_id, $club );

    $user['lots'] = array();
    unset( $user['available'] );
    tourney_update_user_profile( $user_id, $user );
    return $sum;
}

// ---------------------------------------------------------------------------------------------------------------
// Kontingent und Lizenz eines Vereins bzw. Inhabers
// ---------------------------------------------------------------------------------------------------------------

/**
 * Vereinskontingent.
 *
 * @param int $club_id Vereins-Post.
 * @return array Siehe tourney_normalize_profile.
 */
function tourney_club_get_profile( $club_id ) {
    return tourney_normalize_profile( get_post_meta( $club_id, 'tourney_club_profile', true ) );
}

/**
 * Speichert das Vereinskontingent.
 *
 * @param int   $club_id Vereins-Post.
 * @param array $profile Kontingent (siehe tourney_clean_profile).
 * @return void
 */
function tourney_club_update_profile( $club_id, array $profile ) {
    update_post_meta( $club_id, 'tourney_club_profile', wp_slash( wp_json_encode( tourney_clean_profile( $profile ) ) ) );
}

/**
 * Datum, bis zu dem die Vereinslizenz gilt.
 *
 * @param int $club_id Vereins-Post.
 * @return string "Y-m-d" oder "".
 */
function tourney_club_license_until( $club_id ) {
    $until = (string) get_post_meta( $club_id, 'tourney_club_license_until', true );
    return preg_match( '/^\d{4}-\d{2}-\d{2}$/', $until ) ? $until : '';
}

/**
 * Setzt bzw. entfernt ("") die Vereinslizenz.
 *
 * @param int    $club_id Vereins-Post.
 * @param string $until   "Y-m-d" oder "".
 * @return void
 */
function tourney_club_set_license( $club_id, $until ) {
    $until = trim( (string) $until );
    if ( preg_match( '/^\d{4}-\d{2}-\d{2}$/', $until ) ) {
        update_post_meta( $club_id, 'tourney_club_license_until', $until );
    } elseif ( $until === '' ) {
        delete_post_meta( $club_id, 'tourney_club_license_until' );
    }
}

/**
 * Kontingent-Inhaber eines Benutzers: sein Verein (Organizer gesetzt) oder er selbst.
 *
 * @param int  $user_id Benutzer-ID.
 * @param bool $create  true: Vereins-Post anlegen, falls er fehlt (Kauf); sonst gilt ein Verein ohne Post als leer.
 * @return array ['type' => 'club'|'user', 'id' => int, 'name' => string].
 */
function tourney_credit_owner( $user_id, $create = false ) {
    $org = (string) get_user_meta( $user_id, 'tourney_organizer', true );
    if ( $org !== '' ) {
        $club = tourney_club_post( $org, $create );
        if ( $club ) {
            return array( 'type' => 'club', 'id' => (int) $club->ID, 'name' => (string) $club->post_title );
        }
    }
    return array( 'type' => 'user', 'id' => (int) $user_id, 'name' => '' );
}

/**
 * Inhaber, bei dem ein neues Turnier gebucht wird: der Verein; hat er weder Lizenz noch Kontingent, ein noch
 * vorhandenes eigenes Kontingent bzw. die eigene Lizenz des Mitglieds (Altbestand vor Einführung der Vereine; beim
 * Beitritt geht das eigene Kontingent sonst auf den Verein über).
 *
 * @param int $user_id Benutzer-ID.
 * @return array Inhaber.
 */
function tourney_booking_owner( $user_id ) {
    $owner = tourney_credit_owner( $user_id );
    if ( $owner['type'] === 'club' && ! tourney_owner_license_valid( $owner ) && tourney_owner_get_profile( $owner )['available'] <= 0 ) {
        $self = array( 'type' => 'user', 'id' => (int) $user_id, 'name' => '' );
        if ( tourney_owner_license_valid( $self ) || tourney_get_user_profile( $user_id )['available'] > 0 ) {
            return $self;
        }
    }
    return $owner;
}

/**
 * Schlüssel eines Inhabers zum Speichern am Turnier ("club:12" bzw. "user:5").
 *
 * @param array $owner Inhaber.
 * @return string
 */
function tourney_owner_key( array $owner ) {
    return $owner['type'] . ':' . $owner['id'];
}

/**
 * Inhaber aus einem Schlüssel.
 *
 * @param string $key      "club:12" bzw. "user:5".
 * @param int    $fallback Benutzer, falls der Schlüssel fehlt (Altbestand).
 * @return array Inhaber.
 */
function tourney_owner_from_key( $key, $fallback ) {
    if ( preg_match( '/^(club|user):(\d+)$/', (string) $key, $m ) ) {
        return array( 'type' => $m[1], 'id' => (int) $m[2], 'name' => '' );
    }
    return array( 'type' => 'user', 'id' => (int) $fallback, 'name' => '' );
}

/**
 * Kontingent eines Inhabers.
 *
 * @param array $owner Inhaber.
 * @return array Kontingent.
 */
function tourney_owner_get_profile( array $owner ) {
    return $owner['type'] === 'club' ? tourney_club_get_profile( $owner['id'] ) : tourney_get_user_profile( $owner['id'] );
}

/**
 * Speichert das Kontingent eines Inhabers.
 *
 * @param array $owner   Inhaber.
 * @param array $profile Kontingent.
 * @return void
 */
function tourney_owner_update_profile( array $owner, array $profile ) {
    $owner['type'] === 'club' ? tourney_club_update_profile( $owner['id'], $profile ) : tourney_update_user_profile( $owner['id'], $profile );
}

/**
 * Lizenz eines Inhabers bis.
 *
 * @param array $owner Inhaber.
 * @return string "Y-m-d" oder "".
 */
function tourney_owner_license_until( array $owner ) {
    return $owner['type'] === 'club' ? tourney_club_license_until( $owner['id'] ) : tourney_user_license_until( $owner['id'] );
}

/**
 * Gilt die Lizenz eines Inhabers heute?
 *
 * @param array $owner Inhaber.
 * @return bool
 */
function tourney_owner_license_valid( array $owner ) {
    $until = tourney_owner_license_until( $owner );
    return $until !== '' && $until >= wp_date( 'Y-m-d' );
}

/**
 * Setzt die Lizenz eines Inhabers.
 *
 * @param array  $owner Inhaber.
 * @param string $until "Y-m-d" oder "".
 * @return void
 */
function tourney_owner_set_license( array $owner, $until ) {
    $owner['type'] === 'club' ? tourney_club_set_license( $owner['id'], $until ) : tourney_user_set_license( $owner['id'], $until );
}

/**
 * Übernimmt bearbeitete Werte in Kontingent und Lizenz eines Inhabers (Verwaltungsseite, WordPress-Profil).
 *
 * Ist zu einem Wert der Stand beim Öffnen der Eingabe mitgeschickt ("<name>_orig"), zählt nur die Änderung:
 * ein Kauf (Payhip-Webhook) zwischen Öffnen und Speichern bleibt erhalten. Ohne "_orig" wird der Wert gesetzt.
 *
 * @param array $owner  Inhaber (tourney_credit_owner).
 * @param array $values Werte available, executed, license_until und optional available_orig, executed_orig,
 *                      license_until_orig.
 * @return void
 */
function tourney_owner_apply_edit( array $owner, array $values ) {
    $profile = tourney_owner_get_profile( $owner );
    $changed = false;
    foreach ( array( 'available', 'executed' ) as $key ) {
        if ( ! isset( $values[ $key ] ) || $values[ $key ] === '' ) {
            continue;
        }
        $new = max( 0, intval( $values[ $key ] ) );
        if ( isset( $values[ $key . '_orig' ] ) && $values[ $key . '_orig' ] !== '' ) {
            $delta = $new - intval( $values[ $key . '_orig' ] );
            if ( $delta === 0 ) {
                continue;
            }
            $new = max( 0, intval( $profile[ $key ] ?? 0 ) + $delta );
        }
        $profile[ $key ] = $new;
        $changed         = true;
    }
    if ( $changed ) {
        tourney_owner_update_profile( $owner, $profile );
    }
    if ( array_key_exists( 'license_until', $values ) ) {
        $license = sanitize_text_field( (string) $values['license_until'] );
        if ( ! isset( $values['license_until_orig'] ) || $license !== sanitize_text_field( (string) $values['license_until_orig'] ) ) {
            tourney_owner_set_license( $owner, $license );
        }
    }
}

/**
 * Bucht 1 Turnier beim Inhaber ab und zählt es als durchgeführt.
 *
 * @param array $owner Inhaber.
 * @return string|false Ablaufdatum des belasteten Postens oder false ohne gültiges Guthaben.
 */
function tourney_owner_reserve_tournament( array $owner ) {
    $profile = tourney_owner_get_profile( $owner );
    $expires = tourney_credit_take( $profile['lots'] );
    if ( $expires === false ) {
        return false;
    }
    unset( $profile['available'] );
    $profile['executed'] += 1;
    tourney_owner_update_profile( $owner, $profile );
    return $expires;
}

/**
 * Gibt ein reserviertes Turnier an den Inhaber zurück.
 *
 * @param array  $owner   Inhaber.
 * @param string $expires Ablaufdatum des belasteten Postens.
 * @return void
 */
function tourney_owner_refund_tournament( array $owner, $expires ) {
    $profile = tourney_owner_get_profile( $owner );
    $profile['lots'][] = array( 'remaining' => 1, 'expires' => (string) $expires );
    unset( $profile['available'] );
    $profile['executed'] = max( 0, $profile['executed'] - 1 );
    tourney_owner_update_profile( $owner, $profile );
}

/**
 * Bucht einen Kauf beim Kontingent-Inhaber eines Benutzers (Verein bzw. Benutzer).
 *
 * @param int         $user_id Käufer.
 * @param int         $count   Anzahl Turniere.
 * @param float       $price   Preis.
 * @param string|null $date    yyyymmddhhmm, Default jetzt.
 * @return void
 */
function tourney_purchase_for_user( $user_id, $count, $price = 0.0, $date = null ) {
    $owner = tourney_credit_owner( $user_id, true );
    if ( $owner['type'] === 'user' ) {
        tourney_user_profile_add_purchase( $user_id, $count, $price, $date );
        return;
    }
    $count   = max( 1, intval( $count ) );
    $date    = empty( $date ) ? gmdate( 'YmdHi' ) : (string) $date;
    $profile = tourney_club_get_profile( $owner['id'] );
    $bought  = DateTime::createFromFormat( 'YmdHi', substr( $date, 0, 12 ) ) ?: new DateTime();
    $profile['lots'][]    = array( 'remaining' => $count, 'expires' => $bought->modify( '+' . TOURNEY_CREDIT_VALID_YEARS . ' years' )->format( 'Y-m-d' ) );
    $profile['history'][] = array( 'date' => $date, 'count' => $count, 'price' => floatval( $price ) );
    unset( $profile['available'] );
    tourney_club_update_profile( $owner['id'], $profile );
}

/**
 * Darf der Benutzer ein Turnier anlegen (Lizenz oder Guthaben des Inhabers, Administrator/Redakteur immer)?
 *
 * @param WP_User $user Benutzer.
 * @return bool
 */
function tourney_user_can_create_tourney( $user ) {
    if ( tourney_is_admin_or_editor( $user ) ) {
        return true;
    }
    $owner = tourney_booking_owner( $user->ID );
    return tourney_owner_license_valid( $owner ) || tourney_owner_get_profile( $owner )['available'] > 0;
}

// ---------------------------------------------------------------------------------------------------------------
// Kurzname und Parent der Turniere
// ---------------------------------------------------------------------------------------------------------------

/**
 * Prüft einen Kurznamen.
 *
 * @param string $name    Kurzname.
 * @param int    $user_id Eigener Benutzer (eigener Kurzname gilt nicht als vergeben).
 * @return string Fehlercode ("" = in Ordnung): shortname_short, shortname_taken.
 */
function tourney_shortname_error( $name, $user_id = 0 ) {
    $name = trim( (string) $name );
    $slug = sanitize_title( $name );
    if ( mb_strlen( $name ) < TOURNEY_SHORTNAME_MIN || strlen( $slug ) < TOURNEY_SHORTNAME_MIN ) {
        return 'shortname_short';
    }
    if ( get_posts( array( 'name' => $slug, 'post_type' => 'tourney', 'post_parent' => 0, 'post_status' => 'any', 'posts_per_page' => 1, 'fields' => 'ids' ) ) ) {
        return 'shortname_taken';
    }
    $users = get_users( array( 'meta_key' => 'tourney_shortname_slug', 'meta_value' => $slug, 'number' => 1, 'fields' => 'ID' ) );
    if ( $users && (int) $users[0] !== (int) $user_id ) {
        return 'shortname_taken';
    }
    // Benutzernamen (Parent älterer Konten ohne Kurzname) und Vereine ohne Turniere
    foreach ( array( get_user_by( 'login', $slug ), get_user_by( 'slug', $slug ) ) as $u ) {
        if ( $u && (int) $u->ID !== (int) $user_id ) {
            return 'shortname_taken';
        }
    }
    foreach ( get_users( array( 'meta_key' => 'tourney_organizer', 'fields' => 'ID' ) ) as $uid ) {
        if ( sanitize_title( (string) get_user_meta( $uid, 'tourney_organizer', true ) ) === $slug ) {
            return 'shortname_taken';
        }
    }
    return '';
}

/**
 * Erzeugt einen neutralen, noch nicht vergebenen Kurznamen: "t-" und 8 Zeichen ohne verwechselbare (0/o, 1/l/i).
 *
 * @return string Kurzname.
 */
function tourney_generate_shortname() {
    $chars = 'abcdefghjkmnpqrstuvwxyz23456789';
    do {
        $code = 't-';
        for ( $i = 0; $i < 8; $i++ ) {
            $code .= $chars[ random_int( 0, strlen( $chars ) - 1 ) ];
        }
    } while ( tourney_shortname_error( $code ) !== '' );
    return $code;
}

/**
 * Vergibt einem Benutzer ohne Kurznamen einen neutralen Code.
 *
 * @param int $user_id Benutzer-ID.
 * @return string Kurzname.
 */
function tourney_user_assign_shortname( $user_id ) {
    $short = (string) get_user_meta( $user_id, 'tourney_shortname', true );
    if ( $short === '' ) {
        $short = tourney_generate_shortname();
        tourney_user_set_shortname( $user_id, $short );
    }
    return $short;
}

/**
 * Setzt den Kurznamen eines Benutzers (ohne Prüfung, siehe tourney_shortname_error).
 *
 * @param int    $user_id Benutzer-ID.
 * @param string $name    Kurzname.
 * @return void
 */
function tourney_user_set_shortname( $user_id, $name ) {
    $name = sanitize_text_field( trim( (string) $name ) );
    update_user_meta( $user_id, 'tourney_shortname', $name );
    update_user_meta( $user_id, 'tourney_shortname_slug', sanitize_title( $name ) );
    delete_user_meta( $user_id, 'tourney_needs_shortname' );
}

/**
 * Name, unter dem die Turniere eines Benutzers angelegt werden: Verein > Kurzname > Benutzername.
 *
 * @param WP_User $user Benutzer.
 * @return string Name.
 */
function tourney_user_parent_name( $user ) {
    $org = (string) get_user_meta( $user->ID, 'tourney_organizer', true );
    if ( $org !== '' ) {
        return $org;
    }
    $short = (string) get_user_meta( $user->ID, 'tourney_shortname', true );
    if ( $short !== '' ) {
        return $short;
    }
    // Konten aus der Zeit der Kurzname-Abfrage (Google-Login 1.5.15/1.5.16): jetzt automatisch vergeben
    if ( get_user_meta( $user->ID, 'tourney_needs_shortname', true ) ) {
        return tourney_user_assign_shortname( $user->ID );
    }
    return (string) $user->user_login;
}

// ---------------------------------------------------------------------------------------------------------------
// REST: Mitglieder (Vereins-Admin), Vereine und Umbenennen (Administrator)
// ---------------------------------------------------------------------------------------------------------------

if ( TOURNEY_FWS ) add_action( 'rest_api_init', function () {
    register_rest_route( 'tourney/v1', '/org/members', array(
        'methods'             => 'GET',
        'callback'            => 'tourney_api_org_members',
        'permission_callback' => function () { return tourney_user_is_org_master( get_current_user_id() ); },
    ) );
    register_rest_route( 'tourney/v1', '/org/member', array(
        'methods'             => 'POST',
        'callback'            => 'tourney_api_org_member',
        'permission_callback' => function () { return tourney_user_is_org_master( get_current_user_id() ); },
    ) );
    register_rest_route( 'tourney/v1', '/admin/clubs', array(
        'methods'             => 'GET',
        'callback'            => 'tourney_api_admin_clubs',
        'permission_callback' => 'tourney_api_admin_permissions_check',
    ) );
    register_rest_route( 'tourney/v1', '/admin/club', array(
        'methods'             => 'POST',
        'callback'            => 'tourney_api_admin_club_update',
        'permission_callback' => 'tourney_api_admin_permissions_check',
    ) );
    register_rest_route( 'tourney/v1', '/admin/rename-club', array(
        'methods'             => 'POST',
        'callback'            => 'tourney_api_admin_rename_club',
        'permission_callback' => function () { return current_user_can( 'manage_options' ); },
    ) );
} );

/**
 * GET org/members: Mitglieder des eigenen Vereins.
 *
 * @return array Liste von ['user_id', 'username', 'email', 'master'].
 */
function tourney_api_org_members() {
    $org   = (string) get_user_meta( get_current_user_id(), 'tourney_organizer', true );
    $users = get_users( array( 'meta_key' => 'tourney_organizer', 'meta_value' => $org, 'orderby' => 'user_email' ) );
    $list  = array();
    foreach ( $users as $u ) {
        $list[] = array(
            'user_id'  => (int) $u->ID,
            'username' => (string) $u->user_login,
            'email'    => (string) $u->user_email,
            'master'   => get_user_meta( $u->ID, 'tourney_org_master', true ) === '1',
        );
    }
    return $list;
}

/**
 * POST org/member {email, action: add|remove}: Turnier-Admin in den eigenen Verein aufnehmen bzw. entfernen.
 *
 * Aufnehmen nur bei Turnier-Admins ohne Verein, entfernen nur bei Mitgliedern des eigenen Vereins, die nicht
 * Vereins-Admin sind; Administratoren und Redakteure nie. Abgewiesene Anfragen erhalten dieselbe Antwort wie
 * unbekannte Adressen (keine Auskunft, ob ein Konto existiert).
 *
 * @param WP_REST_Request $request Anfrage.
 * @return array|WP_Error
 */
function tourney_api_org_member( WP_REST_Request $request ) {
    $params = $request->get_json_params();
    $action = (string) ( $params['action'] ?? '' );
    $email  = sanitize_email( (string) ( $params['email'] ?? '' ) );
    $me     = get_current_user_id();
    $org    = (string) get_user_meta( $me, 'tourney_organizer', true );
    $denied = Tourney_Api_Helper::error( 'member_not_possible', __( 'Not possible for this address.', 'joroli-tournament-organizer' ), '', 'tourney_api_org_member', Tourney_Http_Status::BAD_REQUEST );

    $user = $email ? get_user_by( 'email', $email ) : false;
    if ( ! $user || (int) $user->ID === $me || tourney_is_admin_or_editor( $user )
         || ! in_array( 'tourney_admin', (array) $user->roles, true ) ) {
        return $denied;
    }
    $current = (string) get_user_meta( $user->ID, 'tourney_organizer', true );
    if ( $action === 'add' ) {
        if ( $current !== '' ) {
            return $denied;
        }
        $moved = tourney_get_user_profile( $user->ID )['available'];
        tourney_user_set_club( $user->ID, $org );
        tourney_org_member_mail( $user, $org, 'add', $moved );
    } elseif ( $action === 'remove' ) {
        if ( $current !== $org || get_user_meta( $user->ID, 'tourney_org_master', true ) === '1' ) {
            return $denied;
        }
        tourney_user_set_club( $user->ID, '' );
        tourney_org_member_mail( $user, $org, 'remove', 0 );
    } else {
        return Tourney_Api_Helper::error( 'invalid_action', 'action muss add oder remove sein.', '', 'tourney_api_org_member', Tourney_Http_Status::BAD_REQUEST );
    }
    return array( 'success' => true, 'members' => tourney_api_org_members() );
}

/**
 * Benachrichtigt ein Konto, dass es in einen Verein aufgenommen bzw. daraus entfernt wurde (Deutsch und Englisch).
 *
 * @param WP_User $user   Betroffenes Konto.
 * @param string  $club   Verein.
 * @param string  $action "add" oder "remove".
 * @param int     $moved  Beim Aufnehmen auf den Verein übertragenes Kontingent.
 * @return void
 */
function tourney_org_member_mail( $user, $club, $action, $moved ) {
    $by = wp_get_current_user()->user_email;
    if ( $action === 'add' ) {
        $subject = "Turnier-Service: Aufnahme in den Verein „{$club}“ / added to club";
        $body    = "Hallo,\n\n{$by} hat Ihr Konto in den Verein „{$club}“ aufgenommen. Sie können jetzt alle Turniere des Vereins bearbeiten; neue Turniere nutzen das gemeinsame Kontingent des Vereins."
                 . ( $moved > 0 ? " Ihr bisheriges Kontingent ({$moved} Turniere) wurde auf den Verein übertragen." : '' )
                 . "\nFalls Sie das nicht wünschen, wenden Sie sich bitte an den Verein oder an uns.\n\n"
                 . "Hello,\n\n{$by} has added your account to the club \"{$club}\". You can now edit all tournaments of the club; new tournaments use the club's shared quota."
                 . ( $moved > 0 ? " Your previous quota ({$moved} tournaments) has been transferred to the club." : '' )
                 . "\nIf you did not want this, please contact the club or us.\n";
    } else {
        $subject = "Turnier-Service: aus dem Verein „{$club}“ entfernt / removed from club";
        $body    = "Hallo,\n\n{$by} hat Ihr Konto aus dem Verein „{$club}“ entfernt. Turniere des Vereins können Sie nicht mehr bearbeiten.\n\n"
                 . "Hello,\n\n{$by} has removed your account from the club \"{$club}\". You can no longer edit the club's tournaments.\n";
    }
    wp_mail( $user->user_email, $subject, $body );
}

/**
 * GET admin/clubs: alle Vereine mit Kontingent, Lizenz und Anzahl Mitglieder.
 *
 * @return array
 */
function tourney_api_admin_clubs() {
    $list = array();
    foreach ( tourney_clubs_list() as $c ) {
        $members = get_users( array( 'meta_key' => 'tourney_organizer', 'meta_value' => $c['name'], 'fields' => 'ID' ) );
        $list[]  = $c + array(
            'members'       => count( $members ),
            'user_profile'  => tourney_club_get_profile( $c['id'] ),
            'license_until' => tourney_club_license_until( $c['id'] ),
        );
    }
    return $list;
}

/**
 * POST admin/club {club_id, available?, executed?, license_until?}: Vereinskontingent bzw. -lizenz setzen.
 *
 * @param WP_REST_Request $request Anfrage.
 * @return array|WP_Error
 */
function tourney_api_admin_club_update( WP_REST_Request $request ) {
    $p  = (array) $request->get_json_params();
    $id = intval( $p['club_id'] ?? 0 );
    $post = $id > 0 ? get_post( $id ) : null;
    if ( ! $post || $post->post_type !== 'tourney' || (int) $post->post_parent !== 0 ) {
        return Tourney_Api_Helper::error( 'club_not_found', __( 'Club not found.', 'joroli-tournament-organizer' ), '', 'tourney_api_admin_club_update', Tourney_Http_Status::NOT_FOUND );
    }
    tourney_owner_apply_edit( array( 'type' => 'club', 'id' => $id ), $p );
    return array( 'success' => true, 'user_profile' => tourney_club_get_profile( $id ), 'license_until' => tourney_club_license_until( $id ) );
}

/**
 * Benennt einen Verein um (nur WordPress-Administrator): Titel und Slug des Vereins-Posts, Organizer der Turniere und
 * der Mitglieder; alte Turnier-URLs werden weitergeleitet (Option tourney_club_redirects).
 *
 * @param int    $club_id  Vereins-Post.
 * @param string $new_name Neuer Name.
 * @return true|string true oder Fehlercode (club_not_found, club_name_taken, club_name_invalid).
 */
function tourney_rename_club( $club_id, $new_name ) {
    $post     = get_post( $club_id );
    $new_name = sanitize_text_field( trim( (string) $new_name ) );
    $new_slug = sanitize_title( $new_name );
    if ( ! $post || $post->post_type !== 'tourney' || (int) $post->post_parent !== 0 ) {
        return 'club_not_found';
    }
    if ( $new_slug === '' ) {
        return 'club_name_invalid';
    }
    $other = tourney_club_post( $new_name );
    if ( $other && (int) $other->ID !== (int) $club_id ) {
        return 'club_name_taken';
    }
    $old_name = (string) $post->post_title;
    $old_slug = (string) $post->post_name;
    wp_update_post( array( 'ID' => $club_id, 'post_title' => $new_name, 'post_name' => $new_slug ) );

    // Turniere des Vereins (Kinder und Turniere mit diesem Organizer)
    $children = get_posts( array( 'post_type' => 'tourney', 'post_parent' => $club_id, 'post_status' => 'any', 'posts_per_page' => -1, 'fields' => 'ids' ) );
    $by_org   = get_posts( array( 'post_type' => 'tourney', 'meta_key' => 'tourney_organizer', 'meta_value' => $old_name, 'post_status' => 'any', 'posts_per_page' => -1, 'fields' => 'ids' ) );
    foreach ( array_unique( array_merge( $children, $by_org ) ) as $tid ) {
        if ( get_post_meta( $tid, 'tourney_organizer', true ) === $old_name ) {
            update_post_meta( $tid, 'tourney_organizer', $new_name );
        }
    }
    foreach ( get_users( array( 'meta_key' => 'tourney_organizer', 'meta_value' => $old_name, 'fields' => 'ID' ) ) as $uid ) {
        update_user_meta( $uid, 'tourney_organizer', $new_name );
    }

    if ( $old_slug !== $new_slug ) {
        $map = (array) get_option( 'tourney_club_redirects', array() );
        foreach ( $map as $from => $to ) {
            if ( $to === $old_slug ) {
                $map[ $from ] = $new_slug;   // Ketten auflösen
            }
        }
        $map[ $old_slug ] = $new_slug;
        unset( $map[ $new_slug ] );
        update_option( 'tourney_club_redirects', $map, false );
    }
    return true;
}

/**
 * POST admin/rename-club {club_id, name}.
 *
 * @param WP_REST_Request $request Anfrage.
 * @return array|WP_Error
 */
function tourney_api_admin_rename_club( WP_REST_Request $request ) {
    $p   = (array) $request->get_json_params();
    $res = tourney_rename_club( intval( $p['club_id'] ?? 0 ), (string) ( $p['name'] ?? '' ) );
    if ( $res !== true ) {
        return Tourney_Api_Helper::error( $res, __( 'Renaming is not possible.', 'joroli-tournament-organizer' ), '', 'tourney_api_admin_rename_club', Tourney_Http_Status::BAD_REQUEST );
    }
    return array( 'success' => true, 'clubs' => tourney_api_admin_clubs() );
}

/**
 * Leitet Turnier-URLs eines umbenannten Vereins weiter (/tourney/<alt>/… → /tourney/<neu>/…).
 *
 * @return void
 */
function tourney_club_redirect() {
    if ( ! is_404() ) {
        return;
    }
    $map  = (array) get_option( 'tourney_club_redirects', array() );
    $path = trim( (string) wp_parse_url( esc_url_raw( wp_unslash( $_SERVER['REQUEST_URI'] ?? '' ) ), PHP_URL_PATH ), '/' );
    $seg  = explode( '/', $path );
    if ( count( $seg ) >= 2 && $seg[0] === 'tourney' && isset( $map[ $seg[1] ] ) ) {
        $seg[1] = $map[ $seg[1] ];
        $query  = (string) wp_parse_url( esc_url_raw( wp_unslash( $_SERVER['REQUEST_URI'] ?? '' ) ), PHP_URL_QUERY );
        wp_safe_redirect( home_url( '/' . implode( '/', $seg ) . '/' ) . ( $query !== '' ? '?' . $query : '' ), 301 );
        exit;
    }
}
if ( TOURNEY_FWS ) {
    add_action( 'template_redirect', 'tourney_club_redirect' );
}
