<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Hält $_COOKIE in der laufenden Anfrage synchron mit den gerade gesetzten Anmelde-Cookies.
 * wp_create_nonce() berechnet den Nonce mit dem Sitzungs-Token aus $_COOKIE; ohne diesen Abgleich
 * wäre der in der Login-Antwort gelieferte Nonce ungültig (rest_cookie_invalid_nonce).
 *
 * @param string $logged_in_cookie Wert des neuen logged_in-Cookies.
 */
add_action('set_logged_in_cookie', function ($logged_in_cookie) {
    $_COOKIE[LOGGED_IN_COOKIE] = $logged_in_cookie;
});

/**
 * Entfernt beim Abmelden das logged_in-Cookie auch aus $_COOKIE der laufenden Anfrage,
 * damit der in der Logout-Antwort gelieferte Nonce für den anonymen Benutzer gilt.
 */
add_action('clear_auth_cookie', function () {
    unset($_COOKIE[LOGGED_IN_COOKIE]);
});

// Registrierung des API-Endpunkts
// Permalink Einstellungen auf Beiträge setzen, damit die REST API funktioniert
add_action('rest_api_init', function () {
    register_rest_route('tourney/v1', '/user/', [
        'methods'  => 'GET',
        'callback' => 'tourney_api_callback_user',
        'permission_callback' => 'tourney_api_create_get_permissions_check' 
    ]);

    // Endpunkt: LOGOUT
    register_rest_route('tourney/v1', '/auth/logout', array(
        'methods' => 'POST',
        'callback' => 'tourney_api_logout_handler',
        'permission_callback' => 'is_user_logged_in', // nur mit gültigem Nonce (Cookie-Anmeldung), kein Abmelden per fremder Seite
    ));

    // Eigene Konten (Login, Registrierung, Bestätigung) nur auf der Website; im Embed-Plugin meldet man sich
    // über WordPress an (wp-login.php)
    if (TOURNEY_FWS) {
        register_rest_route('tourney/v1', '/auth/login', array(
            'methods' => 'POST',
            'callback' => 'tourney_api_login_handler',
            'permission_callback' => '__return_true', // öffentlich: Anmeldung (Turnstile nach Fehlversuchen)
        ));
        register_rest_route('tourney/v1', '/auth/register', array(
            'methods' => 'POST',
            'callback' => 'tourney_api_register_user',
            'permission_callback' => '__return_true', // öffentlich: Registrierung (Turnstile)
        ));
        register_rest_route('tourney/v1', '/auth/verify', array(
            'methods' => 'POST',
            'callback' => 'tourney_api_verify_handler',
            'permission_callback' => '__return_true', // öffentlich: Bestätigung der E-Mail-Adresse über geheimen Hash
        ));
    }

    // Endpunkte der Management-Seite (Benutzer, UserProfile, Payhip-Käufe) nur bei Full Web Site
    if (TOURNEY_FWS) {
        // Endpunkt: ADMIN USER SEARCH
        register_rest_route('tourney/v1', '/admin/users', array(
            'methods' => 'GET',
            'callback' => 'tourney_api_admin_search_users',
            'permission_callback' => 'tourney_api_admin_permissions_check',
        ));

        // Endpunkt: ADMIN UPDATE USER PROFILE
        register_rest_route('tourney/v1', '/admin/update_user_profile', array(
            'methods' => 'POST',
            'callback' => 'tourney_api_admin_update_user_profile',
            'permission_callback' => 'tourney_api_admin_permissions_check',
        ));

        // Endpunkt: ADMIN GET UNMATCHED PURCHASES
        register_rest_route('tourney/v1', '/admin/unmatched_purchases', array(
            'methods' => 'GET',
            'callback' => 'tourney_api_admin_get_unmatched_purchases',
            'permission_callback' => 'tourney_api_admin_permissions_check',
        ));

        // Endpunkt: ADMIN ASSIGN UNMATCHED PURCHASE
        register_rest_route('tourney/v1', '/admin/assign_unmatched_purchase', array(
            'methods' => 'POST',
            'callback' => 'tourney_api_admin_assign_unmatched_purchase',
            'permission_callback' => 'tourney_api_admin_permissions_check',
        ));
    }
});

