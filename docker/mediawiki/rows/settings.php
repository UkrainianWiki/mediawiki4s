<?php
/** The settings of the rows' wiki, read at the end of its LocalSettings.php. */
foreach ( [ 'deletedhistory', 'deletedtext', 'viewsuppressed', 'suppressrevision', 'suppressionlog', 'hideuser' ] as $right ) {
	$wgGroupPermissions['suppress'][$right] = true;
}
$wgAutoCreateTempUser['enabled'] = true;
$wgAutoCreateTempUser['expireAfterDays'] = 90;
// A namespace whose number is found nowhere else, so that an answer's `ns` shows its column.
$wgExtraNamespaces[3002] = 'Example';
$wgExtraNamespaces[3003] = 'Example_talk';
$wgWatchlistExpiry = true;
// Each request reads the changed row anew.
$wgMainCacheType = CACHE_NONE;
$wgParserCacheType = CACHE_NONE;
$wgMessageCacheType = CACHE_NONE;
$wgAutoloadClasses['CentralIdsApart'] = '/rows/CentralIdsApart.php';
$wgCentralIdLookupProviders['local']['class'] = 'CentralIdsApart';
// Each run has a copy of the database of its own.
if ( getenv( 'ROWS_DATABASE' ) ) {
	$wgSQLiteDataDir = getenv( 'ROWS_DATABASE' );
}
