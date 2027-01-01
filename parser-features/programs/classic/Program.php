<?php
// The probes of runs.py with the classic parser of MediaWiki 1.47: see ../README.md. Its first
// step, the preprocessor, has a tree of calls; of links to pages it has a list beside the page, and
// it calls a hook for each link to the web.

use MediaWiki\Content\WikitextContent;
use MediaWiki\MediaWikiServices;
use MediaWiki\Parser\Parser;
use MediaWiki\Parser\ParserOptions;
use MediaWiki\Parser\ParserOutputLinkTypes;
use MediaWiki\Parser\PPFrame;
use MediaWiki\Revision\MutableRevisionRecord;
use MediaWiki\Revision\SlotRecord;
use MediaWiki\Title\Title;

require_once __DIR__ . '/Protocol.php';

class Program extends Protocol {
    /** The nodes that have others in them. */
    private const AROUND = ['root', 'h', 'template', 'tplarg', 'title', 'part', 'name', 'value'];
    private const AS_WRITTEN = PPFrame::NO_ARGS | PPFrame::NO_TEMPLATES | PPFrame::STRIP_COMMENTS;

    private $parser;
    private $frame;
    /** Whether the call is still to be changed. */
    private $left;

    protected function answer($case) {
        if (in_array($case['row'], ['tables', 'lists', 'tags', 'emphasis'], true)) {
            return ['cannot' => $case['row']];
        }
        $this->parser = MediaWikiServices::getInstance()->getParserFactory()->create();
        $title = Title::newFromTextThrow($case['title']);
        $options = ParserOptions::newFromAnon();
        if ($case['row'] === 'tree' && in_array('link', $case['kinds'], true)) {
            return ['tree' => $this->links($case['text'], $title, $options)];
        }
        if ($case['row'] === 'weblinks') {
            return ['weblinks' => $this->webLinks($case, $title, $options)];
        }
        $this->parser->startExternalParse($title, $options, Parser::OT_PLAIN);
        $this->frame = $this->parser->getPreprocessor()->newFrame();
        $root = $this->parser->preprocessToDom($case['text']);
        if ($case['row'] === 'tree') {
            return ['tree' => $this->tree($root)];
        }
        $call = $this->call($root, $case['call']);
        if ($call === null) {
            throw new NotFound('the parser found no such call');
        }
        if ($case['row'] === 'read') {
            return ['value' => $this->value($call, $case['name'])];
        }
        $this->left = true;
        return ['text' => $this->written($root, $case)];
    }

    private static function children($node) {
        $found = [];
        for ($child = $node->getFirstChild(); $child; $child = $child->getNextSibling()) {
            $found[] = $child;
        }
        return $found;
    }

    private static function items($nodes) {
        return array_map(static fn($at) => $nodes->item($at),
            $nodes->getLength() ? range(0, $nodes->getLength() - 1) : []);
    }

    private function original($node) {
        return $this->frame->expand($node, PPFrame::RECOVER_ORIG);
    }

    // The tree.

    private function links($text, $title, $options) {
        $links = $this->parser->parse($text, $title, $options)
            ->getLinkList(ParserOutputLinkTypes::LOCAL);
        return array_map(static fn($one) => self::element(
            'link', Title::newFromLinkTarget($one['link'])->getPrefixedText(), []), $links);
    }

    /** The links as the hook that stands at the writing of each is told them: a label is HTML. */
    private function webLinks($case, $title, $options) {
        $pages = [];
        foreach ($case['pages'] as $name => $text) {
            $own = Title::newFromTextThrow('Template:' . explode(':', $name, 2)[1]);
            $record = new MutableRevisionRecord($own);
            $record->setContent(SlotRecord::MAIN, new WikitextContent($text));
            $pages[$own->getPrefixedDBkey()] = $record;
        }
        $options->setCurrentRevisionRecordCallback(
            static fn($page) => $pages[Title::newFromLinkTarget($page)->getPrefixedDBkey()] ?? false
        );
        $found = [];
        $hook = MediaWikiServices::getInstance()->getHookContainer()->scopedRegister(
            'LinkerMakeExternalLink',
            static function ($url, $text, $link, $attributes, $type) use (&$found) {
                $found[] = [$url, $type === 'text' ? $text : null];
            }
        );
        $this->parser->parse($case['text'], $title, $options);
        return $found;
    }

