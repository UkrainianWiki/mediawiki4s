# Formulas Without a Wiki Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `<math>`, `<chem>` and `<ce>` become the MathML that MediaWiki 1.47 writes, without a network.

**Architecture:** a module without dependencies, `wikitext/math`, turns the text of a formula into MathML: a reader written by hand after the extension's grammar, the extension's own table of commands, a writer. `wikitext/html` puts the result into the page after the HTML is tidy, as MediaWiki does. Chemistry is a translation into TeX before the reader.

**Tech Stack:** Scala 3, ScalaTest. No library.

**Spec:** [formulas](../specs/2026-12-30-wikitext-math-design.md), approved 2026-12-30 with tables taken as tables and the logic written by hand.

**When:** on `main` once the image maps, the small gaps and the small functions are merged. Three pull requests: tasks 1–6, 7–8, 9–10.

## Decided here, for the owner to look at

1. **`wikitext-html` depends on the new module**, where the design has it as an option. It needs no library and only a small table, so an option would give every caller one more thing to forget. Used alone, the module still depends on nothing.
2. **The class is that of the wiki's mode.** Wikimedia's mode is `mathjax`; a plain MediaWiki's is `native`, which adds `mathjax_ignore`. No request tells the mode, so it is a setting of `HtmlRules`, with Wikimedia's as the default.
3. **An error names what MediaWiki's names**: "syntax error" and "unknown function" need no list of what was expected, so we do not make one.
4. **A check tells when the extension's files change**: `scripts/math-files.sh --check` compares the grammar, the table and the state machines at the pinned commit with those of the branch's head. It asks the network, so a person runs it at a release; it is no job of CI.

## Global Constraints

- The extension Math at `REL1_47`, commit `f2a0a12962950c1e1978239006b6690fbb8da1e7`, in MediaWiki 1.47.1 decides. Every case is saved from the judge.
- Files taken from the extension are GPL-2.0-or-later and stand unchanged beside their licence and a NOTICE; its tests are fetched into the cache, never copied.
- All text of a formula is escaped in one place, the writer of MathML; attributes come from the table or from a checked value (a length, a colour).
- A formula ends within limits of length, depth and steps; beyond them it is a problem, never an exception or an unending run.
- What we do not have is told as a `Problem`; nothing new is silent.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in `wikitext/math/DECISIONS.md`, with a short `README.md` and `CLAUDE.md`; formulas of real articles stay in the cache.

## Facts read in the source

| what | how |
| --- | --- |
| What is read | without `display`, `{\displaystyle …}` around the text; `block`: the same, and the class `mwe-math-element-block` with `display="block"`; `inline`: `{\textstyle …}`; `linebreak`: `\[ … \]`; any other value: the text alone |
| `<chem>`, `<ce>` | `\ce{…}`, and the formula counts as chemistry. In a `<math>` without the attribute `chem`, `\ce` ends in "Other error: mhchem package required." |
| Attributes | `id` goes to the `<math>`; `forcemathmode="source"` gives `<span class="mwe-math-fallback-source-inline tex" dir="ltr">$ … $</span>`; `qid` gives links |
| Old commands | a formula that only the old rules let through is read a second time with them, and the page gets a category |
| `\intent` | refused ("virtual intent package required."), since no setting turns it on; its own grammar is not needed |
| Errors | `<strong class="error texerror">Failed to parse (syntax error): …</strong>` and a line break, in the wiki's language, with the wrapped text of the formula. English Wikipedia writes a `<span>`: it runs a later version |
| Where | the page has a marker, replaced after the tidying. It is not a `nowiki` marker, so `mw.text.unstripNoWiki` leaves it |
| Categories | errors, failures of the writer, old commands, old chemistry: four messages `math-tracking-category-…` |
| Size | without comments and braces 1,500 lines of nodes, 800 of commands, 340 of elements, 1,800 of chemistry; 973 commands, 265 of them with one of 52 functions |

## Review Focus

