<?php
use MediaWiki\User\CentralId\LocalIdLookup;
use MediaWiki\User\UserIdentity;
use Wikimedia\Rdbms\IDBAccessObject;

/** MediaWiki's own provider of central ids gives the local id, so a central id looks like a user id.
 * This one gives the local id and an offset, as a provider of many wikis gives another number. */
class CentralIdsApart extends LocalIdLookup {
	private const OFFSET = 90000000;

	/** @inheritDoc */
	public function lookupCentralIds(
		array $idToName, $audience = self::AUDIENCE_PUBLIC, $flags = IDBAccessObject::READ_NORMAL
	): array {
		$local = [];
		foreach ( $idToName as $id => $name ) {
			$local[$id - self::OFFSET] = $name;
		}
		$found = [];
		foreach ( parent::lookupCentralIds( $local, $audience, $flags ) as $id => $name ) {
			$found[$id + self::OFFSET] = $name;
		}
		return $found;
	}

	/** @inheritDoc */
	public function lookupUserNamesWithFilter(
		array $nameToId, $filter, $audience = self::AUDIENCE_PUBLIC,
		$flags = IDBAccessObject::READ_NORMAL, $wikiId = UserIdentity::LOCAL
	): array {
		$found = parent::lookupUserNamesWithFilter( $nameToId, $filter, $audience, $flags, $wikiId );
		foreach ( $found as $name => $id ) {
			// 0 and the value that was given stand for a user that is unknown or not shown.
			$found[$name] = $id && $id !== $nameToId[$name] ? $id + self::OFFSET : $id;
		}
		return $found;
	}
}
