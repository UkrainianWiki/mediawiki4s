<?php
// Reads a text a line, as JSON, and writes what PHP's DateTime makes of it, in seconds since 1970,
// or null. clock.c holds the time still. With --zones: the short names of zones that PHP knows.
if ( ( $argv[1] ?? '' ) === '--zones' ) {
	foreach ( DateTimeZone::listAbbreviations() as $name => $zones ) {
		// PHP takes the first zone of that name; listAbbreviations() has them in the same order.
		echo $name, "\t", $zones[0]['offset'], "\n";
	}
	exit;
}
$utc = new DateTimeZone( 'UTC' );
$json = JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES;
while ( ( $line = fgets( STDIN ) ) !== false ) {
	$text = json_decode( $line );
	try {
		$seconds = ( new DateTime( $text, $utc ) )->getTimestamp();
	} catch ( Exception ) {
		$seconds = null;
	}
	echo json_encode( [ 'text' => $text, 'seconds' => $seconds ], $json ), "\n";
}
