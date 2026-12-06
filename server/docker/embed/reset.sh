#!/bin/bash
# Stoppt die Container und löscht alle Daten (WordPress-Dateien und Datenbank).
# Die Dateien gehören www-data bzw. mysql, daher Löschen über einen Container (kein sudo nötig).
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
set -euo pipefail
cd "$SCRIPT_DIR"
read -r -p "Alle Daten (wp_data, db_data) löschen? [j/N] " ok
[ "$ok" = "j" ] || exit 0
docker compose --env-file .env down
docker run --rm -v "$SCRIPT_DIR:/data" mariadb:10.11 rm -rf /data/wp_data /data/db_data
echo "✅ Installation gelöscht. Neu aufsetzen: ./start.sh && ./setup.sh <zip>"
