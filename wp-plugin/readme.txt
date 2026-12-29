=== Joroli Tournament Organizer ===
Contributors: joroli
Donate link: https://joroli.de
Tags: tournament, table tennis, darts, badminton, chess
Requires at least: 6.5
Tested up to: 7.2
Requires PHP: 8.2
Stable tag: 1.5.62
License: GPLv2 or later
License URI: https://www.gnu.org/licenses/gpl-2.0.html

Table tennis, badminton, pickleball, squash, darts and chess tournaments in WordPress: registration, draws, knockout, Swiss system, live results.

== Description ==

Joroli Tournament Organizer turns a WordPress page into a complete tournament management application. Organizers create tournaments with several competitions, manage players and clubs, run the draw and enter results; players and spectators follow the tournament live on the same page.

The application runs in the browser as a single-page application and stores all data in your WordPress database (custom post type `tourney` and the REST namespace `tourney/v1`). It is embedded into your theme with the shortcode `[tourney]`.

= Features =

* Tournaments with several competitions (singles and doubles), players and clubs.
* Six sports built in: table tennis, badminton, pickleball, squash, darts and chess (see below); the sport is chosen per tournament.
* Tournament formats: groups, knockout (single elimination), Swiss system and round robin, also combined in several stages.
* Draw and seeding based on rankings or rating values.
* Result entry with automatic standings and brackets.
* Printing of referee sheets, match reports and certificates.
* Public online registration for players with waiting list (optionally protected by Cloudflare Turnstile).
* Announcements to players, optionally as push notifications to their devices.
* Organizers log in with their WordPress account; everyone with edit rights for the page can manage its tournament.
* User interface in German and English.

= Supported sports =

**Table tennis tournaments:** sets to 11, best of 3, 5 or 7 sets; draw and seeding by TTR rating.

**Badminton tournaments:** games to 21, best of 3; matches assigned to courts.

**Pickleball tournaments:** games to 11, single game, best of 3 or 5; DUPR ratings for draw and seeding; matches assigned to courts.

**Squash tournaments:** games to 11, best of 5 or 3; matches assigned to courts.

**Darts tournaments:** leg score per match, best of 3 up to 11 legs; standings with leg difference; matches assigned to boards.

**Chess tournaments:** results 1-0, ½-½ and 0-1 with White and Black; Swiss system paired by the FIDE Dutch rules (pairing engine bbpPairings, runs in the browser) with selectable number of rounds and initial colour, half-point and zero-point byes and withdrawals; round robin with Berger tables; tiebreaks Buchholz, Buchholz cut 1, Sonneborn-Berger, direct encounter and wins; Elo/DWZ rating, FIDE ID and federation; TRF export for rating officers; games assigned to boards.

For every sport: groups, knockout, Swiss system and round robin, online registration, live results and certificates with designs in the colour of the sport.

= Source code and build =

The JavaScript file `js/main.js` is compiled from Scala source code with Scala.js and minified with terser. The complete, human-readable source code of the plugin and the client is available at:

https://github.com/jorolicht/playdemo

