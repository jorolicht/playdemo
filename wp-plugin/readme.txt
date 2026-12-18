=== Joroli Tournament Organizer ===
Contributors: joroli
Donate link: https://joroli.de
Tags: tournament, table tennis, badminton, pickleball, swiss system
Requires at least: 6.5
Tested up to: 7.2
Requires PHP: 8.2
Stable tag: 1.5.52
License: GPLv2 or later
License URI: https://www.gnu.org/licenses/gpl-2.0.html

Organize table tennis, badminton, pickleball and other sports tournaments in WordPress: registration, draws, groups, knockout and Swiss system, live results.

== Description ==

Joroli Tournament Organizer turns a WordPress page into a complete tournament management application. Organizers create tournaments with several competitions, manage players and clubs, run the draw and enter results; players and spectators follow the tournament live on the same page.

The application runs in the browser as a single-page application and stores all data in your WordPress database (custom post type `tourney` and the REST namespace `tourney/v1`). It is embedded into your theme with the shortcode `[tourney]`.

= Features =

* Tournaments with several competitions (singles and doubles), players and clubs.
* Sports: table tennis (TTR, sets to 11), pickleball (DUPR ratings, games to 11, best of 3, courts) and badminton (games to 21, best of 3, courts, no rating); the sport is chosen per tournament.
* Tournament formats: groups, knockout (single elimination), Swiss system and round robin, also combined in several stages.
* Draw and seeding based on rankings or rating values.
* Result entry with automatic standings and brackets.
* Printing of referee sheets, match reports and certificates.
* Public online registration for players with waiting list (optionally protected by Cloudflare Turnstile).
* Announcements to players, optionally as push notifications to their devices.
* Organizers log in with their WordPress account; everyone with edit rights for the page can manage its tournament.
* User interface in German and English.

= Source code and build =

The JavaScript file `js/main.js` is compiled from Scala source code with Scala.js and minified with terser; a source map (`js/main.js.map`) is included. The complete, human-readable source code of the plugin and the client is available at:

https://github.com/jorolicht/playdemo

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

The plugin was developed for table tennis, but groups, knockout, Swiss system and round robin can be used for other sports with matches between two players or teams as well.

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

== Changelog ==

= 1.5.52 =
* Passkey login only after the email address is confirmed

= 1.5.51 =
* New name: Joroli Tournaments at joroli.de

= 1.5.50 =
* New sports: pickleball and badminton

= 1.5.49 =
* Push notifications are sent through the WordPress HTTP API

= 1.5.48 =
* The WordPress plugin is now called "Joroli Tournament Organizer"

= 1.5.47 =
* Live features (connection to the tournament server) work again

= 1.5.46 =
* Push notifications can be enabled again

= 1.5.45 =
* WordPress.org preparation: new name, prefixed stored data, security improvements

= 1.5.44 =
* Embed plugin: theme stays unchanged on tournament pages, push notifications without third-party libraries (smaller plugin)

= 1.5.43 =
* Embed plugin for WordPress.org: tournament stored in its own page, login via WordPress, translations

= 1.5.42 =
* Missing texts added.

= 1.5.41 =
* Registration email also in English.

= 1.5.40 =
* Plugin page shows the latest changes.

= 1.5.39 =
* Cleanup: unused JWT authentication removed.

= 1.5.38 =
* Moved tournaments and demos editable again.

= 1.5.37 =
* Display errors are reported clearly.

= 1.5.36 =
* Contact page with photo.

= 1.5.35 =
* Management page in English.

= 1.5.34 =
* English interface complete, clearer error messages.

= 1.5.33 =
* Attendance on tournament day, better click-TT matching.

= 1.5.32 =
* New tournaments appear immediately under „My tournaments“.

= 1.5.31 =
* New: switch features on and off per tournament.

= 1.5.30 =
* New: hall plan with table numbers.

= 1.5.29 =
* Technical clean-up.

= 1.5.28 =
* Security: XML-RPC disabled.

= 1.5.27 =
* Administration: purchases are kept when saving.

= 1.5.26 =
* Purchased tournaments available right away.

= 1.5.25 =
* Tournament packs are credited in full.

= 1.5.24 =
* Hall poster with QR code for “My Tournament”.

