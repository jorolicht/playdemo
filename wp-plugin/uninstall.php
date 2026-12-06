<?php
/**
 * Aufräumen beim Löschen des Plugins (WordPress ruft diese Datei nur über „Löschen“ auf).
 *
 * Immer entfernt: Einstellungen und Versionsstände (Optionen `tourney_*`), eigene Tabellen
 * (`tourney_stats`, `tourney_push`, `tourney_changelog`), geplante Aufgaben und Transients.
 *
 * Turnierdaten (Beiträge vom Typ `tourney` samt Logos, Benutzer-Meta des Plugins) und die Rollen
 * `tourney_admin`/`tourney_master` bleiben erhalten, damit eine Neuinstallation sie wieder vorfindet.
 * Sie werden nur gelöscht, wenn in `wp-config.php` steht:
 *
 *     define( 'TOURNEY_UNINSTALL_DELETE_DATA', true );
 *
 * Optionen anderer Plugins (z. B. `cfturnstile_*` von Simple Cloudflare Turnstile) bleiben unberührt.
 *
 * @package Tourney
 */

if ( ! defined( 'WP_UNINSTALL_PLUGIN' ) ) {
	exit; // Nur beim Löschen über WordPress.
}

/**
 * Entfernt die Daten des Plugins aus der aktuellen Site.
 *
 * @param bool $delete_data true: auch Turnierdaten, Benutzer-Meta und Rollen löschen.
 * @return void
 */
function tourney_uninstall_site( $delete_data ) {
	global $wpdb;

	// Zuerst die Turnierdaten: Hooks des noch geladenen Plugins (z. B. bei wp-cli) brauchen die Tabellen noch.
	if ( $delete_data ) {
		// Turnierbeiträge (alle Status, auch Papierkorb) samt angehängter Logos/Hallenpläne.
		$post_ids = get_posts(
			array(
				'post_type'      => 'tourney',
				'post_status'    => 'any,trash,auto-draft',
				'posts_per_page' => -1,
				'fields'         => 'ids',
			)
		);
		foreach ( $post_ids as $post_id ) {
			$attachments = get_children(
				array(
					'post_parent' => $post_id,
					'post_type'   => 'attachment',
					'fields'      => 'ids',
				)
			);
			foreach ( $attachments as $attachment_id ) {
				wp_delete_attachment( $attachment_id, true );
			}
			wp_delete_post( $post_id, true );
		}

		$user_meta_keys = array(
			'organizer',
			'user_profile',
			'UserProfile',
			'tourney_license_until',
			'payhip_kauf_status',
			'payhip_last_purchase_date',
			'pd_status',
			'pd_verify_hash',
			'pd_login_fails_count',
			'pd_webauthn_keys',
			'pd_google_sub',
			'pd_org_master',
			'pd_shortname',
			'pd_shortname_slug',
			'pd_needs_shortname',
		);
		foreach ( $user_meta_keys as $meta_key ) {
			delete_metadata( 'user', 0, $meta_key, '', true );
		}

		// Benutzer der Plugin-Rollen behalten ihr Konto und werden Abonnenten.
		foreach ( array( 'tourney_admin', 'tourney_master' ) as $role ) {
			$users = get_users(
				array(
					'role'   => $role,
					'fields' => 'all',
				)
			);
			foreach ( $users as $user ) {
				$user->remove_role( $role );
				if ( empty( $user->roles ) ) {
					$user->add_role( 'subscriber' );
				}
			}
			remove_role( $role );
		}
	}

	$options = array(
		'tourney_db_version',
		'tourney_version',
		'tourney_stats_db',
		'tourney_push_db',
		'tourney_changelog_db',
		'tourney_vapid',
		'tourney_club_redirects',
		'tourney_server_url',
		'tourney_turnstile_key',
		'tourney_turnstile_secret',
		'tourney_lang_rules',
		'tourney_app_rules',
		'tourney_static_rules',
	);
	foreach ( $options as $option ) {
		delete_option( $option );
	}

	foreach ( array( 'tourney_stats', 'tourney_push', 'tourney_changelog' ) as $table ) {
		// phpcs:ignore WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching, WordPress.DB.DirectDatabaseQuery.SchemaChange -- eigene Tabelle des Plugins, Name aus $wpdb->prefix
		$wpdb->query( 'DROP TABLE IF EXISTS `' . esc_sql( $wpdb->prefix . $table ) . '`' );
	}

	wp_clear_scheduled_hook( 'tourney_stats_mail' );
	wp_clear_scheduled_hook( 'tourney_demo_cleanup' );

	// Transients: Passwort-Reset-Grenzen, Google-Login, WebAuthn-Challenges.
	foreach ( array( 'tourney_pw_user_', 'tourney_g_', 'pd_webauthn_' ) as $prefix ) {
		$like_value   = $wpdb->esc_like( '_transient_' . $prefix ) . '%';
		$like_timeout = $wpdb->esc_like( '_transient_timeout_' . $prefix ) . '%';
		// phpcs:ignore WordPress.DB.DirectDatabaseQuery.DirectQuery, WordPress.DB.DirectDatabaseQuery.NoCaching -- Transients mit Präfix lassen sich nur per LIKE finden
		$wpdb->query( $wpdb->prepare( "DELETE FROM {$wpdb->options} WHERE option_name LIKE %s OR option_name LIKE %s", $like_value, $like_timeout ) );
	}
}

$tourney_delete_data = defined( 'TOURNEY_UNINSTALL_DELETE_DATA' ) && TOURNEY_UNINSTALL_DELETE_DATA;

if ( is_multisite() ) {
	foreach ( get_sites( array( 'fields' => 'ids' ) ) as $tourney_site_id ) {
		switch_to_blog( $tourney_site_id );
		tourney_uninstall_site( $tourney_delete_data );
		restore_current_blog();
	}
} else {
	tourney_uninstall_site( $tourney_delete_data );
}
