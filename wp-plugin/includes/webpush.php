<?php
/**
 * Web Push ohne Fremdbibliothek: VAPID (RFC 8292), Verschlüsselung der Nachricht aes128gcm (RFC 8188/8291), Versand.
 *
 * Nutzt nur die OpenSSL-Erweiterung von PHP und die Requests-Bibliothek von WordPress. Schlüsselformat wie zuvor bei
 * minishlink/web-push (Option `tourney_vapid`): öffentlicher Schlüssel als unkomprimierter P-256-Punkt (65 Byte),
 * privater Schlüssel als Skalar (32 Byte), beide base64url ohne Auffüllung. Bestehende Anmeldungen bleiben gültig.
 *
 * @package Tourney
 */

if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/** DER-Präfix eines öffentlichen P-256-Schlüssels (SubjectPublicKeyInfo), danach folgt der 65-Byte-Punkt. */
const TOURNEY_WEBPUSH_SPKI_PREFIX = '3059301306072a8648ce3d020106082a8648ce3d030107034200';

/**
 * Kodiert Binärdaten als base64url ohne Auffüllung.
 *
 * @param string $data Binärdaten.
 * @return string
 */
function tourney_webpush_b64url_encode( $data ) {
    return rtrim( strtr( base64_encode( $data ), '+/', '-_' ), '=' );
}

/**
 * Dekodiert base64url (mit oder ohne Auffüllung).
 *
 * @param string $data base64url-Text.
 * @return string Binärdaten (leer bei ungültiger Eingabe).
 */
function tourney_webpush_b64url_decode( $data ) {
    $raw = base64_decode( strtr( $data, '-_', '+/' ), true );
    return $raw === false ? '' : $raw;
}

/**
 * Erzeugt ein neues P-256-Schlüsselpaar.
 *
 * @return array{0: OpenSSLAsymmetricKey, 1: string} Schlüssel und öffentlicher Punkt (65 Byte, 0x04 || x || y).
 */
function tourney_webpush_new_key() {
    $key = openssl_pkey_new( array( 'private_key_type' => OPENSSL_KEYTYPE_EC, 'curve_name' => 'prime256v1' ) );
    if ( ! $key ) {
        throw new RuntimeException( 'openssl_pkey_new failed' );
    }
    $ec = openssl_pkey_get_details( $key )['ec'];
    return array( $key, "\x04" . str_pad( $ec['x'], 32, "\0", STR_PAD_LEFT ) . str_pad( $ec['y'], 32, "\0", STR_PAD_LEFT ) );
}

/**
 * Erzeugt ein VAPID-Schlüsselpaar für die Installation.
 *
 * @return array{publicKey: string, privateKey: string} base64url (65 bzw. 32 Byte).
 */
function tourney_webpush_create_keys() {
    list( $key, $public ) = tourney_webpush_new_key();
    $d = openssl_pkey_get_details( $key )['ec']['d'];
    return array(
        'publicKey'  => tourney_webpush_b64url_encode( $public ),
        'privateKey' => tourney_webpush_b64url_encode( str_pad( $d, 32, "\0", STR_PAD_LEFT ) ),
    );
}

/**
 * Privater Schlüssel aus Skalar und öffentlichem Punkt (DER nach RFC 5915, als PEM an OpenSSL übergeben).
 *
 * @param string $d      Skalar (32 Byte).
 * @param string $public Öffentlicher Punkt (65 Byte).
 * @return OpenSSLAsymmetricKey
 */
function tourney_webpush_private_key( $d, $public ) {
    $der = hex2bin( '30770201010420' ) . $d . hex2bin( 'a00a06082a8648ce3d030107a144034200' ) . $public;
    $key = openssl_pkey_get_private( "-----BEGIN EC PRIVATE KEY-----\n" . chunk_split( base64_encode( $der ), 64, "\n" ) . "-----END EC PRIVATE KEY-----\n" );
    if ( ! $key ) {
        throw new RuntimeException( 'invalid VAPID private key' );
    }
    return $key;
}

/**
 * Öffentlicher Schlüssel aus einem P-256-Punkt (für die Schlüsselvereinbarung mit dem Browser).
 *
 * @param string $public Öffentlicher Punkt (65 Byte).
 * @return OpenSSLAsymmetricKey
 */
