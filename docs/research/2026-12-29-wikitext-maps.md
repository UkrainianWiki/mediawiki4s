# What our renderer needs to show maps

Measured and read on 2026-12-29 for [the plan of maps](../superpowers/plans/2026-12-29-wikitext-maps.md): the tags `<mapframe>` and `<maplink>` of MediaWiki's extension Kartographer.

**In short:** the HTML of a map needs nothing from outside the page. Outlines, the place and the zoom that nobody gave, and the names on the map are all made by the map server or in the browser. What has to be exact is the id of a map's data, a SHA-1 of it as PHP writes it: the server finds the
markers and outlines of a picture by that id.

## How

- **The source:** [Kartographer, REL1_47](https://github.com/wikimedia/mediawiki-extensions-Kartographer/tree/f07cb83abaa84a4249204145085d597c3a790fa4) at commit `f07cb83`, with [MediaWiki's `FormatJson` and `Parser`](https://github.com/wikimedia/mediawiki/tree/192e4e69735d6fd20af799cb5a2397bfbd0cf1c3) at `192e4e6`. Read, not run.
- **Pages:** the 200 articles of [the note on Wikidata](2026-12-29-wikitext-wikidata.md), as our renderer gives them with items; and the 23,563 expanded texts of [the note on HTML](2026-12-28-wikitext-html.md) (21,913 articles and 1,650 lists), which were expanded without items, so the maps of most infoboxes are missing there.
- **The live wiki:** `action=parse` with `parser=legacy` of uk.wikipedia, six pages and five made-up texts, one request each.

## What real pages use

Of the 200 articles **58 (29%)** have a map. For 7 of them it is the only problem. 51 also have links to special pages; with those and the maps done, 52 would have none.

| In the 58 articles, one `<mapframe>` each | |
| --- | --- |
| Attributes | all have `width`, `height`, `zoom`, `latitude`, `longitude`, `align=center` and `frameless` |
| Outline of an area by its item (`geoshape`) | 48 |
| Line by its item (`geoline`) | 2 |
| One marker with a title (`Point`) | 8, one title goes through the parser |
| `<maplink>` | 0 |

- **All 58 have complete HTML without outside data.** In 50 the picture has an outline, which the map server fetches; in 8 it has a marker only.
- **The whole wiki:** 445,293 pages are in its category of pages with maps, 7 in that of broken maps ([dumps of 2026-12-01](https://dumps.wikimedia.org/ukwiki/20261201/)). About 200 templates, mostly infoboxes, make them through Lua modules, which we run already.
- **The wider sample:** 48 `<mapframe>` on 25 articles and 21 lists. The lists are those of nature monuments, with 14 to 239 markers and links in the markers' titles. 33 of the 48 texts are not strict JSON, 31 of them for a comma after the last item alone; 10 are empty; 3 take a map page of Commons (`page`); 5 give no place.
- **Other wikis** (uses, templates counted where they are called, those made by modules not seen): `<maplink>` 2,296,619 in German Wikipedia, 94,820 in German Wikisource, 29,551 in English Wikivoyage; `<mapframe>` 163,816 in Turkish and 20,010 in German Wikipedia.

## What the tags give

- **`<mapframe>`** is a link around a picture. With `frameless` it is that link alone, else a `<figure>` with a caption, which is wikitext. The picture's address is
  `{server}/img/{style},{zoom},{latitude},{longitude},{width}x{height}.png?lang=…&domain=…&title=…&revid=…&groups=…&parser=legacy`, with `a` for each number that nobody gave. A map without data has only `lang`. The link leads to `Special:Map` when the place is given.
- **`<maplink>`** is a link. Its words are `text` (wikitext), else the number or letter of the first marker with `-number…` or `-letter…` (1 to 99, A to Z, counted over the page), else the coordinates.
- **The data** is GeoJSON with [simplestyle](https://github.com/mapbox/simplestyle-spec). Comments and a comma after the last item are taken out. It is checked against [a JSON schema](https://github.com/wikimedia/mediawiki-extensions-Kartographer/blob/f07cb83abaa84a4249204145085d597c3a790fa4/schemas/geojson.json). Keys that begin with `_` are dropped.
  `title` and `description` are parsed as wikitext to finished HTML. Outside data becomes an address: `{server}/geoshape?getgeojson=1&ids=Q1,Q2`, or `api.php?action=jsondata` for a map page of Commons. Nothing is fetched while a page is parsed.
- **The id** of the data is `_` and the SHA-1 of the finished data as `json_encode` writes it, after the titles are HTML and the markers are numbered.
- **Beside the HTML:** the modules `ext.kartographer.frame`, `.staticframe` or `.link`, the style `ext.kartographer.style`, the variable `wgKartographerLiveData` with the data of the page's `<mapframe>`s, and two tracking categories. No page property.
- **Errors** are a `<div class="mw-kartographer-error">`. For data that does not fit the schema it lists every message of the library [justinrainbow/json-schema](https://github.com/jsonrainbow/json-schema): 23 lines for one missing key.

## The live wiki against REL1_47

- The markup of all eleven answers is what the source of REL1_47 gives, by reading: framed and frameless maps, one without data, one across the page, links with words, with coordinates, with a number and a letter, and three errors.
- **The id is understood.** All 8 ids in the variables of the live pages are the SHA-1 of the data beside them. For three articles (a marker, an area, a line) the id worked out from the tag alone is the live one. So is that of the form that `{{#statements:}}` writes, `_6292d7e9…`, that of a marker with a link in its title, and that of coordinates written `2.0` and `1.50`, which PHP writes `2` and `1.5`.
- **Wikimedia's settings** ([public](https://github.com/wikimedia/operations-mediawiki-config/blob/bdc5328e43ef047ec8518e1632be2169c9cfcc7b/wmf-config/InitialiseSettings.php)): the server `https://maps.wikimedia.org`; `KartographerStaticMapframe` on for Wikipedias, which changes only the module loaded; groups of maps and coloured numbers only on Wikivoyage and mediawiki.org.
- **Master** is 45 commits ahead of the branch. It makes a coordinate out of range an error, where 1.47 reads it as not given, and renames some messages. Which of it the live wiki has was not looked at.

## Who may show the pictures

[The terms of Wikimedia's maps](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use_for_Wikimedia_Maps) do not let services outside the Wikimedia projects use them, with allowances for tools that support the projects. [Other sites have to ask](https://wikitech.wikimedia.org/wiki/Maps/External_usage), and a request without a referrer is
prohibited. Copies of pictures are free under CC BY-SA 4.0 with attribution; downloading large areas is not allowed.

## Can the judge run it

By its source and settings, yes, without network. It needs MediaWiki 1.47 and JsonConfig, which the judge has, and `justinrainbow/json-schema`, which is in [MediaWiki's vendor for REL1_47](https://github.com/wikimedia/mediawiki-vendor/blob/141d10cac58cd820e2cb8f46d5c2ef8b0b17e68a/composer.json) (6.14.0). `$wgKartographerMapServer` has to be set, and `Map.JsonConfig` for map
pages of Commons, whose title alone is read. It was not started.

## Not verified

- Nothing of ours ran: no container, no code. That the image `mediawiki:1.47` has the library in its vendor folder is taken from the branch.
- No picture was asked of the map server.
- The counts are of Ukrainian Wikipedia; 29% of 200 articles is right to about 6 points.

## What came out (2026-12-29)

The renderer's maps against MediaWiki 1.47 with Kartographer at the commit above and a map server of a made-up address:

- **Real articles:** in all 58 the HTML of the map is MediaWiki's, byte for byte. Five of them, asked once each of uk.wikipedia, have the ids that we make.
- **Articles without any problem: 11 of the 58** now that links to special pages are there too (1 with maps alone; the 7 above were counted on a wiki without the extension GeoData, where the coordinates of an article end in an error of
  Lua). 43 have one problem, `<indicator>`, which the renderer does not support, and 4 that and `<timeline>`. Of the 54 without a `<timeline>` 40 are whole MediaWiki's page, byte for byte, but for the `<indicator>` and the links to special
  pages, which this comparison had cut out of MediaWiki's source. Of the 14 others 13 differ by properties of Wikidata that this wiki lacked or had without the addresses of identifiers, and one by the number in the class of an error of
  Lua, a known gap.
  The function `{{#coordinates:}}` itself was given to both sides as one that prints nothing. **The renderer does not have it, so on a live wiki only 5 of the 58 articles
  show their map today:** in the other 53 the template that holds the map also calls `{{#coordinates:}}`, and is shown whole as it is written, with the problem `NoFunction(coordinates)`. That function is needed next for these articles. It came the same day, with `<indicator>`: [what the 200 articles then gave](2026-12-29-wikitext-wikidata.md).
- **Made-up pages:** of 581 saved cases 580 are equal, and of 5,000 random pages with maps 4,999. The one case is in [the list of decisions](../../wikitext/html/DECISIONS.md), the one page has only the list of errors otherwise.
- **The schema:** for 4,000 random data the same is right and wrong as in MediaWiki.
- **Time:** a list with 239 markers (107 kB of expanded text) becomes HTML in 77 to 88 ms, 54 to 61 ms without its maps; warm, the medians of 40 in each of three runs,
  on a computer with much other work (load average 20). So the maps of such a list take about 20 to 35 ms, and the whole figures are too high for a quiet computer.
