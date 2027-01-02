<?php
/** What the modules share of the rows made up by hand. Every ordinary value is found nowhere else, and
 * the ids of each kind have a range of their own: pages from 1,000,000, revisions from 2,000,000,
 * users from 3,000,000, log entries from 4,000,000, recent changes from 5,000,000, actors from
 * 6,000,000, comments from 7,000,000, sizes and counts from 8,000,000, the rest from 9,000,000. */
class MadeUp {
	public const PAGE = 1000001;
	/** A page that is gone. */
	public const GONE_PAGE = 1000002;
	public const REVISION = 2000001;
	public const PARENT = 2000002;
	public const USER = 3000001;
	public const LOG = 4000001;
	public const CHANGE = 5000001;
	public const ACTOR = 6000001;
	public const COMMENT = 7000001;
	public const SHA1 = '5qgscqdfxi6gmfc7ijxz8v5z9wyvhel';
	public const SHA1_2 = '6qgscqdfxi6gmfc7ijxz8v5z9wyvhel';
	public const COMMENT_TEXT = 'Comment with [[Example link]]';
	/** The accounts that made an edit: an account, an address, a name from another wiki, a temporary one. */
	public const PEOPLE = [ 'ExampleUser' => self::USER, '192.0.2.1' => null, 'en>Example' => null, '~2026-1' => self::USER ];

	/** A row of a table, its columns changed as given. */
	public static function row( string $table, array $changes = [] ): array {
		$row = self::rows()[$table];
		$unknown = array_diff_key( $changes, $row );
		if ( $unknown !== [] ) {
			throw new RuntimeException( "$table has no " . implode( ', ', array_keys( $unknown ) ) );
		}
		return $changes + $row;
	}

	private static function rows(): array {
		return [
			'actor' => [ 'actor_id' => self::ACTOR, 'actor_user' => self::USER, 'actor_name' => 'ExampleUser' ],
			'block' => [ 'bl_id' => 9500001, 'bl_target' => 9400001, 'bl_by_actor' => 6000002, 'bl_reason_id' => 7000002,
				'bl_timestamp' => '20261104040404', 'bl_anon_only' => 0, 'bl_create_account' => 1, 'bl_enable_autoblock' => 1,
				'bl_expiry' => self::inDays( 30 ), 'bl_deleted' => 0, 'bl_block_email' => 0, 'bl_allow_usertalk' => 1,
				'bl_parent_block_id' => null, 'bl_sitewide' => 1 ],
			'block_target' => [ 'bt_id' => 9400001, 'bt_address' => null, 'bt_user' => self::USER, 'bt_user_text' => 'ExampleUser',
				'bt_auto' => 0, 'bt_range_start' => null, 'bt_range_end' => null, 'bt_ip_hex' => null, 'bt_count' => 1 ],
			'change_tag' => [ 'ct_id' => 9100001, 'ct_rc_id' => null, 'ct_log_id' => null, 'ct_rev_id' => null, 'ct_params' => null,
				'ct_tag_id' => 9000001 ],
			'change_tag_def' => [ 'ctd_id' => 9000001, 'ctd_name' => 'example-tag', 'ctd_user_defined' => 1, 'ctd_count' => 1 ],
			'comment' => [ 'comment_id' => self::COMMENT, 'comment_hash' => 1, 'comment_text' => self::COMMENT_TEXT, 'comment_data' => null ],
			'content' => [ 'content_id' => 9200001, 'content_size' => 8000001, 'content_sha1' => self::SHA1, 'content_model' => 1,
				'content_address' => 'tt:9300001' ],
			'logging' => [ 'log_id' => self::LOG, 'log_type' => 'managetags', 'log_action' => 'create', 'log_timestamp' => '20261203040506',
				'log_actor' => self::ACTOR, 'log_namespace' => 3002, 'log_title' => 'Example_page', 'log_page' => self::GONE_PAGE,
				'log_comment_id' => self::COMMENT, 'log_params' => self::params( self::REVISION ), 'log_deleted' => 0 ],
			'page' => [ 'page_id' => self::PAGE, 'page_namespace' => 3002, 'page_title' => 'Example_page', 'page_is_redirect' => 0,
				'page_is_new' => 0, 'page_random' => 0.5, 'page_touched' => '20261101010101', 'page_links_updated' => null,
				'page_latest' => self::REVISION, 'page_len' => 8000007, 'page_content_model' => null, 'page_lang' => null ],
			'querycachetwo' => [ 'qcc_type' => 'activeusers', 'qcc_value' => 5, 'qcc_namespace' => NS_USER, 'qcc_title' => 'ExampleUser',
				'qcc_namespacetwo' => 0, 'qcc_titletwo' => '' ],
			'recentchanges' => [ 'rc_id' => self::CHANGE, 'rc_timestamp' => self::inDays( -1 ), 'rc_actor' => self::ACTOR,
				'rc_namespace' => 3002, 'rc_title' => 'Example_page', 'rc_comment_id' => self::COMMENT, 'rc_minor' => 0, 'rc_bot' => 0,
				'rc_cur_id' => self::PAGE, 'rc_this_oldid' => self::REVISION, 'rc_last_oldid' => self::PARENT, 'rc_source' => 'mw.edit',
				'rc_patrolled' => 0, 'rc_ip' => '', 'rc_old_len' => 8000002, 'rc_new_len' => 8000001, 'rc_deleted' => 0, 'rc_logid' => 0,
				'rc_log_type' => null, 'rc_log_action' => '', 'rc_params' => '' ],
			'revision' => [ 'rev_id' => self::REVISION, 'rev_page' => self::PAGE, 'rev_comment_id' => self::COMMENT, 'rev_actor' => self::ACTOR,
				'rev_timestamp' => '20261203040506', 'rev_minor_edit' => 0, 'rev_deleted' => 0, 'rev_len' => 8000001,
				'rev_parent_id' => self::PARENT ],
			'slots' => [ 'slot_revision_id' => self::REVISION, 'slot_role_id' => 1, 'slot_content_id' => 9200001, 'slot_origin' => self::REVISION ],
			'user' => [ 'user_id' => self::USER, 'user_name' => 'ExampleUser', 'user_real_name' => '', 'user_password' => '',
				'user_newpassword' => '', 'user_newpass_time' => null, 'user_email' => '', 'user_touched' => '20261102010101',
				'user_token' => '', 'user_email_authenticated' => null, 'user_email_token' => null, 'user_email_token_expires' => null,
				'user_registration' => '20261010010101', 'user_editcount' => 8100001, 'user_password_expires' => null, 'user_is_temp' => 0 ],
			'user_groups' => [ 'ug_user' => self::USER, 'ug_group' => 'sysop', 'ug_expiry' => null ],
		];
	}

