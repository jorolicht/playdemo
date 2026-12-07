<?php

/**
 * Payhip REST API Webhook Endpoint.
 *
 * Provides an endpoint for receiving purchase webhooks from Payhip to update
 * the user's allowed_tourneys count and purchase status.
 *
 * Absicherung: Payhip schickt in jedem Webhook das Feld "signature" = SHA-256 (hex) des API-Schlüssels
 * (https://help.payhip.com/article/115-webhooks). Der Schlüssel steht in der Umgebungsvariable WP_PAYHIP_API_KEY
 * (Docker .env); ohne Schlüssel wird jeder Aufruf abgelehnt. Gutgeschrieben werden nur Käufe (type "paid").
 *
 * @package Tourney
 */

if ( ! defined( 'ABSPATH' ) ) {
    exit; // Exit if accessed directly.
}

/** Payhip-Produkte, deren Kauf nicht (mehr) gutgeschrieben wird: TFtlu = früheres Testturnier für 0 €. */
const TOURNEY_PAYHIP_BLOCKED_PRODUCTS = array( 'TFtlu' );

/** Payhip-Produkte (product_key) und Anzahl Turniere je Stück: 7Fnpb = Einzelturnier, GynIk = 5er-Paket. */
const TOURNEY_PAYHIP_PRODUCTS = array( '7Fnpb' => 1, 'GynIk' => 5 );

/**
 * Anzahl gekaufter Turniere aus einem Payhip-Webhook.
 *
 * Payhip schickt die Produkte als Liste "items" (je product_key, product_name, quantity). Je Position zählt die
 * Anzahl aus TOURNEY_PAYHIP_PRODUCTS, sonst aus dem Produktnamen („5er-Paket“, „5 Turniere“, „5-pack“), sonst 1,
 * jeweils mal quantity. Ohne "items" werden die Felder auf oberster Ebene wie eine Position behandelt; die Felder
 * tourneys, allowed_tourneys bzw. count geben die Anzahl direkt vor (manuelle Aufrufe, Tests).
 *
 * @param array $params Parameter des Webhooks.
 * @return int Anzahl Turniere (mindestens 1).
 */
function tourney_payhip_count( $params ) {
    foreach ( array( 'tourneys', 'allowed_tourneys', 'count' ) as $key ) {
        if ( isset( $params[ $key ] ) && intval( $params[ $key ] ) > 0 ) {
            return intval( $params[ $key ] );
        }
    }
    $items = ( isset( $params['items'] ) && is_array( $params['items'] ) ) ? $params['items'] : array( $params );
    $total = 0;
    foreach ( $items as $item ) {
        if ( ! is_array( $item ) ) {
            continue;
        }
        $key  = (string) ( $item['product_key'] ?? '' );
        $name = (string) ( $item['product_name'] ?? $item['item_name'] ?? '' );
        if ( isset( TOURNEY_PAYHIP_PRODUCTS[ $key ] ) ) {
            $per = TOURNEY_PAYHIP_PRODUCTS[ $key ];
        } elseif ( preg_match( '/(\d+)\s*(?:er\b|-?\s*pack|turnier|tournament)/i', $name, $m ) ) {
            $per = intval( $m[1] );
        } else {
            $per = 1;
        }
        $total += max( 1, $per ) * max( 1, intval( $item['quantity'] ?? 1 ) );
    }
    return max( 1, $total );
}

/**
 * Produktnamen eines Payhip-Webhooks (für die Liste nicht zugeordneter Käufe).
 *
 * @param array $params Parameter des Webhooks.
 * @return string Namen, durch Komma getrennt.
 */
function tourney_payhip_product_names( $params ) {
    $items = ( isset( $params['items'] ) && is_array( $params['items'] ) ) ? $params['items'] : array( $params );
    $names = array();
    foreach ( $items as $item ) {
        if ( is_array( $item ) ) {
            $names[] = (string) ( $item['product_name'] ?? $item['item_name'] ?? '' );
        }
    }
    return sanitize_text_field( implode( ', ', array_filter( $names ) ) );
}