/**
 * Prüft, ob sich ein Konto anmelden darf (gilt für alle Anmeldewege: Passwort, Passkey).
 *
 * @param int $user_id WordPress-Benutzer-ID.
 * @return WP_Error|null Fehler bei unbestätigter E-Mail-Adresse bzw. fehlender Freigabe, sonst null.
 */
function tourney_login_status_error($user_id) {
    $status = get_user_meta($user_id, 'tourney_status', true);
    if ($status === 'email_pending') {
        return new WP_Error('pending_email', __( 'Please confirm your email address first (link in the welcome email).', 'joroli-tournament-organizer' ), array('status' => 403));
    }
    if ($status === 'organizer_pending') {
        return new WP_Error('pending_approval', __( 'Your account has not been approved by the administrator yet.', 'joroli-tournament-organizer' ), array('status' => 403));
    }
    return null;
}

function tourney_api_login_handler($request) {
    $params = $request->get_json_params();

    $email = trim($params['email'] ?? '');
    $password = $params['password'] ?? '';
    $ip = tourney_client_ip() ?: '127.0.0.1';

    $ip_fails_key = 'tourney_login_fails_ip_' . md5($ip);
    $ip_lockout_key = 'tourney_login_lockout_ip_' . md5($ip);

    // 1. IP Throttling & Account Lockout (Nach 5 Fehllogins: 5 Minuten temporäre Sperre)
    if (get_transient($ip_lockout_key)) {
        return new WP_Error(
            'account_locked',
            __( 'Too many failed login attempts. Your access has been temporarily blocked for 5 minutes.', 'joroli-tournament-organizer' ),
            array('status' => 429)
        );
    }

    $ip_fails = (int) get_transient($ip_fails_key);
    $user_fails = 0;
    $user_obj = null;
    if (!empty($email) && strpos($email, '@') !== false) {
        $user_obj = get_user_by('email', $email);
        if ($user_obj) {
            $user_fails = (int) get_user_meta($user_obj->ID, 'tourney_login_fails_count', true);
        }
    }

    $max_fails_before_captcha = 3;
    $requires_captcha = ($ip_fails >= $max_fails_before_captcha || $user_fails >= $max_fails_before_captcha);

    // 2. Dynamisches Risk-Based Captcha (Erst nach >= 3 Fehllogins erforderlich)
    $turnstile_key = tourney_turnstile('key');
    if (!empty($turnstile_key) && $requires_captcha) {
        $token = $params['turnstileToken'] ?? '';
        $secret_key = tourney_turnstile('secret');
        
        if (empty($token) || empty($secret_key)) {
            return new WP_Error(
                'captcha_required',
                __( 'Because of several failed login attempts, a security check (captcha) is required.', 'joroli-tournament-organizer' ),
                array('status' => 403, 'require_captcha' => true)
            );
        }

        // phpcs:ignore PluginCheck.CodeAnalysis.Offloading.OffloadedContent -- serverseitiger API-Aufruf (Turnstile siteverify), lädt kein Asset; dokumentiert in readme.txt "External services"
        $response = wp_remote_post('https://challenges.cloudflare.com/turnstile/v0/siteverify', [
            'body' => [
                'secret'   => $secret_key,
                'response' => $token,
                'remoteip' => $ip
            ]
        ]);
        
        $body = json_decode(wp_remote_retrieve_body($response), true);
        if (empty($body['success']) || $body['success'] !== true) {
            return new WP_Error(
                'bot_detected',
                __( 'Security check failed. Please confirm that you are human.', 'joroli-tournament-organizer' ),
                array('status' => 403, 'require_captcha' => true)
            );
        }
    }

    if ( empty($email) || empty($password) ) {
        return new WP_Error('missing_params', __( 'Email and password are required.', 'joroli-tournament-organizer' ), array('status' => 400));
    }

    // Beim Login nur E-Mail-Adresse zulassen
    if (strpos($email, '@') === false) {
        return new WP_Error('login_failed', __( 'Please log in with your email address.', 'joroli-tournament-organizer' ), array('status' => 403));
    }

    // 1. Benutzer suchen nur per E-Mail
    if (!$user_obj) {
        $user_obj = get_user_by('email', $email);
    }

    if (!$user_obj) {
        $new_ip_fails = $ip_fails + 1;
        set_transient($ip_fails_key, $new_ip_fails, 15 * MINUTE_IN_SECONDS);
        if ($new_ip_fails >= 5) {
            set_transient($ip_lockout_key, true, 5 * MINUTE_IN_SECONDS);
            return new WP_Error('account_locked', __( 'Too many failed login attempts. Access blocked for 5 minutes.', 'joroli-tournament-organizer' ), array('status' => 429));
        }
        $req_cap = ($new_ip_fails >= 3);
        return new WP_Error(
            $req_cap ? 'login_failed_captcha' : 'login_failed',
            __( 'Invalid email address or password.', 'joroli-tournament-organizer' ),
            array('status' => 403, 'require_captcha' => $req_cap)
        );
    }

    // 2. Status prüfen, bevor wir den eigentlichen Login versuchen
    $status_error = tourney_login_status_error($user_obj->ID);
    if ($status_error) {
        return $status_error;
    }

    // 3. Login Versuch
    $creds = array(
        'user_login'    => $user_obj->user_login,
        'user_password' => $password,
        'remember'      => true
    );

    $user = wp_signon($creds, false);

    if (is_wp_error($user)) {
        $new_ip_fails = $ip_fails + 1;
        $new_user_fails = $user_fails + 1;
        set_transient($ip_fails_key, $new_ip_fails, 15 * MINUTE_IN_SECONDS);
        update_user_meta($user_obj->ID, 'tourney_login_fails_count', $new_user_fails);

        if ($new_ip_fails >= 5 || $new_user_fails >= 5) {
            set_transient($ip_lockout_key, true, 5 * MINUTE_IN_SECONDS);
            return new WP_Error('account_locked', __( 'Too many failed login attempts. Access blocked for 5 minutes.', 'joroli-tournament-organizer' ), array('status' => 429));
        }

        $req_cap = ($new_ip_fails >= 3 || $new_user_fails >= 3);
        return new WP_Error(
            $req_cap ? 'login_failed_captcha' : 'login_failed',
            __( 'Invalid email address or password.', 'joroli-tournament-organizer' ),
            array('status' => 403, 'require_captcha' => $req_cap)
        );
    }

    // Erfolgreicher Login: Fehllogin-Zähler zurücksetzen
    delete_transient($ip_fails_key);
    delete_transient($ip_lockout_key);
    delete_user_meta($user->ID, 'tourney_login_fails_count');

    // EXPLIZIT: Cookies für die gesamte Domain setzen
    wp_set_current_user($user->ID);
    wp_set_auth_cookie($user->ID, true);

    return array(
        'status' => 'success', 
        'message' => 'Login erfolgreich',
        'nonce' => wp_create_nonce('wp_rest')
    );
}

