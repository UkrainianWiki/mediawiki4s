# Who would use a server that answers `action=parse`

Read on 2026-12-29 for [the plan of the renderer's API](../superpowers/plans/2026-12-29-wikitext-api.md): the source of the tools, at the head of their main branches, and MediaWiki's at `REL1_47`. No tool was run.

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
| [mwn](https://github.com/siddharthvp/mwn) | `text` or `page`, `contentmodel=wikitext`, `disablelimitreport`, `disableeditsection`, `formatversion=2` | `meta=tokens\|siteinfo\|userinfo` | `apiUrl` |
| [Wikipedia](https://github.com/goldsmith/Wikipedia) and [pymediawiki](https://github.com/barrust/mediawiki) for Python | `page`, `prop=text` and others | `query` for most of their work | a variable |
| Morebits, the library of [Twinkle](https://github.com/wikimedia-gadgets/twinkle), read in another wiki's copy, and gadgets like it | `prop=text\|modules`, `pst`, `preview`, `text`, `title`, `section=new`, `sectiontitle`, `uselang`, `useskin` | nothing | the wiki that they run on |
| [Wikitext for VS Code](https://github.com/Frederisk/Wikitext-VSCode-Extension) | a preview by POST: `text`, `title`, `pst`, `disableeditsection`, `contentmodel`, `prop=text\|displaytitle\|categorieshtml` and, if set, `headhtml` | a login, if set | host and path |
| [mws-preview](https://github.com/belonesox/mws-preview-code-extension) for VS Code | `prop=text\|modulestyles`, `contentmodel=wikitext`, `formatversion=1` | nothing | `api_url` |
| [mwoffliner](https://github.com/openzim/mwoffliner) | [below](#mwoffliner) | [below](#mwoffliner) | `--mwUrl`, `--mwActionApiPath`, `--mwModulePath` |

[WikiExtractor](https://github.com/attardi/wikiextractor) and [wikitextprocessor](https://github.com/tatuylonen/wikitextprocessor) work on dumps and expand templates by themselves. They call no API: their users would take the library, not the server.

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

What its issues tell of failures: rate limits on pictures ([#1750](https://github.com/openzim/mwoffliner/issues/1750)), a wait between pictures that grew to about ten hours ([#2572](https://github.com/openzim/mwoffliner/issues/2572)), limits that come as an answer of status 200 ([#2151](https://github.com/openzim/mwoffliner/issues/2151)). How long a whole Wikipedia takes, and whether pages or pictures take longer, none of the pages read says.

So a server of ours would take the pages off the wiki: their text from a dump, no limits, as many at once as the computer has cores. It would do nothing for the pictures. Kiwix's own idea to take Wikimedia's HTML dumps [was closed](https://phabricator.wikimedia.org/T329779); the comments there miss styles, scripts and media in them.

**It has to wait for Wikidata.** Of 23,563 Ukrainian pages [17,484 have a module that asks Wikidata](2026-12-27-wikitext-lua.md#what-real-pages-need-that-is-not-here), and 5,612 are whole without it. Until then only pages without a problem could be ours, and the others would have to be asked of the wiki.

## MediaWiki's tests

- **[`tests/api-testing/action/Parse.js`](https://github.com/wikimedia/mediawiki/blob/REL1_47/tests/api-testing/action/Parse.js)**, 14 cases, runs against any address ([how](https://www.mediawiki.org/wiki/MediaWiki_API_integration_tests)). Its set-up makes an account and saves pages, which a server that only reads refuses, so a test server has to keep accounts and edits in memory. One case asks for `parser=parsoid`.
- **[`ApiParseTest.php`](https://github.com/wikimedia/mediawiki/blob/REL1_47/tests/phpunit/includes/Api/ApiParseTest.php)**, 62 functions, runs inside MediaWiki only. Its cases can be asked of a MediaWiki and of us, and the answers compared. Some have no meaning here: PHP hooks, hidden revisions, Parsoid.
- `expandtemplates` has no test of its own there.
- **`parserTests`** run already (`ParserTestsSpec`). 140 stand in the table of those that do not pass: 63 for a tag that is not supported, 58 for a call, 14 for pictures, 3 for anchors, 2 others.