- A formula with `<`, `&amp;`, `&lt;`, `"`, a comment, a `{{template}}`, a line break or a letter that is not Latin: each as in MediaWiki, and never a tag in the page.
- `\color`, `\definecolor`, `\hskip` and `\rule`-like lengths with hostile values: no attribute that MediaWiki would not write.
- 100,000 open braces, 100,000 `^`, a matrix of 1,000 × 1,000, `\left` without `\right`, a formula of a megabyte: an end within a second.
- A formula in a footnote, an image's caption, a table cell, a heading (its anchor and the contents box), a link's words, `{{#tag:math|…}}`, a module, `DISPLAYTITLE`.
- An empty `<math></math>`, `<math/>`, one that is not closed, attributes in capitals, twice the same `id`.

---

### Task 1: The judge and the extension's own cases

**Files:**
- Modify: `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php`, `scripts/extension-source.sh`, `wikitext/CONTRIBUTING.md`
- Create: `wikitext/math/src/test/…/MathSuite.scala` (reads the cache), `src/test/resources/…/formulas.jsonl`

**Interfaces:**
- Produces: `wikitext-truth.sh formulas {in} {out}`: from `{"id","tex","attributes"}` to the same with `"html"` and `"categories"`; about 1,000 formulas a second, asked in one process

- [x] The command, with the extension of the image `mediawiki:1.47`, both modes
- [x] 300 formulas of our own over every rule of the grammar and each of the 52 functions, saved
- [x] The extension's `reference.json` (519 formulas) and `Mhchemv4mml.json` (116) read from the cache; those whose answer differs from the judge's are listed with the reason
- [x] Commit

### Task 2: The module and the commands

**Files:**
- Create: `build.sbt` project `wikitextMath`, `scripts/math-files.sh`, `wikitext/math/src/main/resources/…/math/texutil.json` with licence and NOTICE, `math/Commands.scala`, `math/SmallJson.scala`
- Test: `CommandsSpec`

**Interfaces:**
- Produces: `private[math] Commands.of(name: String): Option[Command]`; `Command` has the groups that the grammar asks for (`isLiteral`, `argumentsOf`, …) and `writing: Option[Writing]`, an enum of the 52 functions with their arguments

