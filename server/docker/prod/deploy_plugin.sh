#!/bin/bash
# Installiert Plugin-ZIP und Embed-ZIP einer Version auf einem Server (Stack /opt/docker/tourney).
# Aufruf (im Projektverzeichnis): server/docker/prod/deploy_plugin.sh <ssh-ziel> <version>
# Voraussetzung: Pakete gebaut (sbt buildMsg packageWp && APP_FWS=false sbt publishWp), SSH-Zugang ohne Passwort.
# Ablauf: Sicherung (backup.sh) → Upload mit Prüfsumme → Plugin installieren, Embed-ZIP veröffentlichen → .env (MINOR/PATCH/APP_DATE)
#         → Prüfung auf dem Server (Version, Historie, Embed-ZIP, REST, PHP-Fehler); Exit-Code 2, wenn eine Prüfung fehlschlägt
# Eine einzige SSH-Verbindung (ControlMaster): alle ssh- und rsync-Aufrufe laufen als Kanäle darüber. Server, die neue
# Verbindungen begrenzen (z. B. ufw limit: höchstens 6 in 30 s, rolicht.de), brechen sonst mitten im Ablauf ab.
set -u
HOST="$1"; VER="$2"
# ControlPath unter /tmp (kurz; Unix-Sockets erlauben nur etwa 100 Zeichen), %C = Hash aus Host, Port und Benutzer
SSH="ssh -o BatchMode=yes -o ConnectTimeout=15 -o ServerAliveInterval=10 -o ServerAliveCountMax=3 \
 -o ControlMaster=auto -o ControlPath=/tmp/deploy-plugin-%C -o ControlPersist=300"
# gemeinsame Verbindung am Ende schließen (auch bei Abbruch)
trap '$SSH -O exit "$HOST" 2>/dev/null' EXIT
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

# Prüfung auf dem Server selbst (über 127.0.0.1, unabhängig vom Netz des Aufrufers, z. B. Intranet bei rolicht.de)
echo "== $HOST: Prüfung"
$SSH "$HOST" "bash -s" <<CHECK
cd /opt/docker/tourney
D=\$(grep '^MY_DOMAIN=' .env | cut -d= -f2 | tr -d "\"'")
C="curl -sk --max-time 20 --resolve \$D:443:127.0.0.1"
fail=0
check() { if [ "\$2" = "\$3" ]; then echo "  OK    \$1"; else echo "  FEHLER \$1 (erwartet \$3, erhalten \$2)"; fail=1; fi; }
check "Startseite Version"  "\$(\$C https://\$D/ | grep -o 'data-version="[^"]*"' | head -1)" 'data-version="$VER"'
check "Historie $VER"       "\$(\$C https://\$D/historie/ | grep -q 'data-version="$VER"' && echo ja || echo nein)" "ja"
check "Embed-ZIP"           "\$(\$C -o /dev/null -w '%{http_code}' https://\$D/downloads/tourney-embed-$VER.zip)" "200"
check "REST (Plugin aktiv)" "\$(\$C https://\$D/wp-json/tourney/v1/read-aci | grep -o '"msgCode":"missing_param"')" '"msgCode":"missing_param"'
check "PHP-Fehler (5 min)"  "\$(docker logs --since 5m wp-gmp-instance 2>&1 | grep -c -E 'PHP (Fatal|Parse)')" "0"
[ \$fail = 0 ] && echo "Prüfung ok: \$D $VER" || { echo "Prüfung fehlgeschlagen: \$D $VER"; exit 2; }
CHECK
