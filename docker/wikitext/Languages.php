<?php
// Runs inside the container of scripts/wikitext-truth.sh: writes what MediaWiki knows of each
// language as a table, a line for each code: whether it is among MediaWiki's own ("own"), those
// with texts of the interface ("texts") or any other known one ("known"), "rtl" for one written
// from right to left; the code that took its place; its BCP 47 code where the rule for all others
// gives another; the languages whose texts stand in for its own, but for the last, English; its
// name in itself, in Ukrainian and in English.

use MediaWiki\Language\LanguageCode;
use MediaWiki\Language\LanguageFallbackMode;
use MediaWiki\Languages\LanguageNameUtils;
use MediaWiki\MediaWikiServices;

require_once '/var/www/html/maintenance/Maintenance.php';

class Languages extends Maintenance {
    // LanguageCode::bcp47 without its table.
    private function byRule($code) {
        $parts = explode('-', $code);
        foreach ($parts as $n => $part) {
            if ($n > 0 && $parts[$n - 1] !== 'x') {
                $parts[$n] = strlen($part) === 2 ? strtoupper($part)
                    : (strlen($part) === 4 ? ucfirst($part) : $part);
            }
        }
        return implode('-', $parts);
    }

    public function execute() {
        $services = MediaWikiServices::getInstance();
        $names = $services->getLanguageNameUtils();
        $fallback = $services->getLanguageFallback();
        $in = [];
        foreach (['self' => LanguageNameUtils::AUTONYMS, 'uk' => 'uk', 'en' => 'en'] as $key => $of) {
            $in[$key] = $names->getLanguageNames($of, LanguageNameUtils::ALL);
        }
        $own = $names->getLanguageNames(LanguageNameUtils::AUTONYMS, LanguageNameUtils::DEFINED);
        $texts = $names->getLanguageNames(LanguageNameUtils::AUTONYMS, LanguageNameUtils::SUPPORTED);
        $replaced = LanguageCode::getDeprecatedCodeMapping();
        $codes = array_keys($in['self'] + $in['uk'] + $in['en'] + $replaced
            + LanguageCode::getNonstandardLanguageCodeMapping());
        sort($codes, SORT_STRING);
        echo "code\tis\tnow\tbcp47\tfallbacks\tself\tuk\ten\n";
        foreach ($codes as $code) {
            $is = [];
            if (isset($own[$code])) {
                $is[] = 'own';
            }
            if ($names->isSupportedLanguage($code)) {
                $is[] = 'texts';
            }
            // Of the languages with texts MediaWiki lists its own only.
            if (isset($texts[$code]) !== ($is === ['own', 'texts'])) {
                fwrite(STDERR, "$code is listed otherwise\n");
                exit(1);
            }
            if ($names->isKnownLanguageTag($code)) {
                $is[] = 'known';
            }
            if ($services->getLanguageFactory()->getLanguage($code)->isRTL()) {
                $is[] = 'rtl';
            }
            $bcp47 = LanguageCode::bcp47($code);
            echo implode("\t", [
                $code,
                implode(',', $is),
                $replaced[$code] ?? '',
                $bcp47 === $this->byRule($code) ? '' : $bcp47,
                implode(',', $fallback->getAll($code, LanguageFallbackMode::STRICT)),
                $in['self'][$code] ?? '',
                $in['uk'][$code] ?? '',
                $in['en'][$code] ?? '',
            ]) . "\n";
        }
    }
}

$maintClass = Languages::class;
require_once RUN_MAINTENANCE_IF_MAIN;
