# The other two fields of a title: a short design

It goes on from [poems and pages of disambiguation](2026-12-31-poem-disambiguation-design.md), which makes `pageImage` and `pageAssessments` a problem. Here they get their answers.

## Why

They are the last two fields that extensions of Wikimedia's wikis add to `mw.title` among those looked at. **They are rare.** Modules that name each, by the wikis' own search on 2026-12-31 (their sandboxes and tests included):

| Field | en | fr | zh | uk, tr, ar, hu, de |
|---|---|---|---|---|
| `isDisambiguationPage`, for comparison | 5 | 0 | 4 | 1 (ar) |
| `pageAssessments` | 3 | 1 | 2 | 0 |
| `pageImage` | 0 | 0 | 2, both sandboxes | 0 |

`Module:Page assessment raw` of the English Wikipedia is on 4 pages, `Module:Avancement article` of the French one on 3. So the gain is that nothing of `mw.title` is left out, not that more articles come out right.

## Goals

- `mw.title.new(…).pageImage` is the file's title with the wiki's own prefix, or `nil`.
- `mw.title.new(…).pageAssessments` is a table by project, each with `class` and `importance`.
- Both count as MediaWiki's expensive call, and what nobody knows stays a problem.

Not goals: choosing a page's image by ourselves from its text; reading `{{#assessment:}}` into assessments; the dumps as a source of either.

## Approaches

**Where the image comes from.** The binding `PageImages` is there already, so `LiveWiki` asks `prop=pageimages`. Reading `page_image` from `prop=pageprops` would need a second rule for which of its two properties counts.

**Where the assessments come from.**

1. *A set of its own for the generator, recorded from the English Wikipedia* (proposed): `prop=pageassessments` becomes a typed binding of `mediawiki4s-ext-wikimedia`, as any other. By the rule for generated code it takes a pull request more.
2. A line in the set `wikimedia`: that is recorded from Commons, which does not have the extension.
3. A request made by hand: no binding, against the code style.
4. Leaving `pageAssessments` a problem: honest too, and the cheapest. **Worth considering**, by the numbers above.

## Decided

- `PageSource` gets one question for each, which knows nothing unless a source says otherwise.
- A wiki has PageAssessments when it has the function `assessment`; without it the field is `nil` and nothing is asked. PageImages adds no word to a wiki, so there the source decides: `LiveWiki` answers "no image" for a wiki without it, where the binding fails with `ModuleUnavailable`.
- Three pull requests after that of the pages of disambiguation: the image; the generated set; the assessments. Each is merged only with the owner's word for it.

## Known gaps it leaves

- MediaWiki gives no image when the file of the page's image has been deleted since; the API does not tell, so ours is given.
- An assessment is on the talk page everywhere but in the English Wikivoyage, which no answer of the API tells. Only the list of templates that a page uses is touched.
