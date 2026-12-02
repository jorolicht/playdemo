import path from 'path';

/**
 * Gemeinsame Anmeldung des Administrators für die E2E-Tests (siehe tests/auth.setup.ts).
 *
 * Die Datei ADMIN_STATE enthält einen gültigen Anmelde-Cookie und ist per .gitignore ausgeschlossen.
 * Specs, die sich abmelden oder die Anmeldung selbst prüfen, dürfen diesen Zustand nicht verwenden (Abmelden beendet
 * die gemeinsame Sitzung für alle Tests).
 */
export const ADMIN_STATE = path.resolve(__dirname, '../.auth/admin.json');

/** Zugangsdaten des Administrators aus test/e2e/.env. */
export const ADMIN_USER = process.env.WP_ADMIN_USER || '';
export const ADMIN_PASS = process.env.WP_ADMIN_PASSWORD || '';
