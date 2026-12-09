#!/usr/bin/env bash
# Überträgt ein Release des Embed-Plugins ins SVN-Repository von WordPress.org (trunk/, tags/<version>/, assets/).
#
# Aufruf:  site/wporg/svn_deploy.sh <version> [--commit] [--repo <url>]
#   version   z. B. 1.5.43; erwartet target/wordpress/tourney-embed-<version>.zip (aus "APP_FWS=false sbt packageWp")
#   --commit  überträgt die Änderungen (sonst nur Vorbereitung und Anzeige von "svn status")
#   --repo    SVN-URL; Default https://plugins.svn.wordpress.org/joroli-tournament-organizer (zum Testen z. B. file:///…)
#
# Arbeitskopie: target/wporg-svn (nur trunk, assets und das neue Tag werden vollständig geladen).
# Grafiken für assets/ kommen aus site/wporg/assets (make_assets.cjs).
# Anmeldung beim Commit: WordPress.org-Benutzer (SVN_USER, Default joroli) mit dem SVN-Passwort aus dem Profil
# (https://profiles.wordpress.org/me/profile/edit/group/3/?screen=svn-password), nicht dem Login-Passwort.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
VERSION="${1:?Aufruf: $0 <version> [--commit] [--repo <url>]}"
shift
COMMIT=false
REPO="https://plugins.svn.wordpress.org/joroli-tournament-organizer"
while [ $# -gt 0 ]; do
    case "$1" in
        --commit) COMMIT=true ;;
        --repo) REPO="${2:?--repo ohne URL}"; shift ;;
        *) echo "❌ unbekannte Option $1"; exit 1 ;;
    esac
    shift
done

ZIP="$ROOT/target/wordpress/tourney-embed-$VERSION.zip"
WC="$ROOT/target/wporg-svn"
ASSETS="$ROOT/site/wporg/assets"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# Prüfungen am ZIP: Embed-Variante, Version im Plugin-Header und Stable tag der readme.txt
[ -f "$ZIP" ] || { echo "❌ $ZIP fehlt (APP_FWS=false sbt packageWp)"; exit 1; }
unzip -q "$ZIP" -d "$TMP"
SRC="$TMP/joroli-tournament-organizer"   # Ordner des Embed-ZIPs = Slug
grep -q "TOURNEY_FWS', false" "$SRC/includes/config.php" || { echo "❌ ZIP ist nicht die Embed-Variante"; exit 1; }
grep -q "^ \* Version: $VERSION\$" "$SRC/tourney.php" || { echo "❌ Version im Plugin-Header ist nicht $VERSION"; exit 1; }
grep -q "^Stable tag: $VERSION\$" "$SRC/readme.txt" || { echo "❌ Stable tag in readme.txt ist nicht $VERSION"; exit 1; }

# Arbeitskopie anlegen bzw. aktualisieren (tags/ nur oberflächlich, damit nicht alle alten Versionen geladen werden)
if svn ls "$REPO/tags/$VERSION" >/dev/null 2>&1; then
    echo "❌ tags/$VERSION existiert bereits im SVN (Versionen werden nicht überschrieben)"; exit 1
fi
if [ ! -d "$WC/.svn" ]; then
    svn checkout -q --depth immediates "$REPO" "$WC"
else
    # Reste eines früheren Laufs ohne --commit verwerfen
    svn revert -q -R "$WC"
    svn cleanup -q --remove-unversioned "$WC"
fi
svn update -q --set-depth infinity "$WC/trunk" "$WC/assets"
svn update -q --set-depth immediates "$WC/tags"

# trunk/ und assets/ auf den Stand des ZIPs bzw. von site/wporg/assets bringen
rsync -a --delete --exclude .svn "$SRC/" "$WC/trunk/"
rsync -a --delete --exclude .svn --include '*.png' --include '*.jpg' --include '*.gif' --include '*.svg' --exclude '*' \
    "$ASSETS/" "$WC/assets/"

# neue Dateien hinzufügen, entfernte löschen
svn add -q --force "$WC/trunk" "$WC/assets" --auto-props --parents
svn status "$WC/trunk" "$WC/assets" | awk '/^!/ { sub(/^!+/, ""); print }' | while read -r f; do svn rm -q "$f"; done

# Grafiken mit MIME-Typ, damit WordPress.org sie anzeigt statt zum Download anbietet
for f in "$WC"/assets/*; do
    case "$f" in
        *.png) svn propset -q svn:mime-type image/png "$f" ;;
        *.jpg) svn propset -q svn:mime-type image/jpeg "$f" ;;
        *.gif) svn propset -q svn:mime-type image/gif "$f" ;;
        *.svg) svn propset -q svn:mime-type image/svg+xml "$f" ;;
    esac
done

# Tag als Kopie von trunk
svn copy -q "$WC/trunk" "$WC/tags/$VERSION"

echo "Änderungen (Kurzfassung):"
svn status "$WC" | cut -c1 | sort | uniq -c | sed 's/^/  /'
svn status "$WC" --depth immediates | sed 's/^/  /'

if $COMMIT; then
    svn commit "$WC" -m "Release $VERSION" --username "${SVN_USER:-joroli}"
    echo "✅ $VERSION übertragen: https://wordpress.org/plugins/joroli-tournament-organizer/"
else
    echo "ℹ️  Nur vorbereitet in $WC. Übertragen mit: $0 $VERSION --commit"
fi