/**
 * Registers REST API route for Payhip webhook.
 */
add_action( 'rest_api_init', function () {
    register_rest_route( 'payhip/v1', '/webhook', array(
        'methods'             => 'POST',
        'callback'            => 'handle_payhip_webhook',
        'permission_callback' => '__return_true',
    ) );
} );

/**
 * Handles incoming webhook calls from Payhip.
 *
 * Parses customer email and purchased item details, finds the corresponding
 * WordPress user, and updates their allowed_tourneys counter by adding the bought amount.
 *
 * @param WP_REST_Request $request The REST request instance.
 * @return WP_REST_Response Response object indicating success or failure.
 */
function handle_payhip_webhook( WP_REST_Request $request ) {
    $params = $request->get_params();

    // 0. Herkunft prüfen (Signatur) und nur Käufe verarbeiten
    $api_key = (string) ( getenv( 'WP_PAYHIP_API_KEY' ) ?: '' );
    if ( $api_key === '' ) {
        return new WP_REST_Response( 'Webhook nicht konfiguriert', 503 );
    }
    if ( ! hash_equals( hash( 'sha256', $api_key ), strtolower( (string) ( $params['signature'] ?? '' ) ) ) ) {
        return new WP_REST_Response( 'Ungültige Signatur', 403 );
    }
    if ( isset( $params['type'] ) && $params['type'] !== 'paid' ) {
        return new WP_REST_Response( 'Ereignis ignoriert', 200 );
    }
    // Früheres kostenloses Testturnier (0 €): nicht mehr gutschreiben (Missbrauch mit immer neuen E-Mail-Adressen)
    foreach ( TOURNEY_PAYHIP_BLOCKED_PRODUCTS as $key ) {
        if ( preg_match( '/(^|[^A-Za-z0-9])' . preg_quote( $key, '/' ) . '([^A-Za-z0-9]|$)/', (string) wp_json_encode( $params ) ) ) {
            return new WP_REST_Response( 'Produkt nicht mehr verfügbar', 200 );
        }
    }

    // 1. Check for customer email address
    $email = sanitize_email( $params['email'] ?? $params['customer_email'] ?? '' );
    if ( empty( $email ) ) {
        return new WP_REST_Response( 'Keine E-Mail übergeben', 400 );
    }

    // 2. Anzahl gekaufter Turniere (Produkte in "items")
    $tourneys_to_add = tourney_payhip_count( $params );

    // 3. Determine purchase price
    $price = 0.0;
    if ( isset( $params['price'] ) ) {
        $price = floatval( $params['price'] );
    } elseif ( isset( $params['amount'] ) ) {
        $price = floatval( $params['amount'] );
    }

    $product_name = tourney_payhip_product_names( $params );

    // 4. Search WordPress user by email address
    $user = get_user_by( 'email', $email );
    if ( ! $user ) {
        // Schritt 1: Erfassung im Payhip-Webhook bei unbekannter E-Mail in der Option tourney_unmatched_purchases
        tourney_add_unmatched_purchase( $email, $tourneys_to_add, $price, date( 'YmdHi' ), $product_name );
        return new WP_REST_Response( 'User nicht gefunden. Kauf gespeichert (Option tourney_unmatched_purchases).', 200 );
    }

    // 5. Kauf beim Verein (Mitglied bzw. Vereins-Admin) oder beim eigenen Konto gutschreiben
    tourney_purchase_for_user( $user->ID, $tourneys_to_add, $price );

    // Bisheriges Spielerkonto: mit dem ersten Kauf Turnier-Admin
    if ( in_array( 'subscriber', (array) $user->roles, true ) && ! tourney_is_admin_or_editor( $user ) ) {
        $user->set_role( 'tourney_admin' );
    }

    update_user_meta( $user->ID, 'tourney_payhip_kauf_status', 'aktiv' );
    update_user_meta( $user->ID, 'tourney_payhip_last_purchase_date', current_time( 'mysql' ) );

    return new WP_REST_Response( 'User erfolgreich aktualisiert', 200 );
}