function tourney_webpush_public_key( $public ) {
    $der = hex2bin( TOURNEY_WEBPUSH_SPKI_PREFIX ) . $public;
    $key = openssl_pkey_get_public( "-----BEGIN PUBLIC KEY-----\n" . chunk_split( base64_encode( $der ), 64, "\n" ) . "-----END PUBLIC KEY-----\n" );
    if ( ! $key ) {
        throw new RuntimeException( 'invalid subscription key' );
    }
    return $key;
}

/**
 * HKDF mit SHA-256 für genau einen Ausgabeblock (bis 32 Byte, RFC 5869).
 *
 * @param string $salt   Salt.
 * @param string $ikm    Eingangsschlüssel.
 * @param string $info   Kontext.
 * @param int    $length Länge der Ausgabe (höchstens 32).
 * @return string
 */
function tourney_webpush_hkdf( $salt, $ikm, $info, $length ) {
    $prk = hash_hmac( 'sha256', $ikm, $salt, true );
    return substr( hash_hmac( 'sha256', $info . "\x01", $prk, true ), 0, $length );
}

/**
 * Wandelt eine ECDSA-Signatur von DER (OpenSSL) in das JWS-Format r || s (je 32 Byte).
 *
 * @param string $der DER-Signatur (SEQUENCE aus zwei INTEGER).
 * @return string 64 Byte.
 */
function tourney_webpush_der_to_jose( $der ) {
    $pos = 2 + ( ord( $der[1] ) & 0x80 ? ( ord( $der[1] ) & 0x7f ) : 0 ); // SEQUENCE-Kopf
    $out = '';
    for ( $i = 0; $i < 2; $i++ ) {
        $len  = ord( $der[ $pos + 1 ] );
        $int  = ltrim( substr( $der, $pos + 2, $len ), "\0" );
        $out .= str_pad( $int, 32, "\0", STR_PAD_LEFT );
        $pos += 2 + $len;
    }
    return $out;
}

/**
 * VAPID-Token (JWT, ES256) für den Push-Dienst einer Adresse.
 *
 * @param string               $endpoint Push-Adresse des Browsers.
 * @param string               $subject  Kontakt des Absenders (URL der Website bzw. mailto:).
 * @param OpenSSLAsymmetricKey $key      Privater VAPID-Schlüssel.
 * @return string Token.
 */
function tourney_webpush_vapid_token( $endpoint, $subject, $key ) {
    $parts    = wp_parse_url( $endpoint );
    $audience = $parts['scheme'] . '://' . $parts['host'] . ( isset( $parts['port'] ) ? ':' . $parts['port'] : '' );
    $header   = tourney_webpush_b64url_encode( wp_json_encode( array( 'typ' => 'JWT', 'alg' => 'ES256' ) ) );
    $claims   = tourney_webpush_b64url_encode( wp_json_encode( array( 'aud' => $audience, 'exp' => time() + 12 * HOUR_IN_SECONDS, 'sub' => $subject ), JSON_UNESCAPED_SLASHES ) );
    if ( ! openssl_sign( $header . '.' . $claims, $signature, $key, OPENSSL_ALGO_SHA256 ) ) {
        throw new RuntimeException( 'openssl_sign failed' );
    }
    return $header . '.' . $claims . '.' . tourney_webpush_b64url_encode( tourney_webpush_der_to_jose( $signature ) );
}

/**
 * Verschlüsselt eine Nachricht für ein Gerät (Content-Encoding aes128gcm, ein Datensatz, RFC 8291).
 *
 * @param string $payload Klartext (höchstens etwa 3 KB).
 * @param string $p256dh  Öffentlicher Schlüssel des Browsers (base64url, 65 Byte).
 * @param string $auth    Authentifizierungsgeheimnis des Browsers (base64url, 16 Byte).
 * @return string Nachrichtenrumpf (Kopf mit Salt und Absenderschlüssel, danach Chiffretext mit Tag).
 */
