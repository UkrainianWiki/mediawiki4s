<?php
// Runs inside the container of scripts/wikitext-truth.sh: writes by what rules MediaWiki writes numbers,
// words and dates in each language, as a table: a first line that tells the versions, a line with the
// names of the columns, and a line for each code, with what a language takes from others already in it.
// A code in whose place MediaWiki takes another has that one after it and nothing more.
//
// The columns: "now", the code taken in its place; "decimal" and "group", what a number has before its
// fraction and between its groups; "read", those two again when a number is read back by them, empty
// for `.` and `,`; "sizes", the digits of the last group and of the others, none when the language never
// groups; "from", how many digits a number has at least that goes through ICU's formatter;
// "digits", from 0 to 9, none for 0 to 9 themselves; "grouped", those of numbers that went through the
// formatter, where they are others; "infinite", what the formatter writes for a number too large for PHP;
// "back", what 0 to 9 are read back as, where that is not themselves; "plural", CLDR's rules of the forms but the last, between `|`;
// "months", "monthsOf" (after a day), "shortMonths", "days" and "shortDays", from January and Sunday
// on, between `|`; "time", "date", "both" and "pretty", the formats of dates; "cases", the rules of
// {{grammar:}} between `|`, three texts each: the name of a case, a pattern and what stands for what
// it finds, or a name, `=` and the case that it is another name of; "code", what a PHP class
// decides: "grammar", "plural" or "letters"; "nan", the words for what is no number;
// "valueDate" and "valueMonth", the formats that Wikibase takes the day and the month of a value from.
// In a text a tab is `\t`, a new line `\n`, a `|` `\p`, and a backslash is written twice.

use MediaWiki\Languages\LanguageNameUtils;
use MediaWiki\Language\Language;
use MediaWiki\Language\LanguageFallbackMode;
use MediaWiki\MainConfigNames;
use MediaWiki\MediaWikiServices;

require_once '/var/www/html/maintenance/Maintenance.php';

class LanguageRules extends Maintenance {
    private const COLUMNS = ['code', 'now', 'decimal', 'group', 'read', 'sizes', 'from', 'digits', 'grouped',
        'infinite', 'back', 'plural', 'months', 'monthsOf', 'shortMonths', 'days', 'shortDays', 'time', 'date', 'both', 'pretty',
        'cases', 'code', 'nan', 'valueDate', 'valueMonth'];
    private const PLAIN = '0123456789';

    private function refuse($why) {
        fwrite(STDERR, "$why\n");
        exit(1);
    }

    private function escaped($text) {
        return strtr((string)$text, ['\\' => '\\\\', "\t" => '\\t', "\n" => '\\n', '|' => '\\p']);
    }

    private function list($texts) {
        return implode('|', array_map($this->escaped(...), $texts));
    }

    private function isOwn($language, $method) {
        $class = (new ReflectionMethod($language, $method))->getDeclaringClass()->getName();
        return $class !== Language::class;
    }

    // What `formatNum` does, by the columns: a language that does it otherwise is refused.
    private function numbers($code, $language) {
        $table = $language->separatorTransformTable() ?: [];
        $formatter = (new ReflectionMethod(Language::class, 'getNumberFormatter'))->invoke($language);
        $decimal = $table['.'] ?? ($table ? '.' : $formatter->getSymbol(NumberFormatter::DECIMAL_SEPARATOR_SYMBOL));
        $group = $table[','] ?? ($table ? ',' : $formatter->getSymbol(NumberFormatter::GROUPING_SEPARATOR_SYMBOL));
        $read = [];
        foreach (['.', ','] as $sign) {
            $read[] = ($table[$sign] ?? '') ?: $sign;
        }
        $isGrouped = !$this->isOwn($language, 'formatNum');
        $sizes = [$formatter->getAttribute(NumberFormatter::GROUPING_SIZE)];
        $second = $formatter->getAttribute(NumberFormatter::SECONDARY_GROUPING_SIZE);
        if ($second > 0 && $second !== $sizes[0]) {
            $sizes[] = $second;
        }
        $least = $language->minimumGroupingDigits();
        $digits = $language->formatNumNoSeparators(self::PLAIN);
        $grouped = strtr($formatter->format(1234567890), [$formatter->getSymbol(
            NumberFormatter::GROUPING_SEPARATOR_SYMBOL) => '']);
        $grouped = mb_substr($grouped, -1) . mb_substr($grouped, 0, 9);
        if ($grouped === self::PLAIN) {
            $grouped = $digits;
        }
        if (mb_strlen($digits) !== 10 || mb_strlen($grouped) !== 10) {
            $this->refuse("$code has digits of its own that are not ten");
        }
        // As `parseFormattedNumber` has it.
        $signs = array_flip(array_filter($language->digitTransformTable() ?: []));
        $back = strtr(self::PLAIN, $signs);
        if ($digits !== self::PLAIN && strtr($digits, $signs) !== self::PLAIN) {
            $this->refuse("$code does not read its own digits");
        }
        return [
            $decimal,
            $group,
            $read === ['.', ','] ? '' : $this->list($read),
            $isGrouped ? implode(',', $sizes) : '',
            $least > 1 ? $least + $sizes[0] : 0,
            $digits === self::PLAIN ? '' : $digits,
            $grouped === $digits ? '' : $grouped,
            $isGrouped ? $formatter->format(INF) : '',
            $back === self::PLAIN ? '' : $back,
        ];
    }

