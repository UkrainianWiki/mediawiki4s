<?php
// The probes of runs.py with ParseWiki: see ../README.md.

require __DIR__ . '/parsewiki.php';

use WikiConnect\ParseWiki\DataModel\Template;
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

/** The call is changed and written by the parser. It has no page to write, but it tells the text
 * that it read each call from, in whose place the new one goes. */
function change(array $case): array {
    $call = call_of($case);
    foreach ($case['set'] ?? [] as $name => $value) {
        $call->parameters->set($name, $value);
    }
    foreach ($case['remove'] ?? [] as $name) {
        $call->parameters->delete($name);
    }
    $old = $call->getOriginalText();
    return ['text' => substr_replace(
        $case['text'], $call->toString(), strpos($case['text'], $old), strlen($old))];
}

/** The parser has a list of each kind and does not tell what stands in what. */
function tree(array $case): array {
    $element = fn($kind, $name) => ['kind' => $kind, 'name' => $name, 'children' => []];
    return ['tree' => [
        ...array_map(fn($one) => $element('template', $one->getName()),
            (new ParserTemplates($case['text']))->getTemplates()),
        ...array_map(fn($one) => $element('link', $one->getTarget()),
            (new ParserInternalLinks($case['text']))->getTargets())]];
}

serve(function () {
}, fn($case) => match ($case['row']) {
    'read' => read($case),
    'change', 'stays' => change($case),
    'tree' => tree($case),
    default => ['cannot' => $case['row']],
}, 'program');
