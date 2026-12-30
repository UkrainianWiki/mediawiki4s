# Image maps, timelines and sizes on real pages

Measured on 2026-12-30 for [the plan of image maps, timelines and sizes](../superpowers/plans/2026-12-30-wikitext-image-maps-timelines-sizes.md).

**In short:** of 200 random articles of Ukrainian Wikipedia 199 have no problem now, 187 before. Every image map compared is MediaWiki's to the byte, and every timeline that of the live wiki.

## How

- **The judge** of image maps and sizes is MediaWiki 1.47.1 in a container, with [ImageMap](https://www.mediawiki.org/wiki/Extension:ImageMap) of its image, the templates and modules of Ukrainian Wikipedia's [content export of 2026-12-01](https://dumps.wikimedia.org/other/mediawiki_content_current/) and the items of the 200 articles. No file is there: both sides got the same made-up sizes.
- **The judge of timelines** is uk.wikipedia itself, since the image has no EasyTimeline and 1.47's makes other pictures: `action=parse` of the same revision, one request a second, and whether `upload.wikimedia.org` has the picture. Compared is the element of the timeline, with the server's address put in the place of the example's.
- **Our page** is made of the same texts, with the items that the judge has.

## The 200 articles of [the note on Wikidata](2026-12-29-wikitext-wikidata.md)

| | Before | Now |
| --- | ---: | ---: |
| Without a problem | 187 | **199** |
| of these the whole page the judge's, to the byte | 183 | 190 of 194 |

- Of the 199, five have a timeline, which the judge lacks. So their whole pages were not compared, only the timelines, with the live wiki: the same.
- The four that differ do so by the number in the class of an error of Lua alone, as before.
- The last one lacks the message `Wikibase-SortedProperties`, a page of the wiki that the test did not give.
- Five articles have an image map, two of them only a picture that is one link, and all are the same.

## More pages with image maps and timelines

| | Pages | The same |
| --- | ---: | ---: |
| Articles of ukwiki with `<imagemap>` in their own text (70 of all 91) | 70 | the maps of all 70 |
| Articles of ukwiki that call a template that has one (of 26,156) | 30 | the maps of all 30 |
| Articles of ukwiki with `<timeline>` (of 1,592) | 40 | 40 of 42 timelines, and the other two (below) |

- **The 100 articles with image maps** have 70 `<map>`s with 928 areas; the others show a picture that is one link, or the message of an error. 92 of the pages are the judge's to the byte. The other 8 have a tag or a function that we lack: `<math>` (4), `<timeline>` (2, not looked for here), `<syntaxhighlight>`, `<poem>` and `{{PAGESINCATEGORY:}}`.
- **The two timelines that differ** came out of the wiki's cache, with a PNG picture of an older EasyTimeline. The same texts sent to the wiki anew give the address that we have.
- **All 47 pictures** of the timelines compared were there. Only one has links, so what a file of areas may hold is known from made-up texts more than from pages.

## Crimean Tatar Wikipedia

The plan expected image maps on two thirds of its pages. **They are not there:** 67% of the pages call `Şablon:Location map+`, which has `{{#tag:imagemap}}` in a branch that only a parameter `areas` reaches, and no article gives it. In the
[dump of 2026-12-01](https://dumps.wikimedia.org/crhwiki/20261201/) one template alone makes an image map on articles, `Şablon:Küneş sisteması`, on 13 of them. All 13 maps, with 312 areas, are the judge's. For the same reason the share of pages
that [the table of features](../parser-features.md) gives for `imagemap` on this wiki counts calls that do nothing.

## Time

The longest monument list (282,000 characters, 984,000 of HTML) has neither tag. Warm medians of five runs in turn: 0.77, 0.79, 1.03, 1.33 and 1.34 s now, 0.85, 0.90, 0.90, 1.11 and 1.64 s before, with much other work on the computer. The difference is within the noise. "Now" has
the rules of all languages (#215) too.
