<?php
/** What is written by hand for `list=usercontribs`. */
$scenarios = [];
foreach ( array_keys( MadeUp::PEOPLE ) as $name ) {
	$scenarios["by $name"] = [
		'rows' => MadeUp::edit( $name ) + [ 'recentchanges' => [ MadeUp::row( 'recentchanges' ) ] ] + MadeUp::tag( [ 'ct_rev_id' => MadeUp::REVISION ] ),
		'params' => static fn ( $r ) => [ 'ucuser' => $r->actor_name ],
	];
}
return [
	'rowMethod' => 'extractRowInfo',
	'rowCode' => [ 'ApiQueryUserContribs.php' => [ 'extractRowInfo' ] ],
	'refused' => [ 'anonymous' => [ 'patrolled' ] ],
	'params' => [ 'ucuser' => 'ExampleAdmin' ],
	'prepare' => static function ( RowMethod $module, stdClass $row ) {
		$module->set( 'parentSizes', [ MadeUp::PARENT => 8000000 ] );
	},
	'columns' => [
		'rev_id' => 'revision.rev_id',
		'rev_page' => [ 'from' => 'revision.rev_page', 'values' => [ MadeUp::PAGE ] ],
		'rev_user' => 'actor.actor_user',
		'rev_user_text' => 'actor.actor_name',
		'rev_timestamp' => 'revision.rev_timestamp',
		'rev_minor_edit' => 'revision.rev_minor_edit',
		'rev_deleted' => 'revision.rev_deleted',
		'rev_len' => 'revision.rev_len',
		'rev_parent_id' => 'revision.rev_parent_id',
		'page_namespace' => 'page.page_namespace',
		'page_title' => 'page.page_title',
		'page_latest' => 'page.page_latest',
		'rc_patrolled' => [ 'from' => 'recentchanges.rc_patrolled', 'joined' => true ],
	] + MadeUp::commentColumns( 'rev_comment' ) + MadeUp::tagsColumn(),
	'never' => MadeUp::never() + [
		'ApiQueryUserContribs::prepareQuery leaves out an edit whose performer the reader may not see' => static fn ( $r, $reader ) => match ( $reader ) {
			'anonymous' => ( $r->rev_deleted & 4 ) !== 0,
			'sysop' => ( $r->rev_deleted & 12 ) === 12,
			default => false
		},
	],
	'errors' => [
		'apierror-paramempty' => 'no account is left to ask for, since the change took the actor away',
	],
	'scenarios' => $scenarios,
];
