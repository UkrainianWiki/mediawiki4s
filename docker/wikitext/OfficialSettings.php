<?php
// The wiki SITE of parser-features/official/site.json, on which MediaWiki's own tests run: read at the
// end of LocalSettings.php by scripts/wikitext-truth.sh official. Each has a database of its own.

use MediaWiki\Interwiki\ClassicInterwikiLookup;
use MediaWiki\MainConfigSchema;

(static function () {
    $sites = json_decode(file_get_contents('/tmp/official/site.json'), true, 64, JSON_THROW_ON_ERROR);
    $site = $sites[getenv('SITE')];
    if (isset($site['like'])) {
        $site += $sites[$site['like']];
    }
    // The options of a test: the wiki's language, or a setting by its name.
    $options = $site['options'] ?? [];
    $GLOBALS['wgLanguageCode'] = $options['language'] ?? $site['language'];
    unset($options['language']);
    $GLOBALS['wgNamespacesWithSubpages'] = MainConfigSchema::NamespacesWithSubpages['default'];
    foreach ($options + $site['settings'] as $name => $value) {
        $GLOBALS[$name] = $value;
    }
    $GLOBALS['wgSQLiteDataDir'] = '/tmp/db-' . getenv('SITE');
    if (isset($site['interwiki'])) {
        $GLOBALS['wgInterwikiCache'] = ClassicInterwikiLookup::buildCdbHash($site['interwiki']);
    }
    $engine = $GLOBALS['wgScribuntoDefaultEngine'];
    foreach ($site['engine'] ?? [] as $name => $value) {
        $GLOBALS['wgScribuntoEngineConf'][$engine][$name] = $value;
    }
    if (isset($site['items'])) {
        $GLOBALS['wgWBClientSettings']['siteGlobalID'] = "{$site['language']}wiki";
        $GLOBALS['wgWBClientSettings']['entityAccessLimit'] = $site['entityAccessLimit'] ?? PHP_INT_MAX;
        $GLOBALS['wgWBClientSettings']['allowArbitraryDataAccess'] = $site['arbitraryAccess'] ?? true;
        $GLOBALS['wgWBClientSettings']['useKartographerMaplinkInWikitext'] = true;
    }
})();