= 1.5.23 =
* Help: tips for internet in the hall.

= 1.5.22 =
* Buttons fully visible in narrow windows.

= 1.5.21 =
* Consistent spacing to the end of the page on all pages.

= 1.5.20 =
* Announcements card can be collapsed.

= 1.5.19 =
* Try announcements in the demo tournament.

= 1.5.18 =
* New: retirements and walkovers according to the rules; improved click-TT export.

= 1.5.17 =
* Easier sign-up: the short name is assigned automatically.

= 1.5.16 =
* New: try the demo tournament in the cloud without a quota.

= 1.5.15 =
* New: clubs with a shared quota, club admins and short names.

= 1.5.14 =
* Security: tighter permissions for tournament admins.

= 1.5.13 =
* New: sign in with Google; no connections to third parties on page load.

= 1.5.12 =
* New: reset your password directly in the app.

= 1.5.11 =
* New: remarks on matches; match board with “Last name, First name”.

= 1.5.10 =
* Result entry: player names as “Last name, First name”.

= 1.5.9 =
* New: personal statistics in “My Tournament”.

= 1.5.8 =
* New: medal table, player statistics, export for Excel/PDF and push notifications for announcements.

= 1.5.7 =
* Fix: page layout with a single scrollbar.

= 1.5.6 =
* New: announcements from the tournament management in “My Tournament” and on the match board.

= 1.5.5 =
* New: head-to-head when tied on points in tables.

= 1.5.4 =
* Fix for the Braunschweig system in knockouts; names from the scoring system.

= 1.5.3 =
* New: “Scoring System” page – scoring and tables explained in detail.

= 1.5.2 =
* New: links to TTC Freising Lerchenfeld and the BTTV in the footer.

= 1.5.1 =
* New: online registration with waiting list and email confirmation.

= 1.5.0 =
* New: copy a tournament – template from last year.

= 1.4.9 =
* Demo tournament: running matches show a realistic playing time.

= 1.4.8 =
* Help & user guide now also in English.

= 1.4.7 =
* New: help & user guide with screenshots (German).

= 1.4.6 =
* Swiss system: optimal pairing of subsequent rounds.

= 1.4.5 =
* Feature overview updated: teams, online registration, “My Tournament” and more.

= 1.4.4 =
* Single tournament and 5-pack can now be bought online.

= 1.4.3 =
* New pricing: single tournament, 5-pack, club and association licence.

= 1.4.2 =
* Custom logo per tournament on the tournament page and certificates.

= 1.4.1 =
* “My Tournament”: personal view for players with next matches, results and standings.

= 1.4.0 =
* Online registration for competitions, multi-user editing with change log.

= 1.3.1 =
* Daily statistics mail to the website administrator.

= 1.3.0 =
* New modes: double round robin (first and second leg) and double elimination.

= 1.2.2 =
* ClickTT menu in the tournament overview, consistent start buttons and finalizing in the administration.

= 1.2.1 =
* Fixes: team lineup, draw start button and Offline App hint.

= 1.2.0 =
* Team competitions, scoring systems per sport and a reworked competition workflow.

= 1.1.0 =
* New offline app: organize tournaments in your browser without internet, installable as an app.

= 1.0.8 =
* New colors on the home page, a more compact layout, and a new contact email address.

= 1.0.7 =
* Fix: emails (registration, password) are sent through the configured mail server again.

= 1.0.6 =
* Login errors in the error dialog with details, plus search engine fixes.

= 1.0.5 =
* Competition list as a tree with stages, certificates tab, error dialog with details, plus page URLs and an English version of the website.

= 1.0.4 =
* Embeddable plugin with download area, permission checks based on write access, unified creation, and a warning for unsaved changes.

= 1.0.3 =
* Status bar for last tournament (Local/Cloud) with quick load & delete, streamlined demo start, and improved stage/result entry.

= 1.0.2 =
* Cloudflare Turnstile CAPTCHA protection for registration, extended backup configuration, and Docker improvements.

= 1.0.1 =
* Shortcode options for display modes and WebAuthn/Passkey support.

= 1.0.0 =
* Initial release of the Tourney WordPress Plugin with Scala.js client integration.
