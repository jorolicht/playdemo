<?php
/**
 * Einstellungsseite des Embed-Plugins (Einstellungen → Tourney).
 *
 * Enthält die Schlüssel für Cloudflare Turnstile (öffentliche Spieler-Anmeldung). Ohne Eintrag gelten die Werte des Plugins
 * „Simple Cloudflare Turnstile“ bzw. der Umgebungsvariablen (siehe tourney_turnstile()).
 * Wird nur in der Embed-Variante geladen; die FWS-Variante hat eine eigene Seite (includes/fws/settings.php).
 *
 * @package Tourney
 */

if ( ! defined( 'ABSPATH' ) ) {
    exit; // Kein direkter Aufruf
}

/**
 * Registriert die Optionen, den Abschnitt und die Felder der Einstellungsseite.
 *
 * @return void
 */
function tourney_admin_register_settings() {
    foreach ( array( 'tourney_turnstile_key', 'tourney_turnstile_secret' ) as $option ) {
        register_setting(
            'tourney_settings',
            $option,
            array(
                'type'              => 'string',
                'default'           => '',
                'sanitize_callback' => 'tourney_admin_sanitize_key',
                'show_in_rest'      => false,
            )
        );
    }

    add_settings_section(
        'tourney_turnstile',
        __( 'Cloudflare Turnstile', 'joroli-tournament-organizer' ),
        'tourney_admin_turnstile_section',
        'tourney'
    );
    add_settings_field(
        'tourney_turnstile_key',
        __( 'Site key', 'joroli-tournament-organizer' ),
        'tourney_admin_key_field',
        'tourney',
        'tourney_turnstile',
        array( 'label_for' => 'tourney_turnstile_key', 'which' => 'key', 'type' => 'text' )
    );
    add_settings_field(
        'tourney_turnstile_secret',
        __( 'Secret key', 'joroli-tournament-organizer' ),
        'tourney_admin_key_field',
        'tourney',
        'tourney_turnstile',
        array( 'label_for' => 'tourney_turnstile_secret', 'which' => 'secret', 'type' => 'password' )
    );
}
add_action( 'admin_init', 'tourney_admin_register_settings' );

/**
 * Bereinigt einen Turnstile-Schlüssel (nur Buchstaben, Ziffern, Punkt, Unter- und Bindestrich).
 *
 * @param mixed $value Eingabe aus dem Formular.
 * @return string Bereinigter Schlüssel.
 */
function tourney_admin_sanitize_key( $value ) {
    return preg_replace( '/[^A-Za-z0-9._-]/', '', sanitize_text_field( (string) $value ) );
}

/**
 * Beschreibung des Turnstile-Abschnitts.
 *
 * @return void
 */
function tourney_admin_turnstile_section() {
    echo '<p>' . esc_html__( 'Turnstile protects the public player registration against bots. Without keys, a simple arithmetic question is asked instead.', 'joroli-tournament-organizer' ) . '</p>';
    echo '<p>' . esc_html__( 'Create a widget and its keys in your Cloudflare account under "Turnstile".', 'joroli-tournament-organizer' ) . '</p>';
}

/**
 * Eingabefeld für einen Turnstile-Schlüssel; zeigt an, wenn ein Wert aus einer anderen Quelle gilt.
 *
 * @param array $args 'label_for' (Option), 'which' ('key'|'secret'), 'type' (Feldtyp).
 * @return void
 */
function tourney_admin_key_field( $args ) {
    $option = $args['label_for'];
    $value  = (string) get_option( $option, '' );
    printf(
        '<input type="%1$s" id="%2$s" name="%2$s" value="%3$s" class="regular-text" autocomplete="off" spellcheck="false">',
        esc_attr( $args['type'] ),
        esc_attr( $option ),
        esc_attr( $value )
    );
    if ( $value === '' && tourney_turnstile( $args['which'] ) !== '' ) {
        echo '<p class="description">' . esc_html__( 'Currently taken from the plugin "Simple Cloudflare Turnstile" or an environment variable.', 'joroli-tournament-organizer' ) . '</p>';
    }
}

/**
 * Fügt die Seite unter „Einstellungen“ hinzu.
 *
 * @return void
 */
function tourney_admin_menu() {
    add_options_page(
        __( 'Joroli Tournament Organizer settings', 'joroli-tournament-organizer' ),
        __( 'Tournament Organizer', 'joroli-tournament-organizer' ),
        'manage_options',
        'tourney',
        'tourney_admin_render_page'
    );
}
add_action( 'admin_menu', 'tourney_admin_menu' );

/**
 * Gibt die Einstellungsseite aus.
 *
 * @return void
 */
function tourney_admin_render_page() {
    if ( ! current_user_can( 'manage_options' ) ) {
        return;
    }
    ?>
    <div class="wrap">
        <h1><?php echo esc_html( get_admin_page_title() ); ?></h1>
        <form action="options.php" method="post">
            <?php
            settings_fields( 'tourney_settings' );
            do_settings_sections( 'tourney' );
            submit_button();
            ?>
        </form>
    </div>
    <?php
}

/**
 * Link „Einstellungen“ in der Plugin-Liste.
 *
 * @param string[] $links Vorhandene Links.
 * @return string[] Links mit Einstellungs-Link am Anfang.
 */
function tourney_admin_action_links( $links ) {
    array_unshift( $links, '<a href="' . esc_url( admin_url( 'options-general.php?page=tourney' ) ) . '">' . esc_html__( 'Settings', 'joroli-tournament-organizer' ) . '</a>' );
    return $links;
}
add_filter( 'plugin_action_links_' . plugin_basename( TOURNEY_PLUGIN_PATH . 'tourney.php' ), 'tourney_admin_action_links' );