	private static function inDays( int $days ): string {
		return gmdate( 'YmdHis', time() + $days * 86400 );
	}

	/** The parameters of a log entry, with the revision it is about. */
	public static function params( ?int $revision ): string {
		return serialize( [ '4::example' => 'x' ] + ( $revision === null ? [] : [ 'associated_rev_id' => $revision ] ) );
	}

	/** The page, its performer with a comment, and the page's two revisions. */
	public static function edit( string $name ): array {
		return [
			'actor' => [
				self::row( 'actor', [ 'actor_user' => self::PEOPLE[$name], 'actor_name' => $name ] ),
				self::row( 'actor', [ 'actor_id' => 6000009, 'actor_user' => 3000009, 'actor_name' => 'ExampleOther' ] ),
			],
			'comment' => [
				self::row( 'comment' ),
				self::row( 'comment', [ 'comment_id' => 7000009, 'comment_hash' => 2, 'comment_text' => 'Another comment' ] ),
			],
			'page' => [ self::row( 'page' ) ],
			'revision' => [
				self::row( 'revision' ),
				self::row( 'revision', [ 'rev_id' => self::PARENT, 'rev_parent_id' => 0, 'rev_actor' => 6000009,
					'rev_comment_id' => 7000009, 'rev_len' => 8000002 ] ),
			],
			'slots' => [ self::row( 'slots' ) ],
			'content' => [ self::row( 'content' ) ],
		];
	}

	/** A tag on a change, a log entry or a revision: `[ 'ct_rev_id' => … ]`. */
	public static function tag( array $of ): array {
		return [ 'change_tag_def' => [ self::row( 'change_tag_def' ) ], 'change_tag' => [ self::row( 'change_tag', $of ) ] ];
	}

