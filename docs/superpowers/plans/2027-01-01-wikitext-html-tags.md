# Tags of HTML: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (or superpowers:subagent-driven-development) to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `Document.tags` gives the tags of HTML that a page writes and MediaWiki allows, each with its attributes and the end tag that belongs to it.

**Architecture:** A reading of its own beside the tree, as `webLinks` is. `TagReader` takes each list of siblings of `Document.nodes` once, finds the tags in the text of `SourceLines` (by `HtmlTags`, as tables and lists do), and pairs them with one stack. How to come to every list of siblings is taken out of `WebLinkReader`, so that both use it.

**Tech Stack:** Scala 3.9.0, ScalaTest; Java 21 with JUnit; MediaWiki 1.47 in the test container for the recorded answers.

**Spec:** [the design](../specs/2027-01-01-wikitext-inline-design.md), part 3

## Global constraints

- One pull request, after that of the lists in HTML, on which it stands.
- MediaWiki 1.47's classic parser decides what is a tag and what its attributes say. Its answers are written by `scripts/wikitext-truth.sh` only, never by hand.
- Nothing is mended: a tag is given as it is written, also where MediaWiki drops or moves it.
- Who asks only for calls, links, tables or lists is not slower; the time grows with the text, and no depth takes stack of the thread.
- Texts of real pages stay outside the repository, in `~/.cache/mediawiki4s/perf/2027-01-01-html-tags/`.

## Decided here, by MediaWiki's answers to 50 texts

| Text | Gives |
| --- | --- |
| `<SPAN CLASS=x>` | name and attribute names in lower case |
| `<span class="a" class="b">` | the last one, `b` |
| `<span title="a &amp; b&#33;">`, `title='a  b⏎ c'` | `a & b!`, `a b c`: codes decoded, each run of blanks one |
| `<span title="a>b">` | the tag ends at the first `>`, also in quotes: `title` is `a` |
| `<span title="a" b</span>`, `< span>`, `<foo>`, `<a href="…">`, `<script>`, `<menu>` | no tags |
| `<sp<!--x-->an>`, `<span⏎title="a"⏎>` | one tag; its `span` has the comment |
| `<ref>`, `<nowiki>`, `<gallery>` and what is in `<nowiki>` | none: these are `Extension` nodes, which the page has already |
| `<span/>`, `<div/>` | begin an element, as `<span>` does; `<br/>`, `<hr>`, `<wbr>` and `<li/>`, `<dt/>`, `<dd/>` have no end |
| `<span onclick="a">`, `style="background:url(x)"` | the attribute as it is written, though MediaWiki does not pass it on |
| `<meta itemprop="a" content="b">`, `<link itemprop="c" href="d">` | not given, a gap: MediaWiki allows them only with these attributes, and few pages write them |

**Which end belongs to a tag:** the next one of its name that no later tag of that name takes.

- Tags that cross, `<b>a<i>b</b>c</i>`, both have their ends. MediaWiki mends such a page; what was written is clear.
- `<li>`, `<dt>`, `<dd>`, `<p>`, `<tr>`, `<td>`, `<th>` and the parts of `<ruby>` may lack an end. Then it is not looked for behind the end of what is around them: in `<ul><li>a<ul><li>b</ul></li></ul>` the `</li>` belongs to the first.
- What begins in a cell of a table does not end behind it: `{|⏎| <div>a⏎| b</div>⏎|}` has two tags without a partner.
- The same list of siblings only: `<b>[[a|b</b>c]]` and `{{a|<div>}}b</div>` have none.

**Trial on the 225 expanded articles,** by patterns: 52,974 tags, 26,244 of which begin an element that has an end. All but 291 of these have theirs by this rule, and 279 of the 291 are a `<tr>`, which needs none.

## Review focus

1. **`{{a|<span title="b">c</span>}}`:** the `=` makes `<span title` the name of an argument, for MediaWiki too, so only the `</span>` is a tag of the page as written. The documents say so; `{{a|1=<span title="b">c</span>}}` gives both.
2. **A call among the attributes, `<span {{a}} id=b>` and `style="{{b}}"`:** the first gives `id` alone and no name made of a mark of ours; the second the call as it is written.
3. **Attributes without a value or with odd quotes, `<td hidden>`, `id=a"b`, `title="a`:** no exception, and the value that MediaWiki reads.
4. **An edit at `tag.span`:** the places are right in the source behind comments, calls and links.
5. **A `|` or an end of a line in a tag in a table:** the tag is whole, as it is for `tables`.

---

### Task 1: The lists of siblings of a page

**Files:** create `SiblingRows.scala` in `wikitext/core/src/main/scala/…/wikitext/`; modify `WebLinkReader.scala`

