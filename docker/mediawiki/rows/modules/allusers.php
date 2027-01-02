<?php
/** What is written by hand for `list=allusers`. Its rows have no method of their own. */
$who = static fn ( array $more = [] ) => static fn ( $r ) => [ 'aufrom' => $r->user_name, 'auto' => $r->user_name ] + $more;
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
	'scenarios' => [
		'account' => [ 'rows' => $account, 'params' => $who() ],
		'temporary account' => [
			'rows' => [ 'user' => [ MadeUp::row( 'user', [ 'user_name' => '~2026-1', 'user_is_temp' => 1 ] ) ] ] + $account,
			'params' => $who(),
		],
		'blocked' => [ 'rows' => $account + $block, 'params' => $who() ],
		'blocked twice' => [ 'rows' => [ 'block' => [ $block['block'][0], $second ] ] + $account + $block, 'params' => $who() ],
		'blocked from another wiki' => [ 'rows' => [ 'actor' => [ $people[0], $foreign ] ] + $account + $block, 'params' => $who() ],
		'active' => [
			'rows' => $account + [ 'querycachetwo' => [ MadeUp::row( 'querycachetwo' ) ], 'actor' => [ $people[0] ],
				'recentchanges' => [ $change, [ 'rc_id' => 5000002 ] + $change ] ],
			'params' => $who( [ 'auactiveusers' => 1 ] ),
		],
		'attached wiki' => [ 'rows' => $account, 'params' => $who( [ 'auattachedwiki' => 'examplewiki' ] ) ],
	],
];
