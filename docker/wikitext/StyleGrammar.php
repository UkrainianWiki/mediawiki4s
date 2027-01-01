<?php
// Runs inside the container of scripts/wikitext-truth.sh: writes, as a table, what TemplateStyles
// lets through, read from the very objects by which it checks a style sheet (css-sanitizer's
// matchers). A line has a kind, a name and a grammar:
//   property         a property of a rule and the values it may have
//   page-property    one that only a rule @page has; font-property one of @font-face
//   part             what stands before the block of a rule, or in place of one, by the rule's name
//   exact-part       the same, where white space counts
//   type             what another line calls <name>
// The grammar is written as the standards of CSS write theirs: `a b` one after the other, `a | b`
// the first that fits, `a || b` one or more in any order, `a && b` all in any order, `[ ]` a group,
// `?`, `*`, `+` and `{2,3}` how often, `#` the same with commas between, `'+'` a character,
// `name( )` a function, `( )` and `\[ \]` brackets, `<name>` a type of another line or one that
// ValueGrammar knows. Beside these, `a , b` is parts with commas between, where a part that is not
// there takes its comma with it. A condition that this file does not know ends it with an error.

use MediaWiki\Extension\TemplateStyles\Hooks;
use Wikimedia\CSS\Grammar;
use Wikimedia\CSS\Objects\Token;

require_once '/var/www/html/maintenance/Maintenance.php';

class StyleGrammar extends Maintenance {
    // The conditions of the matchers, by their code without white space.
    private const CONDITIONS = [
        "return\$t->typeFlag()==='integer';" => ['number' => 'integer-token'],
        "returnpreg_match('/^([0-9a-f]{3}|[0-9a-f]{4}|[0-9a-f]{6}|[0-9a-f]{8})$/i',\$t->value());"
            => ['hash' => 'hex-colour'],
        "return\$t->value()===0||\$t->value()===0.0;" => ['number' => 'zero-token'],
        "return\$t->typeFlag()==='integer'&&preg_match('/^\+?\d+$/',\$t->representation());"
            => ['number' => 'positive-integer'],
        "return\$t->value()>=0&&!strcasecmp(\$t->unit(),'fr');" => ['dimension' => 'flex'],
        "return\$t->typeFlag()==='id';" => ['hash' => 'id'],
        "return\$t->typeFlag()==='integer'&&!strcasecmp(\$t->unit(),'n');" => ['dimension' => 'int-n'],
        "return\$t->typeFlag()==='integer'&&!strcasecmp(\$t->unit(),'n-');"
            => ['dimension' => 'int-n-minus'],
        "return\$t->typeFlag()==='integer'&&preg_match('/^n-\d+$/i',\$t->unit());"
            => ['dimension' => 'int-n-minus-digits'],
        "returnpreg_match('/^n-\d+$/i',\$t->value());" => ['ident' => 'n-minus-digits'],
        "returnpreg_match('/^-n-\d+$/i',\$t->value());" => ['ident' => 'minus-n-minus-digits'],
        "return\$t->typeFlag()==='integer'&&preg_match('/^[+-]/',\$t->representation());"
            => ['number' => 'signed-integer'],
        "return\$t->typeFlag()==='integer'&&preg_match('/^\d/',\$t->representation());"
            => ['number' => 'unsigned-integer'],
        "return\$t->typeFlag()==='integer'&&preg_match('/^[1-9]00$/',\$t->representation());"
            => ['number' => 'hundreds'],
        "returnpreg_match('/^[\\x20-\\x7e]{4}$/',\$t->value());" => ['string' => 'feature-tag'],
    ];

    private $names = [];
    private $types = [];
    private $met = [];
    private $shared = 0;

    private static function field($object, $name) {
        for ($class = new ReflectionClass($object); $class; $class = $class->getParentClass()) {
            if ($class->hasProperty($name)) {
                return $class->getProperty($name)->getValue($object);
            }
        }
        throw new Exception(get_class($object) . " has no $name");
    }

    private static function codeOf(Closure $closure) {
        $of = new ReflectionFunction($closure);
        $lines = array_slice(file($of->getFileName()), $of->getStartLine() - 1,
            $of->getEndLine() - $of->getStartLine() + 1);
        $lines = array_filter($lines, static fn($line) => !str_starts_with(trim($line), '//'));
        $code = preg_replace('/\s+/', '', implode('', $lines));
        return preg_match('/\{(return.*;)\}/', $code, $found) ? $found[1] : $code;
    }

    private static function kebab($name) {
        return strtolower(preg_replace('/(?<=[a-z0-9])(?=[A-Z])/', '-', $name));
    }

