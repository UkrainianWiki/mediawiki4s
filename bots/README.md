# The oversight bot

(The other bot, the most read articles of a wiki, has [its own page](popular/README.md); besides its
command line it has a local UI in the browser, `popular ui` ([The local UI](popular/README.md#the-local-ui)).
It reads only, but for the list's page on the wiki and the cards on Commons, which it publishes only
with `--publish-list` or `--publish-cards` and `--confirm`
([Publishing](popular/README.md#publishing)).)

(The topics tool, which lists the articles of a topic by a written rulebook over the wiki's category
tree, has [its own page](topics/README.md) too. It reads the dumps and Wikidata's statements and
writes to no wiki.)

(The metrics bot, which counts the figures of an affiliate's yearly report from a register of its
activities, has [its own page](metrics/README.md). Besides its command line it has a local page in the
browser, `metrics ui`, in English and Ukrainian, which checks a project's files and counts a year
([The page](metrics/README.md#the-page)). It only reads.)

(These three read Wikimedia's dumps, and each says from where: the folder that `MEDIAWIKI4S_DUMPS` names, else
the one [Toolforge](https://wikitech.wikimedia.org/wiki/Help:Shared_storage) has mounted at
`/public/dumps/public`, else the dumps' site. A folder is only read, and what it lacks is not downloaded
instead. In a scheduled job on Toolforge set `MEDIAWIKI4S_DUMPS=/public/dumps/public`: a mount that is not
there then stops the job, where otherwise the site would be read instead, with gigabytes of downloads.
`MEDIAWIKI4S_DUMPS=site` reads the site although the folder is there, when the folder is behind it. What the topics tool and the metrics bot download from the site lies in
`$XDG_CACHE_HOME/mediawiki4s/dumps`, or in `~/.cache/mediawiki4s/dumps` when `XDG_CACHE_HOME` is not set, in
the site's own layout; the popular bot keeps only [its wiki's parts](popular/README.md#on-toolforge) of the
page views. Files that older versions kept side by side in that folder, or in `mediawiki4s/history`, are not
read any more and never deleted: move those you still need into their places, or delete them.)

(The public domain lists bot, which lists the authors whose works become free in Ukraine in a year,
has [its own page](public-domain/README.md). It is a command-line program, and writes to no wiki.)

`bots/oversight` (the sbt project `botsOversight`) is a command-line program for one job: an
account has posted someone's personal data (an address, a real name, an insult) on one wiki or on
many, and every copy has to go. Given the account and the sensitive strings, the bot finds every
copy the attack left, stops the account, makes a clean edit where the current text still carries a
string, suppresses exactly the revisions, summaries, authors and log entries that carry one, reads
everything again as an anonymous reader would, and prints what is left for a person to do. Nothing
is written before the operator has seen the plan and answered `yes`.

It is meant for a steward (global lock and hide, suppression on every wiki) or a local oversighter
(suppression on one wiki or a few), against a cross-wiki or a local attack. `bots/common`
(`botsCommon`) holds what any bot of this repository may share: sites, logging in, the fan-out
across wikis, masking, safe error text and the terminal. Neither project is published.

The design is
[the oversight bot's spec](../docs/superpowers/specs/2026-12-12-oversight-bot-design.md); this page
describes the program as it is.

## What it does not do

- It searches one attack: the strings as given, and the one account. Paraphrases, other accounts of
  the same person and IP edits are not searched; add strings or run again for another account.
- It does not delete pages. A page whose title carries a string is handed off as a link to its
  deletion form, where the operator ticks "suppress" (the API's `delete` has no suppression, and a
  public deletion log entry would spread the title).
- It does not hide AbuseFilter log entries (there is no API for it): it hands off their ids.
- It does not search the files the account uploaded (no API reads an old file version's content):
  it hands each one off with the page id of the file's history.
- It does not hide a name with a local block (`hidename`): no grant carries `hideuser`. It blocks
  without the hide, suppresses the author of each of the account's revisions instead, and hands the
  name hide off.
- It does not send reports to anyone: it prints the hand-off list, and the operator sends it.
- It reads only the live API, from the operator's computer: no dumps, no database replicas.

## Before a run

### The account and its credential

The bot logs in with one credential from the environment and uses it on every wiki (Wikimedia's bot
passwords and OAuth 2 owner-only consumers are central):

- a bot password: `MEDIAWIKI4S_BOT_USER` (`{account}@{app}`) and `MEDIAWIKI4S_BOT_PASSWORD`;
- or an OAuth 2 owner-only access token: `MEDIAWIKI4S_OAUTH2_TOKEN`.

(`MEDIAWIKI4S_ACCOUNT_USER` with `MEDIAWIKI4S_ACCOUNT_PASSWORD`, an account's own password, is also
read, but such a login gives up at a second-factor challenge, so an account with suppression rights
cannot use it.)

The credential needs these grants: `basic`, `highvolume`, `editpage`, `blockusers`, `viewdeleted`,
`delete`, `oversight` and `viewrestrictedlogs`, and for a steward also `setglobalaccountstatus`.
The account itself must have two-factor authentication enrolled (Wikimedia's policy for
`suppress` and `steward`). What the bot may do on a wiki is what both the grants and the account's
rights there allow; the bot reads those rights on every wiki and plans nothing else. The rights it
uses: `edit` (clean edits), `block`, `suppressrevision`, `deletedhistory` and `deletedtext` (deleted
revisions), `noratelimit` (speed, below) and `apihighlimits` (500 ids a request instead of 50); on
the central wiki `centralauth-lock` and `centralauth-suppress`.

### The User-Agent

The oversight bot has no contact of its own, unlike the other bots, which name this project's page:
set `MEDIAWIKI4S_USER_AGENT` to a User-Agent that carries the operator's contact, such as
`{tool}/{version} ({contact page}; {address})`. On a Wikimedia host the bot refuses to start
without one (exit 2): it writes, so the wiki's operators must be able to reach a person.

### Building and starting it

The bot needs a console: the strings are typed with the echo off, and every confirmation is asked
there. Run it with `java` in a terminal, on the classpath sbt prints:

```bash
CP="$(sbt -batch -error 'export botsOversight/Runtime/fullClasspath' | tail -n 1)"
java -cp "$CP" ua.org.wikimedia.mediawiki4s.bots.oversight.Main --account {account} --global
java -cp "$CP" ua.org.wikimedia.mediawiki4s.bots.oversight.Main --account {account} \
  --site {id}={endpoint} --site {id}={endpoint} --since {date}
```

Without a terminal it stops at once (`no console: ...`, exit 2). A wiki that does not answer is
tried again by the library, ten attempts over about ten minutes, and then reported as
`not searched: {id} (not opened, RetriesExhausted(10, ConnectException))`; the other wikis go on.

## Options

| Option | Meaning |
|---|---|
| `--account NAME` | The account (required). |
| `--name-level not-sensitive\|metadata\|everywhere` | How far the name is sensitive (default `metadata`); see "The name". |
| `--global` | Work on every wiki where the global account is attached or has an unattached local account, as the central wiki lists them, and plan the global lock. |
| `--site ID=ENDPOINT` | A wiki by an id of its own and its API endpoint (`https://{host}/w/api.php`); repeatable, each id once. With `--global` the given wikis are added (a noticeboard where the account never acted). |
| `--lock` | Plan the global lock on a run over the given `--site` wikis alone (a steward's own list). The lock covers a given wiki only when its id is the database name the central wiki gives (`enwiki`). |
| `--central HOST` | The central wiki (default `meta.wikimedia.org`), read and written only with `--global` or `--lock`. |
| `--since ISO` | Start the search no later than this time (`2026-01-01T00:00:00Z`) or date (its start in UTC). It widens the window, never narrows it, and opens a window on a wiki where the account did not act. |
| `--strings-file PATH` | Read the strings from a file, one a line (blank lines ignored). The bot does not delete the file, and says so. |
| `--search-strings` | Let the strings reach the wikis' search (see "Search"). |
| `--parallelism N` | Work on at most `N` wikis at once (default: every wiki at once). |
| `--writers N` | Workers per wiki where the operator has `noratelimit` (default 4); see "Speed and load". |
| `--exclude ID,...` | Wikis searched and reported but left to their own oversighters: no block, clean edit or suppression is sent there (a global lock still covers them) and their findings are handed off (`Excluded`). |
| `--plan-out PATH` | Save the plan, ids and actions only. |
| `--stop-first` | Offer the lock or blocks before the search, confirmed on their own. |
| `--summary TEXT` | The clean edits' summary (default `Removing personal data`). |
| `--reason TEXT` | The revision-deletion reason (default `Personal data`). |
| `--lock-reason TEXT` | The global lock's reason (default `Cross-wiki abuse`). |
| `--block-reason TEXT` | The local blocks' reason (default `Abuse`). |

One of `--global` and `--site` is required. An override text that the sensitive matcher matches is
refused before anything is sent (exit 2). A value may also follow its option after `=`
(`--writers=2`); given twice, a single-valued option's last value counts (`--site` and `--exclude`
collect every value). A usage message names the option at fault, with the nearest names for a
mistyped one (`unknown option --acount, did you mean --account?`), and never repeats a value given
(it may be a string typed in the wrong place).

## A run

1. **The strings.** Typed with the echo off, one a prompt, until an empty answer, or read from
   `--strings-file`. They stay in memory.
2. **The wikis.** With `--global` or `--lock`, the global account is read on the central wiki (one
   `action=sitematrix` read places each wiki of the account by its database name); with `--global`
   its wikis are added to the `--site` ones. A wiki the central wiki cannot place is not searched
   and is reported so. Each wiki is opened and logged in (`wiki {id}: logged in, {n} writer(s)`).
3. **Stop first** (with `--stop-first`). The lock and blocks alone are planned from the accounts as
   they are, shown, and sent once the operator answers `yes`. The hide changes nothing the search
   needs: the operator still sees what is hidden.
4. **Find**, on every wiki at once. The seeds are the account's contributions, its deleted
   contributions, its log entries and the log entries about `User:{name}` and `User talk:{name}`,
   the ids of its AbuseFilter log entries, and the files it uploaded (its `upload` log entries).
   The window starts at the account's first action on the wiki (account creation left out), or at
   `--since` when that is earlier. From the window's
   start the bot follows the seeds' pages, the account's user and talk pages, their subpages and the
   pages linking to them, the pages of window rows whose summary or title matches, the search hits
   (below), and the pages the diff sweep finds: every edit of the window, in every namespace, whose
   added or removed lines hold a whole string. Each followed page is read from the window's start,
   with its deleted revisions; diffs locate where a string appears and disappears (a change whose
   lines, or the unchanged lines the diff shows around them, hold a word of a string), and full
   text is read only there to confirm. A page counts as carrying a string now only when its current
   text, read whole, matches. The deleted revisions of every page deleted in the window are read
   too, whatever its deletion log says. `User:{name}` and `User talk:{name}` are looked up by title
   (one query), so a page of that name made before the account's first action is reported as a title
   that carries the name. A page that carried a string before the account's first edit on it is
   "pre-attack": its findings are handed off, never suppressed. Every text read is also checked for
   near misses (below, "Matching"). The bot prints the operator's rights it found on each wiki.
5. **Plan.** Per wiki: the stop, the clean edits (each with its page id, its title and a preview,
   both masked), the suppressions (requests and items) and the hand-offs by reason, with the
   number of the wiki's oversighters; then each wiki not searched with why.
6. **Confirm.** `apply? (yes / no / per wiki)`. `yes` applies everything, any other answer nothing.
   `per wiki` asks about the global lock first, alone, and sends it at once when accepted; then it
   asks about each wiki with work, one by one, on the plan the wiki then has; a wiki without work is
   still verified, and a wiki answered `no` is reported `not applied`. When the operator declines a
   planned global lock, or the lock is sent and not done (refused or failed), every wiki is planned
   again without it (the author hidden item by item, local blocks) before any wiki is asked about,
   and each wiki's new plan is shown before its question; even after `yes`, a wiki whose plan the
   lock changed is shown and asked again. A wiki not accepted then is reported
   `not applied (lock declined)` or `not applied (lock not done)`. The report says
   `global lock: declined (not applied)` for a declined lock, and the run ends with exit 1.
7. **Apply.** Every chosen wiki at once (the global lock was sent at the confirmation), each in the
   exposure order:
   the stop, the clean edits (the current text, which every reader sees), the summaries, authors
   and log entries, then the older revisions' text. Every write is paced by the library and
   honours `maxlag`; a refused item is recorded with the wiki's code and not retried by the bot.
8. **Verify.** Each applied wiki is read again by the operator's session (every planned part is
   hidden and suppressed, the account is stopped) and by an anonymous one (no window row matches,
   no cleaned page's current text matches), and rows since the search started, by the account or
   matching, are counted, so an edit made during the run is not missed.
9. **Report.** The global lock, then per wiki its state, what was done and what failed with the
   wiki's code, the hand-off list, the saved plan, and a last line: `every wiki verified clean`, or
   `something is left: ...` with the wikis by state. Every session the bot opened is logged out.

### What each finding becomes

| Finding | Action |
|---|---|
| An older revision's text carries a string | `revisiondelete type=revision hide=content suppress=yes` |
| The current text carries a string | a clean edit first, then the formerly current revision as above |
| A summary carries a string (anyone's) | `hide=comment` |
| A revision by the account, the name sensitive and not hidden by the global hide | `hide=user` |
| A deleted revision | the same with `type=archive` |
| A log entry's comment or target carries a string | `type=logging`, `hide=comment` or `hide=content` |
| A page title carries a string | hand-off: `index.php?curid={pageId}&action=delete` |
| An AbuseFilter log entry of the account | hand-off: `Special:AbuseLog/{id}` |
| A file the account uploaded | hand-off: its first upload log entry, and `index.php?curid={pageId}&action=history` for the page the entry was made for (it follows the file through moves), none when the file has no page now |
| No right for it on that wiki | hand-off |

Parts already suppressed are left alone; a part hidden only from readers (not from administrators)
is suppressed again.

**The stop.** A steward with `centralauth-lock` gets a global lock, hidden (`suppressed`) when the
name is sensitive, the operator has `centralauth-suppress` and the account has at most 1000 global
edits. The global hide does not reach a wiki where the account already holds a block of any kind
(CentralAuth cannot place its own there), so there the author is suppressed item by item. Nor is it
relied on for an account that is already hidden (a hide made earlier changes nothing when asked
again, and its local suppression may never have landed), nor once the lock was not done: the wikis
are then planned again with the author suppressed item by item, shown and confirmed before
anything is written. CentralAuth suppresses the name on the account's wikis through the job queue,
in batches (`$wgCentralAuthWikisPerSuppressJob`, 10 in REL1_43): until those jobs have run on a
wiki, its first verification may read `rerun` or `check` for the author; run the bot again once
the jobs have run. Every
wiki where the global hide does not hide the name gets an infinite sitewide block, where the
operator has `block` and no such block stops the account already; a block that does not stop it
(partial or finite) is replaced (`reblock`). With a sensitive name the bot then suppresses its own
block log entry's target, which is the account's name, and hands off the name hide (`HideName`).
Over 1000 edits the name hide is handed off as `HideLimit:1000` and the authors are suppressed item
by item. Without `block`, the block is handed off (`NoRight:block`), unless a covering lock already
stops an account whose name is not sensitive.

**The clean edit.** When every revision since the last clean one is the account's, or a bot's that
only added tags (its user is in the group `bot`, its change removed no line but empty ones, and
every line it added is empty, a template such as `{{Unreferenced}}` or a `[[Category:…]]` link),
the account's coming first, the bot restores the last clean revision. A bot's edit that changed,
removed or replaced a template or a category line, or whose change the reader cannot see, is more
than tagging. When the revision that brought the string is the account's, it undoes the account's
revisions, newest first, which keeps later edits. Otherwise (someone else restored or
quoted the text), and wherever the current text still matches after the undos, it replaces only the
matched passages with `[removed]`. A restore is saved guarded by the revision it read, and a
redaction reads the page by its id first and is saved guarded by that read; an undo sends no guard,
since the later edits are what it keeps. A page whose title changed since the search is refused
(`moved`) and not saved. The summary is fixed and carries no string and no name. Each undo saves a
revision, which is public history once a later one is saved over it and may still carry a string
(undoing the newer of two edits leaves the older one's): the bot reads back the text of every
revision it saved before the last, suppresses the text of those that still match (or that it
cannot read) with the older revisions, and the report counts them (`revisions saved on the way
that carry a string`). The verification reads the operator's own revisions on each cleaned page
since the search started too.

## The name

The account name has one of three levels, chosen per run:

- `not-sensitive`: the name is matched nowhere; the account is locked or blocked without a hide,
  and the wikis' search is asked for the name;
- `metadata` (the default): the name is matched in summaries, log comments and targets, titles and
  the author field, not in page text, so signatures and links to the user page stay;
- `everywhere`: the name is matched in page text too, for a name that itself carries the data or
  the insult.

## Matching

A string matches whole, on word boundaries, tolerant of case, punctuation and spacing, invisible
characters and Cyrillic letters that look like Latin ones. The string and the text are normalised
the same way, one base character with its combining marks at a time:

- Unicode NFKC first, so a base letter and a mark that compose become one letter, which stays
  itself (`é`, typed precomposed or as `e` with a combining acute, is not `e`); compatibility forms
  fold (`ﬁ` is `fi`, a full-width letter is the plain one);
- a mark that does not compose is dropped after a Latin, Cyrillic or Greek letter and kept after
  any other (it belongs to the word there);
- format characters (zero-width spaces and joiners, soft hyphens, bidi marks) are removed;
- case is folded;
- Cyrillic letters that look like Latin ones are folded to those (`а` to `a`, `с` to `c`, `ё` and
  `е` to `e`, `і` and `ї` to `i`, and the like);
- every run of other characters (punctuation, spaces, symbols) is one space.

A match must then start and end on a word boundary: no letter, digit or mark right before or after
it. An occurrence that misses a boundary (`x1 Example Street`, `ExampleVandal2`) is a near miss: it
is never matched, found or suppressed on that basis, since it may be a different word, but every
text the search reads (page texts, diffs, deleted revisions, summaries, titles, log entries,
authors) is checked for near misses, and a wiki where any were seen reads `check`, with the number
of texts that hold one (`near misses: N`), in the plan shown and in the report, for the operator
to read by hand.

## Search

The strings are not sent to the wikis' search unless `--search-strings` is given: search queries are
logged on the wiki's servers and kept for months, read by people who are not oversighters, and
suppression does not reach those logs. With it, the bot prints that warning first, before any
string is asked for, and each string goes as a quoted phrase in a POST
(never in a URL) and no snippet comes back. Without it, a current copy on an unrelated page is
found by the window's sweeps alone. A search the server cuts short (CirrusSearch stops at an offset
of 10,000) fails that wiki's search: it is reported not searched, never as a shorter list.

## What is never written

No sensitive string, and no account name below `not-sensitive`, reaches a file, a log, the screen
outside the masked display, an error message, the saved plan, the report, the hand-off list or the
bot's own summaries and reasons. On screen every match is masked (`█`) in the whole text before it
is cut to a preview, so a cut never leaves part of a string visible; a preview without a match shows
`(no match to show)` and no page text. Errors are printed as their class and code only, a code that
is not a plain identifier withheld; warnings as a code and a module. The strings file is the
operator's: the bot neither writes nor deletes it.

## Speed and load

Every wiki is worked on at once (one virtual thread each; `--parallelism N` caps it), since the
limits are per wiki. Within a wiki the bot is one logged-in session, its writes spaced by the
library's write interval (10 s), except where the operator has `noratelimit`: there it opens
`--writers N` more sessions (default 4, so N+1 in all on that wiki), each without a write interval
and one write at a time, and splits the wiki's work between them by page, reads included: a page's
history reads, its clean edit and the suppressions of its revisions run on one session, in that
order. `maxlag` is always honoured. The diff sweep reads every edit of the window, so a large wiki
takes longer rather than being swept in part.

The window is read one answer of the wiki at a time and never held whole: of it the bot keeps only
the rows that match, the titles of the deleted pages and the pages the diff sweep hit, and the
verification keeps as little, so memory grows with what is found, not with the window. What does
grow with the account is its own contributions, deleted contributions and logs, the followed
pages' histories (read one page at a time per session) and the findings. The default JVM heap (a
quarter of the machine's memory) suits an ordinary account; for one with a very long history, give
the `java` command more (`java -Xmx8g -cp "$CP" …`). A run that runs out of memory stops with an
error and writes nothing more; rerun it with more memory.

## The report, the hand-off list and the saved plan

A wiki's state after the run is one of:

- `clean`: everything planned is hidden, nothing matched is still visible, the account is stopped;
- `handed off`: as clean, with hand-offs left;
- `check`: something matched is still visible to an anonymous reader (a page whose title carries a
  string stays so until the operator deletes it), the account was to be stopped there and is not, or
  the search saw near misses there (`near misses: N`);
- `rerun`: a planned part is not hidden, or the account (or a matching edit) acted during the run;
- `not verified`, `not applied` (answered `no`), `not applied (lock declined)`,
  `not applied (lock not done)`, or `not searched` (with the reason).

The hand-off list has one line per item: `wiki {id}: {type} {id}; hide {parts}; reason {reason};
link {link}`, built from ids only. The reasons: `NoRight:{right}`, `TitleCarriesString`, `AbuseLog`,
`FileUploaded` (a file the account uploaded, whose versions the operator checks in the file's
history), `PreAttack`, `Unreadable` (a text the operator cannot read), `HideName`, `HideLimit:1000`,
`Excluded`, `CleanEditStopped` (a clean edit that failed, so the current text is left) and
`SameTimestamp` (a deleted revision that shares its second with one not planned, which
`revisiondelete` cannot hide apart).

`--plan-out` saves the plan as lines of ids, part names and actions (`oversight-plan 1`, then
`global lock`, and per wiki `site`, `block`, `clean`, `suppress` and `handoff` lines, then one
`unsearched` line per wiki not searched); the format is described on `Report.planFile`. It is a
record for the operator; the bot does not read it back.

A run can be repeated: a second run, with more strings or after the account struck again, finds only
what is still visible.

## Stopping a run (Ctrl-C)

While the bot writes (the stop-first lock and blocks, the global lock sent at the confirmation, the
apply), the first Ctrl-C (or SIGTERM) asks it to stop: it says so at once, lets the writes already
started finish, starts no new one, and ends with the report and exit code `1`. A write started
includes what covers the bot's own write: the hiding of a block's own log entry, every save of a
clean edit, and the text of the revisions that clean edit saved on the way that still carry a
string. Nothing more is read, asked or written: a wiki with a write not sent is `not applied`, the
others `not verified`; a stop in the stop-first stage ends before the search, every wiki
`not searched` (`not searched; block log entry not hidden` where the bot blocked the account but
could not hide its block's own log entry: a rerun does not block again, so hide that entry by
hand). Rerun to finish.

Anywhere else (at a prompt, during the search), or pressed a second time, Ctrl-C quits at once with
exit code `130` (SIGTERM with `143`).

## Exit codes

- `0`: every wiki was searched and verified clean (and the plan, if asked, was saved).
- `1`: something is left: a wiki to rerun or check, hand-offs, a wiki not applied, not verified or
  not searched, a declined lock, a plan that could not be saved, no wiki to work on, a run stopped
  by an error, or a run stopped by Ctrl-C (or SIGTERM) after its writes in flight.
- `2`: a usage error: a bad option, no credentials, no console, no strings or an unreadable strings
  file, an override text that matches a string, or a Wikimedia host without an operator contact.
- `130`: quit by Ctrl-C outside the writes, or by a Ctrl-C once the stop was asked for.
- `143`: the same for SIGTERM.

## Known gaps

- The site matrix is read on the central wiki (`action=sitematrix`), so a CentralAuth farm
  without SiteMatrix cannot run with `--global` or `--lock` (it fails closed).
- Old file versions (`oldimage`, `filearchive`) are not searched: each file the account uploaded is
  handed off instead; the file page's text and summaries and the upload log are searched like any
  page and log.
- AbuseFilter log entries, uploaded files and pages whose title carries a string are handed off,
  never done by the bot.
- A tagging bot's edit is recognised only by added templates and added categories under the
  canonical name `Category:`; a category link under the wiki's local name, or any removed or
  changed line, makes the edit count as more than tagging, so the clean edit undoes the account's
  revisions instead of restoring (and keeps it).
- The matcher's word-boundary rule: a string or the name glued to letters or digits on either side
  (`x1 Example Street`, `ExampleVandal2`) is not matched, so it is neither found, nor planned, nor
  masked on screen. It is counted as a near miss in every text the search reads, and the wiki reads
  `check` with the count, so the operator reads those texts by hand; a near miss in a text the
  search never reads (a page outside the followed pages, the sweep's diffs and the window rows) is
  not seen. A copy whose composed accents differ from the string's (`é` against `e`) is not matched
  or counted.
- The diff sweep is complete and therefore slow on a large wiki or a long window.
- Recent changes keep 30 days on Wikimedia. For an older window the bot reads every revision
  (`list=allrevisions`) and every log entry instead, which is slower and holds no deleted
  revisions: those are reached through the account's own deleted contributions, the followed pages
  and the deletion log entries of the window (every page deletion's title is read for its deleted
  revisions). A deletion whose action is hidden from the operator gives no title to read.
- CentralAuth (the global account, lock and hide) is tested only by scripted answers taken from its
  source, never against a server; so is a refused lock that left part of the change applied, which
  the bot reads back and reports. A central wiki without CentralAuth stops the run at the account
  read; the lock itself would fail there with a missing token type before anything is sent, not as
  an unavailable module (`ModuleUnavailable`).
- `reblock` replaces one block: an account with several blocks (multiblocks) has its block refused.
- The bot finds its own block log entry as the latest block entry the operator made for the account,
  with no time bound: replica lag, or another block of the same account by the same operator at the
  same moment, could make it hide another entry.
- A planned log entry that none of the verifier's reads returns keeps its wiki at `rerun`.
- A second Ctrl-C, SIGKILL or a crash quits without waiting for the writes in flight: a write
  already sent may complete on the wiki with its outcome unreported. Rerun to see what is left.
- The run is blocking, on virtual threads; the engine is plain blocking code, free of the console,
  but only this command line drives it.