function tourney_api_logout_handler() {
    wp_logout();
    return array(
        'status' => 'success',
        'message' => 'Erfolgreich abgemeldet.',
        'nonce' => wp_create_nonce('wp_rest')
    );
}

function tourney_normalize_username($email) {
    $parts = explode('@', $email);
    $local_part = $parts[0];
    $subparts = explode('.', $local_part);
    $capitalized = array_map('ucfirst', $subparts);
    return implode('', $capitalized);
}

function tourney_api_register_user($request) {
    $params = $request->get_json_params() ?: array();

    // Cloudflare Turnstile Verifizierung
    $turnstile_key = tourney_turnstile('key');
    if (!empty($turnstile_key)) {
        $token = $params['turnstileToken'] ?? '';
        $secret_key = tourney_turnstile('secret');
        
        if (empty($token) || empty($secret_key)) {
            return new WP_Error('turnstile_failed', __( 'Security check failed (missing token).', 'joroli-tournament-organizer' ), array('status' => 403));
        }

        // phpcs:ignore PluginCheck.CodeAnalysis.Offloading.OffloadedContent -- serverseitiger API-Aufruf (Turnstile siteverify), lädt kein Asset; dokumentiert in readme.txt "External services"
        $response = wp_remote_post('https://challenges.cloudflare.com/turnstile/v0/siteverify', [
            'body' => [
                'secret'   => $secret_key,
                'response' => $token,
                'remoteip' => tourney_client_ip()
            ]
        ]);
        
        $body = json_decode(wp_remote_retrieve_body($response), true);
        if (empty($body['success']) || $body['success'] !== true) {
            return new WP_Error('bot_detected', __( 'Please confirm that you are human.', 'joroli-tournament-organizer' ), array('status' => 403));
        }
    }

    // E-Mail-Adresse ist Pflicht (Benutzername, Bestätigungsmail)
    $email = sanitize_email($params['email'] ?? '');
    if (!is_email($email)) {
        return new WP_Error('invalid_email', __( 'Please enter a valid email address.', 'joroli-tournament-organizer' ), array('status' => 400));
    }
    $username = tourney_normalize_username($email);
    $base_username = $username;
    $suffix = 1;
    while (username_exists($username)) {
        $username = $base_username . $suffix;
        $suffix++;
    }

    // Passwort generieren falls passwortlose Registrierung gewählt wurde
    $password = !empty($params['password']) ? $params['password'] : wp_generate_password(24, true, true);

    // Jedes neue Konto ist Turnier-Admin mit Kontingent 0 (Organizer/Verein setzt nur der Administrator bzw. Vereins-Admin)
    $user_role = 'tourney_admin';

    $user_id = wp_insert_user(array(
        'user_login' => $username,
        'user_email' => $email,
        'display_name' => $username,
        'nickname'   => $username,
        'user_pass'  => $password,
        'role'       => $user_role
    ));

    if (is_wp_error($user_id)) {
        return new WP_Error('reg_failed', $user_id->get_error_message(), array('status' => 400));
    }

    update_user_meta($user_id, 'tourney_status', 'email_pending');
    tourney_user_assign_shortname($user_id);   // neutraler Code als Adresse der Turniere ohne Verein
    
    $hash = wp_generate_password(32, false);
    update_user_meta($user_id, 'tourney_verify_hash', $hash);

    $verify_page_url = home_url("/verification/?uid=$user_id&hash=$hash");
    
    // Sprache der Oberfläche beim Registrieren (Client: lang); Englisch auch am Konto speichern (get_user_locale),
    // damit spätere Mails (z. B. Passwort zurücksetzen über WordPress) ebenfalls englisch sind
    $lang = ($params['lang'] ?? '') === 'en' ? 'en' : 'de';
    if ($lang === 'en') {
        update_user_meta($user_id, 'locale', 'en_US');
    }
    [$subject, $message] = tourney_reg_mail($username, $verify_page_url, $lang);
    wp_mail($email, $subject, $message);

    // WebAuthn Creation Options generieren, um direkt bei der Registrierung den Fingerabdruck abzufragen
    $webauthn = tourney_get_webauthn();
    $args = $webauthn->getCreateArgs($user_id, $username, $username, 60, true, 'required', false);
    
    // Challenge in Transient speichern
    set_transient('tourney_webauthn_challenge_reg_' . $user_id, bin2hex($webauthn->getChallenge()->getBinaryString()), 10 * MINUTE_IN_SECONDS);

    return array(
        'status' => 'success',
        'message' => 'Registrierung erfolgreich.',
        'user_id' => (string)$user_id,
        'webauthn_args' => json_encode($args)
    );
}

