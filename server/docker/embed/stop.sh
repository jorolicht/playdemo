#!/bin/bash
# Stoppt und entfernt die Container; Daten in wp_data/ und db_data/ bleiben erhalten.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
set -euo pipefail
cd "$SCRIPT_DIR"
docker compose --env-file .env down
echo "✅ Docker Container sind gestoppt."
