<?php
/**
 * Anmeldung mit Google (OAuth 2.0 / OpenID Connect, Authorization Code mit PKCE), nur Website-Variante (TOURNEY_FWS).
 *
 * Kein JavaScript von Google: Der Browser verbindet sich erst beim Klick auf „Mit Google anmelden“ mit Google.
 *
 * Ablauf:
 * 1. GET /tourney/v1/auth/google/start?returnUrl=…&lang=…: erzeugt state, nonce und PKCE-Verifier (Transient, an den
 *    Browser gebunden über das Cookie tourney_g_state) und leitet zu accounts.google.com weiter.
 * 2. GET /tourney/v1/auth/google/callback?code=…&state=…: tauscht den Code serverseitig gegen das ID-Token, prüft
 *    iss/aud/exp/nonce/email_verified, sucht bzw. verknüpft bzw. legt das Konto an, meldet an und leitet auf die
 *    Startseite (Erfolg) bzw. auf returnUrl?tourney_google=<Fehlercode> weiter.
 *
 * Konten: zuerst über user_meta tourney_google_sub; sonst über die von Google bestätigte E-Mail-Adresse (Verknüpfung);
 * sonst neues Konto mit Rolle tourney_admin (Kontingent 0), Status active, mit automatisch vergebenem Kurznamen. Ältere Veranstalter-Konten, die noch nicht freigeschaltet sind (organizer_pending), bleiben gesperrt.
 *
 * Konfiguration: Umgebungsvariablen WP_GOOGLE_CLIENT_ID und WP_GOOGLE_CLIENT_SECRET (Docker .env). In der Google Cloud
 * Console muss als Weiterleitungs-URI <home>/wp-json/tourney/v1/auth/google/callback eingetragen sein.
 *
 * Tests (nur Dev, TOURNEY_MAILCATCHER): Ein Code der Form "test:<base64url(JSON-Claims)>" ersetzt den Aufruf bei Google.
 */

/** Gültigkeit eines Anmeldevorgangs (Sekunden). */
const TOURNEY_GOOGLE_TTL = 600;

/**
 * Client-ID aus der Umgebung.
 *
 * @return string Client-ID oder leer (Google-Login aus).
 */
function tourney_google_client_id() {
    return (string) (getenv('WP_GOOGLE_CLIENT_ID') ?: '');
}

/**
 * Google-Login verfügbar (Website-Variante, Client-ID und Client-Secret gesetzt).
 *
 * @return bool
 */
function tourney_google_enabled() {
    return defined('TOURNEY_FWS') && TOURNEY_FWS && tourney_google_client_id() !== '' && getenv('WP_GOOGLE_CLIENT_SECRET');
}

/**
 * Weiterleitungs-URI (muss in der Google Cloud Console eingetragen sein).
 *
 * @return string URL.
 */
function tourney_google_redirect_uri() {
    return rest_url('tourney/v1/auth/google/callback');
}

if (tourney_google_enabled()) {
    add_action('rest_api_init', function () {
        register_rest_route('tourney/v1', '/auth/google/start', [
            'methods'             => 'GET',
            'callback'            => 'tourney_google_start',
            'permission_callback' => '__return_true'
        ]);
        register_rest_route('tourney/v1', '/auth/google/callback', [
            'methods'             => 'GET',
            'callback'            => 'tourney_google_callback',
            'permission_callback' => '__return_true'
        ]);
    });
}

/**
 * Base64url ohne Auffüllzeichen.
 *
 * @param string $bin Binärdaten.
 * @return string Kodierter Text.
 */
function tourney_google_b64url($bin) {
    return rtrim(strtr(base64_encode($bin), '+/', '-_'), '=');
}

/**
 * Leitet weiter und beendet die Anfrage.
 *
 * @param string $url      Ziel.
 * @param bool   $external true nur für die feste Google-Adresse (sonst nur eigene Website).
 * @return void
 */
function tourney_google_redirect($url, $external = false) {
    nocache_headers();
    $external ? wp_redirect($url) : wp_safe_redirect($url);
    exit;
}