function tourney_api_verify_handler($request) {
    $params = $request->get_json_params();
    $uid = $params['uid'];
    $hash = $params['hash'];
    $saved_hash = get_user_meta($uid, 'tourney_verify_hash', true);

    if ($hash === $saved_hash && !empty($hash)) {
        delete_user_meta($uid, 'tourney_verify_hash');
        // Keine Freigabe durch den Administrator mehr nötig (Kontingent 0); ältere Konten im Status organizer_pending
        // wurden bereits bestätigt und kommen hier nicht mehr an
        update_user_meta($uid, 'tourney_status', 'active');
        // Benutzer nach der erfolgreichen Verifizierung direkt einloggen
        wp_set_current_user($uid);
        wp_set_auth_cookie($uid, true);
        return array(
            'status' => 'success',
            'logged_in' => 'true',
            'message' => __( 'Email address confirmed. You are now logged in.', 'joroli-tournament-organizer' )
        );
    }
    return new WP_Error('verify_failed', __( 'Invalid or expired link.', 'joroli-tournament-organizer' ), array('status' => 403));
}


function tourney_api_create_get_permissions_check( WP_REST_Request $request ) {
    // Prüfen, ob der aktuelle Benutzer die Fähigkeit 'edit_posts' hat
    // Für Administratoren: current_user_can( 'manage_options' )
    // Für Redakteure: current_user_can( 'edit_others_posts' )
    // if ( ! is_user_logged_in() ) {
    //     return Tourney_Api_Helper::error("rest_forbidden_access", "Sie sind nicht berechtigt, Posts zu erstellen.", "", "", Tourney_Http_Status::FORBIDDEN);
    // }
    return true;
}


