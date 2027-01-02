<?php
/** Puts the runs of a module together: {facts|check} {module}. Facts go to /tmp/out/query+{module}.json;
 * the differences of a check are printed, and a check that left nothing out is noted in the metadata file.
 * Ends with 1 when there is a fault or a difference. */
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
	$facts = $merged->of( $name, readJson( SEEN . "/$name/points.json" ), $given['unreachable'] ?? [], $schema );
	writeJson( "/tmp/out/query+$name.json", $facts );
	$faults = $merged->faults;
	foreach ( Facts::strange( readJson( "/tmp/out/query+$name.json" ), array_keys( $given['never'] ),
		array_values( $given['unreachable'] ?? [] ), array_unique( array_merge( ...array_column( $runs, 'props' ) ) ),
		array_merge( ...array_values( array_column( $given['scenarios'], 'with' ) ) ), $schema ) as $strange ) {
		$faults[] = "a text that is no name of the facts, in $strange";
	}
	$impossible = array_sum( $facts['counts']['impossible'] );
	[ 'statements' => $s, 'outcomes' => $o, 'never' => $never ] = $facts['coverage'];
	$unreachable = count( (array)$facts['coverage']['unreachable'] );
	echo '  ', count( $facts['keys'] ), " keys; {$facts['counts']['possible']} possible rows and $impossible impossible ones; ",
		"$s[0] of $s[1] statements and $o[0] of $o[1] outcomes ran", $never === [] ? '' : ', never ' . implode( ', ', $never ),
		$unreachable === 0 ? '' : "; $unreachable more that no row can reach", "\n";
	if ( $facts['onlyImpossible'] !== [] ) {
		echo '  only in impossible rows: ', implode( ', ', $facts['onlyImpossible'] ), "\n";
	}
} else {
	$differences = [];
	$seen = [];
	foreach ( $runs as $run ) {
		$seen += $run['seen'];
		foreach ( $run['differences'] as $difference => $rows ) {
			$differences[$difference] = ( $differences[$difference] ?? 0 ) + $rows;
		}
	}
	ksort( $differences );
	foreach ( $differences as $difference => $rows ) {
		echo "$difference\n";
	}
	$file = "/tmp/files/query+$name.tsv";
	$text = file_get_contents( $file );
	$unseen = ( new Selections( $text, [] ) )
		->notIn( array_map( 'strval', array_keys( $seen ) ), $given['opaque'] ?? [] );
	$named = $given['unseen'] ?? [];
	foreach ( array_diff( $unseen, array_keys( $named ) ) as $key ) {
		$faults[] = "$key is in no row, so it is not checked";
	}
	foreach ( array_intersect( array_keys( $named ), array_keys( $seen ) ) as $key ) {
		$faults[] = "$key is in a row, though the file of the module says that it is in none";
	}
	$left = array_map( static fn ( $key ) => "$key, $named[$key]", array_intersect( $unseen, array_keys( $named ) ) );
	// Another reader may ask for what one may not.
	$skipped = array_column( $runs, 'skipped' );
	foreach ( array_intersect( ...$skipped, ...$skipped ) as $props ) {
		$left[] = "a selection with $props, for which no reader may ask";
	}
	foreach ( $left as $one ) {
		echo "  not checked: $one\n";
	}
	echo '  ', count( $differences ), ' differences in ', array_sum( array_column( $runs, 'rows' ) ), " rows\n";
	$right = $differences === [] && $faults === [] && $left === [];
	file_put_contents( $file, ( new Metadata( $text ) )->after( $right ) );
	echo $right ? "  checked\n" : "  not noted as checked\n";
}
foreach ( array_unique( $faults ) as $fault ) {
	fwrite( STDERR, "binding-rows: query+$name: $fault\n" );
}
exit( $faults === [] && ( $differences ?? [] ) === [] ? 0 : 1 );
