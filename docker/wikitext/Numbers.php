<?php
// Runs inside the container of scripts/wikitext-truth.sh: writes how MediaWiki numbers in each
// language that does not do it as English, a line for each code: its digits from 0 to 9, none when
// they are 0 to 9, and what stands before the fraction of a number.

use MediaWiki\Languages\LanguageNameUtils;
use MediaWiki\MediaWikiServices;

require_once '/var/www/html/maintenance/Maintenance.php';

class Numbers extends Maintenance {
    public function execute() {
        $services = MediaWikiServices::getInstance();
        $names = $services->getLanguageNameUtils();
        $codes = array_keys($names->getLanguageNames(LanguageNameUtils::AUTONYMS, LanguageNameUtils::DEFINED));
        sort($codes, SORT_STRING);
        echo "code\tdigits\tdecimal\n";
        foreach ($codes as $code) {
            $language = $services->getLanguageFactory()->getLanguage($code);
            $digits = implode('', array_map(
                static fn ($digit) => $language->formatNumNoSeparators((string)$digit), range(0, 9)
            ));
            // As Cite's ReferenceMessageLocalizer::localizeSeparators.
            $decimal = strtr('.', array_filter($language->separatorTransformTable() ?: []));
            if ($digits !== '0123456789' || $decimal !== '.') {
                echo implode("\t", [$code, $digits === '0123456789' ? '' : $digits, $decimal]) . "\n";
            }
        }
    }
}

$maintClass = Numbers::class;
require_once RUN_MAINTENANCE_IF_MAIN;