// Die Callback-Funktion für den Endpunkt
function tourney_api_callback_user($request) {
    $user_id        = 0;
    $username       = '';
    $email          = '';
    $organizer    = '';
    $firstname      = '';
    $lastname       = '';
    $description    = '';
    $avatar_url     = '';
    $roles          = [];

    $has_passkey    = false;
    $allowed_tourneys = 0;
    $quota_owner      = 'user';
    $license_until    = '';
    $shortname        = '';
    $org_master       = false;
    $can_create       = false;
    $user_profile     = array('available' => 0, 'executed' => 0, 'history' => array());
    if ( is_user_logged_in() )  {
        $user_id          = get_current_user_id();
        $current_user     = wp_get_current_user();
        $username         = $current_user->user_login;
        $email            = $current_user->user_email;     
        if (TOURNEY_FWS) {
            $organizer        = get_user_meta($user_id, 'tourney_organizer' , true );
            // Kontingent des Inhabers: Verein bei Mitgliedern, sonst das eigene
            $owner            = tourney_booking_owner($user_id);
            $user_profile     = tourney_owner_get_profile($owner);
            $allowed_tourneys = $user_profile['available'];
            $quota_owner      = $owner['type'];
            $license_until    = tourney_owner_license_until($owner);
            $shortname        = (string) get_user_meta($user_id, 'tourney_shortname', true);
            $org_master       = tourney_user_is_org_master($user_id);
            $can_create       = tourney_user_can_create_tourney($current_user);
        } else {
            // Embed-Plugin: kein Kontingent und kein Verein, es zählt nur das WordPress-Schreibrecht auf die Seite
            $can_create       = current_user_can('edit_posts');
        }
        $firstname        = $current_user->first_name;
        $lastname         = $current_user->last_name;
        $description      = $current_user->description;
        $avatar_url       = get_avatar_url($user_id);
        $roles            = $current_user->roles;
        $keys             = get_user_meta($user_id, 'tourney_webauthn_keys', true) ?: [];
        $has_passkey      = !empty($keys);
    } 

    return [
        'username'         => $username,
        'user_id'          => (int)$user_id,
        'email'            => $email,
        'club'             => $organizer,
        'user_profile'     => $user_profile,
        'allowed_tourneys' => (int)$allowed_tourneys,
        'firstname'        => $firstname,
        'lastname'         => $lastname,
        'description'      => $description,
        'avatar_url'       => $avatar_url,
        'roles'            => array_values($roles), // Ensure numeric array for JSON
        'has_passkey'      => $has_passkey,
        'quota_owner'      => $quota_owner,      // 'club' (Vereinskontingent) oder 'user'
        'license_until'    => $license_until,
        'shortname'        => $shortname,
        'org_master'       => $org_master,
        'can_create'       => $can_create,
        'time'             => current_time('mysql'),
    ];
}


