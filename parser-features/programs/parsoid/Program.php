<?php
// The probes of runs.py with Parsoid in MediaWiki 1.47: see ../README.md. Its tree is the HTML that
// its specification tells, where a call stands in the attribute data-mw.

use MediaWiki\Content\WikitextContent;
use MediaWiki\MediaWikiServices;
use MediaWiki\Parser\ParserOptions;
use MediaWiki\Revision\MutableRevisionRecord;
use MediaWiki\Revision\SlotRecord;
use MediaWiki\Title\Title;
use Wikimedia\Parsoid\Core\SelectiveUpdateData;
use Wikimedia\Parsoid\Parsoid;
use Wikimedia\Parsoid\Utils\DOMCompat;
use Wikimedia\Parsoid\Utils\DOMUtils;

require_once __DIR__ . '/Protocol.php';

class Program extends Protocol {
    private const LISTS = ['ul', 'ol', 'dl'];
    private const ADDED = ['data-parsoid', 'data-mw', 'typeof', 'about'];

    protected function answer($case) {
        $services = MediaWikiServices::getInstance();
        $parsoid = new Parsoid($services->getParsoidSiteConfig(), $services->getParsoidDataAccess());
        $page = $this->page($case);
        $html = $parsoid->wikitext2html($page);
        $document = DOMUtils::parseHTML($html);
        $body = DOMCompat::getBody($document);
        switch ($case['row']) {
            case 'tree':
                return ['tree' => $this->tree($body, $document)];
            case 'tables':
                return ['tables' => $this->tables($body)];
            case 'lists':
                return ['lists' => $this->lists($body)];
            case 'weblinks':
                return ['weblinks' => $this->webLinks($body)];
            case 'tags':
                return ['tags' => $this->tags($body)];
            case 'emphasis':
                return ['emphasis' => $this->emphasis($body)];
        }
        [$element, $said, $at] = $this->call($body, $case['call']);
        $params = $said->parts[$at]->template->params;
        if ($case['row'] === 'read') {
            return ['value' => $params->{$case['name']}->wt ?? null];
        }
        foreach ($case['set'] ?? [] as $name => $value) {
            $params->$name = (object)['wt' => $value];
        }
        foreach ($case['remove'] ?? [] as $name) {
            unset($params->$name);
        }
        $element->setAttribute('data-mw', json_encode($said, JSON_UNESCAPED_UNICODE));
        return ['text' => $parsoid->html2wikitext($page, DOMCompat::getOuterHTML(
            $document->documentElement
        ), [], new SelectiveUpdateData($case['text'], $html))];
    }

    private function page($case) {
        $pages = [];
        foreach ($case['pages'] as $name => $text) {
            $title = Title::newFromTextThrow('Template:' . explode(':', $name, 2)[1]);
            $pages[$title->getPrefixedDBkey()] = $this->record($title, $text, count($pages) + 2);
        }
        $options = ParserOptions::newFromAnon();
        $options->setUseParsoid();
        $options->setCurrentRevisionRecordCallback(
            static fn($page) => $pages[Title::newFromLinkTarget($page)->getPrefixedDBkey()] ?? false
        );
        $title = Title::newFromTextThrow($case['title']);
        return MediaWikiServices::getInstance()->getParsoidPageConfigFactory()
            ->createFromParserOptions($options, $title, $this->record($title, $case['text'], 1));
    }

    private function record($title, $text, $id) {
        $record = new MutableRevisionRecord($title);
        $record->setContent(SlotRecord::MAIN, new WikitextContent($text));
        $record->setId($id);
        return $record;
    }

    // Calls.

    /** The element of a call by the template's name, what is said of it, and its place there. */
    private function call($body, $name) {
        foreach (DOMCompat::querySelectorAll($body, '[data-mw]') as $element) {
            $said = json_decode($element->getAttribute('data-mw'));
            foreach ($said->parts ?? [] as $at => $part) {
                if (($part->template->target->href ?? null) === "./Template:$name") {
                    return [$element, $said, $at];
                }
            }
        }
        throw new NotFound('the parser found no such call');
    }

    // The tree.

