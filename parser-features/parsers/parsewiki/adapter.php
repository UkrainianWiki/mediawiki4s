<?php
// Answers the cases about trees with ParseWiki, by the protocol of ../README.md.

require __DIR__ . '/parsewiki.php';

use WikiConnect\ParseWiki\ParserCategories;
use WikiConnect\ParseWiki\ParserCitations;
use WikiConnect\ParseWiki\ParserInternalLinks;
use WikiConnect\ParseWiki\ParserTemplates;

// What it has no class for. A file and a link to another language are links as any other.
const LACKS = ['parameter', 'heading', 'comment', 'includeonly', 'noinclude', 'onlyinclude', 'file',
    'language'];
const CATEGORY = 14;

/** The names that the wiki has for its categories: the parser takes one at a time. */
$names = [];

/** The places of elements, from their texts: the parser tells the text of each, and no place. Of
 * two that are the same the first one is told first. */
class Places {
    private array $from = [];

    public function __construct(private string $page) {
    }

    public function of(string $text): array {
        $at = strpos($this->page, $text, $this->from[$text] ?? 0);
        if ($at === false) {
            throw new NotFound('the text of an element is not in the page');
        }
        $this->from[$text] = $at + 1;
        $start = mb_strlen(substr($this->page, 0, $at));
        return [$start, $start + mb_strlen($text)];
    }
}

function categories(string $text): array {
    global $names;
    $found = array_map(fn($name) => (new ParserCategories($text, $name))->getCategories(), $names);
    return array_values(array_unique(array_merge(...array_map('array_values', $found))));
}

function tree(string $page): array {
    $places = new Places($page);
    $found = [];
    foreach ((new ParserTemplates($page))->getTemplates() as $one) {
        $args = [];
        foreach ($one->getParameters() as $name => $value) {
            // PHP makes a number of the name `1`, so it is not told whether that was written.
            $args[] = ['name' => (string)$name, 'value' => $value, 'place' => is_int($name)];
        }
        $found[] = ['kind' => 'template', 'at' => $places->of($one->getOriginalText()),
            'name' => $one->getName(), 'args' => $args];
    }
    foreach ((new ParserCitations($page))->getCitations() as $one) {
        $text = $one->getOriginalText();
        $found[] = ['kind' => 'tag', 'at' => $places->of($text), 'name' => $one->getName(),
            'content' => str_ends_with($text, '/>') ? null : $one->getContent()];
    }
    foreach ((new ParserInternalLinks($page))->getTargets() as $one) {
        if (!categories($one->toString())) {
            $found[] = ['kind' => 'link', 'target' => $one->getTarget()];
        }
    }
    foreach (categories($page) as $name) {
        $found[] = ['kind' => 'category', 'target' => "Category:$name"];
    }
    return $found;
}

serve(function ($first) use (&$names) {
    $query = $first['site']['query'];
    $own = $query['namespaces'][CATEGORY];
    $names = [$own['name'], $own['canonical']];
    foreach ($query['namespacealiases'] as $one) {
        if ($one['id'] === CATEGORY) {
            $names[] = $one['alias'];
        }
    }
    $names = array_values(array_unique($names));
}, fn($case) => $case['want'] === 'tree'
    ? ['tree' => tree($case['text']), 'back' => null, 'lacks' => LACKS]
    : ['failed' => "no {$case['want']}"], 'adapter');
