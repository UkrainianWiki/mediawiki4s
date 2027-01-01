# Links to the web: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (or superpowers:subagent-driven-development) to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `Document.webLinks` gives the links to the web of a page, in brackets and bare, as MediaWiki makes them.

**Architecture:** The rules of where an address ends move from the renderer to `core` (`AddressRules`), where the renderer, `Words`, `TermColons` and the new reader use them. `WebLinkReader` goes over each list of siblings of `Document.nodes` once, on the text of `SourceLines`, in which a call, a link and a tag are one character each.

**Tech Stack:** Scala 3.9.0, ScalaTest; Java 21 with JUnit; MediaWiki 1.47 in the test container for the recorded answers.

**Spec:** [the design](../specs/2027-01-01-wikitext-inline-design.md), part 2

## Global constraints

- One pull request.
- MediaWiki 1.47's classic parser decides. Its answers are written by `scripts/wikitext-truth.sh` only, never by hand.
- The renderer's HTML does not change.
- Who asks only for calls, tables or lists is not slower; the time grows with the text, and no depth takes stack of the thread.
- Texts of real pages stay outside the repository, in `~/.cache/mediawiki4s/perf/2027-01-01-web-links/`.

## Decided here, by MediaWiki's answers to 61 texts

| Text | Gives |
| --- | --- |
| `[https://example.org b⏎c]`, `[https://example.org⏎b]`, `[ https://example.org b]` | a bare link: words in brackets do not go over a line, and a blank before the address makes none |
| `[https://example.org/a&lt;b c]` | the address ends before `&lt;` and `&gt;`, the label begins with it; a bare one ends before `&nbsp;` too |
| `https://example.org/b. c`, `(https://example.org/a)`, `https://example.org/a_(b)` | the marks `,;.:!?` at the end are not in the address, nor a `)` when it has no `(` |
| `https://example.org/''b''` | an address ends at `''` |
| `[//example.org b]`, `//example.org` | a link, none: a bare address needs its protocol by name |
| `xhttps://example.org`, `https://` | none |
| `[[https://example.org b]]` | the link of the inner brackets |
| `[https://example.org b https://example.com c]` | one link; the second address is in its label |
| `[[b\|https://example.org]]` | none; the caption of a file has links, its `link=` has none |
| `https://example.org\|b` | the `\|` is in the address, but for a cell of a table, which ends it |
| `<ref>https://example.org</ref>`, `== https://example.org ==` | links; none in `<nowiki>` or in an attribute of a tag |

Left out, for `DECISIONS.md`: an address in the name of an argument (`{{t|https://example.org/?a=b}}`, whose value is `b`), in `<gallery>`, and one that a call begins (`[{{t}} b]`). A call right behind a bare address counts to it, since only the wiki knows whether its text goes on with the address.

## Review focus

1. **`https://example.org{{dead link}}`:** the call is in `address`. The documents say so, and `target` shows it as it is written.
2. **`{{cite web|url=https://example.org|title=b}}`:** the address ends at the `|`, and `span` is right in the source, also behind a comment.
3. **A call with values in an address, `[https://example.org/{{t|a b}} c]`:** `target` keeps `{{t|a b}}` and does not write its `|` and blank as codes.
4. **A table on one line, `| https://example.org/a || b`:** the address ends before the `||`.
5. **A label with a `]` in `<nowiki>` or in a link, `[https://example.org [[b]] c]`:** the label goes to the last `]`.

---

### Task 1: The rules of addresses in `core`

**Files:** create `wikitext/core/src/main/scala/…/wikitext/AddressRules.scala`; modify `Words.scala`, `TermColons.scala`, html's `WebAddress.scala`, `ExternalLinks.scala`, `FreeLinks.scala`, `files/Pictures.scala`; test `AddressRulesSpec`

**Interfaces, all `private[wikitext] object AddressRules`:**
- `val NotInside: String`, `val Rest: String`, `def clean(written: String): String`: moved from `WebAddress` as they are.
- `def freeEnd(written: String): Int`: how much of `written`, protocol and all, a bare address keeps (the first half of `FreeLinks.free`).
- `def bracketEnd(address: String): Int`: where its first `&lt;` or `&gt;` begins, or its length.

- [ ] Write `AddressRulesSpec`: `freeEnd` of the texts of the table above, `https://example.org/a&amp;` (keeps the `;`), `https://example.org/a:b;c,`; `bracketEnd("https://example.org/a&lt;b") shouldBe 21`; `clean("https://example.org/a|b") shouldBe "https://example.org/a%7Cb"`. See it fail to compile.
- [ ] Move them; `NeverInAddress` and `NeverAtEnd` of `TermColons` and `isNeverInAddress` of `Words` go, where they mean the same. Where they differ, the difference stays with a comment.
- [ ] `wikitextCore/test`, `wikitextHtml/test`: PASS, no other test changed. Commit.

### Task 2: `Document.webLinks`

