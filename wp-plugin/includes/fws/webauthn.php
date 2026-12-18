<?php
if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * WebAuthn (Passkeys) API for Tourney
 * Library: lbuchs/WebAuthn
 */

use lbuchs\WebAuthn\WebAuthn;

require_once TOURNEY_PLUGIN_PATH . 'vendor/autoload.php'; // nur Website: Bibliothek lbuchs/webauthn (composer)

// Function to get WebAuthn instance
function tourney_get_webauthn() {
    $rpName = 'Joroli Turniere';
    $rpId = wp_parse_url(home_url(), PHP_URL_HOST);
    // Use localhost if domain is not set (for development)
    if (empty($rpId)) $rpId = 'localhost';
    
    return new WebAuthn($rpName, $rpId, null, true);
}

add_action('rest_api_init', function () {
    // REGISTRATION: Get Args
    register_rest_route('tourney/v1', '/auth/webauthn/register-args', [
        'methods' => 'GET',
        'callback' => 'tourney_webauthn_register_args',
        'permission_callback' => function() { return is_user_logged_in(); }
    ]);

    // REGISTRATION: Process
    register_rest_route('tourney/v1', '/auth/webauthn/register', [
        'methods' => 'POST',
        'callback' => 'tourney_webauthn_register_process',
        'permission_callback' => function() { return is_user_logged_in(); }
    ]);

    // REGISTRATION PUBLIC: Process during signup (unauthenticated)
    register_rest_route('tourney/v1', '/auth/webauthn/register-public', [
        'methods' => 'POST',
        'callback' => 'tourney_webauthn_register_public',
        'permission_callback' => '__return_true' // öffentlich: Passkey direkt nach der Registrierung, nur mit der dabei ausgegebenen Challenge (10 min)
    ]);

    // REGISTRATION: Delete
    register_rest_route('tourney/v1', '/auth/webauthn/delete', [
        'methods' => 'DELETE',
        'callback' => 'tourney_webauthn_delete',
        'permission_callback' => function() { return is_user_logged_in(); }
    ]);

    // LOGIN: Get Args
    register_rest_route('tourney/v1', '/auth/webauthn/login-args', [
        'methods' => 'GET',
        'callback' => 'tourney_webauthn_login_args',
        'permission_callback' => '__return_true' // öffentlich: Challenge für die Anmeldung mit Passkey
    ]);

    // LOGIN: Process
    register_rest_route('tourney/v1', '/auth/webauthn/login', [
        'methods' => 'POST',
        'callback' => 'tourney_webauthn_login_process',
        'permission_callback' => '__return_true' // öffentlich: Anmeldung mit Passkey (Signatur wird geprüft)
    ]);
});

// --- CALLBACKS ---

function tourney_webauthn_register_args() {
    $user = wp_get_current_user();
    $webauthn = tourney_get_webauthn();
    
    // Check if user already has credentials (for residents key logic)
    // parameters: $userId, $userName, $userDisplayName, $timeout, $requireResidentKey, $requireUserVerification, $crossPlatformAttachment
    $args = $webauthn->getCreateArgs($user->ID, $user->user_login, $user->display_name, 60, true, 'required', false);
    
    // Store challenge in transient for 10 minutes (hex encoded)
    set_transient('tourney_webauthn_challenge_' . $user->ID, bin2hex($webauthn->getChallenge()->getBinaryString()), 10 * MINUTE_IN_SECONDS);
    
    return $args;
}

// Helper function to decode base64url payloads from browser
function tourney_base64url_decode($data) {
    return base64_decode(strtr($data, '-_', '+/') . str_repeat('=', (4 - strlen($data) % 4) % 4));
}

function tourney_webauthn_register_process($request) {
    $user = wp_get_current_user();
    $params = $request->get_json_params();
    $challenge_hex = get_transient('tourney_webauthn_challenge_' . $user->ID);
    
    if (!$challenge_hex) {
        return new WP_Error('challenge_expired', 'Challenge abgelaufen.', ['status' => 403]);
    }
    $challenge = \lbuchs\WebAuthn\Binary\ByteBuffer::fromHex($challenge_hex);

    try {
        $webauthn = tourney_get_webauthn();
        $credential = $webauthn->processCreate(
            tourney_base64url_decode($params['clientDataJSON']),
            tourney_base64url_decode($params['attestationObject']),
            $challenge,
            true, // require user presence
            true, // require user verification
            false // don't check domain (useful for local dev, enable in production)
        );

        // Store credential in user meta
        $keys = get_user_meta($user->ID, 'tourney_webauthn_keys', true) ?: [];
        $keys[] = [
            'credentialId' => bin2hex($credential->credentialId),
            'publicKey' => $credential->credentialPublicKey,
            'attestationFormat' => $credential->attestationFormat,
            'counter' => $credential->signatureCounter,
            'userHandle' => $user->ID
        ];
        update_user_meta($user->ID, 'tourney_webauthn_keys', $keys);

        return ['status' => 'success', 'message' => __( 'Passkey added.', 'joroli-tournament-organizer' )];
    } catch (\Exception $e) {
        return new WP_Error('registration_failed', $e->getMessage(), ['status' => 400]);
    }
}

