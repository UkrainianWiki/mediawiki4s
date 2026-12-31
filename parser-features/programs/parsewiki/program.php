<?php
// The probes of runs.py with ParseWiki: see ../README.md. It changes and writes a call, and has no
// page to write it in.

require __DIR__ . '/parsewiki.php';

use WikiConnect\ParseWiki\DataModel\Template;
use WikiConnect\ParseWiki\ParserCitations;
use WikiConnect\ParseWiki\ParserInternalLinks;
use WikiConnect\ParseWiki\ParserTemplates;

function call_of(array $case): Template {
    foreach ((new ParserTemplates($case['text']))->getTemplates() as $one) {
        if ($one->getStripName() === $case['call']) {
            return $one;
        }
    }
    throw new NotFound('the parser found no such call');
}

function read(array $case): array {
    $values = call_of($case)->parameters;
    return ['value' => $values->has($case['name']) ? $values->get($case['name']) : null];
}

/** The parser has a list of each kind and does not tell what stands in what. */
function tree(array $case): array {
    $element = fn($kind, $name) => ['kind' => $kind, 'name' => $name, 'children' => []];
    return ['tree' => [
        ...array_map(fn($one) => $element('template', $one->getName()),
            (new ParserTemplates($case['text']))->getTemplates()),
        ...array_map(fn($one) => $element('link', $one->getTarget()),
            (new ParserInternalLinks($case['text']))->getTargets()),
        ...array_map(fn($one) => $element('tag', $one->getName()),
            (new ParserCitations($case['text']))->getCitations())]];
}

serve(function () {
}, fn($case) => match ($case['row']) {
    'read' => read($case),
    'tree' => tree($case),
    default => ['cannot' => $case['row']],
}, 'program');