    private function tree($node) {
        $found = [];
        foreach (self::children($node) as $child) {
            $name = $child->getName();
            $inside = in_array($name, self::AROUND, true) ? $this->tree($child) : [];
            if ($name === 'template' || $name === 'tplarg') {
                $found[] = self::element($name === 'template' ? 'template' : 'parameter',
                    $this->name($child), $inside);
            } elseif ($name === 'h') {
                $level = (string)$child->splitHeading()['level'];
                $found[] = self::element('heading', $level, $inside);
            } elseif ($name === 'comment') {
                $found[] = self::element('comment', null, []);
            } elseif ($name === 'ext') {
                $found[] = self::element('tag', $this->original($child->splitExt()['name']), []);
            } else {
                array_push($found, ...$inside);
            }
        }
        return $found;
    }

    private function name($call) {
        return trim($this->frame->expand(
            $call->getChildrenOfType('title')->item(0), self::AS_WRITTEN));
    }

    // Calls.

    private function calls($node, $name) {
        return $node->getName() === 'template'
            && Title::newFromText($this->name($node), NS_TEMPLATE)?->getText() === $name;
    }

    private function call($node, $name) {
        if ($this->calls($node, $name)) {
            return $node;
        }
        if (!in_array($node->getName(), self::AROUND, true)) {
            return null;
        }
        foreach (self::children($node) as $child) {
            $found = $this->call($child, $name);
            if ($found !== null) {
                return $found;
            }
        }
        return null;
    }

    /** The parts of a call, each with the name that a template knows it by. */
    private function parts($call) {
        return array_map(function ($part) {
            $bits = $part->splitArg();
            $name = (string)$bits['index'] !== '' ? (string)$bits['index']
                : trim($this->frame->expand($bits['name'], self::AS_WRITTEN));
            return [$name, $bits, $part];
        }, self::items($call->getChildrenOfType('part')));
    }

    /** Of two with one name a template gets the last. */
    private function value($call, $name) {
        $found = null;
        foreach ($this->parts($call) as [$own, $bits]) {
            if ($own === $name) {
                $found = $this->original($bits['value']);
            }
        }
        return $found;
    }

    // Its nodes cannot be changed, but a frame writes a call of the parts that it is given.

    /** A page as it was, but for the first call of a name. */
    private function written($node, $case) {
        $name = $node->getName();
        if (!$this->left || !in_array($name, self::AROUND, true)) {
            return $this->original($node);
        }
        if ($this->calls($node, $case['call'])) {
            $this->left = false;
            return $this->changed($node, $case);
        }
        $written = fn($one) => $this->written($one, $case);
        if ($name === 'template' || $name === 'tplarg') {
            [$start, $end] = $name === 'template' ? ['{{', '}}'] : ['{{{', '}}}'];
            return $this->bracketed($start, $end, array_map($written, [
                ...self::items($node->getChildrenOfType('title')),
                ...self::items($node->getChildrenOfType('part')),
            ]));
        }
        return implode('', array_map($written, self::children($node)));
    }

    private function bracketed($start, $end, $parts) {
        return $this->original($this->frame->virtualBracketedImplode($start, '|', $end, ...$parts));
    }

    private function changed($call, $case) {
        $set = $case['set'] ?? [];
        $parts = $this->parts($call);
        $last = array_flip(array_column($parts, 0));
        $inside = [$call->getChildrenOfType('title')->item(0)];
        foreach ($parts as $at => [$name, $bits, $part]) {
            if (in_array($name, $case['remove'] ?? [], true)) {
                continue;
            }
            if (!isset($set[$name]) || $last[$name] !== $at) {
                $inside[] = $part;
                continue;
            }
            // The blanks around a value are in the value, so the program writes them anew.
            $was = $this->original($bits['value']);
            preg_match('/^\s*/u', $was, $before);
            preg_match('/\s*$/u', trim($was) === '' ? '' : $was, $behind);
            $inside[] = ((string)$bits['index'] !== '' ? '' : $this->original($bits['name']) . '=')
                . $before[0] . $set[$name] . $behind[0];
            unset($set[$name]);
        }
        foreach ($set as $name => $value) {
            $inside[] = "$name=$value";
        }
        return $this->bracketed('{{', '}}', $inside);
    }
}

$maintClass = Program::class;