	/** Values beside those that the type of a column allows: the columns whose texts and numbers
	 * MediaWiki gives a meaning. They take the place of the type's. */
	public static function values(): array {
		$bits = range( 0, 15 ); // the action or text, the comment, the user and the suppression, in every way
		$names = [ 'ExampleUser', 'ExampleRenamed', '192.0.2.77', 'en>Other', '~2026-7', '' ];
		return [
			'actor.actor_name' => $names,
			'block.bl_deleted' => [ 0, 1, 2 ],
			'block.bl_expiry' => [ 'infinity', '20260101010101', self::inDays( 90 ) ],
			'comment.comment_text' => [ '', self::COMMENT_TEXT, 'Other comment with [[Example link]]' ],
			'comment.comment_data' => [ null, '{"_message":["example-message-key"]}' ],
			'content.content_sha1' => [ '', self::SHA1, self::SHA1_2 ],
			'logging.log_type' => [ 'managetags', 'suppress', 'delete', 'exampletype', '' ],
			'logging.log_action' => [ 'create', 'delete', '' ],
			'logging.log_namespace' => [ 0, 3002, NS_SPECIAL ],
			'logging.log_params' => [ '', 'a:0:{}', self::params( null ), self::params( self::REVISION ), self::params( self::REVISION + 500 ),
				self::params( 0 ), "Example old\nparameters" ],
			'logging.log_deleted' => $bits,
			'page.page_latest' => [ 0, self::REVISION, self::REVISION + 8 ],
			'page.page_namespace' => [ 0, 3002 ],
			'recentchanges.rc_deleted' => $bits,
			'recentchanges.rc_log_action' => [ null, '', 'create', 'delete' ],
			'recentchanges.rc_log_type' => [ null, '', 'managetags', 'upload', 'suppress', 'newusers' ],
			'recentchanges.rc_logid' => [ 0, self::LOG, self::LOG + 500 ],
			'recentchanges.rc_namespace' => [ 0, 3002, NS_SPECIAL ],
			'recentchanges.rc_params' => [ null, '', self::params( null ), serialize( [ '4::example' => 'y' ] ), "Example old\nparameters" ],
			'recentchanges.rc_patrolled' => [ 0, 1, 2 ],
			'recentchanges.rc_source' => [ 'mw.edit', 'mw.new', 'mw.log', 'mw.categorize', 'example', '' ],
			'revision.rev_deleted' => $bits,
			'revision.rev_parent_id' => [ null, 0, self::PARENT, 2999999 ],
			'user.user_name' => [ 'ExampleUser', 'ExampleRenamed', '~2026-7', '' ],
			'user_groups.ug_expiry' => [ null, '20260101010101', self::inDays( 30 ) ],
			'user_groups.ug_group' => [ 'sysop', 'bureaucrat', 'examplegroup', '' ],
		];
	}

	/** Ends the reason of a rule that MediaWiki 1.47 keeps to, but of whose older versions nothing is
	 * known: an old wiki may have such rows. */
	public const OPEN = ' (not known of older versions)';

	/** The rules about impossible rows that hold in every module: reason => whether the row is one. A
	 * rule has to hold for imports and maintenance scripts too, which write what the rest never does. */
	public static function never(): array {
		return [
			'ActorStore::validateActorForInsertion refuses an empty name' . self::OPEN => static fn ( $r ) => $r->actor_name === '',
			'ActorStore::validateActorForInsertion writes null, not 0, for an actor without an account' . self::OPEN =>
				static fn ( $r ) => $r->actor_user === 0,
			'UserNameUtils::isValid refuses an address, and a name with a wiki, for an account' . self::OPEN =>
				static fn ( $r ) => $r->actor_user !== null && preg_match( '/^[\d.]+$|>/', $r->actor_name ) === 1,
			'UserNameUtils::isValid refuses an empty name for an account' . self::OPEN => static fn ( $r ) => $r->user_name === '',
			'WikiPage::insertOn writes the title of a page that can exist, which is not empty' . self::OPEN =>
				static fn ( $r ) => $r->page_title === '',
			'RevisionStore::insertContentRowOn writes the hash that SlotRecord::getSha1 computes' . self::OPEN =>
				static fn ( $r ) => $r->content_sha1 === '',
			'ChangeTagsStore::makeTagSummarySubquery joins the names of tags, which gives null for none' =>
				static fn ( $r ) => $r->ts_tags === '',
		];
	}

	/** The columns of a comment as a query of CommentStore gives them. */
	public static function commentColumns( string $field ): array {
		return [ "{$field}_text" => 'comment.comment_text', "{$field}_data" => 'comment.comment_data',
			"{$field}_cid" => [ 'values' => [ self::COMMENT ] ] ];
	}

	/** The tags of a row as the query of ChangeTagsStore joins them. */
	public static function tagsColumn(): array {
		return [ 'ts_tags' => [ 'values' => [ null, '', 'example-tag', 'example-tag,other-tag' ] ] ];
	}

	/** @var array<string,string> */
	private static array $parsed = [];

	/** A comment as the formatter gives it, which the modules do for all rows at once. */
	public static function parsedComment( string $text, int $namespace, string $title ): string {
		return self::$parsed["$text|$namespace|$title"] ??= \MediaWiki\MediaWikiServices::getInstance()
			->getCommentFormatter()->format( $text, \MediaWiki\Title\Title::makeTitle( $namespace, $title ) );
	}
}
