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
//   elements  {"id",…,"text","tree","transcluded","links"}: the trees that `trees` and `transcluded` give,
//            where a tag whose content is wikitext has the tree of its content too, and
//            of the links that `links` finds the titles, {"local","media","category","special",
//            "interwiki","language"}, each [namespace, title, interwiki], in the order of their titles
//   site     {"site"}: the wiki's namespaces, aliases, interwiki prefixes and URL protocols
//   expand   {"id","title","text","pages","expanded","defaultSort","displayTitle"}: each line in has a
//            page and the texts of the wiki's other pages by their titles, and gets the page with
//            its templates expanded, as `expandtemplates` gives it, and the sort key and the title
//            to show that it sets, null for none
//   expand-site  {"query","messages","time","zone"}: what the wiki tells of itself, as
//            `meta=siteinfo` does, the texts of MESSAGES, and the time at which `expand` runs
//   tidy     {"id","html","tidied"}: HTML with its badly nested tags repaired (Tidy)
//   filter   {"id","text","filtered"}: text with the tags and attributes that a page may not have
//            taken out or escaped (Sanitizer)
//   passes   {"id","pass","text","given"}: what one step of the parser makes of a text, by its name
//            in PASSES
//   html     {"id","title","text","pages","html","headings","indicators"}: a page as it is viewed, without its
//            contents box, the links that edit a section and the element around it; of each heading
//            [level, line, anchor], the line as the contents box has it; the indicators as [name, HTML];
//            "files" of a line has the wiki's files by their names, any other is missing: {"width","height","mime",
//            "repository":"local"|"shared"}, "languages" those of a drawing, "size" its
//            bytes, "length" the seconds that it plays, "name" that of the file to which a redirect
//            of this name leads; "shown" of the answer has the files that
//            the page uses
//            With "messages" in a line (`expand`, `html`) the wiki has these texts of its interface,
//            {"key": "text"}; one that is null it lacks, as our source is to tell. "models" has the
//            content models of pages that have another than their titles tell, {"title": "json"}.
//            "protections" has those of pages, there or not, {"title": [{"action","level","expiry"}]},
//            without "expiry" for one that has no end; "revisions" when the pages were saved and by
//            whom, {"title": {"time","user"}}, null for a user that is hidden; and "numbers" what the
//            wiki counts, {"pages","articles","edits","files","users","activeUsers","inGroups"}.
//            "categories" has what the wiki counts in categories, with a page of their own or without,
//            {"name": {"all","subcategories","files"}}, any other is empty; a category is of one case
//            alone, as MediaWiki keeps what it has read of it as long as the process runs.
//            "saved":true makes the page the revision that "pages" has by its title.
//            "disambiguations" names the pages, there or not, that have the switch of Disambiguator, in
//            a wiki that has the extension ("silent" of every line)
//            "works" of the answer, on a wiki with ProofreadPage, has what its API tells of each index page
//            of the case, {"Index:…": {"isFile", "scans": [[title, number, language], …]}};
//            "scanJoins" of a case, {"separator", "joiner"}, is what the wiki puts between two scans and
//            what joins a word that is cut there
//   wikidata  the same with "usage": what the page took from the items that Items.php saved, each
//            {item}#{aspect}
//            With coordinates (`expand`, `html`, `wikidata`) also "coordinates": the first 10 of
//            the page, the primary ones before the others, and "allCoordinates", how many it has
//            With maps (`html`, `wikidata`) also "maps": the modules, the styles and the data that a
//            browser is given for them
//            With "extracts" in a line (`html`) also "extract", "plain" and "intro": the page's text by
//            TextExtracts, with headings as in wikitext and with plain ones, and that before the first
//   extracts  {"id","html","extract","plain","intro"}: the same of HTML that `html` gave
//   api      {"id","query","answer","error"}: what the wiki's API answers to a query string, as an
//            anonymous reader of a GET gets it, and the code in its header `MediaWiki-API-Error`,
//            null without one. The report of limits is left out of the HTML: it has times. A line
//            {"saved":[{"title","text"}]} is given back as `save` wrote it
//   save     {"saved":[{"title","text","pageid","revid"}]}: saves the pages in turn, a title twice
//            for two versions
//   css      {"id","css","filtered","errors"}: a style sheet as TemplateStyles lets it through, null
//            for one that it refuses whole, and what it finds wrong, each the key of its message
//            and the message's values; "wikimedia":true in a line has Wikimedia's own addresses
//   formulas  {"id","tex","attributes","tag","html","categories"}: a formula as the extension Math
//            writes it, asked of its code alone, and the names of the categories that it puts the page
//            into; "attributes" of a line has those of its tag, whose name is "math" unless "tag" tells
//            another; "thrown" of the answer has the error that ends the page. The wiki's mode is
//            Wikimedia's, `mathjax`; "mathMode":"native" in a line (`html` too) takes a plain wiki's
//   official  {"id","expanded","html"}: a case of parser-features/official.py on the wiki SITE,
//            whose pages are saved too; "html", the page's HTML, only for a case that has it
//   official-pages  saves the pages of that wiki, from the number 1 on, and says nothing
//   official-site  the line of expand-site for that wiki, with its name as "site"
//   languages  {"id","code","given"}: what each of the "calls" of {"id","calls","pages"} gives in the
//            language of each code that MediaWiki knows, on a text of the interface in it; `$code` in a
//            call is that code; "codes" in a line names the only ones to ask. "numerals":false in a line writes no digits but 0 to 9
//            ($wgTranslateNumerals)
//   version  the version of MediaWiki
// PART and OF let several processes share the texts: each takes every OF-th one from PART on.

use GeoData\CoordinatesOutput;
use MediaWiki\Extension\TextExtracts\ApiQueryExtracts;
use MediaWiki\Extension\TextExtracts\ExtractFormatter;
use MediaWiki\Api\ApiMain;
use MediaWiki\CommentStore\CommentStoreComment;
use MediaWiki\Content\ContentHandler;
use MediaWiki\Context\RequestContext;
use MediaWiki\Deferred\DeferredUpdates;
use MediaWiki\Extension\JsonConfig\JCContentHandler;
use MediaWiki\Extension\JsonConfig\JCSingleton;
use MediaWiki\Extension\Math\HookHandlers\ParserHooksHandler;
use MediaWiki\Extension\TemplateStyles\Hooks as TemplateStylesHooks;
use MediaWiki\Extension\TemplateStyles\TemplateStylesContent;
use MediaWiki\FileRepo\File\LocalFile;
use MediaWiki\FileRepo\LocalRepo;
use MediaWiki\FileRepo\RepoGroup;
use MediaWiki\Language\Language;
use MediaWiki\Languages\LanguageNameUtils;
use MediaWiki\MediaWikiServices;
use MediaWiki\Page\CacheKeyHelper;
use MediaWiki\Page\LinkCache;
use MediaWiki\Parser\BlockLevelPass;
use MediaWiki\Parser\Parser;
use MediaWiki\Parser\ParserOptions;
use MediaWiki\Parser\ParserOutputLinkTypes;
use MediaWiki\Parser\Preprocessor;
use MediaWiki\Parser\Sanitizer;
use MediaWiki\Request\FauxRequest;
use MediaWiki\Registration\ExtensionRegistry;
use MediaWiki\Revision\MutableRevisionRecord;
use MediaWiki\Revision\RevisionRecord;
use MediaWiki\Revision\RevisionStore;
use MediaWiki\Revision\SlotRecord;
use MediaWiki\SiteStats\SiteStats;
use MediaWiki\Title\Title;
use MediaWiki\User\User;
use MediaWiki\User\UserIdentityValue;
use ProofreadPage\Context as ProofreadContext;
use ProofreadPage\Page\PageContent;
use ProofreadPage\Pagination\FilePagination;
use Wikimedia\HtmlArmor\HtmlArmor;
use Wikimedia\Message\MessageParam;
use Wikimedia\ObjectCache\HashBagOStuff;
use Wikimedia\ObjectCache\MapCacheLRU;
use Wikimedia\ObjectCache\WANObjectCache;
use Wikimedia\Services\ServiceContainer;

require_once '/var/www/html/maintenance/Maintenance.php';

// The tables of a case as the wiki finds them: not there when first asked for, which is what a module
// pays for, and then read.
class TablesOfCase extends MapCacheLRU {
    private $asked = [];

    public function get($key, $maxAge = INF, $default = null) {
        if (!isset($this->asked[$key])) {
            $this->asked[$key] = true;
            return null;
        }
        return parent::get($key, $maxAge, $default);
    }
}

// A sound or a video with its length, or a book with its pages, which the wiki has no extension to read.
class ToldFile extends LocalFile {
    public $length = 0;
    public $pages = null;

    public function getLength() {
        return $this->length;
    }

    public function isMultipage() {
        return $this->pages !== null;
    }

