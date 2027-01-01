# Chains of API requests in the bots of mediawiki4s and scalawiki

Where one answer of the Action API feeds the parameters of the next request, read from the code of
this repository's bots and apps and of the legacy scalawiki's bots (`scalawiki-bots`,
`scalawiki-wlx`), on 2027-01-01, for [chaining in `mwx`](../superpowers/specs/2027-01-01-mwx-chaining-design.md).
The code was read, not run. About 37 chains were found here and 28 in scalawiki.

## In mediawiki4s

Paths are repository-relative; O is `bots/oversight/src/main/scala/…/bots/oversight/`, P
`bots/popular/core/src/main/scala/…/bots/popular/`, M `bots/metrics/core/…/metrics/reads/LiveReads.scala`.

| Bot | Chain (answer field, then the next request's parameter) | Kind | Batching | End |
|---|---|---|---|---|
| oversight | `usercontribs` `pageid`, then `prop=revisions` of the page, older and newer than a time (O `find/Finder.scala`, `site/WikiSiteReader.scala`) | page id | one chain per page | read |
| oversight | `recentchanges` `revid` and `old_revid`, then `action=compare` `fromrev`/`torev`, else `revids` content (O `find/FinderRun.scala`) | revision id | one compare per edit | read |
| oversight | history `revid`s and `parentid`s, then `compare` or `revids` (O `find/History.scala`) | revision id | one per revision | read |
| oversight | `logevents` (uploads) `logpage`, then `pageids` (O `find/Finder.scala`) | page id | by the limit | read |
| oversight | `User:` titles, then `allpages` `apprefix` with the prefix cut, `backlinks`, `search`, then the histories (O `find/FinderRun.scala`) | title, then page id | paged | read |
| oversight | deleted titles, then `alldeletedrevisions` `adrfrom`=`adrto`, prefix cut | title | paged | read |
| oversight | log titles, then `logevents` `letitle`, then hidden flags by `logid` | title, then log id | per title | read |
| oversight | revision `user`, then `list=users` groups, then the bots' revisions to `compare` | user, then revision id | by the limit | read |
| oversight | found revision and log ids grouped by their page, then `revisiondelete` (O `plan/PlannerSite.scala`, `site/WikiSiteWriter.scala`) | revision id, log id | at most the limit, per target | write, a confirmed plan, read back |
| oversight | deleted revision ids, then `alldeletedrevisions` of the target for their timestamps, then `revisiondelete` `type=archive` | revision id, then timestamp | per target | write, refused per item |
| oversight | `block`, then `logevents` of the block for its `logid`, then `revisiondelete` `type=logging` | log id | 1 | write, confirmed |
| oversight | page id, then content and timestamp, then `edit` with `baserevid` and `nocreate`; undo by revision, newest first | page id, revision id | 1, conflict retried | write, confirmed |
| oversight | `globaluserinfo` merged wikis, then `sitematrix`, then a reader per wiki (O `site/WikiCentral.scala`) | wiki | per wiki | feeds a block or lock |
| popular | page ids of the pageview dump, then `pageids` with `prop=info`, then the redirects' titles with `redirects` (P `Ranker.scala`, `WikiPageDirectory.scala`) | page id, then title | 500 a round, then the limit | read; one generator request could do it |
| popular | redirect targets (dump or `allredirects`), then `titles` with `redirects` | title | by the limit | read |
| popular | `recentchanges` and `logevents` titles, move targets from the log's params, then `titles` `prop=info` | title | paged | read |
| popular | ranked titles, then Wikidata `wbgetentities` by `sites` and `titles` (P `cards/DisplayNames.scala`) | title, then item, across wikis | by the limit | read |
| popular | card file names, then Commons `titles` (exists?), then `upload`, then the stash key's `upload` (P `publish/LivePublishing.scala`) | file name, `File:` added | 1 | write, `--confirm` |
| popular | read revision and timestamp, then `edit` with `baserevid`, else `createonly` | revision id | 1 | write, `--confirm` |
| topics | `projectpages` as a generator with `prop=pageprops` (`bots/topics/…/project/ProjectSource.scala`) | page, then item | paged | read; already a generator |
| metrics | `categorymembers`/`embeddedin` titles, then `titles` `prop=info` (M) | title, then page id | by the limit | read; one generator request could do it |
| metrics | page ids, then `logevents` `letype=create`, else per id `revisions` `rvdir=newer&rvlimit=1` | page id | one per page | read |
| metrics | page id, then its revisions in a period, then the `parentid`s not in the answer to `revids` | page id, then revision id | one history per page | read |
| metrics | files' text, author field, user link, then another wiki's siteinfo, then a user | title, then user, across wikis | per link | read |
| metrics | `prop=links` of `User:` titles, then `list=users` | title, then user, prefix cut | by the limit | read |
| metrics | names from the hashtag tool, then `list=users`, then `usercontribs` per account, then `revids` and their parents | user, then revision id | 50 texts at a time | read |
| metrics | names, then `usercontribs` of many users at once, split in halves on `baduser` | user | by the limit | read |
| metrics | `globaluserinfo` merged wikis, then `usercontribs` on each | user, across wikis | until the first hit | read |
| monument lists | revision and page id, then `prop=info` (still the newest?), then `edit` with `baserevid` (`apps/monument-lists/editor/wiki/pages.ts`) | page id, revision id | 1 | write by a person, stale check |
| monument lists | `rvstartid`/`rvendid` revisions, then `revids` content | revision id | up to 50 | read |

From outside the API: the popular bot's page views and redirect tables come from the dumps, the
metrics bot's page and user ids from the edit history files, the topics tool's graph from the dumps,
statements from SPARQL and projects from the replicas.

## In scalawiki

Paths are relative to the scalawiki repository.

| Area | Chain | Kind | Batching | End |
|---|---|---|---|---|
| wlx images | `categorymembers` or `embeddedin` as a generator with `rvprop=ids|timestamp`, compared with a CSV cache, then the changed ids to `pageids` with content and `imageinfo` (`scalawiki-wlx/…/ImageDbProvider.scala`, `ImageQuery.scala`) | page id, revision id as a change mark | 50, two in flight | read |
| wlx images | ids the sweep no longer lists, then bare `pageids` (missing means deleted) | page id | 50 | a report edit |
| wlx images | file text, credit template's name, then `titles=Template:{name}` content, then its user link | title, `Template:` added | 50 | read |
| wlx images | files without an author, then `imageinfo` `iiprop=user` for the first uploader | page id, then user | 50 | read |
| wlx authors | names from file pages, then `list=users`; those without an account, then `User talk:{name}` text, its redirect, then `list=users` again (`AuthorsStat.scala`) | user, `_` to space, first letter up; `User talk:` added | 50 | read |
| wlx lists | `embeddedin` generator with `rvprop=ids|timestamp`, then the changed titles' content (`MonumentDbProvider.scala`, `MonumentQuery.scala`) | title | 50 | read |
| wlx lists | `embeddedin` with `inprop=subjectid`, then per article `rvstart={date}&rvlimit=1` | talk page, then its article's id | one per id | read |
| wlx joins | Commons images joined with uk.wikipedia's lists by monument id, then each list page's revision and timestamp, then `edit` with `baserevid` (`ImageFiller.scala`, `ListUpdater.scala`, `PageUpdater.scala`) | id, then title, then revision | one page at a time | write, `--dry-run`, retried on a conflict |
| wlx reports | the image and monument databases, then pages titled by region or monument, then `edit`; charts uploaded | ids, then titles | one per page | write, `--dry-run` |
| wlx lists | monuments grouped by KATOTTH code, then new list pages | ids, then titles | one per page | write, no guard |
| MessageBot | `prop=links&plnamespace=2`, then `list=users` (emailable), then `usercontribs` per user, then a new section on `User_talk:{user}` or `emailuser` | title, prefix cut, then user | one request, not split | write, no dry run |
| GlobalContrib | `globaluserinfo&guiprop=merged`, then `usercontribs` on each wiki | user, across wikis | one per wiki | read |
| UserContribList | `allusers&auactiveusers`, then `usercontribs` per user | user | one per user | read |
| ArticleStatBot | `inprop=subjectid`, then the whole history per article | page id | one per id | read |
| CopyVio | `inprop=subjectid`, then `pageids` with `rvprop=ids`, then an external tool by `oldid` | page id, then revision id | one request, over the limit | read |
| CatScan | `categorymembers` of subcategories with `langlinks`, recursively | category title | one per category, cached | read |
| ShortLinksBot | a title on Commons, missing, then the same on uk.wikipedia | title, across wikis | one per line | read |

## What recurs

- **Values into one multi-value parameter** (`pageids`, `revids`, `titles`, `ususers`), 50 per
  request or 500 with `apihighlimits`, is the most common shape. scalawiki splits by hand, and two
  of its bots do not split and pass the limit.
- **One request per value**, where the parameter or the module takes one at a time: a history with
  `rvlimit` or `rvstart`, `compare`, `usercontribs` per user.
- **A value changed between the steps:** a prefix cut or added (`User:`, `File:`, `Template:`,
  `User talk:`), a talk page to its article (`inprop=subjectid`), a revision's `parentid`, a title
  through its redirects, names normalised.
- **Across wikis:** `globaluserinfo` to each wiki, Commons joined with uk.wikipedia, Wikidata labels
  by sitelink, a fallback from one wiki to another.
- **From outside the API:** dumps, replicas, CSV caches and values parsed from wikitext start about
  a third of scalawiki's chains; the WLX runs compare a cheap sweep with a cache and fetch only what
  changed.
- **Writes** end about a quarter of the chains in each. Every write of mediawiki4s is guarded (a
  confirmed plan, `--confirm`, `baserevid` and `starttimestamp`, refusals per item, a read back);
  two of scalawiki's write with no guard.
- **Generators** already cover most first steps (`categorymembers`, `embeddedin`, `links`,
  `search`, `projectpages`); four chains here could be one generator request but are two.