    private function plural($code, $language) {
        if ($this->isOwn($language, 'convertPlural')) {
            // LanguageKsh: 1, all others, 0
            if ($code !== 'ksh') {
                $this->refuse("$code has forms of its own");
            }
            return 'n = 1|n != 0';
        }
        $rules = $language->getPluralRules();
        if (array_keys($rules) !== array_keys(array_values($rules))) {
            $this->refuse("$code has rules without an order");
        }
        return $this->list(array_map(
            static fn ($rule) => trim(preg_replace('/@.*/s', '', $rule)), $rules));
    }

    private function cases($code, $language) {
        $cases = [];
        foreach ($language->getGrammarTransformations() as $name => $rules) {
            // Who wrote them stands under this name too.
            if ($name === '@metadata') {
                continue;
            }
            if (is_string($rules)) {
                array_push($cases, $name, '=', $rules);
                continue;
            }
            foreach ($rules as [$pattern, $replacement]) {
                if ($pattern === '@metadata') {
                    continue;
                }
                if ($pattern === '=') {
                    $this->refuse("$code has a rule that looks like another name");
                }
                array_push($cases, $name, $pattern, $replacement);
            }
        }
        return $this->list($cases);
    }

    public function execute() {
        $services = MediaWikiServices::getInstance();
        $names = $services->getLanguageNameUtils();
        $factory = $services->getLanguageFactory();
        $replaced = $this->getConfig()->get(MainConfigNames::DummyLanguageCodes);
        $codes = array_keys($names->getLanguageNames(LanguageNameUtils::AUTONYMS, LanguageNameUtils::DEFINED)
            + $replaced);
        foreach ($codes as $code) {
            $codes = array_merge($codes, $services->getLanguageFallback()->getAll($code, LanguageFallbackMode::STRICT));
        }
        $codes = array_unique(array_map('strval', array_merge($codes, array_values($replaced))));
        sort($codes, SORT_STRING);
        echo 'MediaWiki ' . MW_VERSION . ', PHP ' . PHP_VERSION . ', ICU ' . INTL_ICU_VERSION . "\n";
        echo implode("\t", self::COLUMNS) . "\n";
        foreach ($codes as $code) {
            $language = $factory->getLanguage($code);
            // They show the keys of messages.
            if ($language->getCode() === 'qqq' || $language->getCode() === 'qqx') {
                continue;
            }
            if ($language->getCode() !== $code) {
                echo "$code\t" . $language->getCode() . "\n";
                continue;
            }
            $months = range(1, 12);
            $days = range(1, 7);
            $isCode = array_keys(array_filter([
                'grammar' => $this->isOwn($language, 'convertGrammar'),
                'plural' => $this->isOwn($language, 'convertPlural'),
                'letters' => $this->isOwn($language, 'ucfirst'),
            ]));
            $row = [
                $code,
                '',
                ...$this->numbers($code, $language),
                $this->plural($code, $language),
                $this->list(array_map($language->getMonthName(...), $months)),
                $this->list(array_map($language->getMonthNameGen(...), $months)),
                $this->list(array_map($language->getMonthAbbreviation(...), $months)),
                $this->list(array_map($language->getWeekdayName(...), $days)),
                $this->list(array_map($language->getWeekdayAbbreviation(...), $days)),
                ...array_map(fn ($type) => $this->escaped($language->getDateFormatString($type, 'default')),
                    ['time', 'date', 'both', 'pretty']),
                $this->cases($code, $language),
                implode(',', $isCode),
                $this->escaped(wfMessage('formatnum-nan')->inLanguage($language)->useDatabase(false)->text()),
                ...array_map(fn ($type) => $this->escaped($language->getDateFormatString($type,
                    in_array('dmy', $language->getDatePreferences() ?: []) ? 'dmy' : 'default')), ['date', 'monthonly']),
            ];
            echo implode("\t", $row) . "\n";
        }
    }
}

$maintClass = LanguageRules::class;
require_once RUN_MAINTENANCE_IF_MAIN;
