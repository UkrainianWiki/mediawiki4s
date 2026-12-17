# Oversight bot: cleaning up personal data posted across wikis

Status: approved and planned ([the plan](../plans/2026-12-12-oversight-bot.md)), built on the branch `bots-oversight`, started from the Project 5 tip; the plan's decisions are recorded below ("Decisions of the plan"). Operator's guide: `bots/README.md`.

## Intent

An account posts someone's personal data (home address, real name, an insult) on one wiki or on
many. Each wiki reacts differently, and every reaction spreads the data further:

- admins revert, and the revert summary quotes the account name;
- a welcome or warning bot creates `User talk:{name}`, so the page title carries the name;
- an admin hides the edit only to the admin level;
- an unaware user edits the page and keeps the text in the current revision;
- someone reports the vandalism on a noticeboard and quotes it there.

Cleaning this up by hand takes about an hour on a private computer: find every copy on every wiki,
lock the account, hide its name, and suppress exactly the revisions, summaries and log entries that
still carry the data, without touching the versions where it is already gone. Each attack differs:
sometimes the name is merely nonsense, sometimes it is the insult or carries the data itself;
sometimes the edits carry personal data and sometimes not.

The bot turns that hour into a run of a few minutes: the operator gives the account and the
sensitive strings, the bot finds every copy, shows a plan, and on confirmation acts, verifies and
reports what it could not do.

Who runs it: a steward (global rights: lock and hide the global account, suppress on every wiki) or
a local oversighter (suppression on one wiki, or a few). The vandal may be cross-wiki or local. The
bot supports all four combinations.

## Goals

1. Find every visible copy of the sensitive strings left by one attack, on every wiki where the
   account exists: in page text (current and historical revisions, deleted revisions), in edit
   summaries, in log comments and log targets, and in page titles.
2. Stop the account: a global lock with the name hidden (steward), or a local block with `hidename`
   where the operator holds `hideuser`; a name that is not sensitive gets a lock or block without the
   hide.
3. Suppress exactly the items that still carry a string, each with the parts it needs (text,
   summary, author, log target), and nothing else.
4. Save a clean current revision first where the current text still carries a string, because the
   current revision's text cannot be hidden.
