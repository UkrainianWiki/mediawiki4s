# Poems and pages of disambiguation: a short design

Approved by the owner on 2026-12-31, with its approach.

## Why

Two agents that tried the wikitext modules' documents planned `<poem>` and a field of `mw.title` that an extension adds. Both are real gaps, and the second is a silent one: `mw.title.new(…).isDisambiguationPage` is `nil` in our Lua, without a problem.

| What | Use, by `parser-features/use/` (dumps of 2026-12-01), pages that have it themselves or by a template |
|---|---|
| `<poem>` | frwikisource 107,241, enwikisource 43,088, hewiki 20,044 (4.9% of its pages), enwiki 15,537, bnwikisource 11,542 (49%), ukwikisource 10,513 (2.6%), ukwiki 1,138 |
| pages of disambiguation | ukwiki 87,777, of which 13 have the switch in their own text: the others have it from a template |
| `isDisambiguationPage` | 2 of 3,492 Ukrainian modules looked at |
| the class `mw-disambig` | the last difference of 1 or 2 of 100 real pages ([the HTML's measurements](../../research/2026-12-28-wikitext-html.md)) |

## Goals

- `<poem>` gives the HTML of MediaWiki 1.47's extension Poem, whatever stands in it.
- A link to a page of disambiguation, or to a redirect to one, has the class `mw-disambig`.
- `isDisambiguationPage` gives MediaWiki's answer and counts as its expensive call.
- What nobody knows is a problem and never a silent `nil` or a missing class.

Not goals: `mw.language:formatDuration`; the fields `pageImage` and `pageAssessments`, which become problems; Parsoid's HTML of a poem.

## Approaches

**Poem.** One sensible way: do in Scala what `Poem.php` does (90 lines), and let the text go through the steps that each text of a tag goes through. Writing the lines as HTML by ourselves would lose templates, footnotes and links in poems.

**Who knows what a page of disambiguation is.**

1. *A new question of `PageSource`* (chosen): `disambiguations(titles)`, which knows nothing unless a source says otherwise, as `protections` and `revisions` do.
2. A new case of `LinkedPage`: it would break every source that callers wrote, and a redirect may be one too.
3. Reading the pages' texts: wrong for 87,764 of 87,777 pages of the Ukrainian Wikipedia, whose switch comes from a template.

**How `LiveWiki` knows.** By `inprop=linkclasses` of the `prop=info` that it asks for the links anyway: no request more, and the wiki has followed redirects already. `prop=pageprops` would do neither.

## Decided

- A wiki has Disambiguator when `siteinfo` lists the switch `disambiguation`. Without it nothing is asked, links have no class and the field is `nil`, as in MediaWiki.
- When a source does not know, a module's call stays as it is written with `PageNotKnown`, and of the links **one** problem a page is told, not one a link.
- Unknown fields of a title stay `nil`; `pageImage` and `pageAssessments` ([a design of their own](2026-12-31-title-fields-design.md)), the other two that Wikimedia's extensions add among those looked at, are `NoLuaFunction`.
- Two pull requests, `<poem>` first. Work starts when the pull request of the shorter wikitext documents is merged, since both change the same files.

## Left to the builder

The names of private classes, the texts of the cases, and how the judge's wiki is given its pages of disambiguation.