    /** The elements of a node, with those that a template made left out: they are not the page's. */
    private function tree($node, $document, $about = null) {
        $found = [];
        foreach ($node->childNodes as $child) {
            if ($child->nodeType === XML_COMMENT_NODE) {
                $found[] = self::element('comment', null, []);
            }
            if ($child->nodeType !== XML_ELEMENT_NODE) {
                continue;
            }
            $types = explode(' ', $child->getAttribute('typeof') ?? '');
            $said = json_decode($child->getAttribute('data-mw') ?? '');
            if (array_intersect(['mw:Transclusion', 'mw:Param'], $types)) {
                $about = $child->getAttribute('about');
                foreach ($said->parts as $part) {
                    if (isset($part->template)) {
                        $found[] = self::element('template', trim($part->template->target->wt), []);
                    } elseif (isset($part->templatearg)) {
                        $found[] =
                            self::element('parameter', trim($part->templatearg->target->wt), []);
                    }
                }
                continue;
            }
            if ($about !== null && $child->getAttribute('about') === $about) {
                continue;
            }
            $extension = current(preg_grep('/^mw:Extension\//', $types));
            if ($extension === 'mw:Extension/references' && ($said->autoGenerated ?? false)) {
                continue;
            }
            if ($extension) {
                // What a note holds stands in the list of notes, and its mark tells where.
                $body = isset($said->body->id)
                    ? DOMCompat::getElementById($document, $said->body->id) : null;
                $found[] = self::element('tag', substr($extension, strlen('mw:Extension/')),
                    $body ? $this->tree($body, $document) : []);
                continue;
            }
            $inside = $this->tree($child, $document);
            $name = strtolower($child->nodeName);
            if (in_array('mw:Nowiki', $types, true)) {
                $found[] = self::element('tag', 'nowiki', $inside);
            } elseif (preg_match('/^h([1-6])$/', $name, $level)) {
                $found[] = self::element('heading', $level[1], $inside);
            } elseif (str_contains($child->getAttribute('rel') ?? '', 'mw:WikiLink')) {
                $found[] = self::element('link', $child->getAttribute('title'), $inside);
            } elseif ($name === 'b') {
                $found[] = self::element('bold', null, $inside);
            } elseif ($name === 'table') {
                $found[] = self::element('table', null, $inside);
            } else {
                array_push($found, ...$inside);
            }
        }
        return $found;
    }

    // Tables and lists, as elements of HTML.

    /** The text of a node without elements of these names. */
    private function own($node, $left) {
        $text = '';
        foreach ($node->childNodes as $child) {
            if ($child->nodeType === XML_TEXT_NODE) {
                $text .= $child->nodeValue;
            } elseif ($child->nodeType === XML_ELEMENT_NODE
                && !in_array(strtolower($child->nodeName), $left, true)) {
                $text .= $this->own($child, $left);
            }
        }
        return $text;
    }

    private function tables($body) {
        $found = [];
        foreach (DOMCompat::querySelectorAll($body, 'table') as $table) {
            $rows = [];
            foreach (DOMCompat::querySelectorAll($table, 'tr') as $row) {
                if ($this->around($row, ['table']) === $table) {
                    $cells = [];
                    foreach ($row->childNodes as $cell) {
                        if (in_array(strtolower($cell->nodeName), ['td', 'th'], true)) {
                            $cells[] = $this->own($cell, ['table']);
                        }
                    }
                    $rows[] = $cells;
                }
            }
            $found[] = $rows;
        }
        return $found;
    }

    /** An address without a label has a class that tells so. */
    private function webLinks($body) {
        $found = [];
        foreach (DOMCompat::querySelectorAll($body, 'a[rel~="mw:ExtLink"]') as $link) {
            $classes = explode(' ', $link->getAttribute('class') ?? '');
            $found[] = [$link->getAttribute('href'),
                in_array('text', $classes, true) ? $this->own($link, []) : null];
        }
        return $found;
    }

    /** An element says of itself that the page has it as a tag; what the parser adds is left out. */
    private function tags($body) {
        $found = [];
        foreach (DOMCompat::querySelectorAll($body, '[data-parsoid]') as $element) {
            $said = json_decode($element->getAttribute('data-parsoid'));
            if (($said->stx ?? null) !== 'html') {
                continue;
            }
            $attributes = [];
            foreach ($element->attributes as $one) {
                if (!in_array($one->name, self::ADDED, true)) {
                    $attributes[$one->name] = $one->value;
                }
            }
            $found[] = [strtolower($element->nodeName), (object)$attributes];
        }
        return $found;
    }

    private function emphasis($body) {
        $found = [];
        foreach (DOMCompat::querySelectorAll($body, '*') as $element) {
            $kind = ['b' => 'bold', 'i' => 'italic'][strtolower($element->nodeName)] ?? null;
            if ($kind !== null) {
                $found[] = [$kind, $this->own($element, [])];
            }
        }
        return $found;
    }

    /** The innermost element of these names around a node. */
    private function around($node, $names) {
        for ($at = $node->parentNode; $at !== null; $at = $at->parentNode) {
            if (in_array(strtolower($at->nodeName), $names, true)) {
                return $at;
            }
        }
        return null;
    }

    private function lists($body) {
        $found = [];
        // Asked for the three names at once, it gives them name by name.
        foreach (DOMCompat::querySelectorAll($body, '*') as $item) {
            if (!in_array(strtolower($item->nodeName), ['li', 'dt', 'dd'], true)) {
                continue;
            }
            $list = $this->around($item, self::LISTS);
            if ($list === null || str_contains($list->getAttribute('class') ?? '', 'mw-references')) {
                continue;
            }
            $level = 0;
            for ($at = $list; $at !== null; $at = $this->around($at, self::LISTS)) {
                $level++;
            }
            $name = strtolower($item->nodeName);
            $found[] = [
                $name === 'li' ? strtolower($list->nodeName) : $name, $level,
                $this->own($item, self::LISTS),
            ];
        }
        return $found;
    }
}

$maintClass = Program::class;
