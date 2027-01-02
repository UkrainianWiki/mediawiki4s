<?php
/** What is written by hand for `list=logevents`. */
$scenarios = [];
foreach ( array_keys( MadeUp::PEOPLE ) as $name ) {
	$scenarios["by $name"] = [
		'rows' => MadeUp::edit( $name ) + [ 'logging' => [ MadeUp::row( 'logging' ) ] ] + MadeUp::tag( [ 'ct_log_id' => MadeUp::LOG ] ),
		'params' => static fn ( $r ) => [],
	];
}
return [
	'rowMethod' => 'extractRowInfo',
	'rowCode' => [ 'ApiQueryLogEvents.php' => [ 'extractRowInfo' ] ],
	'opaque' => [ 'params' ],
	'prepare' => static function ( RowMethod $module, stdClass $row ) {
		$module->set( 'formattedComments',
			[ $row->log_id => MadeUp::parsedComment( $row->log_comment_text, (int)$row->log_namespace, $row->log_title ) ] );
	},
	'columns' => [
		'log_id' => 'logging.log_id',
		'log_type' => 'logging.log_type',
		'log_action' => 'logging.log_action',
		'log_timestamp' => 'logging.log_timestamp',
		'log_deleted' => 'logging.log_deleted',
		'log_namespace' => 'logging.log_namespace',
		'log_title' => 'logging.log_title',
		'log_page' => 'logging.log_page',
		'page_id' => [ 'from' => 'page.page_id', 'joined' => true ],
		'log_params' => 'logging.log_params',
		'actor_name' => 'actor.actor_name',
		'actor_user' => 'actor.actor_user',
	] + MadeUp::commentColumns( 'log_comment' ) + MadeUp::tagsColumn(),
	'never' => MadeUp::never() + [
		'LogEventsList::getExcludeClause leaves out the suppression log for who may not see it' =>
			static fn ( $r, $reader ) => $r->log_type === 'suppress' && $reader !== 'suppressor',
	],
	'errors' => [
		'Bad value for parameter $title: should not be empty unless namespace is main' =>
			'TitleValue refuses the empty title of an entry outside the main namespace, and the whole request fails',
	],
	'scenarios' => $scenarios,
];