**Interfaces, `private[wikitext] object SiblingRows`:** `def inside(document: Document, node: Node): Vector[Vector[Node]]`: the lists of nodes in `node` whose text the page may show (arguments, defaults of parameters, children of tags, parts of links), from `WebLinkReader.inside` and `shown`. That reader keeps what it adds: whether a list stands in a label.

- [ ] Move them. `WebLinkReaderSpec`, `WebLinksAsMediaWikiSpec`: PASS with none changed. Commit.

### Task 2: `Document.tags`

**Files:** create `HtmlTag.scala`, `TagReader.scala`; modify `SourceLines.scala` (all tags of its one walk), `Document.scala`; test `TagReaderSpec`, `HostileInputSpec`, `caller/ReadTagsSpec`

**Interfaces:**

```scala
final class HtmlTag private[wikitext] (
    val span: Span, val name: String, val attributes: Map[String, String],
    val isEnd: Boolean, val end: Option[HtmlTag])
// Document: all tags, begins and ends, in the order of the text, at any depth
lazy val tags: Vector[HtmlTag]
```

The `end` is the same object that stands in `tags`. An end tag has no attributes and no `end`.

- [ ] Write `TagReaderSpec`, and watch each fail: every row of the table, every line of "Which end belongs to a tag" and of "Review focus", with `page.text(tag.span)`; depth and order in `<b>{{a|<i>c</i>}}</b> <ref><u>d</u></ref> == <s>e</s> ==`.
- [ ] Implement. One stack for each name, and the borders of cells from `tables`, asked for only when a list of siblings holds both a tag without an end before a cell's border and an end behind it.
- [ ] `HostileInputSpec`, on a small stack, each under its limit: 200,000 `<b>` alone, and with as many `</b>`; 200,000 `</b>`; `<b><i>` and `</b></i>` in turn; 200,000 `<li>` in one `<ul>`; one tag with 200,000 attributes; 200,000 `<span` without a `>`; 100,000 cells with an open `<div>`. Commit.

### Task 3: Against MediaWiki

**Files:** create `wikitext/html/src/test/resources/html/tags.jsonl`; test `TagsAsMediaWikiSpec` (html), `suites/mwparserfromhell.tsv`, `suites/sweble.tsv`, `suites/Constructs.scala`

- [ ] The 50 asked texts and about 30 more, by hand: every allowed name once, attributes in all forms of quotes, tags in lists, terms, cells, captions, headings and labels. Record them twice, equal.
- [ ] `TagsAsMediaWikiSpec`: each tag that begins an element is in MediaWiki's HTML in the same order, with the attributes that it passes on. Elements that only MediaWiki makes are left out by their classes. Exceptions stand there with their reason.
- [ ] 3,000 random texts of tags, attributes, quotes, comments, calls and links, with a fixed seed, against the renderer's own filter of tags (`TagFilter`): the same tags with the same values. Put one wrong rule in, see it fail, take it out.
- [ ] The suites: tags and attributes are compared; each line "a tag" goes, or gets its reason. Commit.

### Task 4: Java

**Files:** create `wikitext/java/…/HtmlTag.java`; modify `Page.java`, `Faces.scala`, `ScalaFace.scala`; test `TagsTest.java`

**Interfaces:** `List<HtmlTag> Page.tags()`; `HtmlTag extends Piece`: `String name()`, `Map<String, String> attributes()`, `boolean isEnd()`, `Optional<HtmlTag> end()`.

- [ ] `TagsTest`: a `<span style="…">` with its end, a `<br>`, a tag in a call. FAIL, then write it, with Javadoc on every member. `wikitextJava/test` and `doc`: PASS. Commit.

### Task 5: Real pages and time

**Files:** scripts and results in `~/.cache/mediawiki4s/perf/2027-01-01-html-tags/`; `docs/research/2027-01-01-wikitext-html-tags.md`

- [ ] The 225 articles against MediaWiki's HTML, name by name: each of our tags that begins an element is there with its attributes. Each that differs is corrected, or listed with its reason.
- [ ] Time of `tags` beside that of `nodes`, and of `templates`, `tables` and `lists` before and after, in under a minute. The numbers go into the note. Commit.

### Task 6: Documents, review, pull request

- [ ] `core`'s README with a compiled example, the text between a tag and its end: `tag.end.map(end => page.text(Span(tag.span.end, end.span.start)))`. `CLAUDE.md`, `DECISIONS.md` (a section "Tags of HTML"; "HTML tags are text" goes), the README of `java`.
- [ ] `answers parser-features`, and the page made again if an answer changes.
- [ ] `scalafmtCheckAll`, `scalafixAll --check`, `compatCheck`, `DocumentsSpec`, `DocSnippetsSpec`, all wikitext modules' and the metrics bot's tests, private strings.
- [ ] One fresh reviewer over the whole branch, with "Review focus"; correct what it finds, each with a test that failed first.
- [ ] Open the pull request, and merge it through the queue once it is reviewed and green.