    private function token($matcher) {
        $type = self::field($matcher, 'type');
        $condition = self::field($matcher, 'callback');
        if ($condition === null) {
            return "<$type-token>";
        }
        $given = (new ReflectionFunction($condition))->getStaticVariables();
        if (isset($given['exclude'])) {
            return '<custom-ident:' . implode(' ', $given['exclude']) . '>';
        }
        if (isset($given['unitsRe'])) {
            return '<unit:' . strtr(substr($given['unitsRe'], 3, -4), '|', ' ') . '>';
        }
        $code = self::codeOf($condition);
        if ($type === 'string' && isset($given['type'])) {
            return "<url-string:{$given['type']}>";
        }
        if (str_contains($code, "str_starts_with(\$t->value(),'TemplateStyles')")) {
            return "<own-$type>";
        }
        $name = self::CONDITIONS[$code][$type] ?? null;
        if ($name === null) {
            throw new Exception("an unknown condition of $type: $code");
        }
        return "<$name>";
    }

    // Gives a name to each matcher that has parts and stands in more than one place, or in itself.
    private function nameShared($matcher) {
        $id = spl_object_id($matcher);
        $parts = [];
        foreach (['matcher', 'matchers'] as $field) {
            if (property_exists($matcher, $field) && !($matcher instanceof Grammar\UrlMatcher)
                && !($matcher instanceof Grammar\CheckedMatcher)
                && !($matcher instanceof Grammar\UrangeMatcher)) {
                $held = self::field($matcher, $field);
                $parts = is_array($held) ? $held : [$held];
            }
        }
        if (isset($this->met[$id])) {
            if (count($parts) > 0 && !isset($this->names[$id])) {
                $this->names[$id] = 'shared-' . (++$this->shared);
            }
            return;
        }
        $this->met[$id] = $matcher;
        foreach ($parts as $part) {
            $this->nameShared($part);
        }
    }

    // A matcher's line, or the name of the type that has it. One that is only a token has no type.
    private function of($matcher) {
        $name = $this->names[spl_object_id($matcher)] ?? null;
        if ($name === null) {
            return $this->written($matcher);
        }
        if (!isset($this->types[$name])) {
            $this->types[$name] = '';
            $this->types[$name] = $this->written($matcher);
        }
        return preg_match('/^<[^<>]*>$/', $this->types[$name]) ? $this->types[$name] : "<$name>";
    }

    private function joined($matchers, $with) {
        $parts = array_map(fn($matcher) => $this->of($matcher), array_values($matchers));
        return count($parts) === 1 ? $parts[0] : '[ ' . implode($with, $parts) . ' ]';
    }

    private function written($matcher) {
        switch (get_class($matcher)) {
            case Grammar\KeywordMatcher::class:
                $words = array_keys(self::field($matcher, 'values'));
                if (self::field($matcher, 'type') !== Token::T_IDENT) {
                    throw new Exception('a word that is no identifier');
                }
                return count($words) === 1 ? $words[0] : '[ ' . implode(' | ', $words) . ' ]';
            case Grammar\DelimMatcher::class:
                if (self::field($matcher, 'type') !== Token::T_DELIM) {
                    throw new Exception('a character that is none');
                }
                $marks = array_map(static fn($mark) => "'$mark'", self::field($matcher, 'values'));
                return count($marks) === 1 ? $marks[0] : '[ ' . implode(' | ', $marks) . ' ]';
            case Grammar\TokenMatcher::class:
                return $this->token($matcher);
            case Grammar\Alternative::class:
                $all = self::field($matcher, 'matchers');
                if (count($all) === 7 && $this->isMath($all[1])) {
                    $this->types['math'] ??= $this->joined(array_slice($all, 1), ' | ');
                    return '[ ' . $this->of($all[0]) . ' | <math> ]';
                }
                return $this->joined($all, ' | ');
            case Grammar\Juxtaposition::class:
                return $this->joined(self::field($matcher, 'matchers'),
                    self::field($matcher, 'commas') ? ' , ' : ' ');
            case Grammar\UnorderedGroup::class:
                return $this->joined(self::field($matcher, 'matchers'),
                    self::field($matcher, 'all') ? ' && ' : ' || ');
            case Grammar\Quantifier::class:
                return $this->of(self::field($matcher, 'matcher')) . $this->often($matcher);
            case Grammar\NonEmpty::class:
                return $this->of(self::field($matcher, 'matcher')) . '!';
            case Grammar\FunctionMatcher::class:
                return $this->named($matcher) . '( ' . $this->of(self::field($matcher, 'matcher')) . ' )';
            case Grammar\BlockMatcher::class:
                $inside = $this->of(self::field($matcher, 'matcher'));
                switch (self::field($matcher, 'blockType')) {
                    case Token::T_LEFT_PAREN: return "( $inside )";
                    case Token::T_LEFT_BRACKET: return "\\[ $inside \\]";
                }
                throw new Exception('a block in braces');
            case Grammar\WhitespaceMatcher::class:
                return self::field($matcher, 'significant') ? '<space>' : '<any-space>';
            case Grammar\NoWhitespace::class:
                return '<no-space>';
            case Grammar\NothingMatcher::class:
                return '<nothing>';
            case Grammar\UrangeMatcher::class:
                return '<urange>';
            case Grammar\CustomPropertyMatcher::class:
                return '<custom-property>';
            case Grammar\UrlMatcher::class:
                $check = new ReflectionFunction(self::field($matcher, 'urlCheck'));
                return "<url:{$check->getStaticVariables()['type']}>";
            case Grammar\CheckedMatcher::class:
                $check = new ReflectionFunction(self::field($matcher, 'check'));
                if (!isset($check->getStaticVariables()['declarationSanitizer'])) {
                    throw new Exception('an unknown check');
                }
                return '<declaration>';
        }
        throw new Exception('an unknown matcher: ' . get_class($matcher));
    }

