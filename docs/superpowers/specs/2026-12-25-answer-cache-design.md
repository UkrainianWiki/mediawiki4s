# A cache of a wiki's answers

Status: approved by the owner on 2026-12-25.

## Why

`CLAUDE.md` lists it as a known gap that the library has no response cache. The metrics bot is the first
that needs one. It keeps its own answers (`CachedReads`), each already read into the bot's types, under the
number of the stored form (`Format`). Whenever the form or the meaning of an answer changes, the number
grows and everything is asked anew: it is 9 after a few days of work. The wiki's own answers do not
change with the bot, so kept as they came they outlive such a change.

The popular bot is not a user. Measured on 2026-12-25 (uk.wikipedia, November 2026, 25 articles, a rerun with
the views already on disk): 21 to 23 s, of which about 11 s are requests a cache could answer, and
those look on purpose at how the articles are now.

## Goals

- A program that repeats a read within a time it chooses gets the kept answer, without a request.
- The metrics bot asks nothing twice within a day because of a new version of the bot.
- A kept answer never changes who is logged in or what is reported as final, and never overwrites an edit.
  Editing through such a wiki is not meant: `wiki.pages.edit` and `save` would start from the kept page, and the
  wiki may refuse the edit as a conflict until the answer is too old. The scaladoc and the README say so.

Not goals: a cache for writes, a shared cache of several machines, following a wiki's changes.

## Approaches

1. **sttp's `caching-backend` below the pipeline, with rules for MediaWiki and a folder as its store**
   (chosen by the owner). Little code: sttp has the wrapper, and the rules and the folder are ours. It works for
   any `Wiki`. It helps only when the very same request is sent again.
2. The bot's `CachedReads` moved to the library. It keeps an answer for each page or person, so a changed
   list asks only for what is new, but it is written by hand for each kind of read, and a new form still loses all.
3. Nothing.

The metrics bot gets both layers: `CachedReads` stays above for changed lists, the new one is below it
for changed code.

## The module

`mediawiki4s-cache` (`cache/`, package `cache`), published, on `core` and sttp's `caching-backend` of the
same version. That brings jsoniter-scala and the slf4j API, which is why it is no part of `core`.

- `AnswerCache(folder, maxAge).over(backend)`: the backend to give to a `Wiki`. Synchronous only at first.
  `timed(read)` tells the age of what a read was given.
- `AnswerFolder`: sttp's `Cache` over a folder. One gzip file an answer, named by the SHA-256 of the key, written
  beside and moved into place, readable by the owner only (an answer may hold account names). It has the time
  just before it was asked for. One that does not read whole is as good as none.

### What is kept

sttp's default keeps nothing here: Wikipedia answers `Cache-Control: private, must-revalidate, max-age=0`.
So the rules are ours:

- Only a read: a GET, or a POST with the header `Promise-Non-Write-API-Action`, which the pipeline sends with every
  read that has a body and with no write or session action.
- Never a request with a parameter that `ApiRequest.isSecret` names, nor one whose action or `meta` it names
  (`centralauthtoken`, `tokens`), nor one about the session (`userinfo`, `authmanagerinfo`), nor `random`.
- Only a whole JSON object without `errors` or `error`: else a cut answer would be given to every retry.
- Only status 200 without the header `MediaWiki-API-Error`. MediaWiki answers an error with status 200 and that
  header (seen for `missingparam`, `maxlag` and a failed assertion).
- Only an answer whose type is JSON, and of it only the body: a kept `Set-Cookie` would put an old session back.

### The key

The endpoint and the parameters as sent, sorted, without `maxlag`. `assertuser` is among them, so accounts never
share an answer. A request with `assert` or an `Authorization` header and no `assertuser` is not kept, as nothing tells
whose it is. The User-Agent is not in the key.

### Listings of several answers

Each answer of a listing is kept by itself. When some have expired and some not, the listing is put together of
two times: a page that moved between them may be missing. No answer is older than `maxAge`, and the whole is no
worse than a listing read slowly. To be told in the scaladoc.

## In the metrics bot

- Below `CachedReads`, in the same cache folder. `MaxAge`, a day, counts from when the wiki answered, not from when an
  answer was read again, so nothing gets two days old. `--keep` keeps both.
- **The report's "not final" mark depends on the age of the oldest answer used.** A read answered by the new
  layer must therefore carry the time of the wiki's answer into `CachedReads` and `oldestRead`. A read runs on
  one thread, so the folder notes the oldest time it gave to that thread during the read.
- What the bot reads of a wiki's site info (its namespaces and how it writes titles) is left out of that age
  (`untimed`): with `--keep` it may be months old, and nothing counted is older for it.
- CentralAuth gives the time of the request for an account whose registration it does not know. The bot now tells it
  from a date by the time of the kept answer, not by the time of the run.
- The files of the edit history and the hashtag tool do not go through it: they have stores of their own.
- The run says nothing on the console through slf4j (`slf4j-nop`, as the topics tool has).

## Tests

Offline, on `ScriptedBackend`: a repeated read sends nothing; an error, a login, a token, a write and a read of another
account are never kept nor given; a kept answer restores no cookie; an expired or damaged file is asked anew.
For the bot: after another `Format` a run gives the same report without a request, and an activity counted from an
answer from before its end stays "not final".

## Measured

On 2026-12-26, a count of 2025 with eight rows of a register (Commons and one large Wikipedia), one run after
another; the edits came from the files of edit history, already downloaded:

| Run | Requests | Time |
| --- | ---: | ---: |
| nothing kept | 1,260 | 611 s |
| the bot's own form changed (its answers deleted, the wikis' kept) | 2 | 12 s |
| a rule changed, one that asks the wikis something else | 96 | 107 s |
| an activity's days changed | 4 | 122 s, most of it the history file read again |

The 2 requests ask the dumps site which files of edit history there are; the wikis were asked nothing. Without the new layer the second run would send
all 1,260 again. Its figures were the same as the first run's. In the last two runs the bot's own answers do
the work, as before. The wikis' answers took 12.1 MB on disk, the bot's own 1.4 MB.