5. Verify the result as an anonymous reader would see it, and report every item left undone.
6. Hand off what the operator cannot do (another wiki's oversighters, stewards, the AbuseFilter log)
   as a list of ids that carries none of the strings.
7. Be rerunnable: a second run, with more strings or after the vandal struck again, shows only what
   is still visible.

## Non-goals

- A web interface. It comes later, local or hosted, on the same planning module (see Structure).
- Searching beyond one attack: fuzzy or paraphrased quotes, other accounts of the same person
  (sockpuppets, CheckUser), IP edits. The operator adds strings or accounts and runs again.
- Hiding AbuseFilter log entries: there is no API for it (only the form behind
  `Special:AbuseLog/hide`); they are handed off.
- Wiki dumps or Wiki Replicas (Toolforge SQL): the bot reads only the live API, from the operator's
  machine.
- Reports to stewards or oversighters sent by the bot: it prints the hand-off list; the operator
  sends it.

## Anti-goals (a failure even if it works)

- A sensitive string written anywhere it outlives the run: a file, a log, an exception message, a
  test fixture, the saved plan, the hand-off list, an edit summary of the bot's own clean edit.
- Suppressing a revision that no longer carries the data, or hiding more than an item needs (an
  innocent editor's name, a clean summary).
- A clean edit that throws away other people's later work silently.
- Any action without the operator's confirmation of the plan it belongs to.
- Leaving any copy in the window unswept to save requests: the task is to clean all of it, not a
  share of it (owner's correction, 2026-12-12). Load is handled by pacing, never by a cap.
- Load a wiki would object to: parallel requests or writes to one wiki, requests that ignore `maxlag`.

## Constraints

- The repository's rules (CLAUDE.md): no personal data in the repository; neutral test data
  (`ExampleUser`, `ExampleVandal`, a made-up address such as `1 Example Street`); credentials only
  from the environment; no test writes to or logs in to a real wiki; the private-strings check.
- The library's rules: every request through `Wiki`; typed bindings in the house shape; raw requests
  (`wiki.request`) only where a binding cannot exist (none is expected).
- The sensitive strings are entered with the terminal's echo off (as a password is) or read from a
  file the operator names; the bot holds them in memory only.
- On screen, a match is shown masked by default (`…street ████████ 12…`), revealed only on request:
  the operator may not be alone.
- The User-Agent carries the operator's contact (`MEDIAWIKI4S_USER_AGENT`); a Wikimedia host without
  one is refused, not warned about, because the bot writes.
- Wikimedia keeps recent changes for 30 days (`$wgRCMaxAge`); an older window is read from every
  revision (`list=allrevisions`) and every log entry instead (see "Decisions of the plan").
  CirrusSearch indexes current text only, with a lag of minutes. No API searches summaries or log
  comments.
- `revisiondelete` takes at most 50 ids per request (500 with `apihighlimits`); the current
  revision's text is refused per item (`revdelete-hide-current`), its summary and author are not;
  setting only the suppression bit is refused (`revdelete-only-restricted`).
- `block` with `hidename` needs `hideuser`, an infinite sitewide block, and at most 1000 local edits
  (`$wgHideUserContribLimit`); `setglobalaccountstatus` with `hidden=suppressed` needs
  `centralauth-suppress` and at most 1000 global edits, and skips a wiki that already holds a local
  block (`ipb_already_blocked`).
- **Feasibility gate (unknown, decided by a test before any build task):** whether Wikimedia lets
  the suppression and lock rights through a bot password or an OAuth 2 owner-only token, and with
  which grants. See "Login" below.

## Approaches

### Where it runs (decided)

1. A command-line program on the operator's computer. **Chosen** for the first version: credentials
   and strings stay on that machine, it builds directly on the library, it can be tested now.
2. A web tool on Toolforge, usable from a phone. Later: it needs the OAuth 2 authorisation-code flow
   (a known gap of the library) and a shared server would hold the victim's data during a run. The
   planning module is kept free of the console so a web front, run locally or hosted, can reuse it.

### How the copies are found (decided: both)

History cannot be searched, so it has to be read. Three ways were weighed:

1. **Follow outward from the vandal**: their edits, deleted edits and logs; their user and talk pages
   and what links to them; pages whose summaries or current text match; then read each such page's
   history from the first vandal edit on, as diffs. Fast and polite; misses a quote on an unrelated
   page that neither links nor still holds the text.
2. **Read everything in the window**: every edit and log entry since the first vandal edit, with the
   diff of every edit. Complete for 30 days; hours and an objectionable load on a large wiki.
3. **Both** (chosen): approach 1 on every wiki, plus a full sweep of every summary, log comment and
   title in the window on every affected wiki (500 rows a request, cheap), plus a full diff sweep of
   the window on every affected wiki, every edit in every namespace, with no budget (owner's
   correction: an earlier draft capped it at 2000 diffs and swept only the report namespaces past
   that). Reads within one wiki are sequential and honour `maxlag`, so a large wiki takes longer
   rather than being swept in part. This covers every case listed under Intent.

### Who acts (decided: both kinds of operator)

The bot reads the operator's rights on each wiki (`meta=userinfo`, `uiprop=rights`, and on the
central wiki the CentralAuth rights) and plans only actions those rights allow; the rest goes to the
hand-off list.

## Design

### A run

1. **Input.** Target wikis (default: every wiki where the global account is attached,
   `meta=globaluserinfo&guiprop=merged`, plus its unattached local accounts; or a list given by
   hand); the account name and its level (below); the strings (hidden input or a file).
2. **Stop first (optional, confirmed on its own).** The lock (and hide, when the name is sensitive)
   or the local blocks can be applied at once, before the search, so the account cannot keep editing
   while the bot reads. The hide changes nothing the search needs: the operator's rights still see
   the hidden items.
3. **Find.** Per wiki, every wiki at once by default (owner's decision, 2026-12-12: the limits are
   mostly per wiki), sequential within one wiki:
   - seeds: `usercontribs`, `deletedrevisions`/`alldeletedrevisions` by the account, `logevents` by
     the account and with the account's user and talk pages as target, `abuselog` by the account;
   - followed pages: the seeds' pages, `User:{name}` and `User talk:{name}` and their subpages, pages
     linking to them (`backlinks`), pages whose title matches, pages from window rows whose summary
     matches, and pages whose current text matches the account name in the wiki's search when the
     name is not sensitive (the strings themselves only with the operator's explicit opt-in, see
     "Search" below);
   - window sweep: `recentchanges` since the first seed (summaries, log comments, titles; log
     targets), and the diff sweep of the affordable namespaces;
   - for each followed page, its revisions since the first seed (and deleted revisions), deciding per
     revision whether its text, summary or author carries a string.
4. **Plan.** Per wiki: the stop action; the clean edits (each shown as a masked diff); the
   suppressions grouped into requests (`revisiondelete` per type and target, at most the wiki's id
   limit); hand-offs, among them the pages whose title carries a string; whether the wiki has its own
   oversighters (members of the `suppress` group, `list=allusers&augroup=suppress`). Shown with
   masked snippets and counts; saved, if the operator asks, with ids and actions only.
5. **Confirm.** The operator confirms the whole plan or per wiki, and may exclude wikis (a steward
   leaving a wiki to its own oversighters). Nothing is written before.
6. **Apply.** Per wiki, in this order: stop action (if not done in step 2), clean edits,
   suppressions, log suppressions. Every write goes through the library's paced write slot. A refused
   item is recorded, not retried by the bot.
7. **Verify.** An anonymous `Wiki` per site reads every planned item: hidden parts are hidden
   (`texthidden`, `commenthidden`, `userhidden`, `suppressed`, `actionhidden`), the current text no
   longer matches, the account shows as locked or blocked. Then a quick delta: rows since the search
   started, so an edit made during the run is not missed.
8. **Report.** Done, failed (with the wiki's reason), handed off (wiki, type, id, parts to hide,
   reason category). No strings anywhere in it.

### Deciding what an item carries

- A matcher built from the strings: Unicode NFKC, case folding, whitespace and punctuation runs
  collapsed, Latin/Cyrillic look-alikes folded.
- The account name has one of three levels, chosen per run (decided with the owner):
  - **not sensitive**: the name is matched nowhere; the account is locked or blocked without a hide;
  - **sensitive in metadata** (the default): the name is matched in summaries, log comments, log
    targets, page titles and the author field, not in page text, so signatures, `[[User:{name}]]`
    links and welcome templates are left alone;
  - **sensitive everywhere**: the name is matched in page text too, for a name that itself carries
    the data or the insult.
- A revision **carries** a string when its full text matches. Text is read cheaply: diffs locate the
  revisions where a match appears or disappears, and full text is fetched only at those change points
  to confirm; every revision between an appearance and the next disappearance carries it. A page's
  versions where the string is gone are never touched.
- A summary, a log comment, a log target (title or parameters) and a page title are matched as they
  are.
- Already hidden parts are read with the operator's rights; a part already suppressed is left alone;
  a part hidden only at the admin level is suppressed again.

### What each finding becomes

| Finding | Action |
|---|---|
| Revision text carries a string, not current | `revisiondelete type=revision hide=content suppress=yes` |
| Current revision text carries a string | a clean edit first, then as above (and `hide=comment` too if needed) |
| Summary carries a string (anyone's) | `hide=comment suppress=yes` |
| Revision by the account, name sensitive | `hide=user suppress=yes`, unless the name hide already covers it |
| Deleted revision | the same with `type=archive` |
| Log comment or target carries a string | `type=logging`, `hide=comment` or `hide=content` |
| Page title carries a string | hand-off: a direct link to `Special:Delete` for the operator, who ticks "suppress" (see "Pages whose title carries a string") |
| Old file version uploaded by the account | hand-off with the file page id (old file versions are not searched) |
| AbuseFilter log entry | hand-off (no API) |
| Wiki where the operator lacks the right | hand-off |
| Account over the 1000-edit hide limit | lock or block without the hide, plus `hide=user` per revision, reported |

**The clean edit** (decided with the owner). If every revision since the last clean one is by the
account (or by bots that only tagged it), the bot restores the last clean revision. Otherwise it
undoes each of the account's revisions (`action=edit` with `undo` and `undoafter`), which keeps later
edits. Where the current text still matches after that (an undo conflict, a noticeboard report that
quotes the data, an editor who restored the vandal's version), the bot replaces only the matched
passage with a neutral placeholder (`[removed]`). Every clean edit is in the plan as a masked diff and
is made only after confirmation, so no one's other text is lost silently; a restore and a redaction
are saved with the library's guarded `edit` (based on the revision it read, an edit conflict read
again), an undo without a guard (the later edits are what it keeps). Every revision a clean edit
saves before its last is read back, and the text of one that still carries a string is suppressed
with the older revisions (decided at the final review). The bot's own summary is fixed and neutral
and carries no string and no account name.

### Search (decided: the builder's call, recorded)

The sensitive strings are not sent to the wiki's search by default: search requests are logged on
Wikimedia's servers and kept for months, read by people who are not oversighters, and suppression
does not reach those logs. The account name is searched when its level is "not sensitive". The
operator can opt in to searching the strings (sent as POST), with a warning shown before the run.
Without search, current copies on unrelated pages are found by the window sweeps only.

### Pages whose title carries a string (decided: the builder's call, recorded)

The API's `delete` has no suppress option (the snapshot's `delete` module: `title`, `pageid`,
`reason`, `tags`, `deletetalk`, `watch`, `watchlist`, `unwatch`, `oldimage`, `token`), so a deletion
through it writes a public deletion-log entry with the title, which reaches recent changes and the
live feeds at once. Only `Special:Delete` offers suppression, which writes to the suppression log.
Such pages therefore go to the hand-off list as direct links to `Special:Delete`; after the operator
deleted them, a rerun suppresses the remaining archived revisions and log targets.

### Steward policy (decided: the builder's call, recorded)

The plan shows for each wiki whether it has its own oversighters, and the operator can exclude
wikis. A cross-wiki attack is the case in which stewards may act everywhere, so every wiki is
included by default.

### Login (settled by research on 2026-12-12, without a real account)

Outcome, from MediaWiki core, CentralAuth, OATHAuth, OAuth and Wikimedia's public configuration as of
2026-12-12, from `Special:ListGrants` on Meta, and from a bot password on the local container:

- A bot password or an owner-only OAuth 2 consumer carries the rights its grants allow, intersected
  with the account's rights, global groups included. Wikimedia strips no right from such a session
  and asks it for no second factor; the account itself must have two-factor authentication enrolled
  to keep `suppress` or `steward` at all (the mandatory-2FA policy, enforced on the account).
- Both are central: one bot password, or one consumer for all projects, is valid on every SUL wiki.
- Grants the bot needs: `basic`, `highvolume`, `editpage`, `blockusers`, `viewdeleted`, `delete`,
  `oversight` (`suppressrevision`, `viewsuppressed`), `viewrestrictedlogs` (`suppressionlog`) and, for
  stewards, `setglobalaccountstatus` (`centralauth-lock`, `centralauth-suppress`; sent to
  `meta.wikimedia.org`, the only wiki where stewards hold those rights).
- **`hideuser` is in no grant** (MediaWiki 1.43 and Wikimedia's configuration; confirmed on the
  container: a bot password with every grant above shows `suppressrevision` but not `hideuser`). A
  local `block` with `hidename` therefore cannot be sent by the bot. The bot blocks without the hide
  and hands the name hide off (an interactive `Special:Block` by the operator), and suppresses the
  author of each of the account's revisions instead (`hide=user`, which `suppressrevision` allows).
  The global hide (`setglobalaccountstatus` with `hidden=suppressed`) does not need `hideuser`.
- Not settled without a real account: Wikimedia's private configuration could differ from the public
  one, and whether CentralAuth's cross-wiki suppression completes from a grant-restricted session.
  The first real run by an operator checks `meta=userinfo&uiprop=rights` (the bot prints the rights
  it found per wiki) before anything is planned.

What the gate said before the research, kept for the record: nobody involved knew whether a steward's or an oversighter's suppression and lock rights work
through a bot password or an OAuth 2 owner-only token on Wikimedia, or only in a session that
logged in interactively with a two-factor code. The plan starts with an **owner action**: the owner
(or the requester, with a real steward or oversighter account, by hand and outside the test suite)
creates a bot password or an owner-only OAuth 2 consumer with the candidate grants and checks, with
read-only requests, whether `meta=userinfo&uiprop=rights` lists `suppressrevision`, `hideuser`,
`centralauth-lock` and `centralauth-suppress` on two wikis. No test does this.

- **The rights come through:** the design stands; one credential opens a `Wiki` per site.
- **They do not:** the build stops after the library tasks that do not depend on it. An interactive
  login with a two-factor code on each of many wikis does not work (the same code is refused when
  used again), so the bot would need one central session shared by every `Wiki`, a change to the
  library's session layer. That gets its own design before anything else is planned.

### Order of work (decided: the builder's call, recorded)

This project waits for the Project 5 tasks it needs (listed under "What the library must gain
first") rather than doing them itself: doing them here would duplicate them, edit a plan still being
carried out and collide with Project 5's coverage and compatibility work. The branch is rebased onto
Project 5 as those tasks land.

### Structure

New sbt projects under `bots/`, unpublished at first (`publish / skip := true`), aggregated by an
unpublished `bots` project that the root aggregates:

- `bots/common` (`botsCommon`, package `ua.org.wikimedia.mediawiki4s.bots`): what any bot of this
  repository needs and that is not about oversight: opening a `Wiki` per site from one credential
  (Wikimedia's bot passwords and OAuth tokens are central), reading the operator's rights per wiki,
  the bounded fan-out across wikis, the plan → confirm → apply → verify loop as a pure model with a
  console front, masked display and hidden input. Kept thin: nothing goes in that only one bot uses.
- `bots/oversight` (`botsOversight`, package `ua.org.wikimedia.mediawiki4s.bots.oversight`): the
  matcher, the finder, the planner, the applier, the verifier, the report; the CLI entry point.
  Depends on `botsCommon`, `core` and `ext-wikimedia`. The finder, planner and verifier are effect-
  polymorphic and free of the console, so the later web front reuses them.

### What the library must gain first

From Project 5, not yet executed: `LogEvents` and `RecentChanges` (Task 3), `Search`, `Backlinks`
(Task 3), `Compare` (Task 4), `clientlogin` if the login gate needs it
(Task 6), the Wikimedia pack with `GlobalUserInfo` and the generated `SetGlobalAccountStatusParams`
(Tasks 9 and 10).

Added by this project, in the library's house shape (typed writes like `Edit`, with their error
types):

- `core`: `RevisionDelete` (typed write; per-item results, `revdelete-hide-current` as a value);
  `Block` (typed write; `canthide`, `ipb_hide_invalid`, `ipb_already_blocked` mapped);
  `AllDeletedRevisions` (selection binding, by user or by page); `Revisions` gains the `texthidden`
  and `suppressed` flags. The operator's rights come from `wiki.session.userInfo`.
- `ext-wikimedia`: `SetGlobalAccountStatus` (typed write).
- Not added (the plan's decisions): an `AbuseLog` binding (the bot reads the ids of the account's
  AbuseFilter log entries with one raw request and hands them off, so the `wikimedia` set needs no
  second crawl) and a `DeletedRevisions` prop binding. Old file versions (`oldimage`,
  `filearchive`) are not searched: a file uploaded by the account is handed off.

### Testing

- **Pure parts** (matcher, change-point logic, planner, report redaction): unit and property tests
  (strings never reach the report, the plan file or any exception message; a version without the
  string is never planned).
- **Scripted runs** across several wikis with `ScriptedBackend`, one backend per site, including
  CentralAuth (lock, hide, a wiki skipped for an existing block, the 1000-edit limit), the AbuseFilter
  hand-off, the local-oversighter case and the current-revision case.
- **Container runs** (`Container` tag): three disposable wikis (the compose file gains two more
  services on other loopback ports); `setup.sh` gives `ExampleAdmin` a `suppress` group (`hideuser`,
  `suppressrevision`, `suppressionlog`, `viewsuppressed`, `deletedhistory`, `deletedtext`, `delete`,
  `block`) and the bot password the matching grants, and creates `ExampleVandal` and
  `ExamplePatroller`. A spec stages the scenario from Intent with neutral data (vandal edits with a
  made-up address, a revert whose summary names the account, a bot-created talk page, an admin-level
  hide, an unaware later edit, a noticeboard report), runs the bot, and verifies anonymously.
  CentralAuth is not installed: the global parts are covered by the scripted runs.
- No test touches a real wiki.

## Decisions of the plan (recorded)

The plan's own decisions, and those taken while it was carried out, recorded here as built:

- **No `AbuseLog` binding and no change to the `wikimedia` set.** The bot reads the ids of the
  account's AbuseFilter log entries with one raw request (`list=abuselog`, `aflprop=ids`) and hands
  each off as `Special:AbuseLog/{id}`.
- **A second raw request**, decided at review: the central wiki's site matrix (`action=sitematrix`)
  places each wiki of the global account by its database name; a wiki it cannot place is reported
  as not searched, never dropped. A CentralAuth farm without SiteMatrix cannot run a global search.
- **No `DeletedRevisions` prop binding.** Deleted revisions are read with `list=alldeletedrevisions`
  only: by user for the seeds, by page for the followed pages, the deleted titles, the verification
  and the suppression of deleted revisions (which `revisiondelete` knows by their timestamps).
- **Old file versions** (`oldimage`, `filearchive`) are not searched. Each file the account
  uploaded (its `upload` log entries) is handed off as `FileUploaded`: the upload log entry, and
  `index.php?curid={pageId}&action=history` for the page the entry was made for (its `logpage`,
  which follows the file through moves), none when that page does not exist now ("no page": the
  file may have been deleted, or the id may be gone some other way).
- **A bot that only tagged** the account's revision, over which the clean edit restores: a later
  revision whose user is in the group `bot` and whose change removes no line but empty ones and
  adds only template lines, `[[Category:…]]` lines (the canonical name) or empty lines, the
  account's revision coming first. A changed, removed or replaced template or category is more
  than tagging (the bot undoes instead), and so is a change the reader cannot see. The groups of
  every dirty page's later editors are read once per wiki (50 names to a request).
- **`--search-strings`** prints its warning first, before any string is asked for.
- **Every link in the hand-off list is built from ids**, never from a title or a name: as built,
  `index.php?curid={pageId}&action=delete`, `index.php?curid={pageId}&action=history` and
  `Special:AbuseLog/{id}`.
- **A wiki where the account never acted gets only the stop action**; a wiki where reports may sit
  without the account (a noticeboard on Meta) is added by the operator with `--site` and `--since`.
- **Diff sweep:** every edit of the window in every namespace, with no budget and no truncation
  (owner's correction, 2026-12-12). When recent changes do not reach back to the window's start, the
  window is read from `list=allrevisions` and `list=logevents` (decided at review, under the same
  rule), never cut short silently.
- **Every wiki at once** by default, one virtual thread each, `--parallelism N` to cap it (owner's
  decision, 2026-12-12).
- **Speed on a wiki where the operator has `noratelimit`** (owner's direction, 2026-12-12): no write
  interval and `--writers N` logged-in sessions (default 4), the work split by page, reads included;
  elsewhere one session with the library's write interval. Order of work on every wiki: the stop,
  the clean edits, the summaries, authors and log entries, then older revisions' text.
- **No `hidename`** (the login research): the bot blocks without the hide, suppresses the authors
  item by item, hands off the name hide, and with a sensitive name suppresses the target of its own
  block log entry.
- **The global lock is asked about first** (decided at the final review): with `per wiki` it is
  asked alone and sent at once; when declined, or sent and not done, every wiki is planned again
  without it before any wiki is asked about, each wiki is asked on the plan it then has (shown
  first), and the report says the lock was declined. An account that is already hidden is never
  relied on to be hidden again: its wikis get the author suppressed item by item. CentralAuth
  suppresses a hidden name on the wikis through the job queue, so a first verification may read
  `rerun` or `check` until those jobs run.
- **The window is folded as it is read** (decided at the final review, under the owner's rule
  "clean all, never cap"): no sweep bound, and neither the finder nor the verifier holds the window
  whole; every page deletion of the window has its deleted revisions read; `User:{name}` and
  `User talk:{name}` are looked up by title; a diff the wiki refuses with `nosuchrevid` is a diff
  the reader cannot see.
- **Near misses** (decided at the final review): an occurrence of a string or the name that misses
  the word boundary is counted in every text the search reads, never matched; a wiki with any reads
  `check` with the count, for the operator to read by hand.
- **`--lock`** plans the global lock on a steward's own list of wikis (`--site`), without `--global`.

## Left to the builder

- The exact diff source for the change-point logic (`action=compare` or `rvdiffto`-free
  alternatives) and the batching of history reads.
- The run's effect (`Identity` in the CLI, chosen; the core stays polymorphic). Parallelism across
  wikis is decided: every wiki at once by default, one virtual thread per wiki, with an optional cap.
  Since then the engine is in direct style, with no effect type at all
  ([the bots in direct style](2026-12-15-bots-direct-style-and-ox-design.md)).
- The CLI's argument syntax and the plan file's format (ids and actions only).
- Packaging for operators (a runnable jar or `sbt botsOversight/run` at first).
- The look-alike folding table.
