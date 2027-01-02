<?php
/** What is wrong with the metadata file of a check, before anything is asked for: {module}. Ends with 1
 * when something is. */
require __DIR__ . '/load.php';
$file = "query+$argv[1].tsv";
try {
	$faults = ( new Selections( file_get_contents( "/tmp/files/$file" ), [], givenFor( $argv[1] )['opaque'] ?? [] ) )->faults;
} catch ( RuntimeException $e ) {
	$faults = [ $e->getMessage() ];
}
foreach ( $faults as $fault ) {
	fwrite( STDERR, "binding-rows: $file: $fault\n" );
}
exit( $faults === [] ? 0 : 1 );
