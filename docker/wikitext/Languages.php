<?php
// Runs inside the container of scripts/wikitext-truth.sh: writes what MediaWiki knows of each
// language as a table, a line for each code: whether it is among MediaWiki's own ("own"), those
// with texts of the interface ("texts") or any other known one ("known"), "rtl" for one written
// from right to left, "names" for one in which cldr has names; the code that took its place; its BCP 47 code where the rule for all others
// gives another; the languages whose texts stand in for its own, but for the last, English; its
// name in itself. After an empty line the names that the extension cldr has: the language that a
// name is in, the code of the one that it names, and the name. What a language lacks, those whose
// texts stand in for its own may have.

use MediaWiki\Extension\CLDR\LanguageNames;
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

    // The names of cldr's own file for a language, by the codes of what they name.
    private function namesIn($language) {
        $load = new ReflectionMethod(LanguageNames::class, 'loadLanguage');
        $names = $load->invoke(null, $language);
        ksort($names, SORT_STRING);
        return $names;
    }

    public function execute() {
        $services = MediaWikiServices::getInstance();
        $names = $services->getLanguageNameUtils();
        $fallback = $services->getLanguageFallback();
        $self = $names->getLanguageNames(LanguageNameUtils::AUTONYMS, LanguageNameUtils::ALL);
        $files = glob('/var/www/html/extensions/cldr/i18n/LanguageNames/*.json');
        $in = [];
        foreach ($files as $file) {
            $language = basename($file, '.json');
            if ($language !== 'qqq') {
                $in[$language] = $this->namesIn($language);
            }
        }
        ksort($in, SORT_STRING);
        $own = $names->getLanguageNames(LanguageNameUtils::AUTONYMS, LanguageNameUtils::DEFINED);
        $texts = $names->getLanguageNames(LanguageNameUtils::AUTONYMS, LanguageNameUtils::SUPPORTED);
        $replaced = LanguageCode::getDeprecatedCodeMapping();
        $codes = array_keys($self + array_merge(...array_values($in)) + $replaced
            + LanguageCode::getNonstandardLanguageCodeMapping());
        sort($codes, SORT_STRING);
        echo "code\tis\tnow\tbcp47\tfallbacks\tself\n";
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
            if (!empty($in[$code])) {
                $is[] = 'names';
            }
            $bcp47 = LanguageCode::bcp47($code);
            echo implode("\t", [
                $code,
                implode(',', $is),
                $replaced[$code] ?? '',
                $bcp47 === $this->byRule($code) ? '' : $bcp47,
                implode(',', $fallback->getAll($code, LanguageFallbackMode::STRICT)),
                $self[$code] ?? '',
            ]) . "\n";
        }
        echo "\n";
        foreach ($in as $language => $named) {
            foreach ($named as $code => $name) {
                if (strpbrk($name, "\t\n") !== false) {
                    fwrite(STDERR, "$language names $code in several lines\n");
                    exit(1);
                }
                echo "$language\t$code\t$name\n";
            }
        }
    }
}

$maintClass = Languages::class;
require_once RUN_MAINTENANCE_IF_MAIN;
