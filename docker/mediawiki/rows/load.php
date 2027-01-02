<?php
/** The tool's classes, by what they need: nothing, or MediaWiki. */
require_once __DIR__ . '/Counters.php';
foreach ( [ 'Instrument', 'Answer', 'Tally', 'Parts', 'Impossible', 'Schema', 'Metadata', 'Selections', 'Facts' ] as $class ) {
	require_once __DIR__ . "/$class.php";
}

/** What `modules/{module}.php` returns, without MediaWiki too. */
function givenFor( string $module ): array {
	foreach ( [ 'NS_SPECIAL' => -1, 'NS_USER' => 2, 'NS_CATEGORY' => 14 ] as $name => $number ) {
		if ( !defined( $name ) ) {
			define( $name, $number );
		}
	}
	require_once __DIR__ . '/MadeUp.php';
	return ( static fn () => require __DIR__ . "/modules/$module.php" )();
}

/** Where the runs of a module leave what they saw, in the container. */
const SEEN = '/tmp/seen';

function writeJson( string $file, mixed $data ): void {
	if ( !is_dir( dirname( $file ) ) ) {
		mkdir( dirname( $file ), 0777, true );
	}
	file_put_contents( $file, json_encode( $data,
		JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_THROW_ON_ERROR ) . "\n" );
}

function readJson( string $file ): array {
	return json_decode( file_get_contents( $file ), true, 512, JSON_THROW_ON_ERROR );
}
