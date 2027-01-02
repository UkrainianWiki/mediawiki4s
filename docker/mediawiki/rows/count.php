<?php
/** Puts counters into the code that makes the rows of a module: {module}. What another module had is
 * taken out first. */
require __DIR__ . '/load.php';
const INCLUDES = '/var/www/html/includes/Api/';
foreach ( glob( INCLUDES . '*.php.orig' ) as $original ) {
	rename( $original, substr( $original, 0, -strlen( '.orig' ) ) );
}
$instrument = new Instrument;
foreach ( givenFor( $argv[1] )['rowCode'] as $file => $where ) {
	$code = file_get_contents( INCLUDES . $file );
	$counted = $instrument->code( $file, $code, $where );
	token_get_all( $counted, TOKEN_PARSE ); // throws where a counter broke the code
	rename( INCLUDES . $file, INCLUDES . "$file.orig" );
	file_put_contents( INCLUDES . $file, $counted );
}
writeJson( SEEN . "/$argv[1]/points.json", $instrument->points );
