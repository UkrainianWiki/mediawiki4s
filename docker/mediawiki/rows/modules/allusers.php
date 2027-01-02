<?php
/** What is written by hand for `list=allusers`. Its rows have no method of their own. */
$scenario = static fn ( array $rows, array $with = [] ) => [
	'rows' => $rows,
	'with' => array_keys( $with ),
	'params' => static function ( $r ) use ( $with ) {
		$params = [ 'aufrom' => $r->user_name, 'auto' => $r->user_name ];
		foreach ( $with as $name => $value ) {
			$params["au$name"] = $value;
		}
		return $params;
	},
];
$account = [ 'user' => [ MadeUp::row( 'user' ) ], 'user_groups' => [ MadeUp::row( 'user_groups' ) ] ];
$people = [ MadeUp::row( 'actor' ), MadeUp::row( 'actor', [ 'actor_id' => 6000002, 'actor_user' => 3000002, 'actor_name' => 'ExampleBlocker' ] ) ];
$block = [
	'block' => [ MadeUp::row( 'block' ) ],
	'block_target' => [ MadeUp::row( 'block_target' ) ],
	'actor' => $people,
	'comment' => [
		MadeUp::row( 'comment', [ 'comment_id' => 7000002, 'comment_text' => 'Example block reason' ] ),
		MadeUp::row( 'comment', [ 'comment_id' => 7000003, 'comment_hash' => 2, 'comment_text' => 'Second reason' ] ),
	],
];
$second = MadeUp::row( 'block', [ 'bl_id' => 9500002, 'bl_reason_id' => 7000003, 'bl_sitewide' => 0 ] );
$foreign = MadeUp::row( 'actor', [ 'actor_id' => 6000002, 'actor_user' => null, 'actor_name' => 'en>Example' ] );
$change = MadeUp::row( 'recentchanges' );
$system = 'a block by the system is made for a request and is never in the database';
return [
	'rowMethod' => null,
	'rowCode' => [
		'ApiQueryAllUsers.php' => [ 'from' => '$data = [', 'to' => '$fit = $result->addValue(' ],
		'ApiQueryBlockInfoTrait.php' => [ 'getBlockDetailsForRows' ],
		'ApiBlockInfoHelper.php' => [ 'getBlockDetails' ],
	],
	'columns' => [],
	'never' => MadeUp::never(),
	'errors' => [
		'Blocker must be a local user or a name that cannot be a local user' =>
			'DatabaseBlock refuses a blocker with the name of an account and no account, and the whole request fails',
	],
	'unreachable' => [
		'ApiBlockInfoHelper.php:74 false' => 'every block of MediaWiki is an AbstractBlock',
		'ApiBlockInfoHelper.php:98 true' => $system,
		'ApiBlockInfoHelper.php:99' => $system,
	],
	'scenarios' => [
		'account' => $scenario( $account ),
		'temporary account' => $scenario(
			[ 'user' => [ MadeUp::row( 'user', [ 'user_name' => '~2026-1', 'user_is_temp' => 1 ] ) ] ] + $account ),
		'blocked' => $scenario( $account + $block ),
		'blocked twice' => $scenario( [ 'block' => [ $block['block'][0], $second ] ] + $account + $block ),
		'blocked from another wiki' => $scenario( [ 'actor' => [ $people[0], $foreign ] ] + $account + $block ),
		'active' => $scenario( $account + [ 'querycachetwo' => [ MadeUp::row( 'querycachetwo' ) ], 'actor' => [ $people[0] ],
			'recentchanges' => [ $change, [ 'rc_id' => 5000002 ] + $change ] ], [ 'activeusers' => 1 ] ),
		'attached wiki' => $scenario( $account, [ 'attachedwiki' => 'examplewiki' ] ),
	],
];
