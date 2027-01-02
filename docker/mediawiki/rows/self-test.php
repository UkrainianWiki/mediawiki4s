<?php
/** Known answers, run by `scripts/binding-rows.sh self-test`: `parts` of the tool's own pieces,
 * `facts` of what it wrote about the four modules of the first trial. */
require __DIR__ . '/load.php';
/** The counts below are those of this version; another one may change them. */
const VERSION = '1.47.1';

$asserted = 0;
$wrong = [];
function same( mixed $expected, mixed $found, string $what ): void {
	global $asserted, $wrong;
	$asserted++;
	if ( $expected !== $found ) {
		$wrong[] = "$what: expected " . json_encode( $expected ) . ', found ' . json_encode( $found );
	}
}

function ofParts(): void {
	// Each class is the sets that bring the key in some rows: nothing asked, one value, two together.
	$classes = static fn ( array ...$classes ) => array_fill_keys( array_map( 'json_encode', $classes ), 1 );
	same( [ [ 'always' ] ], Parts::of( $classes( [ [] ] ) ), 'a key that comes unasked' );
	same( [ [ 'ids', 'title' ] ], Parts::of( $classes( [ [ 'ids' ], [ 'title' ] ], [ [ 'details' ], [ 'ids' ], [ 'title' ] ] ) ),
		'alternatives, and a value that gives some' );
	same( [ [ 'comment', 'parsedcomment' ], [ 'user', 'userid' ] ],
		Parts::of( $classes( [ [ 'comment' ], [ 'parsedcomment' ] ], [ [ 'user' ], [ 'userid' ] ] ) ), 'two parts' );
	same( [ [ 'always' ], [ 'comment' ] ], Parts::of( $classes( [ [] ], [ [ 'comment' ] ] ) ), 'a share that comes unasked' );
	same( [ [ 'details' ], [ 'ids', 'title' ] ],
		Parts::of( $classes( [ [ 'details' ] ], [ [ 'details', 'ids' ], [ 'details', 'title' ] ] ) ), 'two values at once' );
	same( null, Parts::of( $classes( [] ) ), 'a key that no set brings' );
	same( [ 'ids', 'user' ], Selections::asked( [ [ 'title', 'ids' ], [ 'user' ], [ 'ids' ] ] ),
		'an alternative that is asked for anyway' );

	$code = "<?php\nclass A {\n\tfunction row( \$x ) {\n\t\tif ( \$x ) {\n\t\t\treturn \"{\$x}\";\n\t\t}\n"
		. "\t\t\$f = match ( \$x ) { 0 => static function () { return 1; }, default => null };\n"
		. "\t\t\$g = static function () {\n\t\t\treturn [ 'a' => 2 ];\n\t\t};\n"
		. "\t\tswitch ( \$x ) {\n\t\t\tcase null:\n\t\t\t\treturn \$g();\n\t\t}\n\t\treturn \$f;\n\t}\n\tfunction other() {\n\t\treturn 1;\n\t}\n}\n";
	$instrument = new Instrument;
	$counted = $instrument->code( 'A.php', $code, [ 'row' ] );
	token_get_all( $counted, TOKEN_PARSE );
	same( array_map( static fn ( $line ) => "A.php:$line", [ 4, 5, 7, 8, 9, 11, 13, 15 ] ), $instrument->points['statements'],
		'the statements that are counted' );
	same( [ 'A.php:4 true', 'A.php:4 false' ], $instrument->points['outcomes'], 'the outcomes that are counted' );
	same( substr_count( $code, "\n" ), substr_count( $counted, "\n" ), 'the lines of the code with counters' );

	$schema = new Schema( [] );
	$facts = [ 'path' => 'query+examples', 'rows' => 'query.examples[]', 'mediawiki' => '1.47.1',
		'counts' => [ 'possible' => 1, 'impossible' => [ 'a reason' => 1 ] ],
		'coverage' => [ 'statements' => [ 1, 1 ], 'outcomes' => [ 2, 2 ], 'never' => [] ], 'readers' => [ 'sysop' ],
		'keys' => [ [ 'path' => 'user', 'types' => [ 'string' ], 'missing' => false, 'zero' => false, 'empty' => false, 'null' => false,
			'falseSeen' => false, 'onlyImpossible' => [], 'parts' => [ [ 'user' ] ], 'partly' => [], 'kinds' => [ 'Actor' ],
			'columns' => [ 'actor.actor_name' ] ] ] ];
	$strange = static fn ( array $f ) => count( Facts::strange( $f, [ 'a reason' ], [ 'user' ], $schema ) );
	same( 0, $strange( $facts ), 'facts of names only' );
	foreach ( [ 'types', 'onlyImpossible', 'kinds', 'columns' ] as $member ) {
		same( 1, $strange( array_replace_recursive( $facts, [ 'keys' => [ [ $member => [ 'ExampleUser' ] ] ] ] ) ), "a value in $member" );
	}
	same( 1, $strange( array_replace_recursive( $facts, [ 'keys' => [ [ 'example' => 'ExampleUser' ] ] ] ) ), 'a member that is not known' );
	same( 1, $strange( [ 'path' => 'ExampleUser' ] + $facts ), 'a value as the path' );

	$run = [ 'requests sysop' => [ 'faults' => [ 'no row in the scenario `one`' ], 'errors' => [ 'An error, and its text' => 2 ] ] ];
	same( 2, count( ( new Facts( $run, [] ) )->faults ), 'a scenario without a row and an error without a reason' );
	same( 1, count( ( new Facts( $run, [ 'An error' => 'a reason' ] ) )->faults ), 'an error with a reason' );
}