    public function pageCount() {
        return $this->pages ?? false;
    }

    // Each page of a book is as large as the first here: no extension tells their sizes.
    public function getWidth($page = 1) {
        return $this->isMultipage() ? $this->width : parent::getWidth($page);
    }

    public function getHeight($page = 1) {
        return $this->isMultipage() ? $this->height : parent::getHeight($page);
    }
}

// The store of revisions, which has those of the case for who does not ask the parser.
class RevisionsOfCase extends RevisionStore {
    public $ofCase = [];

    public static function of(RevisionStore $store) {
        $made = (new ReflectionClass(self::class))->newInstanceWithoutConstructor();
        (function () use ($made) {
            $fields = get_object_vars($this);
            (function () use ($fields) {
                foreach ($fields as $name => $value) {
                    $this->$name = $value;
                }
            })->bindTo($made, RevisionStore::class)();
        })->bindTo($store, RevisionStore::class)();
        return $made;
    }

    public function getRevisionByTitle($page, $revId = 0, $flags = 0) {
        return $this->ofCase[Title::newFromLinkTarget($page)->getPrefixedDBkey()] ?? null;
    }

    // A text that the extension expands by itself has its templates from here.
    public function getKnownLatestRevision($page, $revId = 0) {
        return $this->ofCase[Title::newFromPageIdentity($page)->getPrefixedDBkey()] ?? false;
    }
}

class Truth extends Maintenance {
    // Texts of the interface that the case has, of its own or as pages of the namespace MediaWiki, by the
    // names of these pages.
    private $messages = [];

    // The categories of the cases so far.
    private $categories = [];

    // The extension tags of WikiSyntax.wikimedia, which SavedTreesSpec compares with this list.
    private const TAGS = [
        'abschnitt', 'article-guidance', 'categorytree', 'ce', 'charinsert', 'chem',
        'dynamicpagelist', 'gallery', 'graph', 'hiero', 'imagemap', 'indicator', 'inputbox',
        'langconvert', 'languages', 'mapframe', 'maplink', 'math', 'nowiki', 'page-collection',
        'pagelist', 'pagequality', 'pages', 'phonos', 'poem', 'pre', 'quiz', 'ref', 'references',
        'rss', 'score', 'section', 'source', 'syntaxhighlight', 'templatedata', 'templatestyles',
        'timeline',
    ];
    // The names that `section` has in some languages more, where a wiki in one has the extension.
    private const TAGS_OF_LANGUAGES = ['קטע', 'trecho'];
    // Those of TAGS whose content is wikitext.
    private const WIKITEXT_TAGS = ['abschnitt', 'indicator', 'poem', 'ref', 'references', 'section'];
    // How many tables JsonConfig keeps.
    private const TABLES = 10;
    // The messages that the functions of an expansion show, and those that cases ask `int:` for.
    private const OF_ITEMS = [
        'wikibase-error-invalid-entity-id', 'wikibase-error-exceeded-entity-access-limit',
        'wikibase-error-exceeded-referenced-entity-id-limit', 'wikibase-error-serialize-error',
        'wikibase-error-deserialize-error',
        'wikibase-property-render-error',
        'wikibase-property-notfound',
        'wikibase-snakview-snaktypeselector-somevalue',
        'wikibase-snakview-snaktypeselector-novalue',
        'wikibase-undeserializable-value',
        'wikibase-snakformatter-valuetype-mismatch',
        'wikibase-snakformatter-property-not-found',
        'wikibase-time-precision-CE',
        'wikibase-time-precision-Gannum',
        'wikibase-time-precision-Mannum',
        'wikibase-time-precision-annum',
        'wikibase-time-precision-millennium',
        'wikibase-time-precision-century',
        'wikibase-time-precision-10annum',
        'wikibase-time-precision-BCE',
        'wikibase-time-precision-BCE-Gannum',
        'wikibase-time-precision-BCE-Mannum',
        'wikibase-time-precision-BCE-annum',
        'wikibase-time-precision-BCE-millennium',
        'wikibase-time-precision-BCE-century',
        'wikibase-time-precision-BCE-10annum',
    ];

    private const MESSAGES = [
        'parser-template-loop-warning', 'parser-template-recursion-depth-warning',
        'duplicate-defaultsort', 'duplicate-displaytitle', 'pfunc_rel2abs_invalid_depth',
        'pfunc_expr_stack_exhausted', 'pfunc_expr_unexpected_number',
        'pfunc_expr_unrecognised_word', 'pfunc_expr_unexpected_operator',
        'pfunc_expr_missing_operand', 'pfunc_expr_unexpected_closing_bracket',
        'pfunc_expr_unrecognised_punctuation', 'pfunc_expr_unclosed_bracket',
        'pfunc_expr_division_by_zero', 'pfunc_expr_invalid_argument',
        'pfunc_expr_invalid_argument_ln', 'pfunc_expr_not_a_number',
        'invalid-indicator-name', 'blanknamespace', 'unstrip-depth-warning', 'unstrip-size-warning',
        'sunday', 'edit', 'parentheses',
        'redirectto', 'pagecategories', 'pagecategorieslink', 'hidden-categories', 'newsectionsummary',
        'autocomment-top', 'scribunto-doc-page-name',
        'formatnum-nan', 'pfunc_time_error', 'pfunc_time_too_long', 'pfunc_time_too_big',
        'pfunc_time_too_small', 'pfunc_timef_bad_format', 'january', 'february', 'march', 'april',
        'may_long', 'june', 'july', 'august', 'september', 'october', 'november', 'december',
        'january-gen', 'february-gen', 'march-gen', 'april-gen', 'may-gen', 'june-gen',
        'july-gen', 'august-gen', 'september-gen', 'october-gen', 'november-gen', 'december-gen',
        'jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec',
        'monday', 'tuesday', 'wednesday', 'thursday', 'friday', 'saturday', 'sun', 'mon', 'tue',
        'wed', 'thu', 'fri', 'sat',
        'scribunto-common-nofunction', 'scribunto-common-nosuchmodule',
        'scribunto-common-nosuchfunction', 'scribunto-common-notafunction',
        'scribunto-common-timeout', 'scribunto-common-no-details', 'scribunto-lua-error',
        'comma-separator', 'and', 'word-separator', 'ellipsis', 'json-error-depth',
        'json-error-state-mismatch', 'json-error-ctrl-char', 'json-error-syntax',
        'json-error-utf8', 'json-error-utf16', 'red-link-title', 'rfcurl', 'thumbnail_error',
        'thumbnail_invalid_params', 'pubmedurl', 'toc', 'editsection', 'editsectionhint',
        'jsonconfig-license-name-CC0-1.0', 'jsonconfig-license-url-CC0-1.0',
        'scribunto-lua-error-location', 'scribunto-lua-notarrayreturn', 'scribunto-line',
        'scribunto-module-line', 'scribunto-doc-page-name',
        'cite_error', 'cite_error_ref_invalid_dir', 'cite_error_ref_conflicting_dir',
        'cite_error_ref_numeric_key', 'cite_error_ref_no_key', 'cite_error_ref_too_many_keys',
        'cite_error_ref_parameter_suggestion', 'cite_error_ref_follow_conflicts',
        'cite_error_ref_no_input', 'cite_error_references_duplicate_key',
        'cite_error_references_invalid_parameters', 'cite_error_references_no_text',
        'cite_error_included_ref', 'cite_error_included_references',
        'cite_error_group_refs_without_references', 'cite_error_references_group_mismatch',
        'cite_error_references_missing_key', 'cite_error_references_no_key',
        'cite_error_empty_references_define', 'cite_reference_backlink_symbol',
        'cite_reference_link', 'cite_references_link_one', 'cite_references_link_many',
        'cite_references_link_many_format', 'cite_references_link_many_format_backlink_labels',
        'cite_references_link_many_sep', 'cite_references_link_many_and',
        'cite_link_label_group-lower-alpha', 'cite_link_label_group-upper-alpha',
        'cite_link_label_group-decimal', 'cite_link_label_group-lower-roman',
        'cite_link_label_group-upper-roman', 'cite_link_label_group-lower-greek',
        'templatestyles-missing-src', 'templatestyles-invalid-src',
        'templatestyles-invalid-wrapper', 'templatestyles-bad-src-missing',
        'templatestyles-bad-src', 'templatestyles-errorcomment', 'templatestyles-size-exceeded',
        'templatestyles-tag-injection', 'templatestyles-error-at-rule-block-not-allowed',
        'templatestyles-error-at-rule-block-required', 'templatestyles-error-bad-character-in-url',
        'templatestyles-error-bad-escape', 'templatestyles-error-bad-value-for-property',
        'templatestyles-error-expected-at-rule', 'templatestyles-error-expected-colon',
        'templatestyles-error-expected-declaration',
        'templatestyles-error-expected-declaration-list', 'templatestyles-error-expected-eof',
        'templatestyles-error-expected-ident', 'templatestyles-error-expected-page-margin-at-rule',
        'templatestyles-error-expected-qualified-rule', 'templatestyles-error-expected-stylesheet',
        'templatestyles-error-invalid-font-face-at-rule',
        'templatestyles-error-invalid-font-feature-value',
        'templatestyles-error-invalid-font-feature-value-declaration',
        'templatestyles-error-invalid-font-feature-values-font-list',
        'templatestyles-error-invalid-import-value', 'templatestyles-error-invalid-keyframe-name',
        'templatestyles-error-invalid-media-query', 'templatestyles-error-invalid-namespace-value',
        'templatestyles-error-invalid-page-margin-at-rule',
        'templatestyles-error-invalid-page-rule-content',
        'templatestyles-error-invalid-page-selector', 'templatestyles-error-invalid-selector-list',
        'templatestyles-error-invalid-supports-condition', 'templatestyles-error-misordered-rule',
        'templatestyles-error-missing-font-feature-values-font-list',
        'templatestyles-error-missing-import-source', 'templatestyles-error-missing-keyframe-name',
        'templatestyles-error-missing-namespace-value',
        'templatestyles-error-missing-selector-list',
        'templatestyles-error-missing-supports-condition',
        'templatestyles-error-missing-value-for-property', 'templatestyles-error-newline-in-string',
        'templatestyles-error-recursion-depth-exceeded', 'templatestyles-error-unclosed-comment',
        'templatestyles-error-unclosed-string', 'templatestyles-error-unclosed-url',
        'templatestyles-error-unexpected-eof', 'templatestyles-error-unexpected-eof-in-block',
        'templatestyles-error-unexpected-eof-in-function',
        'templatestyles-error-unexpected-eof-in-rule',
        'templatestyles-error-unexpected-token-in-declaration-list',
        'templatestyles-error-unrecognized-property', 'templatestyles-error-unrecognized-rule',
        'content-model-sanitized-css', 'content-model-wikitext', 'size-kilobytes',
    ];
    private const OF_MAPS = [
        'kartographer-error-context', 'kartographer-error-context-multi',
        'kartographer-error-json', 'kartographer-error-json-object', 'kartographer-error-json-type',
        'kartographer-error-missing-attr', 'kartographer-error-bad_attr',
        'kartographer-error-bad_data', 'kartographer-error-latlon', 'kartographer-error-title',
        'kartographer-static-mapframe-alt', 'kartographer-coord-lat-pos-lon-pos',
        'kartographer-coord-lat-pos-lon-neg', 'kartographer-coord-lat-neg-lon-pos',
        'kartographer-coord-lat-neg-lon-neg', 'json-error-invalid-property-name',
    ];
    private const OF_IMAGE_MAPS = [
        'imagemap_no_image', 'imagemap_invalid_image', 'imagemap_no_link', 'imagemap_invalid_title',
        'imagemap_missing_coord', 'imagemap_unrecognised_shape', 'imagemap_invalid_coord',
        'imagemap_invalid_desc', 'imagemap_desc_types', 'imagemap_poly_odd',
    ];
    private const OF_SCANS = [
        'proofreadpage_pagesnotallowed', 'proofreadpage_index_expected', 'proofreadpage_nosuch_index',
        'proofreadpage_nosuch_file', 'proofreadpage_number_expected', 'proofreadpage_invalid_interval',
        'proofreadpage_interval_too_large',
        'proofreadpage_index_attributes', 'proofreadpage_js_attributes', 'proofreadpage_default_header',
        'proofreadpage_default_footer',
    ];
    private const OF_FORMULAS = [
        'math_failure', 'math_syntax_error', 'math_unknown_function', 'math_other_error',
    ];