function tourney_webauthn_register_public($request) {
    $params = $request->get_json_params();
    $user_id = (int)$params['user_id'];
    if (!$user_id) {
        return new WP_Error('invalid_user', __( 'The user could not be identified.', 'joroli-tournament-organizer' ), ['status' => 403]);
    }

    $challenge_hex = get_transient('tourney_webauthn_challenge_reg_' . $user_id);
    if (!$challenge_hex) {
        return new WP_Error('challenge_expired', 'Challenge abgelaufen.', ['status' => 403]);
    }
    $challenge = \lbuchs\WebAuthn\Binary\ByteBuffer::fromHex($challenge_hex);

    try {
        $webauthn = tourney_get_webauthn();
        $credential = $webauthn->processCreate(
            tourney_base64url_decode($params['clientDataJSON']),
            tourney_base64url_decode($params['attestationObject']),
            $challenge,
            true, // require user presence
            true, // require user verification
            false // don't check domain
        );

        // Store credential in user meta
        $keys = get_user_meta($user_id, 'tourney_webauthn_keys', true) ?: [];
        $keys[] = [
            'credentialId' => bin2hex($credential->credentialId),
            'publicKey' => $credential->credentialPublicKey,
            'attestationFormat' => $credential->attestationFormat,
            'counter' => $credential->signatureCounter,
            'userHandle' => $user_id
        ];
        update_user_meta($user_id, 'tourney_webauthn_keys', $keys);
        delete_transient('tourney_webauthn_challenge_reg_' . $user_id);

        return ['status' => 'success', 'message' => 'Passkey erfolgreich registriert.'];
    } catch (\Exception $e) {
        return new WP_Error('registration_failed', $e->getMessage(), ['status' => 400]);
    }
}

function tourney_webauthn_login_args() {
    $webauthn = tourney_get_webauthn();
    $args = $webauthn->getGetArgs([], 60, true, true, true, true, true, true); // Allow all users (discoverable credentials), require user verification
    
    // Store challenge in transient. Since we don't know the user yet, we use a random ID (hex encoded)
    $challengeId = wp_generate_password(16, false);
    set_transient('tourney_webauthn_login_challenge_' . $challengeId, bin2hex($webauthn->getChallenge()->getBinaryString()), 10 * MINUTE_IN_SECONDS);
    
    return [
        'args' => $args,
        'challengeId' => $challengeId
    ];
}

function tourney_webauthn_login_process($request) {
    $params = $request->get_json_params();
    $challengeId = $params['challengeId'];
    $challenge_hex = get_transient('tourney_webauthn_login_challenge_' . $challengeId);
    
    if (!$challenge_hex) {
        return new WP_Error('challenge_expired', 'Challenge abgelaufen.', ['status' => 403]);
    }
    $challenge = \lbuchs\WebAuthn\Binary\ByteBuffer::fromHex($challenge_hex);

    // Find user by userHandle (which is the user ID in our case)
    $userId = (int)$params['userHandle'];
    if (!$userId) {
        return new WP_Error('invalid_user', __( 'The user could not be identified.', 'joroli-tournament-organizer' ), ['status' => 403]);
    }

    // Convert client's base64url credential ID to hex to match DB storage
    $client_cred_id_hex = bin2hex(tourney_base64url_decode($params['id']));

    $keys = get_user_meta($userId, 'tourney_webauthn_keys', true) ?: [];
    $foundKey = null;
    foreach ($keys as $key) {
        if ($key['credentialId'] === $client_cred_id_hex) {
            $foundKey = $key;
            break;
        }
    }

    if (!$foundKey) {
        return new WP_Error('key_not_found', __( 'Passkey not found in your account.', 'joroli-tournament-organizer' ), ['status' => 403]);
    }

    try {
        $webauthn = tourney_get_webauthn();
        $webauthn->processGet(
            tourney_base64url_decode($params['clientDataJSON']),
            tourney_base64url_decode($params['authenticatorData']),
            tourney_base64url_decode($params['signature']),
            $foundKey['publicKey'],
            $challenge
        );

        // Signatur gültig: wie bei der Anmeldung mit Passwort erst nach bestätigter E-Mail-Adresse bzw. Freigabe
        $status_error = tourney_login_status_error($userId);
        if ($status_error) {
            return $status_error;
        }

        // LOGIN SUCCESSFUL
        wp_set_current_user($userId);
        wp_set_auth_cookie($userId, true);

        return ['status' => 'success', 'message' => 'Login erfolgreich.', 'nonce' => wp_create_nonce('wp_rest')];
    } catch (\Exception $e) {
        return new WP_Error('login_failed', $e->getMessage(), ['status' => 403]);
    }
}

function tourney_webauthn_delete() {
    $user = wp_get_current_user();
    delete_user_meta($user->ID, 'tourney_webauthn_keys');
    return ['status' => 'success', 'message' => __( 'Passkey(s) deleted.', 'joroli-tournament-organizer' )];
}
