#!/bin/bash
# Startet WordPress und MariaDB (baut das WordPress-Image beim ersten Start).
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
set -euo pipefail
cd "$SCRIPT_DIR"
[ -f .env ] || { echo "❌ .env fehlt (Vorlage: .env.example)"; exit 1; }
docker compose --env-file .env up -d --build
echo "✅ Docker Container sind gestartet."