/**
 * Text der Mail nach der Registrierung (Link zum Bestätigen der E-Mail-Adresse).
 *
 * @param string $username Benutzername.
 * @param string $link     Bestätigungslink.
 * @param string $lang     "de" oder "en".
 * @return array{0: string, 1: string} Betreff und Text.
 */
function tourney_reg_mail($username, $link, $lang) {
    $site = wp_specialchars_decode(get_bloginfo('name'), ENT_QUOTES);
    if ($lang === 'en') {
        return ["$site – Please confirm your email address",
            "Hello $username,\n\n"
            . "thank you for registering at $site.\n"
            . "Please open this link to confirm your email address and activate your account:\n\n$link\n\n"
            . "If you did not register, you can ignore this email.\n"];
    }
    return ["$site – Bitte E-Mail-Adresse bestätigen",
        "Hallo $username,\n\n"
        . "vielen Dank für Ihre Registrierung bei $site.\n"
        . "Bitte öffnen Sie diesen Link, um Ihre E-Mail-Adresse zu bestätigen und Ihr Konto freizuschalten:\n\n$link\n\n"
        . "Falls Sie sich nicht registriert haben, ignorieren Sie diese E-Mail.\n"];
}

/**
 * Permission check callback for admin endpoints.
 *
 * @param WP_REST_Request $request
 * @return bool|WP_Error
 */
function tourney_api_admin_permissions_check( WP_REST_Request $request ) {
    $current_user = wp_get_current_user();
    if ( ! $current_user || ! $current_user->exists() ) {
        return new WP_Error( 'rest_not_logged_in', __( 'You are not logged in.', 'joroli-tournament-organizer' ), array( 'status' => 401 ) );
    }
    if ( ! tourney_is_admin_or_editor( $current_user ) ) {
        return new WP_Error( 'rest_forbidden', __( 'You do not have administrator permissions.', 'joroli-tournament-organizer' ), array( 'status' => 403 ) );
    }
    return true;
}

/**
 * REST API Callback: Searches users for admin management.
 *
 * @param WP_REST_Request $request
 * @return WP_REST_Response|WP_Error
 */
function tourney_api_admin_search_users( WP_REST_Request $request ) {
    $query_param = sanitize_text_field( $request->get_param( 'query' ) ?? '' );
    $args = array(
        'number'  => 50,
        'orderby' => 'display_name',
        'order'   => 'ASC',
    );

    if ( ! empty( $query_param ) ) {
        $args['search'] = '*' . $query_param . '*';
        $args['search_columns'] = array( 'user_login', 'user_email', 'user_nicename', 'display_name' );
    }

    $user_query = new WP_User_Query( $args );
    $users = $user_query->get_results();
    $result = array();

    foreach ( (array) $users as $u ) {
        if ( ! $u || ! ( $u instanceof WP_User ) ) {
            continue;
        }
        $result[] = tourney_admin_user_info( $u );
    }

    return rest_ensure_response( $result );
}

/**
 * Benutzerdaten für die Management-Seite; Kontingent und Lizenz des Inhabers (Verein bei Mitgliedern).
 *
 * @param WP_User $u Benutzer.
 * @return array
 */