    private function isMath($matcher) {
        if (get_class($matcher) !== Grammar\FunctionMatcher::class) {
            return false;
        }
        $check = new ReflectionFunction(self::field($matcher, 'nameCheck'));
        return isset($check->getStaticVariables()['funcArgs']);
    }

    // The name of a function. MediaWiki means each form of the functions of mathematics to have
    // names of its own, but takes the name of any of them (the precedence of `??` in
    // MatcherFactory::makeFuncNameChecker).
    private function named($matcher) {
        $check = self::field($matcher, 'nameCheck');
        if ($this->isMath($matcher)) {
            $names = (new ReflectionFunction($check))->getStaticVariables()['funcArgs'];
            foreach (array_keys($names) as $name) {
                if (!$check($name)) {
                    throw new Exception("$name is not taken for every form");
                }
            }
            return implode('/', array_keys($names));
        }
        return strtolower((new ReflectionFunction($check))->getStaticVariables()['name']);
    }

    private function often($matcher) {
        $min = self::field($matcher, 'min');
        $max = self::field($matcher, 'max');
        $commas = self::field($matcher, 'commas');
        $range = $max === INF ? "{{$min},}" : "{{$min},$max}";
        if ($commas) {
            return $min === 1 && $max === INF ? '#' : "#$range";
        }
        return ['{0,1}' => '?', '{0,}' => '*', '{1,}' => '+'][$range] ?? $range;
    }

    public function execute() {
        $sheet = Hooks::getSanitizer('mw-parser-output');
        $rules = $sheet->getRuleSanitizers();
        $properties = self::field($rules['styles'], 'propertySanitizer');
        foreach (self::field(Hooks::getMatcherFactory(), 'cache') as $key => $matcher) {
            if ($matcher instanceof Grammar\Matcher) {
                $this->names[spl_object_id($matcher)] =
                    self::kebab(preg_replace(['/(?<!:):(\w+)$/', '/^.*::/'], ['-$1', ''], $key));
            }
        }
        $all = [];
        $add = static function ($kind, $of) use (&$all) {
            ksort($of, SORT_STRING);
            foreach ($of as $name => $matcher) {
                $all[] = [$kind, $name, $matcher];
            }
        };
        $known = $properties->getKnownProperties();
        $add('property', $known);
        $page = self::field($rules['@page'], 'propertySanitizer')->getKnownProperties();
        $add('page-property', array_diff_key($page, $known));
        $add('font-property', self::field($rules['@font-face'], 'propertySanitizer')->getKnownProperties());
        $frames = self::field($rules['@keyframes'], 'ruleSanitizer');
        $parts = [
            'any-property' => $properties->getCssWideKeywordsMatcher(),
            'keyframes' => self::field($rules['@keyframes'], 'nameMatcher'),
            'keyframe' => self::field($frames, 'selectorMatcher'),
            'media' => self::field($rules['@media'], 'mediaQueryListMatcher'),
            'namespace' => self::field($rules['@namespace'], 'matcher'),
            'page' => self::field($rules['@page'], 'pageSelectorMatcher'),
            'selectors' => self::field($rules['styles'], 'selectorMatcher'),
            'selector' => Hooks::getMatcherFactory()->cssSelector(),
            'simple-selector' => Hooks::getMatcherFactory()->cssSimpleSelectorSeq(),
            'supports' => self::field($rules['@supports'], 'conditionMatcher'),
        ];
        $skips = static fn($matcher) => $matcher->getDefaultOptions()['skip-whitespace'];
        $add('part', array_filter($parts, $skips));
        $add('exact-part', array_filter($parts, static fn($matcher) => !$skips($matcher)));
        foreach ($all as [, , $matcher]) {
            $this->nameShared($matcher);
        }
        $lines = [];
        foreach ($all as [$kind, $name, $matcher]) {
            $lines[] = [$kind, $name, $this->of($matcher)];
        }
        ksort($this->types, SORT_NATURAL);
        foreach ($this->types as $name => $written) {
            if (!preg_match('/^<[^<>]*>$/', $written)) {
                $lines[] = ['type', $name, $written];
            }
        }
        foreach ($lines as $line) {
            echo implode("\t", $line) . "\n";
        }
    }
}

$maintClass = StyleGrammar::class;
require_once RUN_MAINTENANCE_IF_MAIN;
