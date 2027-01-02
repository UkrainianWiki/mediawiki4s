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

	// A file is refused before anything is asked for, or reports what no row had.
	$head = "key\tgroup\tfield\tprop\ttype\tpresence\n";
	$lines = "user\t-\t-\tuser\tactor\toptional\nsize\tsizes\t-\tsizes\tInt\talways\n"
		. "checked\tsizes\t-\tpatrolled\tBoolean\tflag\n";
	$file = static fn ( string $text, array $opaque = [] ) => new Selections( $text, [ 'user' ], $opaque );
	same( [], $file( "# default: user|sizes\n$head$lines" )->faults, 'a right file' );
	same( [], $file( "\u{FEFF}" . str_replace( "\n", "\r\n", "# default: user|sizes\n$head$lines" ) )->faults,
		'a mark of the byte order and CRLF' );
	same( [ 'the key inner.id twice' ], $file( "$head{$lines}inner\t-\t-\tuser\tJson\talways\n"
		. str_repeat( "inner.id\t-\t-\tuser\tUserId\talways\n", 2 ) )->faults, 'a nested key twice' );
	same( [ 'the head `default` names `size`, which is no group' ], $file( "# default: user|size\n$head$lines" )->faults,
		'a default that is no group' );
	same( [ 'inner.id: there is no line of inner' ], $file( "$head{$lines}inner.id\t-\t-\tuser\tUserId\talways\n" )->faults,
		'a nested key without the line of its parent' );
	$nested = $file( "$head{$lines}inner\t-\t-\tuser\tJson\talways\ninner{}.ids[].id\t-\t-\tuser\tUserId\talways\n"
		. "inner.idd\t-\t-\tuser\tUserId\talways\nusr\t-\t-\tuser\tJson\talways\n" );
	same( [], $nested->faults, 'a nested key' );
	same( [ 'inner.idd', 'usr' ], $nested->notIn( [ 'user', 'size', 'checked', 'inner', 'inner.one.ids[].id' ] ),
		'keys that are in no row' );
	$inside = "$head{$lines}inner\t-\t-\tuser\tJson\talways\n";
	same( [], $file( $inside, [ 'inner' ] )->faults, 'a key that is not opened' );
	same( [ 'inner.id: nothing inside inner is checked, so it has no lines' ],
		$file( "{$inside}inner.id\t-\t-\tuser\tUserId\talways\n", [ 'inner' ] )->faults, 'a line inside a key that is not opened' );
	// A hidden user is not told by the user, but by a key of its own.
	$actor = $file( "$head{$lines}userhidden\thidden\t-\tuser\tBoolean\tflag\n" )->all();
	same( [ [ 'user', 'anon', 'temp' ], [ 'userhidden' ] ], [ $actor[0]['reads'], $actor[3]['reads'] ], 'what is read with a user' );

	// The reader may ask for `user` and `sizes`. A selection with `patrolled` would be an error.
	$row = static fn ( ?array $props ) => new Answer( (object)array_intersect_key( [ 'user' => 'ExampleUser', 'size' => 5 ],
		array_flip( array_map( static fn ( $p ) => $p === 'sizes' ? 'size' : $p, $props ?? [ 'user', 'sizes' ] ) ) ), [] );
	$checked = $file( "# default: user|sizes\n$head$lines" )->check( [ $row ], [ 'patrolled' ] );
	same( [], $checked['differences'], 'a selection that the reader may not ask for' );
	same( [ 'patrolled', 'patrolled|sizes', 'patrolled|sizes|user' ], $checked['skipped'],
		'the selections that are left out: the field, its group and the default' );

	// codegen's BindingFileSpec has the same number for the same file.
	$example = file_get_contents( '/tmp/files/example.tsv' );
	same( 'dd838c05fc6e2d24', ( new Metadata( $example ) )->fingerprint(), 'the fingerprint of the example' );
	$print = static fn ( string $text ) => ( new Metadata( $text ) )->fingerprint();
	$plain = "# default: user|sizes\n$head$lines";
	same( $print( $plain ), $print( str_replace( 'optional', 'always', $plain ) ), 'the fingerprint after another presence' );
	foreach ( [ 'user|sizes' => 'user', "\tactor" => "\tUserName", "\tpatrolled" => "\tuser", "\tsizes\t-" => "\tsize\t-" ] as $was => $is ) {
		same( false, $print( $plain ) === $print( str_replace( $was, $is, $plain ) ), "the fingerprint after $was became $is" );
	}
	$noted = "# default: user|sizes\n# checked: " . $print( $plain ) . "\n$head$lines";
	$after = static fn ( string $text, bool $right, bool $differs = false ) => ( new Metadata( $text ) )->after( $right, $differs );
	same( $noted, $after( $plain, true ), 'a right file' );
	same( $noted, $after( $noted, true ), 'a right file once more' );
	same( $noted, $after( str_replace( $print( $plain ), '0123456789abcdef', $noted ), true ), 'an old fingerprint' );
	same( $plain, $after( $noted, false ), 'a file with a fault' );
	$reason = str_replace( $print( $plain ), 'no, made up', $noted );
	same( $reason, $after( $reason, false ), 'a file that can not be checked' );
	same( $plain, $after( $reason, false, true ), 'a file that can not be checked, with a difference' );
	same( $plain, $after( $noted, false, true ), 'a checked file with a difference' );
	same( $noted, $after( $reason, true ), 'a file that could not be checked before' );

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
		'coverage' => [ 'statements' => [ 1, 1 ], 'outcomes' => [ 2, 2 ], 'never' => [], 'unreachable' => [ 'A.php:9' => 'a line' ] ],
		'readers' => [ 'sysop' ], 'onlyImpossible' => [ 'example' ],
		'keys' => [ [ 'path' => 'user', 'types' => [ 'string' ], 'missing' => false, 'zero' => false, 'empty' => false, 'null' => false,
			'falseSeen' => false, 'onlyImpossible' => [], 'parts' => [ [ 'user' ] ], 'partly' => [], 'with' => [ 'example' ], 'kinds' => [ 'Actor' ],
			'columns' => [ 'actor.actor_name' ] ] ] ];
	$strange = static fn ( array $f ) => count( Facts::strange( $f, [ 'a reason' ], [ 'a line' ], [ 'user' ], [ 'example' ], $schema ) );
	same( 0, $strange( $facts ), 'facts of names only' );
	foreach ( [ 'types', 'onlyImpossible', 'with', 'kinds', 'columns' ] as $member ) {
		same( 1, $strange( array_replace_recursive( $facts, [ 'keys' => [ [ $member => [ 'ExampleUser' ] ] ] ] ) ), "a value in $member" );
	}
	same( 1, $strange( array_replace_recursive( $facts, [ 'keys' => [ [ 'example' => 'ExampleUser' ] ] ] ) ), 'a member that is not known' );
	same( 1, $strange( [ 'path' => 'ExampleUser' ] + $facts ), 'a value as the path' );
	same( 1, $strange( array_replace_recursive( $facts, [ 'coverage' => [ 'unreachable' => [ 'A.php:9' => 'ExampleUser' ] ] ] ) ),
		'a value as the reason of a line' );

	$points = [ 'statements' => [ 'A.php:1', 'A.php:2', 'A.php:3' ], 'outcomes' => [ 'A.php:1 true', 'A.php:1 false' ] ];
	$ran = [ 'statements' => [ 'A.php:1' => 1 ], 'outcomes' => [ 'A.php:1 true' => 1 ] ];
	$reasons = [ 'A.php:2' => 'a line', 'A.php:1 false' => 'a line' ];
	same( [ 'statements' => [ 1, 2 ], 'outcomes' => [ 1, 1 ], 'never' => [ 'A.php:3' ], 'unreachable' => $reasons ],
		Facts::coverage( $points, $ran, $reasons )[0], 'a line that no row can reach' );
	same( [ 'A.php:1: it ran, though the file of the module says that no row reaches it',
		'A.php:7: the file of the module names it, and it is no statement or outcome that is counted' ],
		Facts::coverage( $points, $ran, [ 'A.php:1' => 'a line', 'A.php:7' => 'a line' ] )[1], 'lines that are named wrongly' );

	$origins = static fn ( array $more ) => [ [ 'shows' => [ 'id' => [ 'revision.rev_id' => true ] ], 'holds' => [], 'value' => [],
		'presence' => [], 'loses' => [] ] , $more ];
	$kinds = static fn ( array $more ) =>
		Origins::of( array_replace( ...$origins( $more ) ), 'id', [ 'integer' ], $schema )[1];
	same( [], $kinds( [] ), 'the kind of a value that no change altered' );
	same( [ 'RevisionId' ], $kinds( [ 'value' => [ 'id' => [ 'revision.rev_id' => true ] ] ] ), 'the kind of a value that a change altered' );
	same( [ 'RevisionId' ], $kinds( [ 'value' => [ 'id' => [ 'logging.log_params' => true ] ],
		'holds' => [ 'id' => [ 'logging.log_params' => true ] ] ] ), 'the kind of a value inside a text that altered it' );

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
	same( [ 77, 77 ], $facts['allusers']['coverage']['statements'], 'allusers, statements' );
	same( [ 42, 42 ], $facts['allusers']['coverage']['outcomes'], 'allusers, outcomes' );
	same( [], $facts['allusers']['coverage']['never'], 'allusers, never' );
	same( [ 'ApiBlockInfoHelper.php:74 false', 'ApiBlockInfoHelper.php:98 true', 'ApiBlockInfoHelper.php:99' ],
		array_keys( $facts['allusers']['coverage']['unreachable'] ), 'allusers, unreachable' );
	same( [ 'activeusers' ], $key( 'allusers', 'recentactions' )['with'], 'allusers.recentactions, with' );
	same( [ 'attachedwiki' ], $key( 'allusers', 'attachedwiki.local' )['with'], 'allusers.attachedwiki.local, with' );
	same( [], $key( 'allusers', 'name' )['with'], 'allusers.name, with' );
	// An import writes what the XML has, and a rebuild copies it.
	same( true, $key( 'logevents', 'type' )['empty'], 'logevents.type, empty' );
	same( true, $key( 'logevents', 'action' )['empty'], 'logevents.action, empty' );
	same( true, $key( 'recentchanges', 'logaction' )['empty'], 'recentchanges.logaction, empty' );
	same( true, $key( 'recentchanges', 'logtype' )['empty'], 'recentchanges.logtype, empty' );
	same( [ 'null' ], $key( 'recentchanges', 'logtype' )['onlyImpossible'], 'recentchanges.logtype, only in impossible rows' );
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
