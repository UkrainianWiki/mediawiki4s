<?php
/** Puts the runs of a module together: {facts|check} {module}. Facts go to /tmp/out/query+{module}.json;
 * the differences of a check are printed. Ends with 1 when there is a fault or a difference. */
require __DIR__ . '/load.php';
[ , $what, $name ] = $argv;
$runs = [];
foreach ( [ 'method', 'requests' ] as $way ) {
	foreach ( [ 'anonymous', 'sysop', 'suppressor' ] as $reader ) {
		$file = SEEN . "/$name/$what-$way-$reader.json";
		if ( file_exists( $file ) ) {
			$runs["$way $reader"] = readJson( $file );
		}
	}
}
$given = givenFor( $name );
$merged = new Facts( $runs, $given['errors'] ?? [] );
$faults = $merged->faults;
if ( $what === 'facts' ) {
	$schema = new Schema( [] );
	$facts = $merged->of( $name, readJson( SEEN . "/$name/points.json" ), $schema );
	writeJson( "/tmp/out/query+$name.json", $facts );
	$faults = $merged->faults;
	foreach ( Facts::strange( readJson( "/tmp/out/query+$name.json" ), array_keys( $given['never'] ),
		array_values( array_unique( array_merge( ...array_column( $runs, 'props' ) ) ) ), $schema ) as $strange ) {
		$faults[] = "a text that is no name of the facts, in $strange";
	}
	$impossible = array_sum( $facts['counts']['impossible'] );
	[ 'statements' => $s, 'outcomes' => $o, 'never' => $never ] = $facts['coverage'];
	echo '  ', count( $facts['keys'] ), " keys; {$facts['counts']['possible']} possible rows and $impossible impossible ones; ",
		"$s[0] of $s[1] statements and $o[0] of $o[1] outcomes ran", $never === [] ? '' : ', never ' . implode( ', ', $never ), "\n";
} else {
	$differences = [];
	$keys = $seen = [];
	foreach ( $runs as $run ) {
		$keys = $run['keys'];
		$seen += $run['seen'];
		foreach ( $run['differences'] as $difference => $rows ) {
			$differences[$difference] = ( $differences[$difference] ?? 0 ) + $rows;
		}
	}
	ksort( $differences );
	foreach ( $differences as $difference => $rows ) {
		echo "$difference\n";
	}
	$unseen = array_diff( $keys, array_map( 'strval', array_keys( $seen ) ) );
	if ( $unseen !== [] ) {
		echo '  in no row, so not checked: ', implode( ', ', $unseen ), "\n";
	}
	echo '  ', count( $differences ), ' differences in ', array_sum( array_column( $runs, 'rows' ) ), " rows\n";
}
foreach ( array_unique( $faults ) as $fault ) {
	fwrite( STDERR, "binding-rows: query+$name: $fault\n" );
}
exit( $faults === [] && ( $differences ?? [] ) === [] ? 0 : 1 );