function tourney_admin_user_info( $u ) {
    $owner     = tourney_credit_owner( $u->ID );
    $profile   = tourney_owner_get_profile( $owner );
    $organizer = (string) get_user_meta( $u->ID, 'tourney_organizer', true );
    return array(
        'user_id'          => (int) $u->ID,
        'username'         => (string) $u->user_login,
        'email'            => (string) $u->user_email,
        'club'             => $organizer,
        'roles'            => array_values( array_filter( array_map( 'strval', (array) $u->roles ) ) ),
        'user_profile'     => $profile,
        'allowed_tourneys' => (int) $profile['available'],
        'license_until'    => tourney_owner_license_until( $owner ),
        'quota_owner'      => $owner['type'],
        'org_master'       => get_user_meta( $u->ID, 'tourney_org_master', true ) === '1',
        'shortname'        => (string) get_user_meta( $u->ID, 'tourney_shortname', true ),
        // Mitglied: eigenes Restkontingent aus der Zeit vor dem Verein (wird genutzt, wenn der Verein keines hat)
        'own_available'    => $owner['type'] === 'club' ? (int) tourney_get_user_profile( $u->ID )['available'] : 0,
    );
}

/**
 * REST API Callback: Updates UserProfile available/executed count for a given user ID.
 *
 * @param WP_REST_Request $request
 * @return WP_REST_Response|WP_Error
 */
function tourney_api_admin_update_user_profile( WP_REST_Request $request ) {
    $params  = $request->get_json_params();
    $target_user_id = intval( $params['user_id'] ?? 0 );
    if ( $target_user_id <= 0 ) {
        return new WP_Error( 'invalid_user', __( 'Invalid user ID.', 'joroli-tournament-organizer' ), array( 'status' => 400 ) );
    }

    $user = get_userdata( $target_user_id );
    if ( ! $user ) {
        return new WP_Error( 'user_not_found', __( 'User not found.', 'joroli-tournament-organizer' ), array( 'status' => 404 ) );
    }

    // Verein, Vereins-Admin und Kurzname (vor dem Kontingent: Beitritt überträgt das eigene Kontingent)
    $club_changed = false;
    if ( array_key_exists( 'club', (array) $params ) ) {
        $club = sanitize_text_field( (string) $params['club'] );
        if ( $club !== (string) get_user_meta( $target_user_id, 'tourney_organizer', true ) ) {
            if ( ! tourney_user_set_club( $target_user_id, $club ) ) {
                return Tourney_Api_Helper::error( 'club_name_invalid', __( 'The club name is already used as a short name or user name.', 'joroli-tournament-organizer' ), '', 'tourney_api_admin_update_user_profile', Tourney_Http_Status::BAD_REQUEST );
            }
            $club_changed = true;
        }
    }
    if ( array_key_exists( 'org_master', (array) $params ) ) {
        ! empty( $params['org_master'] ) && get_user_meta( $target_user_id, 'tourney_organizer', true ) !== ''
            ? update_user_meta( $target_user_id, 'tourney_org_master', '1' )
            : delete_user_meta( $target_user_id, 'tourney_org_master' );
    }
    if ( array_key_exists( 'shortname', (array) $params ) ) {
        $short = trim( (string) $params['shortname'] );
        if ( $short !== (string) get_user_meta( $target_user_id, 'tourney_shortname', true ) ) {
            $err = $short === '' ? '' : tourney_shortname_error( $short, $target_user_id );
            if ( $err !== '' ) {
                return Tourney_Api_Helper::error( $err, __( 'Short name too short or already taken.', 'joroli-tournament-organizer' ), '', 'tourney_api_admin_update_user_profile', Tourney_Http_Status::BAD_REQUEST );
            }
            if ( $short === '' ) {
                delete_user_meta( $target_user_id, 'tourney_shortname' );
                delete_user_meta( $target_user_id, 'tourney_shortname_slug' );
            } else {
                tourney_user_set_shortname( $target_user_id, $short );
            }
        }
    }

    // Kontingent und Lizenz des Inhabers (Verein bei Mitgliedern, sonst der Benutzer); nach einem Vereinswechsel
    // nicht: die mitgeschickten Werte gehörten zum bisherigen Inhaber
    if ( $club_changed ) {
        return rest_ensure_response( tourney_admin_user_info( get_userdata( $target_user_id ) ) + array(
            'success' => true,
            'message' => __( 'Club changed.', 'joroli-tournament-organizer' ),
        ) );
    }
    tourney_owner_apply_edit( tourney_credit_owner( $target_user_id ), (array) $params );

    return rest_ensure_response( tourney_admin_user_info( get_userdata( $target_user_id ) ) + array(
        'success' => true,
        'message' => 'UserProfile erfolgreich aktualisiert.',
    ) );
}

