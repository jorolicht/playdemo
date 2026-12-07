#!/bin/bash
# Kopiert die Testinstallation (ohne Daten) und ein Plugin-ZIP auf einen Rechner.
#
# Aufruf:  ./deploy.sh <ssh-ziel> [zip] [zielverzeichnis]
#   ssh-ziel        z. B. shuttle
#   zip             Plugin-ZIP; Default: target/wordpress/tourney-embed.zip (aus "APP_FWS=false sbt packageWp")
#   zielverzeichnis Default: ~/embed
#
# Danach auf dem Zielrechner: cd ~/embed && ./start.sh && ./setup.sh
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
set -euo pipefail

TARGET="${1:?Aufruf: $0 <ssh-ziel> [zip] [zielverzeichnis]}"
ZIP="${2:-$SCRIPT_DIR/../../../target/wordpress/tourney-embed.zip}"
DEST="${3:-embed}"

[ -f "$ZIP" ] || { echo "❌ $ZIP fehlt"; exit 1; }
unzip -p "$ZIP" turnierservice/includes/config.php 2>/dev/null | grep -q "TOURNEY_FWS', false" \
    || echo "⚠️  $ZIP ist offenbar nicht die Embed-Variante (TOURNEY_FWS=false)"

ssh "$TARGET" "mkdir -p $DEST/plugin $DEST/wordpress"
scp -q "$SCRIPT_DIR"/{docker-compose.yml,.env.example,start.sh,stop.sh,setup.sh,reset.sh} "$TARGET:$DEST/"
scp -q "$SCRIPT_DIR"/wordpress/{Dockerfile,uploads.ini} "$TARGET:$DEST/wordpress/"
scp -q "$ZIP" "$TARGET:$DEST/plugin/"

if ! ssh "$TARGET" "test -f $DEST/.env"; then
    echo "⚠️  $TARGET:$DEST/.env fehlt: aus .env.example anlegen und Passwörter setzen"
fi
echo "✅ Kopiert nach $TARGET:$DEST (Plugin: $(basename "$ZIP"))"
