<?php
// MediaWiki's own reading of texts, for scripts/wikitext-truth.sh. Run with maintenance/run.php in a
// throw-away wiki. Lines {"id","text"} come on stdin and one line a text goes to stdout; a text
// without an id has its number. MODE is
//   trees    {"id","text","tree"}: the preprocessor's tree of the text, in the form of the tests'
//            TreeJson (neighbouring texts joined). Links are still text.
//   transcluded  the same with "transcluded":true, of the text as other pages get it that call it
//   links    {"id","text","links","sortKeys"}: the text with each call as `x`, the links, files and
//            categories that the parser records for it, each [namespace, title, interwiki], and the
//            sort key of each category, "" for one without its own, the last one of a name
//   site     {"site"}: the wiki's namespaces, aliases, interwiki prefixes and URL protocols
//   version  the version of MediaWiki
// PART and OF let several processes share the texts: each takes every OF-th one from PART on.

use MediaWiki\MediaWikiServices;
use MediaWiki\Parser\ParserOptions;
use MediaWiki\Parser\ParserOutputLinkTypes;
use MediaWiki\Parser\Preprocessor;
use MediaWiki\Title\Title;

require_once '/var/www/html/maintenance/Maintenance.php';

class Truth extends Maintenance {
    // The extension tags of WikiSyntax.wikimedia, which SavedTreesSpec compares with this list.
    private const TAGS = [
        'abschnitt', 'article-guidance', 'categorytree', 'ce', 'charinsert', 'chem',
        'dynamicpagelist', 'gallery', 'graph', 'hiero', 'imagemap', 'indicator', 'inputbox',
        'langconvert', 'languages', 'mapframe', 'maplink', 'math', 'nowiki', 'page-collection',
        'pagelist', 'pagequality', 'pages', 'phonos', 'poem', 'pre', 'quiz', 'ref', 'references',
        'rss', 'score', 'section', 'source', 'syntaxhighlight', 'templatedata', 'templatestyles',
        'timeline',
    ];
    // Those of them whose content is wikitext.
    private const WIKITEXT_TAGS = ['abschnitt', 'indicator', 'poem', 'ref', 'references', 'section'];
    private const JSON = JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES
        | JSON_UNESCAPED_LINE_TERMINATORS | JSON_THROW_ON_ERROR;
    // Deeper than any tree of nodes can be.
    private const DEPTH = 1000000;

    private $parser;
    private $preprocessor;
    private $build;

    public function execute() {
        $mode = getenv('MODE');
        if ($mode === 'version') {
            $this->write(MW_VERSION);
        } elseif ($mode === 'site') {
            $this->write($this->json(['site' => $this->site()]));
        } elseif (in_array($mode, ['trees', 'transcluded', 'links'])) {
            $this->prepare();
            $this->read($mode);
        } else {
            throw new Exception("no such mode: $mode");
        }
    }

    private function write($line) {
        fwrite(STDOUT, "$line\n");
    }

    private function json($value) {
        return json_encode($value, self::JSON, self::DEPTH);
    }

    private function prepare() {
        $this->parser = MediaWikiServices::getInstance()->getParserFactory()->create();
        foreach (self::TAGS as $tag) {
            if (!in_array($tag, $this->parser->getTags())) {
                $this->parser->setHook($tag, fn() => '');
            }
        }
        foreach ($this->parser->getTags() as $tag) {
            if (!in_array($tag, self::TAGS)) {
                throw new Exception("a tag of the wiki that the list lacks: $tag");
            }
        }
        $this->parser->parse('x', $this->page(), ParserOptions::newFromAnon());
        $this->preprocessor = $this->parser->getPreprocessor();
        $this->build = new ReflectionMethod($this->preprocessor, 'buildDomTreeArrayFromText');
    }

    private function page() {
        return Title::makeTitle(NS_PROJECT, 'Zz sample');
    }

    private function read($mode) {
        $part = (int)getenv('PART');
        $of = (int)(getenv('OF') ?: 1);
        $tracking = $mode === 'links' ? $this->trackingCategories() : [];
        $in = fopen('php://stdin', 'r');
        for ($n = 0; ($line = fgets($in)) !== false;) {
            if (trim($line) === '') {
                continue;
            }
            if ($n++ % $of !== $part) {
                continue;
            }
            $case = json_decode($line, true, 16, JSON_THROW_ON_ERROR);
            $id = $case['id'] ?? (string)$n;
            if ($mode !== 'links') {
                $text = $case['text'];
                $isTranscluded = $mode === 'transcluded';
                $flag = $isTranscluded ? Preprocessor::DOM_FOR_INCLUSION : 0;
                $tree = $this->nodes($this->tree($text, $flag)[1]);
                $this->write($this->json(['id' => $id, 'text' => $text, 'tree' => $tree]
                    + ($isTranscluded ? ['transcluded' => true] : [])));
            } else {
                $text = $this->withoutCalls($this->tree($case['text']));
                $this->write($this->json(['id' => $id, 'text' => $text]
                    + $this->links($text, $tracking)));
            }
        }
    }

    private function tree($text, $flag = 0) {
        return $this->build->invoke($this->preprocessor, $text, $flag)[0];
    }