function ofFacts(): void {
	$facts = [];
	foreach ( [ 'logevents', 'recentchanges', 'usercontribs', 'allusers' ] as $module ) {
		$facts[$module] = readJson( "/tmp/out/query+$module.json" );
		$facts[$module]['keys'] = array_column( $facts[$module]['keys'], null, 'path' );
		same( VERSION, $facts[$module]['mediawiki'], "the version of $module" );
	}
	$key = static fn ( string $module, string $path ) => $facts[$module]['keys'][$path];
	same( [ 'PageId' ], $key( 'logevents', 'logpage' )['kinds'], 'logevents.logpage, kinds' );
	same( [ 'logging.log_page' ], $key( 'logevents', 'logpage' )['columns'], 'logevents.logpage, columns' );
	same( true, $key( 'logevents', 'logpage' )['zero'], 'logevents.logpage, 0' );
	same( [ [ 'ids', 'title' ] ], $key( 'logevents', 'actionhidden' )['parts'], 'logevents.actionhidden, parts' );
	same( [ 'details' ], array_keys( $key( 'logevents', 'actionhidden' )['partly'] ), 'logevents.actionhidden, partly' );
	same( [ [ 'comment', 'parsedcomment' ], [ 'ids', 'title' ], [ 'user', 'userid' ] ], $key( 'logevents', 'suppressed' )['parts'],
		'logevents.suppressed, parts' );
	same( [ [ 'details' ], [ 'ids', 'title' ] ], $key( 'logevents', 'params' )['parts'], 'logevents.params, parts' );
	same( [ 'RevisionId' ], $key( 'logevents', 'revid' )['kinds'], 'logevents.revid, kinds' );
	same( [ 'page.page_id', 'revision.rev_page' ], $key( 'usercontribs', 'pageid' )['columns'], 'usercontribs.pageid, columns' );
	same( false, $key( 'logevents', 'logid' )['missing'], 'logevents.logid, missing' );
	same( [ 60, 60 ], $facts['logevents']['coverage']['statements'], 'logevents, statements' );
	same( [ 52, 52 ], $facts['logevents']['coverage']['outcomes'], 'logevents, outcomes' );
	same( [ 92, 92 ], $facts['recentchanges']['coverage']['statements'], 'recentchanges, statements' );
	same( [ 66, 66 ], $facts['recentchanges']['coverage']['outcomes'], 'recentchanges, outcomes' );
	same( [ 52, 52 ], $facts['usercontribs']['coverage']['statements'], 'usercontribs, statements' );
	same( [ 36, 36 ], $facts['usercontribs']['coverage']['outcomes'], 'usercontribs, outcomes' );
	same( [ [ 'always' ], [ 'comment', 'parsedcomment' ] ], $key( 'usercontribs', 'suppressed' )['parts'],
		'usercontribs.suppressed, parts' );
	same( [ 'missing' => false, 'falseSeen' => true ],
		array_intersect_key( $key( 'recentchanges', 'patrolled' ), [ 'missing' => 1, 'falseSeen' => 1 ] ),
		'recentchanges.patrolled, for the readers who may ask for it' );
	same( [ 'empty' ], $key( 'recentchanges', 'sha1' )['onlyImpossible'], 'recentchanges.sha1, only in impossible rows' );
	same( [], $key( 'allusers', 'centralids.local' )['kinds'], 'allusers.centralids.local, kinds' );
	same( [ 'UserName' ], $key( 'allusers', 'name' )['kinds'], 'allusers.name, kinds' );
	same( [ 'string', 'time' ], $key( 'allusers', 'blockexpiry' )['types'], 'allusers.blockexpiry, types' );
}

match ( $argv[1] ) {
	'parts' => ofParts(),
	'facts' => ofFacts(),
};
foreach ( $wrong as $line ) {
	fwrite( STDERR, "self-test: $line\n" );
}
echo "self-test of the $argv[1]: $asserted assertions, ", count( $wrong ), " wrong\n";
exit( $wrong === [] ? 0 : 1 );