The chess pairing engine in `lib/bbppairings/` (`bbpPairings.wasm` with its loader `bbpPairings.js`) is the unmodified C++ program bbpPairings by Jeremy Bierema (Apache License 2.0, see `lib/bbppairings/LICENSE.txt` and `Apache-2.0.txt`; source code: https://github.com/BieremaBoyzProgramming/bbpPairings), compiled to WebAssembly with Emscripten by `wasm/bbppairings/build.sh` in the repository. `lib/bbppairings/VERSION` lists the version and the SHA-256 checksums; `lib/bbppairings/worker.js` is plain JavaScript of this plugin.

Build: install sbt, Node.js and Composer, then run `APP_FWS=false sbt packageWp` in the repository root. The installable ZIP is created as `target/wordpress/tourney-embed-<version>.zip`. Details are described in `README.md` of the repository.

== External services ==

This plugin connects to the following external services. No data is sent to any service operated by the plugin author.

= Cloudflare Turnstile (optional) =

Used to protect the public player registration against bots (without Turnstile, a simple arithmetic question is asked). It is only active if a Turnstile site key and secret key are configured under "Settings > Tournament Organizer". If these fields are empty, the keys of the plugin "Simple Cloudflare Turnstile" or the environment variables `TURNSTILE_SITEKEY`/`TURNSTILE_SECRET` are used.

* When a protected form is shown, the visitor's browser loads the Turnstile script from `challenges.cloudflare.com`.
* When the form is submitted, the WordPress server sends the Turnstile token, the secret key and the visitor's IP address to `https://challenges.cloudflare.com/turnstile/v0/siteverify` to verify it.

Service provider: Cloudflare, Inc. – [Terms of Use](https://www.cloudflare.com/website-terms/), [Privacy Policy](https://www.cloudflare.com/privacypolicy/)

= Web Push services of the browser vendors (optional) =

Players can subscribe to push notifications for a tournament. The subscription address is provided by the push service of the player's browser (for example Google Firebase Cloud Messaging for Chrome, Mozilla Push Service for Firefox, Apple Push Notification service for Safari). When an organizer sends an announcement, the WordPress server sends the encrypted message to that address. Nothing is sent if no device has subscribed.

* Google: [Terms of Service](https://policies.google.com/terms), [Privacy Policy](https://policies.google.com/privacy)
* Mozilla: [Terms](https://www.mozilla.org/about/legal/terms/services/), [Privacy Notice](https://www.mozilla.org/privacy/firefox/)
* Apple: [Terms](https://www.apple.com/legal/internet-services/), [Privacy Policy](https://www.apple.com/legal/privacy/)

= Links to map and calendar services =

The tournament page contains links to OpenStreetMap, Google Maps and Google Calendar (venue address and tournament date). No data is transferred unless the visitor clicks such a link.

== Installation ==

1. Upload the plugin ZIP via "Plugins > Add New > Upload Plugin" or extract it to `/wp-content/plugins/tourney`.
2. Activate the plugin in the "Plugins" menu.
3. Create a page and insert the shortcode `[tourney]`. Users with edit rights for this page log in with their WordPress account and create the tournament (or a single competition) directly in this page. Visitors see the tournament once it exists.
4. Optional: enter the Cloudflare Turnstile keys under "Settings > Tournament Organizer" (see "External services").

== Frequently Asked Questions ==

= Where are the tournament data stored? =

In your WordPress database: tournaments as posts of the custom post type `tourney`, additional data in post meta and three own tables (`tourney_stats`, `tourney_push`, `tourney_changelog`). No data is stored outside your WordPress installation.

= Which sports are supported? =

Table tennis, pickleball, badminton, squash, darts and chess are built in, with their scoring rules and rating values (TTR for table tennis, DUPR for pickleball, Elo/DWZ for chess). The sport is chosen per tournament. Groups, knockout, Swiss system and round robin also work for other sports with matches between two players or teams.

= Which languages are available? =

The user interface is available in German and English. The language follows the browser or can be switched in the application.

= Does the plugin work with my theme? =

The application is displayed inside the content area of your theme and uses Bootstrap 5, which is bundled with the plugin.

= What happens when I delete the plugin? =

Deleting the plugin removes its settings, its own database tables (statistics, push subscriptions, change log), scheduled tasks and temporary data. Tournaments and players are kept, so a reinstallation finds them again. To remove them as well, add `define( 'TOURNEY_UNINSTALL_DELETE_DATA', true );` to `wp-config.php` before deleting the plugin. User accounts are never deleted.

== Privacy ==

The plugin stores personal data of players entered by organizers or through the public registration (name, club, year of birth, gender, e-mail address, WhatsApp number, rating). Organizers are responsible for informing players according to the applicable data protection law. Usage statistics are counted per day without IP addresses or other personal data.

== Screenshots ==

1. Start view of a page with the [tourney] shortcode for editors: try the demo, create a full tournament or a single competition.
2. Tournament administration: competitions, announcements and tournament data.
3. Round robin group with standings.
4. Knockout bracket with results.
5. Public tournament page for visitors: competitions, schedule and registration status.
6. Settings page for Cloudflare Turnstile (protection of the public player registration).
7. Table tennis certificate, design "Classic" with a custom background image.
8. Badminton certificate, design "Modern" in the colour of the sport.
9. Pickleball certificate, design "Classic".
10. Squash certificate, design "Modern".
11. Darts certificate, design "Classic" with a dartboard background.
12. Chess certificate, design "Modern" with a chessboard background.

== Changelog ==

= 1.5.62 =
* Search by sport

= 1.5.61 =
* Chess: CSV import with chess columns and printable progress table

= 1.5.60 =
* New sport chess with FIDE pairing

= 1.5.59 =
* Sports in the plugin directory, English certificate fixed

= 1.5.58 =
* Copying a tournament keeps the certificate background image

= 1.5.57 =
* Certificates: designs for every sport and background image

= 1.5.56 =
* Darts: table and export with legs

= 1.5.55 =
* Darts as a new sport

= 1.5.54 =
* Squash and match scheduling

= 1.5.53 =
* Available tournaments shown in the user menu (website only)

= 1.5.52 =
* Security: the account status is checked for every login method

= 1.5.51 =
* Plugin and author links point to joroli.de

= 1.5.50 =
* New sports: pickleball and badminton

= 1.5.49 =
* Push notifications are sent through the WordPress HTTP API

= 1.5.48 =
* The plugin is now called "Joroli Tournament Organizer"

= 1.5.47 =
* Bug fixes

= 1.5.46 =
* Push notifications can be enabled again

= 1.5.45 =
* WordPress.org preparation: new name, prefixed stored data, security improvements

= 1.5.44 =
* Theme stays unchanged on tournament pages, push notifications without third-party libraries (smaller plugin)

= 1.5.43 =
* First version for WordPress.org: tournament stored in its own page, login via WordPress, translations