**Files:** create `WebLink.scala`, `WebLinkReader.scala`; modify `Document.scala`; test `WebLinkReaderSpec`, `HostileInputSpec`, `caller/ReadWebLinksSpec`

**Interfaces:**

```scala
final class WebLink private[wikitext] (source: CellSource, val span: Span, val address: Span, val label: Option[Span]):
  lazy val target: String
  lazy val words: Option[String]
  def isBare: Boolean
// Document
lazy val webLinks: Vector[WebLink]
```

`span` of a link in brackets has the brackets, of a bare one it is `address`. `label` is `None` without words in the brackets too. `target` is `AddressRules.clean` of the pieces between calls and parameters, comments left out, and these as they are written.

- [ ] Write `WebLinkReaderSpec`, and watch it fail: the spans, labels and targets of every row of the table and of every line of "Review focus"; order and depth in `[https://a.example {{t|https://b.example}}] <ref>https://c.example</ref>`; `https://exam<!--x-->ple.org` (one span over the comment, `target` without it); a wiki whose protocols lack `geo:`; `parseTranscluded`.
- [ ] Implement. For each list of siblings in `nodes` (the page; values of calls; children of tags and headings; captions of files): one pattern finds `[` with a protocol, or a bare protocol behind no letter, digit or `_`. In the text that is searched `''` is hidden. An address with a `|` in it is cut by the cells of `tables`, which are read only then. `all` and the label of a link go through `Document`'s walk, without recursion.
- [ ] `HostileInputSpec`, each under its limit, on a small stack: 200,000 `[https://a ` never closed; 200,000 `https://a `; one address of 1,000,000 characters; 100,000 calls in one address; 100,000 cells with an address that has a `|`.
- [ ] `wikitextCore/test`: PASS. Commit.

### Task 3: Against MediaWiki

**Files:** create `wikitext/html/src/test/resources/html/web-links.jsonl`; test `WebLinksAsMediaWikiSpec` (html), `suites/mwparserfromhell.tsv`, `suites/sweble.tsv`, `suites/Constructs.scala`

- [ ] The 61 texts and about 30 more, by hand: the protocols without `//`, IPv6, blanks of Unicode, `]` in an attribute of a tag in the label, a file as the label, bold text around an address, addresses in lists, terms, cells, captions and headings, calls in and behind addresses. Record them twice with `scripts/wikitext-truth.sh html`; both answers are equal.
- [ ] `WebLinksAsMediaWikiSpec`: for each text with its calls expanded, the `href` and the words of every `<a class="external …">` are `target` and `words` of `webLinks`, in the same order. Exceptions are in the spec with their reason.
- [ ] 3,000 random texts of brackets, addresses, quotes, calls, tags and tables, with a fixed seed, against our renderer. Put one wrong rule in, see it fail, take it out.
- [ ] The suites: a web link is compared (`Constructs` gets `webLinks`); each line "a web link" goes, or gets its reason as an exception with MediaWiki's answer. All three: PASS. Commit.

### Task 4: Java

**Files:** create `wikitext/java/…/WebLink.java`; modify `Page.java`, `Faces.scala`, `ScalaFace.scala`; test `WebLinksTest.java`

**Interfaces:** `List<WebLink> Page.webLinks()`; `WebLink`: `Span span()`, `Span address()`, `Optional<Span> label()`, `String target()`, `Optional<String> words()`, `boolean isBare()`.

- [ ] `WebLinksTest`: a link in brackets, a bare one, one in `{{cite web|url=…}}`. FAIL, then write it with Javadoc on every member. `wikitextJava/test` and `doc`: PASS. Commit.

### Task 5: Real pages and time

**Files:** scripts and results in `~/.cache/mediawiki4s/perf/2027-01-01-web-links/`; `docs/research/2027-01-01-wikitext-web-links.md`

- [ ] The 225 articles: addresses and words against MediaWiki's HTML, in order. Each that differs is mended, or listed with its reason.
- [ ] The kept pages of the metrics bot: what its pattern for addresses finds and `webLinks` does not, and the other way round, by reason. The bot itself is not changed.
- [ ] Time of `webLinks` beside that of `nodes`, and of `templates` before and after. The numbers go into the note. Commit.

### Task 6: Documents, review, pull request

**Files:** `wikitext/core/README.md`, `CLAUDE.md`, `DECISIONS.md` (a section "Links to the web", and "Not read yet"); `wikitext/java/README.md`; `examples` for the README's block

- [ ] README: the addresses that the `<ref>`s of a page name, as a compiled example. `OurAnswersSpec`, `OfficialAnswersSpec` (tools): if an answer changes, make the page again as `parser-features/README.md` says.
- [ ] `scalafmtCheckAll`, `scalafixAll --check`, `compatCheck`, `DocumentsSpec`, `DocSnippetsSpec`, all tests of the wikitext modules and the metrics bot, private strings.
- [ ] One fresh reviewer over the whole branch, with "Review focus"; correct what it finds, each with a test that failed first.
- [ ] Open the pull request. It is merged only when the owner approves that.
