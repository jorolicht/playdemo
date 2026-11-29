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

    // 2. Determine number of purchased tournaments
    $tourneys_to_add = 0;
    if ( isset( $params['tourneys'] ) && intval( $params['tourneys'] ) > 0 ) {
        $tourneys_to_add = intval( $params['tourneys'] );
    } elseif ( isset( $params['allowed_tourneys'] ) && intval( $params['allowed_tourneys'] ) > 0 ) {
        $tourneys_to_add = intval( $params['allowed_tourneys'] );
    } elseif ( isset( $params['count'] ) && intval( $params['count'] ) > 0 ) {
        $tourneys_to_add = intval( $params['count'] );
    } else {
        $product_name = $params['product_name'] ?? $params['item_name'] ?? '';
        if ( preg_match( '/(\d+)\s*Turnier/i', $product_name, $matches ) ) {
            $tourneys_to_add = intval( $matches[1] );
        } elseif ( ! empty( $params['quantity'] ) && intval( $params['quantity'] ) > 0 ) {
            $tourneys_to_add = intval( $params['quantity'] );
        }
    }

    if ( $tourneys_to_add <= 0 ) {
        $tourneys_to_add = 1;
    }

    // 3. Determine purchase price
    $price = 0.0;
    if ( isset( $params['price'] ) ) {
        $price = floatval( $params['price'] );
    } elseif ( isset( $params['amount'] ) ) {
        $price = floatval( $params['amount'] );
    }

    $product_name = sanitize_text_field( $params['product_name'] ?? $params['item_name'] ?? '' );

    // 4. Search WordPress user by email address
    $user = get_user_by( 'email', $email );
    if ( ! $user ) {
        // Schritt 1: Erfassung im Payhip-Webhook bei unbekannter E-Mail in wp-content/uploads/tourney_unmatched_purchases.log
        tourney_add_unmatched_purchase( $email, $tourneys_to_add, $price, date( 'YmdHi' ), $product_name );
        return new WP_REST_Response( 'User nicht gefunden. Kauf in tourney_unmatched_purchases.log gespeichert.', 200 );
    }

    // 5. Kauf beim Verein (Mitglied bzw. Vereins-Admin) oder beim eigenen Konto gutschreiben
    tourney_purchase_for_user( $user->ID, $tourneys_to_add, $price );

    // Bisheriges Spielerkonto: mit dem ersten Kauf Turnier-Admin
    if ( in_array( 'subscriber', (array) $user->roles, true ) && ! tourney_is_admin_or_editor( $user ) ) {
        $user->set_role( 'tourney_admin' );
    }

    update_user_meta( $user->ID, 'payhip_kauf_status', 'aktiv' );
    update_user_meta( $user->ID, 'payhip_last_purchase_date', current_time( 'mysql' ) );

    return new WP_REST_Response( 'User erfolgreich aktualisiert', 200 );
}