    // The nodes in TreeJson's form.
    private function nodes($nodes) {
        $out = [];
        foreach ($nodes as $node) {
            if (!is_string($node) && $node[0][0] === '@') {
                continue;
            }
            $value = is_string($node) ? $node : $this->node($node);
            if ($value === '') {
                continue;
            }
            if (is_string($value) && $out && is_string(end($out))) {
                $out[count($out) - 1] .= $value;
            } else {
                $out[] = $value;
            }
        }
        return $out;
    }

    private function node($node) {
        [$kind, $children] = $node;
        if ($kind === 'comment' || $kind === 'ignore') {
            return [$kind, $children[0]];
        }
        if ($kind === 'equals') {
            return '=';
        }
        if ($kind === 'ext') {
            $ext = $this->fields($children);
            $has = isset($ext['inner']);
            $whole = '<' . $ext['name'] . $ext['attr']
                . ($has ? '>' . $ext['inner'] . ($ext['close'] ?? '') : '/>');
            return ['ext', strtolower($ext['name']), $whole, $has ? $ext['inner'] : null];
        }
        if ($kind === 'h' || $kind === 'possible-h') {
            return ['h', $children[0][1][0], $this->nodes($children)];
        }
        if ($kind === 'template' || $kind === 'tplarg') {
            $name = null;
            $arguments = [];
            foreach ($children as [$child, $content]) {
                if ($child === 'title') {
                    $name = $this->nodes($content);
                }
                if ($child === 'part') {
                    // A name, an `=` and a value; without a name only the value, after its number.
                    $named = count($content) !== 2;
                    $arguments[] = [
                        $named ? $this->nodes($content[0][1]) : null,
                        $this->nodes(end($content)[1]),
                    ];
                }
            }
            return [$kind, $name, $arguments];
        }
        throw new Exception("an unknown node: $kind");
    }

    private function fields($children) {
        $fields = [];
        foreach ($children as [$name, $content]) {
            $fields[$name] = $content[0] ?? '';
        }
        return $fields;
    }

    // The text with each call as `x`. A tag whose content is wikitext gives its content, so that the
    // links in it are recorded; any other tag gives a space. All else stays, comments included.
    private function withoutCalls($node) {
        if (is_string($node)) {
            return $node;
        }
        [$kind, $children] = $node;
        if ($kind[0] === '@') {
            return '';
        }
        if ($kind === 'template' || $kind === 'tplarg') {
            return 'x';
        }
        if ($kind === 'ext') {
            $ext = $this->fields($children);
            if (isset($ext['inner']) && in_array(strtolower($ext['name']), self::WIKITEXT_TAGS)) {
                return "\n\n" . $this->withoutCalls($this->tree($ext['inner'])) . "\n\n";
            }
            return ' ';
        }
        return implode('', array_map([$this, 'withoutCalls'], $children));
    }

    // The categories that MediaWiki adds to a page by itself.
    private function trackingCategories() {
        $keys = [];
        $all = MediaWikiServices::getInstance()->getTrackingCategories()->getTrackingCategories();
        foreach ($all as $category) {
            foreach ($category['cats'] as $title) {
                $keys[$title->getDBkey()] = true;
            }
        }
        return $keys;
    }

    private function links($text, $tracking) {
        $output = $this->parser->parse($text, $this->page(), ParserOptions::newFromAnon());
        $found = [];
        $sortKeys = [];
        $types = [
            ParserOutputLinkTypes::LOCAL, ParserOutputLinkTypes::MEDIA,
            ParserOutputLinkTypes::CATEGORY, ParserOutputLinkTypes::SPECIAL,
            ParserOutputLinkTypes::INTERWIKI, ParserOutputLinkTypes::LANGUAGE,
        ];
        foreach ($types as $type) {
            foreach ($output->getLinkList($type) as $item) {
                $link = $item['link'];
                $key = $link->getDBkey();
                if ($type === ParserOutputLinkTypes::CATEGORY && isset($tracking[$key])) {
                    continue;
                }
                if ($type === ParserOutputLinkTypes::CATEGORY) {
                    $sortKeys[str_replace('_', ' ', $key)] = $item['sort'];
                }
                $found[] = [$link->getNamespace(), str_replace('_', ' ', $key), $link->getInterwiki()];
            }
        }
        return ['links' => $found, 'sortKeys' => (object)$sortKeys];
    }

    private function site() {
        $services = MediaWikiServices::getInstance();
        $language = $services->getContentLanguage();
        $info = $services->getNamespaceInfo();
        $canonical = $info->getCanonicalNamespaces();
        $namespaces = [];
        foreach ($language->getNamespaces() as $id => $name) {
            $namespaces[] = [
                $id,
                str_replace('_', ' ', $name),
                str_replace('_', ' ', $canonical[$id] ?? ''),
                $info->isCapitalized($id),
            ];
        }
        $aliases = [];
        foreach ([$language->getNamespaceAliases(), $GLOBALS['wgNamespaceAliases']] as $list) {
            foreach ($list as $alias => $id) {
                $aliases[] = [(string)$alias, $id];
            }
        }
        $prefixes = $services->getInterwikiLookup()->getAllPrefixes();
        return [
            'namespaces' => $namespaces,
            'aliases' => $aliases,
            'interwiki' => array_column($prefixes, 'iw_prefix'),
            'protocols' => $GLOBALS['wgUrlProtocols'],
        ];
    }
}

$maintClass = Truth::class;
require_once RUN_MAINTENANCE_IF_MAIN;
