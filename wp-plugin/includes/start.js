/**
 * Startet den Scala.js-Client (Modul "tourney-main", js/main.js) mit den Werten aus den data-Attributen von
 * #Main_ParamId, die der Shortcode [tourney] ausgibt. Eingebunden mit wp_enqueue_script_module() (tourney.php).
 */
import { startApp } from 'tourney-main';

const param = document.getElementById( 'Main_ParamId' );
if ( param ) {
	startApp( param.dataset.version || '', param.dataset.loglevel || '', param.dataset.tourney || '' );
}