/**
 * GET auth/google/start: Weiterleitung zu Google.
 *
 * @param WP_REST_Request $request Query returnUrl, lang.
 * @return void
 */
function tourney_google_start(WP_REST_Request $request) {
    $return = wp_validate_redirect(strtok((string) $request->get_param('returnUrl'), '?#'), home_url('/'));
    if (!preg_match('#^https?://#i', $return)) {
        $return = home_url('/');
    }
    $state    = tourney_google_b64url(random_bytes(24));
    $nonce    = tourney_google_b64url(random_bytes(24));
    $verifier = tourney_google_b64url(random_bytes(48));
    set_transient('tourney_g_' . hash('sha256', $state), [
        'verifier' => $verifier,
        'nonce'    => $nonce,
        'return'   => $return,
    ], TOURNEY_GOOGLE_TTL);
    setcookie('tourney_g_state', $state, [
        'expires'  => time() + TOURNEY_GOOGLE_TTL,
        'path'     => '/',
        'secure'   => is_ssl(),
        'httponly' => true,
        'samesite' => 'Lax',
    ]);
    tourney_google_redirect(add_query_arg([
        'client_id'             => rawurlencode(tourney_google_client_id()),
        'redirect_uri'          => rawurlencode(tourney_google_redirect_uri()),
        'response_type'         => 'code',
        'scope'                 => rawurlencode('openid email profile'),
        'state'                 => $state,
        'nonce'                 => $nonce,
        'code_challenge'        => tourney_google_b64url(hash('sha256', $verifier, true)),
        'code_challenge_method' => 'S256',
        'prompt'                => 'select_account',
        'hl'                    => $request->get_param('lang') === 'en' ? 'en' : 'de',
    ], 'https://accounts.google.com/o/oauth2/v2/auth'), true);
}

/**
 * Tauscht den Code gegen das ID-Token und liefert dessen Claims.
 *
 * Das ID-Token kommt direkt vom Token-Endpunkt über TLS; eine eigene Signaturprüfung ist dafür nach OpenID Connect
 * Core 3.1.3.7 nicht nötig. Geprüft werden iss, aud und exp (nonce und email_verified beim Aufrufer).
 *
 * @param string $code     Code aus der Weiterleitung.
 * @param string $verifier PKCE-Verifier.
 * @return array|null Claims oder null bei Fehler.
 */
function tourney_google_claims($code, $verifier) {
    if (defined('TOURNEY_MAILCATCHER') && TOURNEY_MAILCATCHER && str_starts_with($code, 'test:')) {
        $claims = json_decode(base64_decode(strtr(substr($code, 5), '-_', '+/')), true);
    } else {
        $res = wp_remote_post('https://oauth2.googleapis.com/token', [
            'timeout' => 15,
            'body'    => [
                'code'          => $code,
                'client_id'     => tourney_google_client_id(),
                'client_secret' => (string) (getenv('WP_GOOGLE_CLIENT_SECRET') ?: ''),
                'redirect_uri'  => tourney_google_redirect_uri(),
                'grant_type'    => 'authorization_code',
                'code_verifier' => $verifier,
            ],
        ]);
        if (is_wp_error($res) || wp_remote_retrieve_response_code($res) !== 200) {
            return null;
        }
        $token = json_decode(wp_remote_retrieve_body($res), true)['id_token'] ?? '';
        $parts = explode('.', $token);
        if (count($parts) !== 3) {
            return null;
        }
        $claims = json_decode(base64_decode(strtr($parts[1], '-_', '+/')), true);
    }
    if (!is_array($claims)
        || !in_array($claims['iss'] ?? '', ['https://accounts.google.com', 'accounts.google.com'], true)
        || ($claims['aud'] ?? '') !== tourney_google_client_id()
        || (int) ($claims['exp'] ?? 0) < time()
        || empty($claims['sub'])) {
        return null;
    }
    return $claims;
}

/**
 * Sucht, verknüpft oder legt das Konto zu den Google-Claims an.
 *
 * @param array $claims Geprüfte Claims (sub, email, given_name, family_name).
 * @return WP_User|string Benutzer oder Fehlercode (pending, failed).
 */