/**
 * REST API Callback: Returns all unmatched purchases from log file.
 *
 * @param WP_REST_Request $request
 * @return WP_REST_Response
 */
function tourney_api_admin_get_unmatched_purchases( WP_REST_Request $request ) {
    $entries = tourney_get_unmatched_purchases();
    return rest_ensure_response( $entries );
}

/**
 * REST API Callback: Manually assigns an unmatched purchase to a specified target_user_id.
 *
 * @param WP_REST_Request $request
 * @return WP_REST_Response|WP_Error
 */
function tourney_api_admin_assign_unmatched_purchase( WP_REST_Request $request ) {
    $params = $request->get_json_params();
    $target_user_id = intval( $params['target_user_id'] ?? 0 );
    $email = strtolower( trim( $params['email'] ?? '' ) );
    $index = isset( $params['index'] ) ? intval( $params['index'] ) : -1;

    if ( $target_user_id <= 0 ) {
        return new WP_Error( 'invalid_user', __( 'Invalid target user ID.', 'joroli-tournament-organizer' ), array( 'status' => 400 ) );
    }

    $user = get_userdata( $target_user_id );
    if ( ! $user ) {
        return new WP_Error( 'user_not_found', __( 'Target user not found.', 'joroli-tournament-organizer' ), array( 'status' => 404 ) );
    }

    $entries = tourney_get_unmatched_purchases();
    if ( empty( $entries ) ) {
        return new WP_Error( 'no_entries', __( 'There are no unassigned purchases.', 'joroli-tournament-organizer' ), array( 'status' => 404 ) );
    }

    $remaining_entries = array();
    $assigned_entries = array();

    foreach ( $entries as $i => $entry ) {
        if ( ( $index >= 0 && $i === $index ) || ( $index < 0 && ! empty( $email ) && strtolower( trim( $entry['email'] ) ) === $email ) ) {
            tourney_purchase_for_user( $target_user_id, $entry['count'], $entry['price'], $entry['date'] );
            $assigned_entries[] = $entry;
        } else {
            $remaining_entries[] = $entry;
        }
    }

    if ( empty( $assigned_entries ) ) {
        return new WP_Error( 'entry_not_found', __( 'Matching unassigned purchase not found.', 'joroli-tournament-organizer' ), array( 'status' => 404 ) );
    }

    tourney_save_unmatched_purchases( $remaining_entries );
    update_user_meta( $target_user_id, 'tourney_payhip_kauf_status', 'aktiv' );
    update_user_meta( $target_user_id, 'tourney_payhip_last_purchase_date', current_time( 'mysql' ) );
    if ( in_array( 'subscriber', (array) $user->roles, true ) && ! tourney_is_admin_or_editor( $user ) ) {
        $user->set_role( 'tourney_admin' );   // wie beim Kauf über den Webhook
    }

    $updated_profile = tourney_owner_get_profile( tourney_credit_owner( $target_user_id ) );

    return rest_ensure_response( array(
        'success'          => true,
        'target_user_id'   => $target_user_id,
        'user_profile'     => $updated_profile,
        'remaining_count'  => count( $remaining_entries ),
        'message'          => __( 'Purchase assigned to the user.', 'joroli-tournament-organizer' ),
    ) );
}