#!/bin/bash
# Installiert Plugin-ZIP und Embed-ZIP einer Version auf einem Server (Stack /opt/docker/tourney).
# Aufruf (im Projektverzeichnis): server/docker/prod/deploy_plugin.sh <ssh-ziel> <version>
# Voraussetzung: Pakete gebaut (sbt buildMsg packageWp && APP_FWS=false sbt publishWp), SSH-Zugang ohne Passwort.
# Ablauf: Sicherung (backup.sh) → Upload mit Prüfsumme → Plugin installieren, Embed-ZIP veröffentlichen → .env (MINOR/PATCH/APP_DATE)
set -u
HOST="$1"; VER="$2"
SSH="ssh -o BatchMode=yes -o ConnectTimeout=15 -o ServerAliveInterval=10 -o ServerAliveCountMax=3"
EMBED="server/docker/prod/downloads/tourney-embed-$VER.zip"
FWS="target/wordpress/tourney-$VER.zip"
echo "== $HOST: Sicherung"
$SSH "$HOST" 'cd /opt/docker/tourney && ./backup.sh 2>&1 | tail -1' || exit 1
echo "== $HOST: Upload"
for f in "$EMBED" "$FWS"; do
  for i in 1 2 3; do rsync -a --partial -e "$SSH" "$f" "$HOST:/tmp/$(basename "$f")" && break; done
done
LOCAL=$(shasum -a 256 "$EMBED" "$FWS" | awk '{print $1}' | tr '\n' ' ')
REMOTE=$($SSH "$HOST" "sha256sum /tmp/$(basename "$EMBED") /tmp/$(basename "$FWS")" | awk '{print $1}' | tr '\n' ' ')
if [ "$LOCAL" != "$REMOTE" ]; then echo "Prüfsummen weichen ab: $LOCAL / $REMOTE"; exit 1; fi
echo "Prüfsummen ok"
echo "== $HOST: Installation"
$SSH "$HOST" "set -e
cd /opt/docker/tourney/downloads
cp /tmp/tourney-embed-$VER.zip .tourney-embed-$VER.zip.part; mv .tourney-embed-$VER.zip.part tourney-embed-$VER.zip
cp tourney-embed-$VER.zip .latest.part; mv .latest.part tourney-embed-latest.zip
docker cp /tmp/tourney-$VER.zip wp-cli-instance:/tmp/tourney-$VER.zip
W='timeout 120 docker exec -u 33:33 wp-cli-instance wp --path=/var/www/html'
\$W plugin install /tmp/tourney-$VER.zip --force --activate 2>&1 | grep -E 'Success|Error|aktualisiert'
\$W plugin list --name=tourney 2>&1 | tail -1
\$W rewrite flush 2>&1 | tail -1
rm -f /tmp/tourney-$VER.zip /tmp/tourney-embed-$VER.zip; docker exec wp-cli-instance rm -f /tmp/tourney-$VER.zip
cd /opt/docker/tourney
PATCH=\$(echo $VER | cut -d. -f3); MINOR=\$(echo $VER | cut -d. -f2)
sed -i -e \"s/^MINOR=[0-9]*\$/MINOR=\$MINOR/\" -e \"s/^PATCH=[0-9]*\$/PATCH=\$PATCH/\" -e 's/^APP_DATE=\"[0-9-]*\"\$/APP_DATE=\"$(date +%F)\"/' .env
grep -E '^(MAJOR|MINOR|PATCH|APP_DATE)=' .env | tr '\n' ' '; echo
docker logs --since 5m wp-gmp-instance 2>&1 | grep -i -E 'fatal|php (warning|error|parse)' | tail -3 || true"