function tourney_google_user($claims) {
    $sub   = (string) $claims['sub'];
    $email = sanitize_email($claims['email'] ?? '');
    $found = get_users(['meta_key' => 'tourney_google_sub', 'meta_value' => $sub, 'number' => 1]);
    $user  = $found ? $found[0] : ($email ? get_user_by('email', $email) : false);
    $known = $user ? (string) get_user_meta($user->ID, 'tourney_google_sub', true) : '';
    if ($known !== '' && $known !== $sub) {
        return 'failed';   // Konto ist bereits mit einem anderen Google-Konto verknüpft
    }

    if (!$user) {
        if (!$email) {
            return 'failed';
        }
        $username = tourney_normalize_username($email);
        $base = $username;
        for ($i = 1; username_exists($username); $i++) {
            $username = $base . $i;
        }
        $uid = wp_insert_user([
            'user_login'   => $username,
            'user_email'   => $email,
            'display_name' => $username,
            'nickname'     => $username,
            'first_name'   => sanitize_text_field($claims['given_name'] ?? ''),
            'last_name'    => sanitize_text_field($claims['family_name'] ?? ''),
            'user_pass'    => wp_generate_password(24, true, true),
            'role'         => 'tourney_admin',   // wie bei der Registrierung: Turnier-Admin mit Kontingent 0
        ]);
        if (is_wp_error($uid)) {
            return 'failed';
        }
        update_user_meta($uid, 'tourney_status', 'active');
        tourney_user_assign_shortname($uid);   // neutraler Code als Adresse der Turniere ohne Verein
        $user = get_user_by('id', $uid);
    }

    // E-Mail-Adresse ist von Google bestätigt: offene Bestätigung erledigt
    $status = get_user_meta($user->ID, 'tourney_status', true);
    if ($status === 'email_pending') {
        delete_user_meta($user->ID, 'tourney_verify_hash');
        $status = 'active';
        update_user_meta($user->ID, 'tourney_status', $status);
    }
    update_user_meta($user->ID, 'tourney_google_sub', $sub);
    return $status === 'organizer_pending' ? 'pending' : $user;
}

/**
 * GET auth/google/callback: Rückkehr von Google, Anmeldung.
 *
 * @param WP_REST_Request $request Query code, state (ohne code: Abbruch).
 * @return void
 */
function tourney_google_callback(WP_REST_Request $request) {
    $state  = (string) $request->get_param('state');
    $cookie = (string) ($_COOKIE['tourney_g_state'] ?? '');
    $tkey   = 'tourney_g_' . hash('sha256', $state);
    $flow   = $state !== '' ? get_transient($tkey) : false;
    $fail   = fn($code) => tourney_google_redirect(add_query_arg('tourney_google', $code, is_array($flow) ? $flow['return'] : home_url('/')));

    if (!is_array($flow) || !hash_equals($state, $cookie)) {
        $fail('expired');
    }
    delete_transient($tkey);
    setcookie('tourney_g_state', '', ['expires' => time() - 3600, 'path' => '/', 'secure' => is_ssl(), 'httponly' => true, 'samesite' => 'Lax']);

    // Abbruch auf der Google-Seite: Google schickt error=… statt code (der Parameter error kommt nicht immer bis PHP durch)
    $code = (string) $request->get_param('code');
    if ($code === '') {
        $fail('cancelled');
    }
    $claims = tourney_google_claims($code, $flow['verifier']);
    if (!$claims || !hash_equals($flow['nonce'], (string) ($claims['nonce'] ?? '')) || !in_array($claims['email_verified'] ?? false, [true, 'true'], true)) {
        $fail('failed');
    }
    $user = tourney_google_user($claims);
    if (is_string($user)) {
        $fail($user);
    }
    delete_user_meta($user->ID, 'tourney_login_fails_count');
    wp_set_current_user($user->ID);
    wp_set_auth_cookie($user->ID, true);
    tourney_google_redirect(home_url('/'));
}