function tourney_webpush_encrypt( $payload, $p256dh, $auth ) {
    $ua_public   = tourney_webpush_b64url_decode( $p256dh );
    $auth_secret = tourney_webpush_b64url_decode( $auth );
    if ( strlen( $ua_public ) !== 65 || $ua_public[0] !== "\x04" || strlen( $auth_secret ) !== 16 ) {
        throw new RuntimeException( 'invalid subscription keys' );
    }
    list( $as_key, $as_public ) = tourney_webpush_new_key();
    $ecdh = openssl_pkey_derive( tourney_webpush_public_key( $ua_public ), $as_key );
    if ( $ecdh === false ) {
        throw new RuntimeException( 'openssl_pkey_derive failed' );
    }
    $ikm   = tourney_webpush_hkdf( $auth_secret, $ecdh, "WebPush: info\0" . $ua_public . $as_public, 32 );
    $salt  = random_bytes( 16 );
    $cek   = tourney_webpush_hkdf( $salt, $ikm, "Content-Encoding: aes128gcm\0", 16 );
    $nonce = tourney_webpush_hkdf( $salt, $ikm, "Content-Encoding: nonce\0", 12 );
    $tag   = '';
    $ct    = openssl_encrypt( $payload . "\x02", 'aes-128-gcm', $cek, OPENSSL_RAW_DATA, $nonce, $tag );
    if ( $ct === false ) {
        throw new RuntimeException( 'openssl_encrypt failed' );
    }
    return $salt . pack( 'N', 4096 ) . chr( 65 ) . $as_public . $ct . $tag;
}

/**
 * Verschickt eine Nachricht an mehrere Geräte (parallel in Gruppen von 20).
 *
 * @param array  $subscriptions Geräte: je ['endpoint' => …, 'p256dh' => …, 'auth' => …].
 * @param string $payload       Klartext der Nachricht (JSON für den Service Worker).
 * @param array  $vapid         ['subject' => …, 'publicKey' => …, 'privateKey' => …] (base64url).
 * @param array  $options       'ttl' (Sekunden), 'urgency', 'topic' (optional), 'timeout' (Sekunden).
 * @return array Je Gerät (gleiche Schlüssel wie $subscriptions): HTTP-Status des Push-Dienstes, 0 bei Netzwerk- bzw. Schlüsselfehler.
 */
function tourney_webpush_send( array $subscriptions, $payload, array $vapid, array $options = array() ) {
    $public = tourney_webpush_b64url_decode( $vapid['publicKey'] );
    $key    = tourney_webpush_private_key( tourney_webpush_b64url_decode( $vapid['privateKey'] ), $public );
    $tokens = array(); // ein Token je Push-Dienst
    $result = array();
    $requests = array();
    foreach ( $subscriptions as $i => $s ) {
        $result[ $i ] = 0;
        try {
            $body = tourney_webpush_encrypt( $payload, $s['p256dh'], $s['auth'] );
            $aud  = wp_parse_url( $s['endpoint'], PHP_URL_HOST );
            if ( ! isset( $tokens[ $aud ] ) ) {
                $tokens[ $aud ] = tourney_webpush_vapid_token( $s['endpoint'], $vapid['subject'], $key );
            }
        } catch ( \Throwable $e ) {
            continue; // ungültige Schlüssel des Geräts: Status 0
        }
        $headers = array(
            'TTL'              => (string) intval( $options['ttl'] ?? 3600 ),
            'Urgency'          => $options['urgency'] ?? 'normal',
            'Content-Type'     => 'application/octet-stream',
            'Content-Encoding' => 'aes128gcm',
            'Authorization'    => 'vapid t=' . $tokens[ $aud ] . ', k=' . $vapid['publicKey'],
        );
        if ( ! empty( $options['topic'] ) ) {
            $headers['Topic'] = $options['topic'];
        }
        $requests[ $i ] = array( 'url' => $s['endpoint'], 'type' => 'POST', 'headers' => $headers, 'data' => $body );
    }
    // Requests ist Teil von WordPress (ab 6.2 unter dem Namensraum WpOrg\Requests)
    $requests_class = class_exists( '\WpOrg\Requests\Requests' ) ? '\WpOrg\Requests\Requests' : '\Requests';
    foreach ( array_chunk( $requests, 20, true ) as $chunk ) {
        $responses = $requests_class::request_multiple( $chunk, array( 'timeout' => $options['timeout'] ?? 10 ) );
        foreach ( $responses as $i => $response ) {
            $result[ $i ] = is_object( $response ) && isset( $response->status_code ) ? (int) $response->status_code : 0;
        }
    }
    return $result;
}