- [x] Specs: every one of the 973 entries is read; each function's name is one of `Writing`; an unknown key ends the build's test, so a new release cannot be taken in unseen
- [x] Write; the published lists (compatCheck, `smoke`, README's table) get the module; commit

### Task 3: The reader

**Files:**
- Create: `math/TexReader.scala`, `math/Tex.scala` (the tree), `math/FormulaLimits.scala`
- Test: `TexReaderSpec`, `HostileFormulasSpec`

**Interfaces:**
- Consumes: `Commands.of`
- Produces: `TexReader.read(tex: String, rules: TexRules): Either[FormulaError, Tex]`; `enum FormulaError { case Syntax; case UnknownFunction(name: String); case Other(details: String); case OverLimit(limit: String) }`

- [x] Specs from the judge: which formulas are accepted, and the error of each other one (the order in which the grammar tries its rules decides between "syntax error" and "unknown function")
- [x] The rules of `parser.pegjs` in its order and with its names in the comments, so that a change there can be found here; remembered positions where a rule is tried twice, so that no input costs more than its length times a constant
- [x] The second reading with the old commands; hostile formulas within a second; commit

### Task 4: MathML: letters, scripts, fractions, operators

**Files:**
- Create: `math/MathMl.scala` (elements, escaping, the text), `math/TexWriter.scala`, `math/Context.scala` (style, font, colour, limits)
- Test: `SavedFormulasSpec`

**Interfaces:**
- Produces: `TexWriter.write(tex: Tex): MathMl`; `MathMl.html: String`

- [x] See the saved formulas of these rules fail
- [x] Letters, numbers, operators with their spacing and limits, `^` and `_` in every combination, primes, dots, fractions, roots, accents, named functions
- [x] Specs pass; commit

### Task 5: MathML: the rest

**Files:**
- Create: `math/Matrices.scala`, `math/Fonts.scala` with `mathvariant.json`, `math/Boxes.scala`, `math/Lengths.scala`

- [x] Matrices and aligned lines with their columns and rules, stretching brackets, fonts, colours, boxes, arrows with text, phantoms and shifts, `\mathchoice`
- [x] All saved formulas and `reference.json` pass, but for those that Task 1 lists; what stays different is in `DECISIONS.md` with its number of cases; commit

### Task 6: In the page, and real formulas

**Files:**
- Create: `math/Formula.scala`; `html/math/FormulaTags.scala`, `html/math/MathMessages.scala` (English texts with their licence)
- Modify: `PageTags.scala`, `FirstSteps.scala` or where markers are put back after tidying, `HtmlRules.scala`, `LiveWiki.scala` (messages), `docs/research/`, `parser-features`
- Test: `math.jsonl` in `SavedHtmlSpec`, `FormulaSpec` in `ua.org.wikimedia.caller`

**Interfaces:**
- Produces: `Formula.mathMl(tex: String, options: Formula.Options = Formula.Options()): Either[FormulaError, String]`; `Formula.Options(layout: Layout, id: Option[String], isChemistry: Boolean, mode: Mode)`; `HtmlRules.formulas: Formula.Mode`

- [x] Save pages for each line of the review focus; see them fail; write
- [x] `<chem>`, `<ce>` and `qid` are told as `NoTag("chem")`, `NoFormulaLinks` until tasks 7 to 9
- [x] All formulas of the Ukrainian and Crimean Tatar Wikipedias' articles from the dumps, and 5,000 of the German one, drawn before anything is run on them, each asked of the judge: the shares that are the same go into the note, with the kinds of what differs; fix what is ours. The German ones are looked at once, then fixed for good
- [x] 30 articles with formulas as whole pages; time and memory of the page with the most formulas
- [ ] All tests under `wikitext/`, scalafmt, scalafix, `compatCheck`, private strings; independent review; pull request

### Task 7: The tables of chemistry

**Files:**
- Create: `scripts/mhchem-tables.sh` with a PHP script that runs in the judge's container without network and writes the state machines as `math/chem/machines.tsv` (machine, state, pattern, actions, next state); `math/chem/Machines.scala`, `math/chem/ChemPatterns.scala`
- Test: `MachinesSpec`

- [ ] Every action named in the table is one of `ChemAction`, every pattern one of `ChemPatterns`; else the test fails
- [ ] The patterns by hand, each with the cases of the original; no regular expression whose time can grow beyond the text's length; commit

### Task 8: Chemistry

**Files:**
- Create: `math/chem/ChemAction.scala`, `math/chem/Chemistry.scala`, `math/chem/ChemText.scala`
- Test: `ChemistrySpec`, `chemistry.jsonl`, `Mhchemv4mml.json` and `Mhchemv4tex.json` from the cache

**Interfaces:**
- Produces: `Chemistry.tex(text: String, kind: Kind): Either[FormulaError, String]` with `Kind.Compound` (`\ce`) and `Kind.Unit` (`\pu`)

- [ ] Specs of the translation alone, then of the MathML
- [ ] The deprecated forms (no braces, text that only reads untranslated) with their category
- [ ] Every `<chem>`, `<ce>` and `\ce` of the dumps of Task 6 against the judge; checks; review; pull request

### Task 9: Links from Wikidata

**Files:**
- Modify: `html/math/FormulaTags.scala`, `wikitext/wikidata` (the parts of an item: P527, P7235, P2534, P416, P9758 as the wiki's settings name them)
- Test: `formula-links.jsonl` with items

**Interfaces:**
- Produces: `TagPage.signs(item, asked): Option[Map[String, SignLink]]`, answered by the extension `Wikidata` of the page's modules, which has the items already; `None`, without them, is the problem `NoFormulaLinks`. (The plan had a question of an item source of `ExpansionSite`, which does not exist: the items come with the modules, and a second source would ask for each twice.)

- [x] Save cases with items made up; links as `<mrow href title>`, as MediaWiki writes them; an address is escaped and only the wiki's own
- [x] Commit

### Task 10: What the API tells, and the documents

- [x] `action=parse`: modules and styles (`ext.math.styles`, `ext.math.polyfills`, `ext.math.mathjax`, `ext.math.popup`), saved from the judge. The categories of formulas with errors are tracking categories, of which the API tells none ([its decisions](../../../wikitext/api/DECISIONS.md))
- [x] (with task 8) The table of parsers: the group of formulas for all parsers, from the same cases
- [x] `docs/coverage`-like lists, `DECISIONS.md`, the design's status; checks
- [ ] Review; pull request
