#!/usr/bin/env bash
# Übersetzungen des Plugins aktualisieren (GNU gettext: xgettext, msgmerge, msgfmt).
#
#   1. joroli-tournament-organizer.pot aus den PHP-Dateien erzeugen (ohne vendor und includes/fws außer webauthn.php/password.php)
#   2. joroli-tournament-organizer-de_DE.po mit der neuen Vorlage abgleichen (neue Texte danach in der .po übersetzen)
#   3. .mo für de_DE und die deutschen Varianten (formal, AT, CH) erzeugen
#
# Aufruf: wp-plugin/languages/update.sh
set -euo pipefail
cd "$(dirname "$0")/.."

# aus includes/fws nur die übersetzten Module der Website (Passkeys, Passwort-Reset)
files=$( { find tourney.php uninstall.php includes -name '*.php' -not -path 'includes/fws/*'; echo includes/fws/webauthn.php; echo includes/fws/password.php; } | sort)

# shellcheck disable=SC2086
xgettext --language=PHP --from-code=UTF-8 --add-comments=translators: \
    --keyword=__:1 --keyword=_e:1 --keyword=esc_html__:1 --keyword=esc_html_e:1 \
    --keyword=esc_attr__:1 --keyword=esc_attr_e:1 --keyword=_x:1,2c --keyword=_n:1,2 \
    --package-name="Joroli Tournament Organizer" --package-version="$(sed -n 's/^ \* Version: //p' tourney.php)" \
    --msgid-bugs-address=https://github.com/jorolicht/playdemo/issues \
    --sort-by-file --no-wrap -o languages/joroli-tournament-organizer.pot $files

# Beschreibung aus dem Plugin-Header (wird von WordPress über die Text-Domain übersetzt)
desc=$(sed -n 's/^ \* Description: //p' tourney.php)
printf '\n#. Description of the plugin\nmsgid "%s"\nmsgstr ""\n' "${desc//\"/\\\"}" >> languages/joroli-tournament-organizer.pot

msgmerge --quiet --update --backup=none --no-wrap --no-fuzzy-matching languages/joroli-tournament-organizer-de_DE.po languages/joroli-tournament-organizer.pot
msgfmt --check --statistics -o languages/joroli-tournament-organizer-de_DE.mo languages/joroli-tournament-organizer-de_DE.po
for loc in de_DE_formal de_AT de_CH; do
    cp languages/joroli-tournament-organizer-de_DE.mo "languages/joroli-tournament-organizer-$loc.mo"
done
