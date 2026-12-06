#!/bin/bash
# Richtet WordPress ein und installiert das Tourney-Plugin (Embed-Variante, APP_FWS=false).
#
# Aufruf:  ./setup.sh [zip]
#   zip   Plugin-ZIP im Verzeichnis plugin/ (Dateiname) oder URL;
#         Default: neueste Datei plugin/tourney-embed*.zip
#
# Mehrfach aufrufbar: Ist WordPress schon installiert, wird nur das Plugin (neu) installiert.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
set -euo pipefail
cd "$SCRIPT_DIR"

set -a; source .env; set +a

# WP-CLI im Tools-Container
wp() {
    docker compose --progress quiet --env-file .env run --rm -T wp-cli wp "$@" \
        2> >(grep -v "No services to build" >&2)
}

# Plugin-Quelle bestimmen
ZIP="${1:-}"
if [ -z "$ZIP" ]; then
    ZIP=$(ls -t plugin/tourney-embed*.zip 2>/dev/null | head -1 || true)
    [ -n "$ZIP" ] || { echo "❌ Kein Plugin-ZIP in plugin/ gefunden"; exit 1; }
fi
case "$ZIP" in
    http://*|https://*) SRC="$ZIP" ;;
    *) [ -f "plugin/$(basename "$ZIP")" ] || { echo "❌ plugin/$(basename "$ZIP") fehlt (ZIP muss in plugin/ liegen)"; exit 1; }
       SRC="/plugin/$(basename "$ZIP")" ;;
esac

# Warten, bis der WordPress-Container wp-config.php angelegt hat und die Datenbank antwortet
echo "⏳ Warte auf WordPress und Datenbank …"
for i in $(seq 1 60); do
    if [ -f wp_data/wp-config.php ] \
        && docker compose --env-file .env exec -T db healthcheck.sh --connect --innodb_initialized >/dev/null 2>&1; then break; fi
    [ "$i" = 60 ] && { echo "❌ WordPress/Datenbank nicht bereit (./start.sh ausgeführt?)"; exit 1; }
    sleep 2
done

if ! wp core is-installed 2>/dev/null; then
    echo "🔧 Installiere WordPress …"
    wp core install --url="$WP_URL" --title="$WP_TITLE" \
        --admin_user="$WP_ADMIN_USER" --admin_password="$WP_ADMIN_PASSWORD" \
        --admin_email="$WP_ADMIN_EMAIL" --skip-email
    if [ -n "${WP_LOCALE:-}" ] && [ "$WP_LOCALE" != "en_US" ]; then
        wp language core install "$WP_LOCALE" --activate
    fi
    # Sprechende Permalinks (Slug-Struktur des Plugins)
    wp rewrite structure '/%postname%/' --hard
fi

echo "📦 Installiere Plugin aus $ZIP …"
wp plugin install "$SRC" --force --activate
wp plugin list --name=tourney --fields=name,status,version

# Testseite mit dem Shortcode als Startseite (einmalig)
PAGE_ID=$(wp post list --post_type=page --name=turnier --field=ID --format=ids)
if [ -z "$PAGE_ID" ]; then
    PAGE_ID=$(wp post create --post_type=page --post_status=publish --post_title='Turnier' \
        --post_name=turnier --post_content='[tourney]' --porcelain)
    wp option update show_on_front page
    wp option update page_on_front "$PAGE_ID"
fi

echo "✅ Fertig: $WP_URL  (Admin: $WP_URL/wp-admin, Benutzer $WP_ADMIN_USER)"