    // How many coordinates of a page are written out.
    private const COORDINATES = 10;
    private const OF_COORDINATES = [
        'geodata-bad-input', 'geodata-bad-latitude', 'geodata-bad-longitude',
        'geodata-multiple-primary', 'geodata-limit-exceeded',
    ];

    // The steps of the parser that `passes` runs, with `blocks` and `rules`.
    private const PASSES = [
        'tables' => 'handleTables', 'switches' => 'handleDoubleUnderscore',
        'quotes' => 'handleAllQuotes', 'headings' => 'handleHeadings',
    ];
    // $wgTemplateStylesAllowedUrls of Wikimedia's wikis, without the kinds that allow nothing.
    private const WIKIMEDIA_STYLE_URLS = [
        'audio' => ['<^(?:https:)?//(?:upload|thumb)\\.wikimedia\\.org/wikipedia/commons/(?:(?:thumb/)?[a-f0-9]/[a-f0-9][a-f0-9]/(?\'filename\'[^/?#]*))?>'],
        'image' => ['<^(?:https:)?//(?:upload|thumb)\\.wikimedia\\.org/wikipedia/commons/(?:(?:thumb/)?[a-f0-9]/[a-f0-9][a-f0-9]/(?\'filename\'[^/?#]*))?>'],
        'svg' => ['<^(?:https:)?//upload\\.wikimedia\\.org/wikipedia/commons/[a-f0-9]/[a-f0-9][a-f0-9]/(?\'filename\'[^/?#]*\\.svg)(?:[?#]|$)>'],
        'namespace' => ['<.>'],
    ];
    private const HEADING_IN_DIV = '#<div class="mw-heading mw-heading([1-6])">'
        . '(<h\1(?![^>]*\bmw-html-heading\b)[^>]*+>.*?</h\1>)</div>#s';
    private const TIME = '20260102030405';
    // The default of $wgMaxArticleSize, which the script raises for the other modes.
    private const INCLUDE_BYTES = 2048 * 1024;
    private const JSON = JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES
        | JSON_UNESCAPED_LINE_TERMINATORS | JSON_THROW_ON_ERROR;
    // Deeper than any tree of nodes can be.
    private const DEPTH = 1000000;

    private $parser;
    private $preprocessor;
    private $build;
    private $formulas;
    private $shared;
    // Whether the wiki counts what the last case said, and not what it has.
    private $hasNumbers = false;
    // The names that this wiki truly has, by their kinds.
    private $names;

