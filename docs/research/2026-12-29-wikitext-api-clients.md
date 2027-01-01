# Who would use a server that answers `action=parse`

Read on 2026-12-29 for [the plan of the renderer's API](../superpowers/plans/2026-12-29-wikitext-api.md): the source of the tools, at the head of their main branches, and MediaWiki's at `REL1_47`. No tool was run for that; what three of them did with the server is [below](#tried-with-the-server).

## In short

- **The two actions alone serve hardly any tool.** Pywikibot, mwclient, mwn and mwoffliner ask `action=query` first (`meta=siteinfo`, often with `userinfo` and `tokens`), so a server that refuses `query` stops them before the first page.
- **The monument lists editor calls neither action today.** It would get a new part: a preview of a list or a row that is not saved yet. The same request works with the wiki's own API, so the preview does not have to wait for a server.
- **mwoffliner, which makes Kiwix's files, would gain the most, and needs the most.** It asks for one page at a time from the live wiki. Until modules can read Wikidata, three of four Ukrainian articles would come out with a call left as it is written.
- **MediaWiki's tests of these actions** are 14 cases over HTTP and 62 in PHP. The first can be run as they are against a server of ours that keeps edits in memory; the second have to be carried over.

## The tools

| tool | what it asks of `parse` or `expandtemplates` | what it asks first | its address |
| --- | --- | --- | --- |
| [Pywikibot](https://github.com/wikimedia/pywikibot) | `expandtemplates` with `text`, `title`, `prop=wikitext`, `includecomments`; `parse` with `page`, read in the form of `formatversion=1` (`text['*']`) | `meta=siteinfo`, `userinfo` | a family file |
| [mwclient](https://github.com/mwclient/mwclient) | both, by POST | `meta=siteinfo\|userinfo` | host and path |
| [mwn](https://www.npmjs.com/package/mwn) | `text` or `page`, `contentmodel=wikitext`, `disablelimitreport`, `disableeditsection`, `formatversion=2` | `meta=tokens\|siteinfo\|userinfo` | `apiUrl` |
| [Wikipedia](https://pypi.org/project/wikipedia/) and [pymediawiki](https://pypi.org/project/pymediawiki/) for Python | `page`, `prop=text` and others | `query` for most of their work | a variable |
| Morebits, the library of [Twinkle](https://github.com/wikimedia-gadgets/twinkle), read in another wiki's copy, and gadgets like it | `prop=text\|modules`, `pst`, `preview`, `text`, `title`, `section=new`, `sectiontitle`, `uselang`, `useskin` | nothing | the wiki that they run on |
| Wikitext, an extension of VS Code | a preview by POST: `text`, `title`, `pst`, `disableeditsection`, `contentmodel`, `prop=text\|displaytitle\|categorieshtml` and, if set, `headhtml` | a login, if set | host and path |
| mws-preview, another | `prop=text\|modulestyles`, `contentmodel=wikitext`, `formatversion=1` | nothing | `api_url` |
| [mwoffliner](https://github.com/openzim/mwoffliner) | [below](#mwoffliner) | [below](#mwoffliner) | `--mwUrl`, `--mwActionApiPath`, `--mwModulePath` |

[WikiExtractor](https://pypi.org/project/wikiextractor/) and [wikitextprocessor](https://pypi.org/project/wikitextprocessor/) work on dumps and expand templates by themselves. They call no API: their users would take the library, not the server.

## The monument lists editor

Its `WikiApi` (`apps/monument-lists/editor/wiki/api.ts`) reads with `action=query` and saves with `action=edit`, in the form of `formatversion=2`. What it calls a preview is the list of edits, not a picture of the page.

- `parse` with `text`, `title`, `prop=text|modulestyles`, `disableeditsection`, `disablelimitreport` and `preview` gives what it needs, from the wiki or from our server alike.
- One row took MediaWiki 0.05 s, so a row can be asked of the wiki. A whole long list is where our server helps: the longest takes it [152 ms](2026-12-28-wikitext-html.md).
- As a gadget it runs on the wiki's page over https. Whether a browser lets that page ask a server on the same computer depends on the wiki's content security policy and on the browser's own rules for local addresses. **This was not tried.** On the editor's own site (its stage 2) the question does not arise.

## mwoffliner

Version 2.1.2-dev0. It has [only this renderer](https://github.com/openzim/mwoffliner/blob/main/Changelog) since 2.0.0.

- **For each page** one `action=parse`: `prop=modules|jsconfigvars|headhtml|text|displaytitle|subtitle|categorieshtml`, `usearticle`, `disabletoc`, `disableeditsection`, `disablelimitreport`, `redirects`, `useskin`, `formatversion=2`, `maxlag=5`.
- **Before that** `meta=siteinfo|allmessages` with `list=gadgets`, and `action=query` for all pages, 50 at most a request, with `prop=info|redirects|revisions|categoryinfo|pageprops|categories` and `coordinates`.
- **Beside that** `load.php` for styles and scripts, and the pictures from their own host.

By default one worker waits 100 ms between pages, which is 2.8 hours of waiting alone for 100,000 pages, before any answer's own time. A failed request is asked again up to ten times, for about 6 minutes.

### Why Kiwix's files are old

- **Each wiki is made once a quarter**, not once a month, [since November 2025](https://github.com/openzim/zim-requests/issues/1586): the 46 longest builds, the Ukrainian Wikipedia among them, needed 5.1 machines, and there are 4 for Wikimedia's wikis.
- **A build takes days, and one that fails begins anew.** The Ukrainian Wikipedia in 2026, by [the farm's own record](https://farm.openzim.org/recipes/wikipedia_uk_all):

| begun | ended |
| --- | --- |
| 23 April | done after 6 days |
| 22 July | cancelled after 8 days |
| 30 July | cancelled after 14 days |
| 28 October | failed after 5 days |

- [The full Russian one](https://github.com/openzim/zim-requests/issues/1881) had not been made for a year by August 2026. The shortest version of the English one took [6 days and 20 hours](https://github.com/openzim/mwoffliner/issues/2393).

**The text is the slow part.** [The October build](https://api.farm.openzim.org/v2/tasks/7a92f55a-3c19-4af1-930a-5e47cc47c2d9) makes three files, one after another: introductions, articles without pictures, articles with pictures. The first two took 4 days and 19 hours, for 1,838,971 pages. Then it began to download the same pages again for the third. It used 17% of one core on average, so it mostly waited. In April [all three](https://api.farm.openzim.org/v2/tasks/f5c379a4-8e6f-447d-936b-b8b0de72252a) took 6 days and 6 hours, with 1,418,534 pages and 2,294,396 other files.

**Not every failure is the wiki's.** The October build ended because a call on the build machine itself timed out. The file without pictures, 12.8 GB, was ready and was not uploaded. Other failures in the issues are about pictures: rate limits ([#1750](https://github.com/openzim/mwoffliner/issues/1750)), and a wait between them that grew to about ten hours ([#2572](https://github.com/openzim/mwoffliner/issues/2572)).

### What a server of ours would change

- Pages come from a dump: no limits, no waiting, as many at once as the computer has cores. How long 1.8 million pages would take us is not measured yet.
- Nothing changes for pictures, the search index, the upload or a machine that fails. **So the version without pictures is where to begin.**
- Kiwix has another way in sight: Wikimedia Enterprise's HTML, which needs no rendering. [A study was agreed in May 2025](https://github.com/openzim/mwoffliner/issues/1777) and no result is told there; [Wikimedia's task for it](https://phabricator.wikimedia.org/T329779) was closed. They should be asked before much is built for them.

**It has to wait for Wikidata.** Of 23,563 Ukrainian pages [17,484 have a module that asks Wikidata](2026-12-27-wikitext-lua.md#what-real-pages-need-that-is-not-here), and 5,612 are whole without it. Until then only pages without a problem could be ours, and the others would have to be asked of the wiki.

## MediaWiki's tests

- **[`tests/api-testing/action/Parse.js`](https://github.com/wikimedia/mediawiki/blob/REL1_47/tests/api-testing/action/Parse.js)**, 14 cases, runs against any address ([how](https://www.mediawiki.org/wiki/MediaWiki_API_integration_tests)). Its set-up makes an account and saves pages, which a server that only reads refuses, so a test server has to keep accounts and edits in memory. One case asks for `parser=parsoid`.
- **[`ApiParseTest.php`](https://github.com/wikimedia/mediawiki/blob/REL1_47/tests/phpunit/includes/Api/ApiParseTest.php)**, 62 functions, runs inside MediaWiki only. Its cases can be asked of a MediaWiki and of us, and the answers compared. Some have no meaning here: PHP hooks, hidden revisions, Parsoid.
- `expandtemplates` has no test of its own there.
- **`parserTests`** run already (`ParserTestsSpec`). 140 stand in the table of those that do not pass: 63 for a tag that is not supported, 58 for a call, 14 for pictures, 3 for anchors, 2 others.

## Tried with the server

On 2026-12-29, the server (`wikitext-server --wiki uk.wikipedia.org`) against the Ukrainian Wikipedia itself (MediaWiki 1.48.0-wmf.9), the same requests to both.

- **Pywikibot 11.10.0, mwclient 0.11.0 and mwn 3.0.3 work with nothing changed but the address.** Pywikibot asks `action=paraminfo` first, so that is passed on too. The expanded text and the HTML of a short text were the same. In a whole article three things differed, all from extensions of the wiki: VisualEditor's second link for editing a section, the class of links to disambiguation pages, and the links to other languages with the number of the item, which come from Wikidata.
- **100 monument lists, drawn at random of 1,560: 94 are the same page** once parsed, by the same revision. Left out of the comparison: what Wikimedia's extensions add to headings (DiscussionTools), to addresses of pictures and links, and the size of the original beside a picture. The other six: two with TIF pictures, which are not supported, two that lead to the wiki's own page for uploads, and two whose `ISBN` leads to the local name of the special page.
- **Lists beside the text**: links, pictures and sections were the same in all 100; categories in 94 (six lack one that MediaWiki adds for its own upkeep, or its being hidden); addresses in none, since the wiki leaves those to Commons out (`$wgExternalLinksIgnoreDomains`). Templates differed in six, where a module reads the text of its own page. That was a fault here, and is mended.
- **Time**: 30 of these lists, one after another, took 0.44 s in the middle and 1.04 s at most once their templates were known, the text of the list asked of the wiki each time; 1.77 s and 8.89 s the first time.
