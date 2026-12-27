<?php
// Runs a chunk of Lua a line, {"id","lua"}, by LuaSandbox, as MediaWiki does, and writes the line
// again with "results", each `{type}:{text}` (a text that is not UTF-8 is `bytes:{hexadecimal}`),
// or "error", the value that was thrown, or "stopped" for what no pcall can catch.
$json = JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES;
// It gives each value of a chunk as a text; the specs run it in the module's own Lua too.
$show = file_get_contents( __DIR__ . '/show.lua' );
$readable = static fn ( $text ) => mb_check_encoding( $text, 'UTF-8' ) ? $text
	: 'bytes:' . bin2hex( preg_replace( '/^string:/', '', $text ) );
while ( ( $line = fgets( STDIN ) ) !== false ) {
	$case = json_decode( $line, true );
	$sandbox = new LuaSandbox;
	$sandbox->setMemoryLimit( 50 << 20 );
	$sandbox->setCPULimit( 5 );
	try {
		$shown = $sandbox->loadString( $show, '=show' )
			->call( $sandbox->loadString( $case['lua'], '=case' ) )[0];
		$results = array_map( $readable, array_values( $shown ) );
		$answer = array_shift( $results ) === 'boolean:true'
			? [ 'results' => $results ] : [ 'error' => $results[0] ];
	} catch ( LuaSandboxSyntaxError $e ) {
		$answer = [ 'error' => $readable( 'string:' . $e->getMessage() ) ];
	} catch ( LuaSandboxError $e ) {
		$answer = [ 'stopped' => $e->getMessage() ];
	}
	echo json_encode( $case + $answer, $json ), "\n";
}
