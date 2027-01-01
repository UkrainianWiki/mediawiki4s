# What MediaWiki's two parsers teach

Asked by the owner on 2026-12-29: what to take over from the classic parser and from Parsoid, from their code, documentation and history, and what to avoid.
Read for it: the sources in the image `mediawiki:1.47` (the parts named below, not all of them) and the pages linked here. What we should do is our judgement.

## Their history in short

- **Parsoid took about 15 years to reach readers.** It began in 2011 as a new parser for the visual editor, and [English Wikipedia's readers got it in July 2026](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates). All of Wikimedia's wikis are to have it by the end of June 2027.
- **It was written in another language and moved back.** It was JavaScript, a service of its own beside MediaWiki. Its [port to PHP](https://www.mediawiki.org/wiki/Parsing/Notes/Moving_Parsoid_Into_Core) was argued with the many questions that such a service has to ask of MediaWiki
  (templates, files, links), each a request of its own, and with the trouble of installing it. A port to C++ was planned in 2012 and given up.
- **The repair of HTML was replaced first**, [Tidy by RemexHtml](https://www.mediawiki.org/wiki/Parsing/Replacing_Tidy), so that both parsers mend broken HTML by the same rules of HTML 5.
- **A written specification was proposed in 2016 and [declined](https://www.mediawiki.org/wiki/Requests_for_comment/A_Spec_For_Wikitext).** The proposal itself says that syntax is not the hard part: the hard parts are templates that are pasted in as text, errors whose effects have no bounds,
  extensions that hang on the parser's insides, and output that depends on the reader and the database.

## What to take over

| Lesson | Where it is seen | We |
| --- | --- | --- |
| Expand first, then read the markup, with **a real tree of the calls** | the classic `Preprocessor`; Parsoid has none and still asks the classic one for templates. Its `TokenStreamPatcher` calls itself "a pure hack to improve compatibility with the core parser given that we dont have a preprocessor" | have it: the core module's tree and the expander |
| **Repair broken HTML by one published rule**, that of HTML 5 | both, since Tidy went | have it (`expand.tidy`) |
| **Ask for everything at once.** Passes that look things up run once for the page | Parsoid's notes on the order of its passes; the classic `LinkHolderArray` | have it for links, files and pages |
| **Small steps with names, each tested alone** | Parsoid's list of passes | have it (`PassSpec`) |
| **What depends on the reader or on other pages comes last**, over a result that can be kept | [their notes](https://www.mediawiki.org/wiki/Parsing/Notes/Two_Systems_Problem): HTML as f1(f2(f3(text), reader), other pages) | in part: `viewed` is a step of its own, red links are not |
| **Shared tests in plain files, with a list of known failures** | `parserTests.txt`, and Parsoid's lists beside it | have the lists for other suites; MediaWiki's own file is part 4 of the API plan |
| **Compare many real pages, as pictures, again and again** | [weekly](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates); it "identified unexpected low-hanging fruit" | have text and HTML compared once per step; pictures and a regular run are missing |
| **Tell people what is broken before it changes** | the Linter extension, before Tidy went | have `Problem`s with places; no report of broken markup (proposed, not approved) |

## What to avoid

| Mistake | What it cost them | We |
| --- | --- | --- |
| **Two parsers for one language** | every feature twice, and years of work on equal output | must not grow a second pipeline: a Parsoid form should share all up to the expanded text |
| **Text replaced in place, pass after pass** | the order carries meaning; hidden markers (`UNIQ…QINU`) need care so that nobody breaks out of an attribute with one | **have the same**, since we copy the classic order and its markers. What guards it: `HtmlCheck` on hostile pages, and comparison with MediaWiki |
| **Hooks into the insides** ("before this step", "after that one") | extensions that no other parser can run | avoid it: a tag or Lua gets its text and gives a result (`TagsOfPage`, `Scripting`) |
| **One class for everything** | `Parser.php` has 6,738 lines and 193 functions | 9,553 lines in the whole HTML module, in small classes; keep it so |
| **A service that asks back for every piece** | the port | a library; `PageSource` answers in batches |
| **Speed looked at late** | much of 2025 went to it: 17% off the tokenizer from April to August, and finishing a page from about 4 to 2.2 seconds | measure each step as it is made, on the longest pages |
| **Old mistakes made part of the design for good** | a [list of behaviour](https://www.mediawiki.org/wiki/Parsing/Notes/Post_Parsoid_Changes) that was added for compatibility and is to be taken out again | keep each oddity in one named place with its reason in `DECISIONS.md`, so that it can go when MediaWiki drops it |
| **HTML that must turn back into wikitext, in the same output** | 12,769 lines for the way back, and about 100 damaged edits on Chinese Wikipedia in February 2026 from latent faults (not said to be in that code) | edit the source by its spans and leave the rest untouched; never make wikitext from HTML |

Parsoid's 136,581 lines include two generated grammars of 53,016. It does more than ours (the way back, language variants, marks for editors), so the sizes are no measure of quality.

## What follows for our plans

1. **Before any Parsoid form of our HTML** (mwoffliner, readers): a design of its own. Reading each template's result by itself, on a tree, is another model, not a last step after ours. Without the way back it needs neither source ranges nor marks for editors.
2. **A regular comparison with pictures** on random pages, with Wikimedia's three classes, is the check that found most for them. It is in the parser table's design.
3. **Links to missing pages as a late step** would let a kept page be shown again when only other pages have changed. Useful for a server or an export of many pages; not needed by the bots.
4. **When MediaWiki has a new version**, look first at that list of behaviour to be dropped.
