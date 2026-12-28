<?php
// Runs inside the container of scripts/wikitext-truth.sh: writes the rules of links of MediaWiki's
// own languages, a line of JSON for each pair of a trail and a charset of prefixes: the languages
// that have it, and of some texts how many characters (of UTF-16, as Java counts them) after a link
// and before a link belong to it.

use MediaWiki\Languages\LanguageNameUtils;
use MediaWiki\MediaWikiServices;

require_once '/var/www/html/maintenance/Maintenance.php';

class LinkRules extends Maintenance {
    private const TEXTS = [
        '', ' ', 'a', 'abc', 'Abc', 'abc def', "abc\ndef", 'ом» і далі', 'місто «', 'місто „«', "''a",
        "'a''b", "c'hoar", "c’hoar", "ab'c", ':abc', 'abc:', 'a-b', 'a–b', 'ʼy', 'ʼz', 'äöü', "e\u{0301}a",
        '1st', 'a1', '日本', 'العربية', 'বাংলা', "\u{11103}", "\u{1F600}a", '[a', 'a]', 'a&&b', '\\', '^a', 'x|y',
    ];

    private static function length($text) {
        return strlen(mb_convert_encoding($text, 'UTF-16LE', 'UTF-8')) / 2;
    }

    public function execute() {
        $services = MediaWikiServices::getInstance();
        $codes = array_keys($services->getLanguageNameUtils()
            ->getLanguageNames(LanguageNameUtils::AUTONYMS, LanguageNameUtils::SUPPORTED));
        sort($codes, SORT_STRING);
        $of = [];
        foreach ($codes as $code) {
            $language = $services->getLanguageFactory()->getLanguage($code);
            $charset = $language->linkPrefixExtension() ? $language->linkPrefixCharset() : '';
            $of[json_encode([$language->linkTrail(), $charset])][] = $code;
        }
        $json = JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_THROW_ON_ERROR;
        foreach ($of as $rules => $languages) {
            [$trail, $charset] = json_decode($rules);
            // Each character that the rules name, alone.
            $named = array_values(array_unique(mb_str_split($trail . $charset)));
            $trails = [];
            $prefixes = [];
            foreach (array_values(array_unique(array_merge(self::TEXTS, $named))) as $text) {
                $trails[] = [$text, preg_match($trail, $text, $m) ? self::length($m[1]) : 0];
                if ($charset !== '') {
                    $found = preg_match("/^((?>.*[^$charset]|))(.+)$/sDu", $text, $m);
                    $prefixes[] = [$text, $found ? self::length($m[2]) : 0];
                }
            }
            echo json_encode([
                'languages' => $languages, 'trail' => $trail, 'prefix' => $charset,
                'after' => $trails, 'before' => $prefixes,
            ], $json) . "\n";
        }
    }
}

$maintClass = LinkRules::class;
require_once RUN_MAINTENANCE_IF_MAIN;
