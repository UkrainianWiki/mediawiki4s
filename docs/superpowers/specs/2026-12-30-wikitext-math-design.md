# Formulas (`<math>`, `<chem>`) without a wiki

Status: approved 2026-12-30, built 2026-12-31; [the plan](../plans/2026-12-30-wikitext-math.md).

## Why

A page with a formula tells a problem today, and the formula stands as it is written. It is the most used thing that the renderer lacks.

How much, in two figures that must not be mixed:

- **Pages that have a formula in their own text:** about 1% of articles (31,117 on the German Wikipedia, 13,952 on the Ukrainian, 8,242 on the Serbian, by the wikis' search on 2026-12-30; 0.6% of the English in our count of the dumps).
- **Pages that name one, themselves or in any template that they use:** 88% of the Arabic Wikipedia, 72% of the Ukrainian, 39% of the Serbian, 26% of the English (`parser-features/use/`). Nearly all of these are in branches that are not taken: 199 of our 200 Ukrainian articles have no problem though formulas are not supported.

So the gain is the articles on mathematics, physics, chemistry and engineering, not a quarter of a wiki.

## How MediaWiki does it now

Wikimedia used to ask a service for a picture and MathML. That is over: the extension Math writes MathML in PHP, and browsers draw it. The settings of the wikis (`https://noc.wikimedia.org/conf/InitialiseSettings.php.txt`, 2026-12-30) allow `source`, `native` and `mathjax`; the default, `mathjax`, writes the same HTML and has the browser load MathJax too. For `E=mc^2` the English Wikipedia answers

```html
<math class="mwe-math-element mwe-math-element-inline" xmlns="http://www.w3.org/1998/Math/MathML"><mrow data-mjx-texclass="ORD"><mstyle displaystyle="true" scriptlevel="0"><mi>E</mi><mo stretchy="false">=</mo><mi>m</mi>…</mstyle></mrow></math>
```

The way there:

1. The text of the tag is taken as it is, no wikitext in it. Without `display` it is put into `{\displaystyle …}`; `<chem>` and `<ce>` put it into `\ce{…}`.
2. A grammar (`parser.pegjs`, 620 lines) reads it and lets through only commands of a list (`texutil.json`). Anything else ends in an error in red, "Failed to parse (syntax error)".
3. Chemistry (`\ce`, `\pu`) is first translated into plain TeX by state machines (mhchem).
4. The tree writes itself as MathML.
5. The formula is put into the page after the HTML was made tidy, so nothing of the page changes it.
6. With `qid="Q…"` the signs of the formula get links to what they stand for, from Wikidata.

No network, no drawing, no fonts: a formula is a function of its text.

## Approaches

| | Same HTML as MediaWiki's | Without a network | Work | Weight |
| --- | --- | --- | --- | --- |
| **A. Our own, after MediaWiki's (recommended)** | yes, the aim | yes | most: about 7,800 lines of PHP to follow (5,500 for the writer, 2,400 for chemistry), a grammar of 620 lines, a table | one module, no library |
| B. Ask the wiki, and keep the answers | yes, of its version of today | only what was asked before | little | a request with all new formulas of a page |
| C. Run the extension's own PHP beside us | yes | yes | little code, more to install | PHP and MediaWiki on each computer |
| D. MathJax in a JavaScript engine | near: the extension writes MathJax's own attributes (`data-mjx-texclass`) | yes | some, and the difference stays | a JavaScript engine and 1 to 2 MB of scripts |
| E. KaTeX or Temml in the same way | no: another form of MathML | yes | some | the engine and under 1 MB |
| F. A Java library, SnuggleTeX | no | yes | some | small; last released in 2018 |

Read in the sources on 2026-12-30, not run: of the 822 commands of letters that `texutil.json` has, at least 76 are not named in MathJax 3.2.2, 87 not in KaTeX 0.19.5 and 70 not in Temml 0.14.1 (`\R`-like shortcuts of `texvc`, `\koppa`, `\geneuro`, …). They could be defined there as macros. The other way round, all three take commands that MediaWiki refuses, so the list has to be checked before them in any case: D to F need our reader of the grammar too.

A leaves room for B: a source that has answers may still give them, for a formula that ours refuses wrongly.

How A reads a formula:

| | For | Against |
| --- | --- | --- |
| **By hand, rule after rule (recommended)** | no library; limits of depth and steps where we want them; as our wikitext parser is made | the rules are carried over by hand, so each needs cases |
| Generated from `parser.pegjs` | follows the extension's changes by itself | no generator from this format to Scala is known to us: we would write one; its actions are PHP |
| A library of parser combinators | short, near the grammar | a dependency; slower on hostile input unless each rule is remembered |

## What would be built

A module of its own, `wikitext/math` (`mediawiki4s-wikitext-math`), with no dependency on the wikitext modules, so that a program can turn TeX into MathML with it alone; `wikitext-html` takes it as Lua is taken, as an option (the plan proposes a plain dependency instead).

```scala
Formula.mathMl("\\frac{a}{b}", Formula.Options(isBlock = true)): Either[FormulaError, String]
```

| Part | What it does |
| --- | --- |
| the reader | the grammar by hand, as our wikitext parser is: one pass, with a limit of depth and of steps. The tree has a class for each kind of node |
| the commands | the table `texutil.json` as a resource, taken from the extension |
| the writer | the tree as MathML. All text is escaped here, and attributes come only from the table, so a formula cannot write HTML of its own |
| chemistry | the state machines of mhchem |
| in the page | the tags `<math>`, `<chem>`, `<ce>`; the errors in the page's language; the class that depends on the wiki's mode; the tracking categories; the style sheet and scripts that `action=parse` names |
| links by `qid` | through the items that a page already has a source for; without one a problem |

Formulas that Wikidata's values hold (`{{#statements:}}`, modules) come right by themselves, since they are already written as `<math>`.

## In what order

1. The reader, the commands and the writer, with the tag in the page. Everything but chemistry.
2. Chemistry.
3. Links by `qid`, and what the API tells of a page with formulas.

Each is a pull request of its own.

## How we know it is right

- **MediaWiki decides.** The extension is in the image `mediawiki:1.47` that our cases are saved from, so any formula can be asked there without a network.
- **The extension's own tests**: the formulas of its reference file and of its chemistry (GPL-2.0-or-later, as our licence allows), fetched and not copied, as MediaWiki's other tests are.
- **Every formula of real articles**: those of the Ukrainian and Crimean Tatar Wikipedias from the dumps that we have, each asked of the container, and compared byte for byte. A few thousand of another wiki, chosen before anything is run on them, tell how well this carries over.
- **Hostile formulas**: deep nesting, long ones, half commands; each ends within the limits.

## Decided here, for the owner to look at

- **The HTML is that of 1.47.1**, not of next week's version on Wikimedia. The extension changes fast at present; what differs on the live wikis is recorded and followed at the next release.
- **No pictures.** A program that needs one (an e-book reader without MathML) draws the MathML itself.
- **Not here:** `forcemathmode="source"` beyond writing the text, the special page of formulas, MathJax itself.
- **Java and Scala.js:** the module uses no library, so it goes with either if those are built.

## When

After the image maps, the small gaps and the small functions are merged. It touches little that they do: a tag in the page and a module of its own.
