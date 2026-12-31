# wikitext/expand

`wikitextExpand` (`mediawiki4s-wikitext-expand`, package `wikitext.expand`, on `wikitextCore` alone): a page's templates and parser functions expanded ([the design](../../docs/superpowers/specs/2026-12-26-wikitext-html-design.md), step 2; [decisions and gaps](DECISIONS.md)).

`Expander(site, source).expand(title, text, at)` gives an `Expansion`: `text` as `action=expandtemplates` gives it, `marked` with a mark for each of its `tags`, which `wikitextHtml` goes on with. An outermost call that needs what is not here stays as it is written, whole.

- `ExpansionSite` is what is known of the wiki beforehand; of its messages the `MessageKeys`, any other is asked of the `PageSource` when a page names it.
- `PageSource` leaves out what it does not know, which is not the same as `Missing`: the call stays as it is written, with a problem such as `PageNotKnown`. **A new fact of the wiki** is a method there that gives nothing by default, is asked for once a page (`Templates`), is noted in `Used`, and reaches modules through `ScriptPage`.
- `Limits` are MediaWiki's; `Limits.Large` is for pages that MediaWiki cuts.
- **Ports that later modules fill:** `Scripting` (`LuaModules`, for `{{#invoke:}}`, and with its extensions `{{#property:}}` and `{{#statements:}}`), `LanguageNames` (`wikitextLanguageNames`, given to `LuaModules`), `TagsOfPage` (`wikitextHtml`: each tag at the moment at which MediaWiki would run its extension).
- **What goes by the language** (`formatnum`, `plural`, `grammar`, `#time`) has the rules of every language that MediaWiki knows, from `languages/rules.tsv`. A code that is not there is the problem `NoLanguage`, the cases that MediaWiki has in PHP code `NoFunction` (in a module `NoLuaFunction`), a page with `-{…}-` on a wiki whose language is written in several ways `ScriptConversion`.
- `PhpDate` reads the date of `#time` as PHP does.
- **Two packages work on HTML**, and `wikitextHtml` makes its pages with them too: `filter` lets through the tags, attributes and styles that a page may have (`TagFilter`); `tidy` repairs badly nested tags as MediaWiki's Remex does (`Tidy`) and reads the title that a page gives itself (`TitleTags`).

`SavedExpansionsSpec`, `SavedLanguagesSpec`, `PhpDateSpec`, `FilterSpec` and `TidySpec` compare with saved answers.
