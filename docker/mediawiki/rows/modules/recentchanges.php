<?php
/** What is written by hand for `list=recentchanges`. */
$scenario = static fn ( string $name, array $change, array $tag, array $more = [] ) => [
	'rows' => MadeUp::edit( $name ) + $more + [ 'recentchanges' => [ MadeUp::row( 'recentchanges', $change ) ] ]
		+ MadeUp::tag( [ 'ct_rc_id' => MadeUp::CHANGE ] + $tag ),
	'params' => static fn ( $r ) => [],
];
$ofRevision = [ 'ct_rev_id' => MadeUp::REVISION ];
$isLog = static fn ( $r ) => $r->rc_source === 'mw.log';
$isPage = static fn ( $r ) => in_array( $r->rc_source, [ 'mw.edit', 'mw.new' ], true );
return [
	'rowMethod' => 'extractRowInfo',
	'rowCode' => [ 'ApiQueryRecentChanges.php' => [ 'extractRowInfo' ] ],
	'opaque' => [ 'logparams' ],
	'refused' => [ 'anonymous' => [ 'patrolled' ] ],
	'prepare' => static function ( RowMethod $module, stdClass $row ) {
		$module->set( 'formattedComments',
			[ $row->rc_id => MadeUp::parsedComment( $row->rc_comment_text, (int)$row->rc_namespace, $row->rc_title ) ] );
	},
	'columns' => [
		'rc_id' => 'recentchanges.rc_id',
		'rc_timestamp' => 'recentchanges.rc_timestamp',
		'rc_namespace' => 'recentchanges.rc_namespace',
		'rc_title' => 'recentchanges.rc_title',
		'rc_cur_id' => 'recentchanges.rc_cur_id',
		'rc_source' => 'recentchanges.rc_source',
		'rc_deleted' => 'recentchanges.rc_deleted',
		'rc_this_oldid' => 'recentchanges.rc_this_oldid',
		'rc_last_oldid' => 'recentchanges.rc_last_oldid',
		'rc_minor' => 'recentchanges.rc_minor',
		'rc_bot' => 'recentchanges.rc_bot',
		'rc_old_len' => 'recentchanges.rc_old_len',
		'rc_new_len' => 'recentchanges.rc_new_len',
		'rc_patrolled' => 'recentchanges.rc_patrolled',
		'rc_logid' => 'recentchanges.rc_logid',
		'rc_log_type' => 'recentchanges.rc_log_type',
		'rc_log_action' => 'recentchanges.rc_log_action',
		'rc_params' => 'recentchanges.rc_params',
		'rc_user_text' => 'actor.actor_name',
		'rc_user' => 'actor.actor_user',
		'page_is_redirect' => [ 'from' => 'page.page_is_redirect', 'joined' => true ],
		'rev_deleted' => [ 'from' => 'revision.rev_deleted', 'joined' => true ],
		'rev_slot_pairs' => [ 'values' => [ null, '', 'main:', 'main:' . MadeUp::SHA1, 'main:' . MadeUp::SHA1 . ',other:' . MadeUp::SHA1_2 ] ],
	] + MadeUp::commentColumns( 'rc_comment' ) + MadeUp::tagsColumn(),
	// RecentChangeStore writes these rows, and the script rebuildrecentchanges, which copies revisions and
	// log entries as they are. Neither keeps what an older version wrote: the rows go after some months.
	'never' => MadeUp::never() + [
		'RecentChangeStore and rebuildrecentchanges write four sources, unless an extension adds one' =>
			static fn ( $r ) => in_array( $r->rc_source, [ 'example', '' ], true ),
		// An import writes an entry without a type or an action, and rebuildrecentchanges copies it.
		'RecentChangeStore::createLogRecentChange takes the type of a log entry as a text, and logging.log_type is never null' =>
			static fn ( $r ) => $isLog( $r ) && $r->rc_log_type === null,
		'RecentChangeStore gives a log type only to a log entry, as rebuildrecentchanges does' =>
			static fn ( $r ) => !$isLog( $r ) && ( $r->rc_log_type ?? '' ) !== '',
		'RecentChangeStore gives a log action only to a log entry, as rebuildrecentchanges does' =>
			static fn ( $r ) => !$isLog( $r ) && ( $r->rc_log_action ?? '' ) !== '',
		'RecentChangeStore::createLogRecentChange takes the action of a log entry as a text, and logging.log_action is never null' =>
			static fn ( $r ) => $isLog( $r ) && $r->rc_log_action === null,
		'RecentChangeStore gives a log id to a log entry, and only to one, as rebuildrecentchanges does' =>
			static fn ( $r ) => $isLog( $r ) !== ( $r->rc_logid !== 0 ),
		'RecentChangeStore::createLogRecentChange takes the parameters as a text, and logging.log_params is never null' =>
			static fn ( $r ) => $isLog( $r ) && $r->rc_params === null,
		'RecentChangeStore gives an edit no parameters, as rebuildrecentchanges does' =>
			static fn ( $r ) => $isPage( $r ) && ( $r->rc_params ?? '' ) !== '',
		'RecentChangeStore takes the revision of a change that is no log entry, as rebuildrecentchanges does' =>
			static fn ( $r ) => !$isLog( $r ) && $r->rc_this_oldid === 0,
		'RecentChangeStore takes the page of a change that is no log entry, as rebuildrecentchanges does' =>
			static fn ( $r ) => !$isLog( $r ) && $r->rc_cur_id === 0,
		'RecentChangeStore gives a log entry and a new page no earlier revision, as rebuildrecentchanges does' =>
			static fn ( $r ) => in_array( $r->rc_source, [ 'mw.log', 'mw.new' ], true ) && $r->rc_last_oldid !== 0,
		'RecentChangeStore gives sizes to edits only, as rebuildrecentchanges does' =>
			static fn ( $r ) => !$isPage( $r ) && ( $r->rc_old_len !== null || $r->rc_new_len !== null ),
		'RecentChangeStore::createNewPageRecentChange writes 0 as the old size, as rebuildrecentchanges does' =>
			static fn ( $r ) => $r->rc_source === 'mw.new' && ( $r->rc_old_len ?? 0 ) !== 0,
		'RecentChangeStore marks edits only as minor, as rebuildrecentchanges does' => static fn ( $r ) => !$isPage( $r ) && $r->rc_minor === 1,
		'WikiPage::insertOn: a change that is no log entry is of a page, which has a title' =>
			static fn ( $r ) => !$isLog( $r ) && $r->rc_title === '',
		'WikiPage::insertOn: a change that is no log entry is of a page, and none is in Special' =>
			static fn ( $r ) => !$isLog( $r ) && $r->rc_namespace === NS_SPECIAL,
		'ChangesListQuery::applySha1Fields: the slots and the visibility come from one left join' =>
			static fn ( $r ) => ( $r->rev_slot_pairs === null ) !== ( $r->rev_deleted === null ),
		'ChangesListQuery::applySha1Fields gives a role for each slot' => static fn ( $r ) => $r->rev_slot_pairs === '',
		'RevisionStore::insertContentRowOn writes the hash of each slot' . MadeUp::OPEN => static fn ( $r ) => $r->rev_slot_pairs === 'main:',
		'revision.rev_id begins with 1, so nothing is joined to 0' => static fn ( $r ) => $r->rev_slot_pairs !== null && $r->rc_this_oldid === 0,
		'ManualLogEntry::publish and LogPage::addEntry write no change for a restricted log, as rebuildrecentchanges' =>
			static fn ( $r ) => $r->rc_log_type === 'suppress',
	],
	'errors' => [
		'Bad value for parameter $title: should not be empty unless namespace is main' =>
			'TitleValue refuses the empty title of a log entry outside the main namespace, and the whole request fails',
	],
	'scenarios' => [
		'edit' => $scenario( 'ExampleUser', [], $ofRevision ),
		'edit by an address' => $scenario( '192.0.2.1', [], $ofRevision ),
		'new page by a temporary account' =>
			$scenario( '~2026-1', [ 'rc_source' => 'mw.new', 'rc_last_oldid' => 0, 'rc_old_len' => 0 ], $ofRevision ),
		'log entry' => $scenario( 'ExampleUser', [ 'rc_source' => 'mw.log', 'rc_last_oldid' => 0, 'rc_old_len' => null, 'rc_new_len' => null,
			'rc_logid' => MadeUp::LOG, 'rc_log_type' => 'managetags', 'rc_log_action' => 'create', 'rc_params' => MadeUp::params( null ),
			'rc_patrolled' => 2 ], [ 'ct_log_id' => MadeUp::LOG ], [ 'logging' => [ MadeUp::row( 'logging' ) ] ] ),
		'page put in a category' => $scenario( 'ExampleUser', [ 'rc_source' => 'mw.categorize', 'rc_old_len' => null, 'rc_new_len' => null,
			'rc_namespace' => NS_CATEGORY, 'rc_params' => serialize( [ 'hidden-cat' => false, 'added' => true ] ), 'rc_patrolled' => 2 ], [] ),
	],
];