    public function execute() {
        $mode = getenv('MODE');
        if ($mode === 'version') {
            $this->write(MW_VERSION);
        } elseif ($mode === 'css') {
            $this->read($mode);
        } elseif ($mode === 'site') {
            $this->write($this->json(['site' => $this->site()]));
        } elseif (in_array($mode, ['trees', 'transcluded', 'links', 'elements', 'expand', 'tidy', 'filter',
            'passes', 'html', 'extracts', 'formulas', 'wikidata', 'boxes', 'api', 'save',
            'names'])) {
            $this->prepare($mode);
            $this->read($mode);
        } elseif ($mode === 'official') {
            $this->prepare($mode);
            $this->read($mode);
        } elseif ($mode === 'official-pages') {
            $this->savePages();
        } elseif ($mode === 'official-site') {
            $this->write($this->json(['site' => getenv('SITE')]
                + $this->expandSite($this->officialSite()['messages'] ?? [])));
        } elseif ($mode === 'languages') {
            $this->prepare($mode);
            $this->inLanguages();
        } elseif ($mode === 'expand-site') {
            $leftOut = @file_get_contents('/tmp/left-out.json');
            $this->write($this->json($this->expandSite()
                + ($leftOut ? ['leftOut' => json_decode($leftOut)] : [])));
        } elseif ($mode === 'names-site') {
            $this->prepare($mode);
            $this->write($this->json($this->expandSite()
                + ['extensions' => $this->extensions(), 'judged' => $this->names]));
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

    private function prepare($mode) {
        $this->parser = MediaWikiServices::getInstance()->getParserFactory()->create();
        $this->names = $this->namesOfWiki();
        // The answer to a name must never come from a stand-in for its tag.
        $standIns = str_starts_with($mode, 'names') ? [] : self::TAGS;
        foreach ($standIns as $tag) {
            if (!in_array($tag, $this->parser->getTags())) {
                $this->parser->setHook($tag, fn() => '');
            }
        }
        foreach ($this->parser->getTags() as $tag) {
            if (!in_array($tag, self::TAGS) && !in_array($tag, self::TAGS_OF_LANGUAGES)) {
                throw new Exception("a tag of the wiki that the list lacks: $tag");
            }
        }
        $this->parser->parse('x', $this->page(), ParserOptions::newFromAnon());
        $this->preprocessor = $this->parser->getPreprocessor();
        $this->build = new ReflectionMethod($this->preprocessor, 'buildDomTreeArrayFromText');
    }

    private function namesOfWiki() {
        $words = MediaWikiServices::getInstance()->getMagicWordFactory();
        $calls = array_merge($this->parser->getFunctionHooks(), $words->getVariableIDs());
        $names = [
            'tag' => $this->parser->getTags(),
            'call' => array_values(array_unique(array_map('strval', $calls))),
            'switch' => $words->getDoubleUnderscoreArray()->getNames(),
        ];
        array_walk($names, static fn(&$list) => sort($list, SORT_STRING));
        return $names;
    }

    // The extensions of this wiki, with the commit of each that is not the image's own.
    private function extensions() {
        $commits = json_decode(getenv('COMMITS') ?: '{}', true, 2, JSON_THROW_ON_ERROR);
        $all = [];
        foreach (ExtensionRegistry::getInstance()->getAllThings() as $name => $one) {
            if ($one['type'] !== 'skin') {
                $all[$name] = array_filter(['name' => $name, 'version' => $one['version'] ?? null,
                    'commit' => $commits[$name] ?? null]);
            }
        }
        if ($missing = array_diff_key($commits, $all)) {
            throw new Exception('not in the wiki: ' . implode(', ', array_keys($missing)));
        }
        ksort($all, SORT_STRING | SORT_FLAG_CASE);
        return array_values($all);
    }

    private function page() {
        return Title::makeTitle(NS_PROJECT, 'Zz sample');
    }

    private function read($mode) {
        // The wiki's own messages are pages, which a case gives and the database lacks.
        MediaWikiServices::getInstance()->getHookContainer()->register(
            'MessagesPreLoad',
            function ($title, &$message) {
                $message = $this->messages[strtr($title, ' ', '_')] ?? $message;
            }
        );
        $part = (int)getenv('PART');
        $of = (int)(getenv('OF') ?: 1);
        $tracking = in_array($mode, ['links', 'elements']) ? $this->trackingCategories() : [];
        $in = fopen('php://stdin', 'r');
        for ($n = 0; ($line = fgets($in)) !== false;) {
            if (trim($line) === '') {
                continue;
            }
            if ($n++ % $of !== $part) {
                continue;
            }
            $case = json_decode($line, true, 16, JSON_THROW_ON_ERROR);
            if ($mode === 'css') {
                $this->write($this->json(array_replace($case, $this->styles($case))));
                continue;
            }
            if ($mode === 'save') {
                $this->write($this->json(['saved' => $this->saved($case['saved'])]));
                continue;
            }
            if ($mode === 'api') {
                $this->write($this->json(isset($case['saved'])
                    ? $case : array_replace($case, $this->answered($case['query']))));
                continue;
            }
            if ($mode === 'passes') {
                $given = $this->pass($case['pass'], $case['text']);
                $this->write($this->json(['id' => $case['id'], 'pass' => $case['pass'],
                    'text' => $case['text'], 'given' => $given]));
                continue;
            }
            if ($mode === 'names' && getenv('BY_BOTH')) {
                $given = $this->byBoth($case);
                $case['pages'] = (object)$case['pages'];
                $this->write($this->json(array_replace($case, $given)));
                continue;
            }
            if ($mode === 'names') {
                $given = $this->named($case);
                $case['pages'] = (object)$case['pages'];
                unset($case['given']);
                $this->write($this->json(array_replace($case, $given)));
                continue;
            }
            if ($mode === 'html' || $mode === 'wikidata') {
                $given = $this->html($case, $mode === 'wikidata');
                $case['pages'] = (object)$case['pages'];
                $this->write($this->json(array_replace($case, $given)));
                continue;
            }
            if ($mode === 'formulas') {
                $case['attributes'] = (object)($case['attributes'] ?? []);
                unset($case['thrown']);
                $this->write($this->json(array_replace($case, $this->formula($case))));
                continue;
            }
            if ($mode === 'extracts') {
                // Without what was put around the headings after the parser.
                $html = preg_replace(self::HEADING_IN_DIV, '$2', $case['html'])
                    ?? throw new Exception(preg_last_error_msg());
                $this->write($this->json(array_replace($case, $this->extracts($html))));
                continue;
            }
            if ($mode === 'boxes') {
                $given = $this->boxes($case);
                $case['pages'] = (object)$case['pages'];
                $this->write($this->json(array_replace($case, $given)));
                continue;
            }
            if ($mode === 'official') {
                $answer = ['id' => $case['id'], 'expanded' => $this->expanded($case)['expanded']];
                if (isset($case['html'])) {
                    $answer['html'] = $this->withoutReport($this->html($case)['html']);
                }
                $this->write($this->json($answer));
                continue;
            }
            if ($mode === 'expand') {
                $expanded = $this->expanded($case);
                $case['pages'] = (object)$case['pages'];
                $this->write($this->json(array_replace($case, $expanded)));
                continue;
            }
            $id = $case['id'] ?? (string)$n;
            if ($mode === 'tidy') {
                $tidied = MediaWikiServices::getInstance()->getTidy()->tidy($case['html']);
                $this->write($this->json(
                    ['id' => $id, 'html' => $case['html'], 'tidied' => $tidied]
                ));
                continue;
            }
            if ($mode === 'filter') {
                $filtered = Sanitizer::internalRemoveHtmlTags($case['text']);
                $this->write($this->json(
                    ['id' => $id, 'text' => $case['text'], 'filtered' => $filtered]
                ));
                continue;
            }
            if ($mode === 'elements') {
                $this->isDeep = true;
                $tree = $this->tree($case['text']);
                $this->write($this->json($case + [
                    'tree' => $this->nodes($tree[1]),
                    'transcluded' => $this->nodes(
                        $this->tree($case['text'], Preprocessor::DOM_FOR_INCLUSION)[1]
                    ),
                    'links' => $this->linksByType($this->withoutCalls($tree), $tracking),
                ]));
                continue;
            }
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

    private function inLanguages() {
        $part = (int)getenv('PART');
        $of = (int)(getenv('OF') ?: 1);
        $services = MediaWikiServices::getInstance();
        $codes = array_keys($services->getLanguageNameUtils()->getLanguageNames(
            LanguageNameUtils::AUTONYMS, LanguageNameUtils::DEFINED));
        $formatter = new ReflectionProperty(Language::class, 'numberFormatter');
        $in = fopen('php://stdin', 'r');
        for ($n = 0; ($line = fgets($in)) !== false;) {
            $case = json_decode($line, true, 16, JSON_THROW_ON_ERROR);
            $GLOBALS['wgTranslateNumerals'] = $case['numerals'] ?? true;
            foreach ($case['codes'] ?? $codes as $code) {
                if ($n++ % $of !== $part) {
                    continue;
                }
                // It is made once for each language.
                $formatter->setValue($services->getLanguageFactory()->getLanguage($code), null);
                [$title, $options] = $this->wikiOf(['title' => "MediaWiki:Sunday/$code"] + $case);
                $given = [];
                foreach ($case['calls'] as $call) {
                    $text = str_replace('$code', $code, $call);
                    $given[] = $this->parser->preprocess($text, $title, $options);
                }
                $this->write($this->json(['id' => $case['id'], 'code' => $code, 'given' => $given]));
            }
        }
    }

    // The addresses are chosen once in a process, so a line of the other kind has a new matcher.
    private function useStyleUrls($isWikimedia) {
        global $wgTemplateStylesAllowedUrls;
        static $standard = null;
        $standard ??= $wgTemplateStylesAllowedUrls;
        $urls = $isWikimedia ? self::WIKIMEDIA_STYLE_URLS : $standard;
        if ($urls !== $wgTemplateStylesAllowedUrls) {
            $wgTemplateStylesAllowedUrls = $urls;
            $hooks = new ReflectionClass(TemplateStylesHooks::class);
            $hooks->setStaticPropertyValue('matcherFactory', null);
            $hooks->setStaticPropertyValue('sanitizers', []);
        }
    }

    private function styles($case) {
        $this->useStyleUrls(!empty($case['wikimedia']));
        $handler = MediaWikiServices::getInstance()->getContentHandlerFactory()
            ->getContentHandler('sanitized-css');
        try {
            $status = $handler->sanitize(new TemplateStylesContent($case['css']));
        } catch (InvalidArgumentException | UnexpectedValueException $thrown) {
            // The page cannot be viewed then.
            return ['filtered' => null, 'errors' => [['thrown', $thrown->getMessage()]]];
        }
        $errors = array_map(static fn($found) => [$found->getKey(), ...array_map(
            static fn($value) => $value instanceof MessageParam ? $value->getValue() : $value,
            $found->getParams()
        )], $status->getMessages());
        return ['filtered' => $status->isOK() ? $status->getValue() : null, 'errors' => $errors];
    }

    private function tree($text, $flag = 0) {
        return $this->build->invoke($this->preprocessor, $text, $flag)[0];
    }

    // Whether a tag whose content is wikitext has the nodes of its content as its last field.
    private $isDeep = false;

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
            $name = strtolower($ext['name']);
            $node = ['ext', $name, $whole, $has ? $ext['inner'] : null];
            if ($this->isDeep) {
                $node[] = $has && in_array($name, self::WIKITEXT_TAGS)
                    ? $this->nodes($this->tree($ext['inner'])[1]) : null;
            }
            return $node;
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

    private const LINK_TYPES = [
        'local' => ParserOutputLinkTypes::LOCAL, 'media' => ParserOutputLinkTypes::MEDIA,
        'category' => ParserOutputLinkTypes::CATEGORY, 'special' => ParserOutputLinkTypes::SPECIAL,
        'interwiki' => ParserOutputLinkTypes::INTERWIKI,
        'language' => ParserOutputLinkTypes::LANGUAGE,
    ];

    private function links($text, $tracking) {
        $output = $this->parser->parse($text, $this->page(), ParserOptions::newFromAnon());
        $found = [];
        $sortKeys = [];
        foreach (self::LINK_TYPES as $type) {
            foreach ($this->linkList($output, $type, $tracking) as $item) {
                $link = $this->linkOf($item);
                if ($type === ParserOutputLinkTypes::CATEGORY) {
                    $sortKeys[$link[1]] = $item['sort'];
                }
                $found[] = $link;
            }
        }
        return ['links' => $found, 'sortKeys' => (object)$sortKeys];
    }

    private function linksByType($text, $tracking) {
        $output = $this->parser->parse($text, $this->page(), ParserOptions::newFromAnon());
        return array_map(function ($type) use ($output, $tracking) {
            $links = array_map([$this, 'linkOf'], $this->linkList($output, $type, $tracking));
            sort($links);
            return $links;
        }, self::LINK_TYPES);
    }

    // The links of a type, without the categories that MediaWiki adds by itself.
    private function linkList($output, $type, $tracking) {
        return array_values(array_filter($output->getLinkList($type), static fn($item) =>
            $type !== ParserOutputLinkTypes::CATEGORY || !isset($tracking[$item['link']->getDBkey()])));
    }

    private function linkOf($item) {
        $link = $item['link'];
        return [$link->getNamespace(), str_replace('_', ' ', $link->getDBkey()), $link->getInterwiki()];
    }

    // The wiki holds no page but those of the case: its text store is never asked.
    private function expanded($case) {
        [$title, $options] = $this->wikiOf($case);
        $own = ($case['saved'] ?? false)
            ? 1 + array_search($case['title'], array_keys($case['pages']), true) : null;
        $text = $this->parser->preprocess($case['text'], $title, $options, $own);
        $output = $this->parser->getOutput();
        return [
            'expanded' => $text,
            'defaultSort' => $output->getPageProperty('defaultsort'),
            'displayTitle' => $output->getPageProperty('displaytitle'),
        ] + ($this->hasItems() ? ['usage' => $this->usage($output)] : [])
            + $this->coordinates($output);
    }

    private function hasItems() {
        return ExtensionRegistry::getInstance()->isLoaded('WikibaseClient');
    }

    // What the page took from which item, "Q2#L.uk".
    private function usage($output) {
        $usage = array_keys($output->getExtensionData('wikibase-entity-usage') ?? []);
        sort($usage);
        return $usage;
    }

    private function html($case, $hasItems = false) {
        [$title, $options] = $this->wikiOf($case);
        foreach (['magicISBNLinks', 'magicPMIDLinks', 'magicRFCLinks'] as $kind) {
            $options->setOption($kind, $case['magicLinks'] ?? false);
        }
        if ($case['math'] ?? false) {
            $options->setOption('math', $case['mathMode'] ?? 'mathjax');
        }
        $GLOBALS['wgCiteResponsiveReferences'] = !($case['wikimedia'] ?? false);
        $this->useStyleUrls($case['wikimedia'] ?? false);
        // Each page has a wiki of its own, whose revisions have the same numbers.
        $styles = MediaWikiServices::getInstance()->get('TemplateStyles.ContentProvider');
        (new ReflectionProperty($styles, 'cache'))->getValue($styles)->clear();
        $output = $this->parser->parse(
            $case['text'], $title, $options, true, true, $case['revision'] ?? null
        );
        // The extension takes the page before a skin has added to it.
        $extracts = ($case['extracts'] ?? false)
            ? $this->extracts($output->getContentHolderText()) : [];
        $headings = [];
        foreach ($output->getTOCData()?->getSections() ?? [] as $one) {
            $headings[] = [$one->hLevel, $one->line, $one->anchor];
        }
        $viewed = $output->runOutputPipeline($options, [
            'injectTOC' => false, 'enableSectionEditLinks' => false, 'unwrap' => true,
        ]);
        $html = $viewed->getContentHolderText();
        $html = str_replace('<meta property="mw:PageProp/toc" />', '', $html);
        return ['html' => $html, 'headings' => $headings] + $this->recorded($output)
            + ($hasItems ? ['usage' => $this->usage($output)] : [])
            + ['indicators' => $this->indicators($viewed)]
            + ($this->hasMaps() ? ['maps' => $this->maps($viewed)] : [])
            + $this->coordinates($output) + $extracts
            + ($this->hasScans() ? $this->works($case) : []);
    }

    // A formula by the hooks of the extension Math, without a page around it.
    private function formula($case) {
        $services = MediaWikiServices::getInstance();
        $this->formulas ??= new ParserHooksHandler($services->get('Math.RendererFactory'),
            $services->getUserOptionsLookup(), $services->getHookContainer(),
            $services->getRevisionStore());
        $options = ParserOptions::newFromAnon();
        $options->setOption('math', $case['mathMode'] ?? 'mathjax');
        $this->parser->startExternalParse($this->page(), $options, Parser::OT_HTML);
        $hook = ($case['tag'] ?? 'math') === 'math' ? 'mathTagHook' : 'chemTagHook';
        $attributes = (array)$case['attributes'];
        try {
            $html = (new ReflectionMethod($this->formulas, $hook))
                ->invoke($this->formulas, $case['tex'], $attributes, $this->parser);
            $html = is_array($html) ? $html[0] : $html;
            $this->formulas->onParserAfterTidy($this->parser, $html);
        } catch (Throwable $thrown) {
            // What was not finished would come up again in the next formula.
            $this->formulas = null;
            return ['html' => null, 'categories' => [],
                'thrown' => get_class($thrown) . ': ' . $thrown->getMessage()];
        }
        return ['html' => $html, 'categories' => array_map(
            static fn($name) => str_replace('_', ' ', $name),
            $this->parser->getOutput()->getCategoryNames()
        )];
    }

    // The text of a page's HTML, by the extension's own code.
    private function extracts($html) {
        $formatter = new ExtractFormatter($html);
        $formatter->remove(
            MediaWikiServices::getInstance()->getMainConfig()->get('ExtractsRemoveClasses')
        );
        $marked = $formatter->getText();
        $api = new ReflectionClass(ApiQueryExtracts::class);
        $query = $api->newInstanceWithoutConstructor();
        $written = static function ($form) use ($api, $query, $marked) {
            $api->getProperty('params')->setValue($query, ['sectionformat' => $form]);
            return $api->getMethod('doSections')->invoke($query, $marked);
        };
        return ['extract' => $written('wiki'), 'plain' => $written('plain'),
            'intro' => $api->getMethod('getFirstSection')->invoke($query, $marked, true)];
    }

    // Pairs of names and HTML: a name may be a number, which PHP would take for a place in a list.
    private function indicators($output) {
        $pairs = [];
        foreach ($output->getIndicators() as $name => $html) {
            $pairs[] = [(string)$name, $html];
        }
        return $pairs;
    }

    private function hasFormulas() {
        return ExtensionRegistry::getInstance()->isLoaded('Math');
    }

    private function hasImageMaps() {
        return ExtensionRegistry::getInstance()->isLoaded('ImageMap');
    }

    private function hasCoordinates() {
        return ExtensionRegistry::getInstance()->isLoaded('GeoData');
    }

    // The first coordinates of the page, the primary ones before the others, without what is null.
    private function coordinates($output) {
        if (!$this->hasCoordinates()) {
            return [];
        }
        $all = CoordinatesOutput::getFromParserOutput($output)?->getAll() ?? [];
        return ['coordinates' => array_map(
            fn($one) => array_filter($one->getAsArray(), fn($value) => $value !== null),
            array_slice($all, 0, self::COORDINATES)
        ), 'allCoordinates' => count($all)];
    }

    private function hasMaps() {
        return ExtensionRegistry::getInstance()->isLoaded('Kartographer');
    }

    // What a browser is told of the maps of a page.
    private function maps($output) {
        $ofMaps = static fn($name) => str_starts_with($name, 'ext.kartographer');
        $data = $output->getJsConfigVars()['wgKartographerLiveData'] ?? null;
        return [
            'modules' => array_values(array_filter($output->getModules(), $ofMaps)),
            'modulestyles' => array_values(array_filter($output->getModuleStyles(), $ofMaps)),
            // A number without an end, 1e400, cannot be written.
            'wgKartographerLiveData' => json_encode($data) === false ? null : $data,
        ];
    }

    // What a name gives on the page of a case: "text" is the page expanded, "html" and "view" its
    // HTML, "view" with all that a skin adds, the title above it and the switches that the page has.
    // A name that this wiki lacks has no answer.
    private function named($case) {
        if (!in_array($case['name'], $this->names[$case['kind']], true)) {
            return ['judged' => false];
        }
        if ($case['as'] === 'text') {
            $given = $this->expanded($case);
            return ['judged' => true, 'given' => ['text' => $given['expanded'],
                'defaultSort' => $given['defaultSort'], 'displayTitle' => $given['displayTitle']]];
        }
        if ($case['as'] === 'html') {
            return ['judged' => true, 'given' => ['html' => $this->html($case)['html']]];
        }
        if ($case['as'] !== 'view') {
            throw new Exception("no such view of a page: {$case['as']}");
        }
        [$title, $options] = $this->wikiOf($case);
        $output = $this->parser->parse($case['text'], $title, $options);
        $switches = array_values(array_intersect(
            $this->names['switch'], array_keys($output->getPageProperties())
        ));
        $html = $output->runOutputPipeline($options, [
            'allowTOC' => true, 'injectTOC' => true, 'enableSectionEditLinks' => true,
            'wrapperDivClass' => '', 'skin' => RequestContext::getMain()->getSkin(),
        ])->getContentHolderText();
        // The parser gives no title to a page that turns the conversion of titles off.
        $parts = $output->getDisplayTitleParts();
        $shown = htmlspecialchars($title->getPrefixedText());
        if ($parts !== null) {
            [$namespace, $colon, $name] = array_map([HtmlArmor::class, 'getHtml'], $parts);
            $shown = $namespace === '' ? $name : $namespace . $colon . $name;
        }
        return ['judged' => true,
            'given' => ['html' => $html, 'title' => $shown, 'switches' => $switches]];
    }

    // The HTML of a case's page by each of MediaWiki's two parsers, without what a skin adds. A probe,
    // which is about no name, has the page expanded too when it asks for that.
    private function byBoth($case) {
        $isProbe = !isset($case['name']);
        if (!$isProbe && !in_array($case['name'], $this->names[$case['kind']], true)) {
            return ['judged' => false];
        }
        $classic = $this->html($case)['html'];
        [$title, $options] = $this->wikiOf($case);
        $options->setUseParsoid(true);
        $services = MediaWikiServices::getInstance();
        if ($isProbe) {
            // The script in which a reader who chose none sees the page. The classic parser takes it
            // by itself.
            $language = $services->getLanguageFactory()->getLanguage(
                $services->getLanguageConverterFactory()->getLanguageConverter(
                    $title->getPageLanguage()
                )->getPreferredVariant()
            );
            $options->setVariant($language);
        }
        $parsoid = $services->getParsoidParserFactory()->create();
        $output = $parsoid->parse($case['text'], $title, $options);
        $html = $output->runOutputPipeline($options, [
            'injectTOC' => false, 'enableSectionEditLinks' => false, 'unwrap' => true,
        ])->getContentHolderText();
        return ($isProbe ? [] : ['judged' => true])
            + ($isProbe && $case['as'] === 'text' ? ['expanded' => $this->expanded($case)['expanded']] : [])
            + ['classic' => $this->withoutReport($classic), 'parsoid' => $this->withoutReport($html)];
    }

    // The sections of a page, and its HTML with and without what a skin adds: "box" with the
    // contents box, "place" with its place only.
    private function boxes($case) {
        [$title, $options] = $this->wikiOf($case);
        $output = $this->parser->parse($case['text'], $title, $options);
        $sections = $output->getTOCData()?->toLegacy() ?? [];
        $views = [];
        foreach (['box', 'place', 'none'] as $contents) {
            foreach ([true, false] as $links) {
                $name = $contents . ($links ? '-links' : '');
                $views[$name] = $output->runOutputPipeline($options, [
                    'allowTOC' => $contents !== 'none', 'injectTOC' => $contents === 'box',
                    'enableSectionEditLinks' => $links, 'wrapperDivClass' => $case['wrapper'] ?? '',
                    'skin' => RequestContext::getMain()->getSkin(),
                ])->getContentHolderText();
            }
        }
        return ['sections' => $sections, 'views' => $views];
    }

    // The pages, languages, categories and addresses that a page leads to, and the files that it
    // shows ("shown"), with their names as they are shown.
    private function recorded($output) {
        $format = MediaWikiServices::getInstance()->getTitleFormatter();
        $links = [];
        foreach ($output->getLinkList(ParserOutputLinkTypes::LOCAL) as $item) {
            $links[] = $format->getPrefixedText($item['link']);
        }
        $languages = [];
        foreach ($output->getLinkList(ParserOutputLinkTypes::LANGUAGE) as $item) {
            $link = $item['link'];
            $languages[] = [$link->getInterwiki(), $link->getText(), $link->getFragment()];
        }
        $categories = [];
        foreach ($output->getLinkList(ParserOutputLinkTypes::CATEGORY) as $item) {
            $categories[] = [str_replace('_', ' ', $item['link']->getDBkey()), $item['sort']];
        }
        $files = [];
        foreach ($output->getLinkList(ParserOutputLinkTypes::MEDIA) as $item) {
            $files[] = str_replace('_', ' ', $item['link']->getDBkey());
        }
        $web = array_map('strval', array_keys($output->getExternalLinks()));
        return [
            'links' => $links, 'languages' => $languages, 'categories' => $categories, 'web' => $web,
            'shown' => $files,
        ];
    }

    private function pass($name, $text) {
        $this->parser->startExternalParse(
            $this->page(), ParserOptions::newFromAnon(), Parser::OT_HTML
        );
        if ($name === 'blocks') {
            return BlockLevelPass::doBlockLevels($text, true);
        }
        if ($name === 'rules') {
            return preg_replace('/(^|\n)-----*/', '\\1<hr />', $text);
        }
        return (new ReflectionMethod($this->parser, self::PASSES[$name]))
            ->invoke($this->parser, $text);
    }

    private function saved($pages) {
        $database = MediaWikiServices::getInstance()->getConnectionProvider()->getPrimaryDatabase();
        foreach ($pages as $n => $one) {
            $user = User::newSystemUser($one['user'] ?? 'Maintenance script', ['steal' => true]);
            $title = Title::newFromTextThrow($one['title']);
            $page = MediaWikiServices::getInstance()->getWikiPageFactory()->newFromTitle($title);
            $updater = $page->newPageUpdater($user);
            $updater->setContent(
                SlotRecord::MAIN, ContentHandler::makeContent($one['text'], $title)
            );
            $record = $updater->saveRevision(CommentStoreComment::newUnsavedComment(''));
            if (!$updater->wasSuccessful()) {
                throw new Exception("not saved: {$one['title']}");
            }
            DeferredUpdates::doUpdates();
            if (isset($one['time'])) {
                $database->newUpdateQueryBuilder()->update('revision')
                    ->set(['rev_timestamp' => $database->timestamp($one['time'])])
                    ->where(['rev_id' => $record->getId()])->caller(__METHOD__)->execute();
            }
            $pages[$n]['pageid'] = $record->getPageId();
            $pages[$n]['revid'] = $record->getId();
        }
        return $pages;
    }

    // The wiki SITE of the official tests.
    private function officialSite() {
        $sites = json_decode(file_get_contents('/tmp/official/site.json'), true);
        $site = $sites[getenv('SITE')];
        return $site + (isset($site['like']) ? $sites[$site['like']] : []);
    }

    // Saves the pages of the site as the first ones of its database.
    private function savePages() {
        $database = MediaWikiServices::getInstance()->getConnectionProvider()->getPrimaryDatabase();
        $database->newDeleteQueryBuilder()->deleteFrom('page')->where('*')->execute();
        $database->query("DELETE FROM sqlite_sequence WHERE name = 'page'");
        $pages = [];
        foreach ($this->officialSite()['pages'] as $title => $text) {
            $pages[] = ['title' => $title, 'text' => $text];
        }
        foreach ($this->saved($pages) as $n => $page) {
            if ($page['pageid'] !== $n + 1) {
                throw new Exception("{$page['title']} has the number {$page['pageid']}");
            }
        }
    }

    // Asks the API as over HTTP, with its form of errors.
    private function answered($query) {
        parse_str($query, $params);
        $request = new FauxRequest($params);
        $context = new RequestContext();
        $context->setRequest($request);
        $context->setUser(User::newFromName('192.0.2.1', false));
        $language = $context->getLanguage();
        RequestContext::getMain()->setLanguage($language);
        ob_start();
        (new ApiMain($context, false, false))->execute();
        $body = ob_get_clean();
        $answer = json_decode($body, false, 512, JSON_THROW_ON_ERROR);
        // The container's own name, and what MediaWiki tells after a page of the work it had.
        unset($answer->servedby);
        $texts = $answer->parse->text ?? null;
        if (is_string($texts)) {
            $answer->parse->text = $this->withoutReport($texts);
        } elseif ($texts !== null) {
            $texts->{'*'} = $this->withoutReport($texts->{'*'});
        }
        return [
            'answer' => $answer,
            'error' => $request->response()->getHeader('MediaWiki-API-Error'),
        ];
    }

    private function withoutReport($html) {
        $kinds = 'NewPP limit|Transclusion expansion|Render ID|Saved in parser cache';
        return preg_replace("/\\n?<!-- ?\\n?(?:$kinds).*?-->\\n?/s", '', $html);
    }

    // Makes the pages of the case those of the wiki, and gives its title and the options.
    private function wikiOf($case) {
        $this->haveMessages($case['messages'] ?? []);
        $links = MediaWikiServices::getInstance()->getLinkCache();
        $links->clear();
        Title::clearCaches();
        // It keeps which links lead to a file or a message that is there, also for the next case.
        $known = MediaWikiServices::getInstance()->getLinkAlwaysKnownLookup();
        (new ReflectionProperty($known, 'cache'))->getValue($known)->clear();
        $pages = [];
        $roles = MediaWikiServices::getInstance()->getSlotRoleRegistry();
        $tables = new ReflectionProperty(JCSingleton::class, 'mapCacheLru');
        $tables->setValue(null, [NS_DATA => new TablesOfCase(self::TABLES)]);
        foreach ($case['pages'] as $name => $text) {
            if (str_starts_with($name, 'Data:')) {
                // A table, for which JsonConfig would ask another wiki.
                $table = JCSingleton::parseTitle(substr($name, strlen('Data:')), NS_DATA);
                $handler = new JCContentHandler($table->getConfig()->model);
                $tables->getValue()[NS_DATA]->set(
                    $table->getDBkey(), $handler->unserializeContent($text, null, false)
                );
                continue;
            }
            $title = Title::newFromTextThrow($name);
            if ($title->getNamespace() === NS_MEDIAWIKI) {
                $this->messages[$title->getDBkey()] = $text;
            }
            $model = $case['models'][$name]
                ?? $roles->getRoleHandler(SlotRecord::MAIN)->getDefaultModel($title);
            $record = new MutableRevisionRecord($title);
            $content = ContentHandler::makeContent($text, $title, $model);
            $record->setContent(SlotRecord::MAIN, $content);
            $record->setId(count($pages) + 1);
            if (isset($case['revisions'][$name])) {
                $made = $case['revisions'][$name];
                $record->setTimestamp($made['time']);
                $record->setUser(new UserIdentityValue(1, $made['user'] ?? 'Hidden'));
                $record->setVisibility($made['user'] === null ? RevisionRecord::DELETED_USER : 0);
            }
            $pages[$title->getPrefixedDBkey()] = $record;
            // It has looked for the page when it was asked about the model.
            $title->resetArticleID(count($pages));
            $links->addGoodLinkObjFromRow($title, $this->row($content, count($pages)));
        }
        $this->saveForExtensions($pages, $case['disambiguations'] ?? []);
        $this->makeFiles($case['files'] ?? []);
        $this->haveScans($pages, $case['scanJoins'] ?? []);
        $this->protect($case['protections'] ?? []);
        $this->count($case['numbers'] ?? null);
        // An answer that is asked again has a list here, of the categories of its page.
        $sizes = $case['categories'] ?? [];
        $this->haveCategories(array_is_list($sizes) ? [] : $sizes);
        $options = ParserOptions::newFromAnon();
        $options->setRemoveComments(true);
        $options->setTimestamp(self::TIME);
        $options->setMaxIncludeSize(self::INCLUDE_BYTES);
        $options->setCurrentRevisionRecordCallback(
            fn($page) => $pages[Title::newFromLinkTarget($page)->getPrefixedDBkey()] ?? false
        );
        // Else a call that an earlier page made would not count here.
        (static function () {
            self::$mTimeCache = [];
        })->bindTo(null, \MediaWiki\Extension\ParserFunctions\ParserFunctions::class)();
        return [Title::newFromTextThrow($case['title']), $options];
    }

    // Disambiguator and ProofreadPage ask the database, which has none of a case's pages. The tables are of
    // this process alone, as others answer other cases at the same time, and hide the wiki's own.
    private function saveForExtensions($pages, $disambiguations) {
        if (!ExtensionRegistry::getInstance()->isLoaded('Disambiguator') && !$this->hasScans()) {
            return;
        }
        $db = MediaWikiServices::getInstance()->getConnectionProvider()->getPrimaryDatabase();
        foreach (['page', 'redirect', 'page_props'] as $table) {
            $db->query("DROP TABLE IF EXISTS temp.$table", __METHOD__);
            $db->query("CREATE TEMPORARY TABLE $table AS SELECT * FROM main.$table WHERE 0", __METHOD__);
        }
        $insert = static fn($table, $row) => $db->newInsertQueryBuilder()
            ->insertInto($table)->row($row)->caller(__METHOD__)->execute();
        // It keeps where a page leads, which another case may have under the same name.
        $redirects = MediaWikiServices::getInstance()->getRedirectStore();
        (function () {
            $this->procCache->clear();
        })->bindTo($redirects, \MediaWiki\Page\RedirectStore::class)();
        $ofName = array_map(static fn($name) => Title::newFromTextThrow($name)->getPrefixedDBkey(),
            $disambiguations);
        foreach ($pages as $name => $record) {
            $page = $record->getPageAsLinkTarget();
            $id = $record->getId();
            $content = $record->getContent(SlotRecord::MAIN);
            $insert('page', ['page_namespace' => $page->getNamespace(), 'page_title' => $page->getDBkey()]
                + (array)$this->row($content, $id));
            $target = $content->getRedirectTarget();
            if ($target) {
                $insert('redirect', ['rd_from' => $id, 'rd_namespace' => $target->getNamespace(),
                    'rd_title' => $target->getDBkey(), 'rd_interwiki' => $target->getInterwiki(),
                    'rd_fragment' => $target->getFragment()]);
            }
            if (in_array((string)$name, $ofName, true)) {
                $insert('page_props', ['pp_page' => $id, 'pp_propname' => 'disambiguation',
                    'pp_value' => '']);
            }
            // The extension tells no level of a page that only leads to another.
            if ($content instanceof PageContent && !$content->isRedirect()) {
                $insert('page_props', ['pp_page' => $id, 'pp_propname' => 'proofread_page_quality_level',
                    'pp_value' => $content->getLevel()->getLevel()]);
            }
        }
    }

    private function hasScans() {
        return ExtensionRegistry::getInstance()->isLoaded('ProofreadPage');
    }

    // ProofreadPage reads an index page from the store of revisions and keeps what it read.
    private function haveScans($pages, $joins) {
        if (!$this->hasScans()) {
            return;
        }
        $services = MediaWikiServices::getInstance();
        $store = $services->getRevisionStore();
        if (!$store instanceof RevisionsOfCase) {
            $store = RevisionsOfCase::of($store);
            (function () use ($store) {
                $this->services['RevisionStore'] = $this->services['RevisionLookup'] = $store;
            })->bindTo($services, ServiceContainer::class)();
            // The options of a parser that the extension makes keep the store that was there before.
            (function () {
                self::$defaults = null;
            })->bindTo(null, ParserOptions::class)();
        }
        $store->ofCase = $pages;
        // Some wikis have others.
        $GLOBALS['wgProofreadPagePageSeparator'] = $joins['separator'] ?? '&#32;';
        $GLOBALS['wgProofreadPagePageJoiner'] = $joins['joiner'] ?? '-';
        ProofreadContext::getDefaultContext(true);
    }

    // What ApiQueryPagesInIndex tells of the index pages of the case, with whether a work is one file.
    private function works($case) {
        $context = ProofreadContext::getDefaultContext(true);
        $language = MediaWikiServices::getInstance()->getContentLanguage();
        $works = [];
        foreach ($case['pages'] as $name => $_) {
            $index = Title::newFromTextThrow($name);
            if ($index->getNamespace() !== $context->getIndexNamespaceId()) {
                continue;
            }
            $all = $context->getPaginationFactory()->getPaginationForIndexTitle($index);
            $scans = [];
            foreach ($all as $scan) {
                $number = $all->getDisplayedPageNumber($all->getPageNumber($scan));
                $scans[] = [$scan->getFullText(), $number->getFormattedPageNumber($language),
                    $scan->getPageLanguage()->getCode()];
            }
            $works[$index->getPrefixedText()] =
                ['isFile' => $all instanceof FilePagination, 'scans' => $scans];
        }
        return ['works' => (object)$works];
    }

    // Makes the protections of the case those of the wiki, where the store of them looks first.
    private function protect($protections) {
        $store = MediaWikiServices::getInstance()->getRestrictionStore();
        $kept = [];
        $rows = new WANObjectCache(['cache' => new HashBagOStuff()]);
        foreach ($protections as $name => $all) {
            $title = Title::newFromTextThrow($name);
            $id = $title->getArticleID();
            if ($id) {
                $rows->set($rows->makeKey('page-restrictions', 'v1', $id, $id), array_map(
                    fn($one) => (object)['pr_type' => $one['action'], 'pr_level' => $one['level'],
                        'pr_expiry' => $one['expiry'] ?? 'infinity', 'pr_cascade' => 0], $all));
            } else {
                $kept[CacheKeyHelper::getKeyForPage($title)] = ['create_protection' => [
                    'user' => 1, 'expiry' => $all[0]['expiry'] ?? 'infinity',
                    'permission' => $all[0]['level'], 'reason' => '',
                ]];
            }
        }
        (new ReflectionProperty($store, 'cache'))->setValue($store, $kept);
        (new ReflectionProperty($store, 'wanCache'))->setValue($store, $rows);
    }

    // Makes the numbers of the case those of the wiki, whose own a case without them has. A group
    // without one is empty.
    private function count($numbers) {
        if ($numbers === null && !$this->hasNumbers) {
            return;
        }
        $this->hasNumbers = $numbers !== null;
        $row = $numbers === null ? null : (object)[
            'ss_total_pages' => $numbers['pages'], 'ss_good_articles' => $numbers['articles'],
            'ss_total_edits' => $numbers['edits'], 'ss_images' => $numbers['files'],
            'ss_users' => $numbers['users'], 'ss_active_users' => $numbers['activeUsers'],
        ];
        (new ReflectionProperty(SiteStats::class, 'row'))->setValue(null, $row);
        $cache = MediaWikiServices::getInstance()->getMainWANObjectCache();
        (new ReflectionProperty(WANObjectCache::class, 'cache'))
            ->setValue($cache, new HashBagOStuff());
        (new ReflectionProperty(WANObjectCache::class, 'processCaches'))->setValue($cache, []);
        foreach ($numbers['inGroups'] ?? [] as $group => $count) {
            $cache->set($cache->makeKey('SiteStats', 'groupcounts', $group), $count);
        }
    }

    // Makes the sizes of the case those of the wiki, in a table of this process alone, as
    // saveForExtensions does. Its index is for MediaWiki's own recount of a category with a page.
    private function haveCategories($categories) {
        if (!$categories && !$this->categories) {
            return;
        }
        $again = array_intersect_key($categories, $this->categories);
        if ($again) {
            throw new Exception('categories of an earlier case: ' . implode(', ', array_keys($again)));
        }
        $this->categories += $categories;
        $db = MediaWikiServices::getInstance()->getConnectionProvider()->getPrimaryDatabase();
        $db->query('DROP TABLE IF EXISTS temp.category', __METHOD__);
        $db->query('CREATE TEMPORARY TABLE category AS SELECT * FROM main.category WHERE 0', __METHOD__);
        $db->query('CREATE UNIQUE INDEX temp.sizes_of_case ON category (cat_title)', __METHOD__);
        $id = 0;
        foreach ($categories as $name => $size) {
            $db->newInsertQueryBuilder()->insertInto('category')->row([
                'cat_id' => ++$id, 'cat_title' => strtr($name, ' ', '_'), 'cat_pages' => $size['all'],
                'cat_subcats' => $size['subcategories'], 'cat_files' => $size['files'],
            ])->caller(__METHOD__)->execute();
        }
    }

    // Gives the wiki the messages of the case, and forgets those of the case before.
    private function haveMessages($messages) {
        $isOther = $messages || $this->messages;
        $this->messages = [];
        foreach ($messages as $key => $text) {
            $this->messages[mb_strtoupper(mb_substr($key, 0, 1)) . mb_substr($key, 1)] = $text;
        }
        if ($isOther) {
            MediaWikiServices::getInstance()->getMessageCache()->clear();
        }
    }

    // Makes the files of the case those of the wiki, which looks for a file in this store first.
    private function makeFiles($files) {
        $group = MediaWikiServices::getInstance()->getRepoGroup();
        $store = (new ReflectionProperty(RepoGroup::class, 'cache'))->getValue($group);
        $store->clear();
        foreach ($files as $name => $one) {
            $target = Title::makeTitle(NS_FILE, $one['name'] ?? $name);
            $row = $this->fileRow($target, $one);
            $file = isset($one['length']) || isset($one['pages'])
                ? ToldFile::newFromRow($row, $this->repository($one))
                : LocalFile::newFromRow($row, $this->repository($one));
            if ($file instanceof ToldFile) {
                $file->length = $one['length'] ?? 0;
                $file->pages = $one['pages'] ?? null;
            }
            $key = Title::makeTitle(NS_FILE, $name)->getDBkey();
            if ($key !== $target->getDBkey()) {
                $file->redirectedFrom($key);
            }
            $store->setField($key, '', $file);
        }
    }

    private function repository($file) {
        $local = MediaWikiServices::getInstance()->getRepoGroup()->getLocalRepo();
        if ($file['repository'] === 'local') {
            return $local;
        }
        return $this->shared ??= new LocalRepo([
            'name' => 'shared', 'backend' => $local->getBackend(), 'transformVia404' => true,
            'hashLevels' => 2, 'url' => 'https://upload.example.org/shared',
        ]);
    }

    // What the wiki would read of a file that is there.
    private function fileRow($title, $file) {
        [$major, $minor] = explode('/', $file['mime']);
        $languages = array_fill_keys($file['languages'] ?? [], 2);
        $isDrawing = $minor === 'svg+xml';
        $data = $isDrawing ? ['version' => 2, 'translations' => $languages] : [];
        return (object)['img_name' => $title->getDBkey(), 'img_size' => $file['size'] ?? 1000,
            'img_width' => $file['width'], 'img_height' => $file['height'], 'img_bits' => 8,
            'img_media_type' => $isDrawing ? 'DRAWING' : 'BITMAP',
            'img_major_mime' => $major, 'img_minor_mime' => $minor,
            'img_metadata' => json_encode(['data' => (object)$data]), 'img_sha1' => 'a',
            'img_timestamp' => self::TIME, 'img_actor' => 0, 'img_user' => 0,
            'img_user_text' => '192.0.2.1',
            'img_description_text' => '', 'img_description_data' => null,
            'img_description_cid' => 0];
    }

    // What the wiki would read of a page that is there.
    private function row($content, $id) {
        $row = array_fill_keys(LinkCache::getSelectFields(), null);
        return (object)(['page_id' => $id, 'page_len' => $content->getSize(),
            'page_is_redirect' => (int)$content->isRedirect(),
            'page_is_new' => 0, 'page_latest' => $id, 'page_content_model' => $content->getModel(),
            'page_touched' => self::TIME] + $row);
    }

    private function expandSite($more = []) {
        $parts = ['general', 'namespaces', 'namespacealiases', 'interwikimap', 'functionhooks',
            'variables', 'protocols', 'magicwords', 'doubleunderscores', 'specialpagealiases'];
        $api = new ApiMain(new FauxRequest([
            'action' => 'query', 'meta' => 'siteinfo', 'siprop' => implode('|', $parts),
        ]));
        $api->execute();
        $query = $api->getResult()->getResultData(
            ['query'],
            ['Types' => ['AssocAsObject' => true], 'Strip' => 'all']
        );
        $ofLanguage = array_intersect(
            MediaWikiServices::getInstance()->getParser()->getTags(), self::TAGS_OF_LANGUAGES
        );
        $query->extensiontags = array_map(
            fn($tag) => "<$tag>", array_merge(self::TAGS, array_values($ofLanguage))
        );
        $messages = [];
        $keys = array_merge(self::MESSAGES, $this->hasItems() ? self::OF_ITEMS : [],
            $this->hasMaps() ? self::OF_MAPS : [],
            $this->hasCoordinates() ? self::OF_COORDINATES : [],
            $this->hasImageMaps() ? self::OF_IMAGE_MAPS : [],
            $this->hasFormulas() ? self::OF_FORMULAS : [],
            $this->hasScans() ? self::OF_SCANS : [], $more);
        foreach ($keys as $key) {
            $messages[$key] = wfMessage($key)->inContentLanguage()->plain();
        }
        return ['query' => $query, 'messages' => $messages, 'time' => self::TIME,
            'zone' => $GLOBALS['wgLocaltimezone']];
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
