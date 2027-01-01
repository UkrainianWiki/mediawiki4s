# Popular articles

The bot in `bots/popular` (the sbt projects `botsPopular`, the engine, in `core/`; `botsPopularUi`,
the local web UI, in `ui/`; and `botsPopularCli`, the command line, in `cli/`) lists the most read articles of a Wikimedia wiki over
any period since 2015-07-01: for a yearly list such as the one Wikimedia Ukraine publishes, or for a
campaign that takes articles by their views. The wiki is named as the dumps name it, its language
code and project (`{language}.{project}`), and nothing in the bot is particular to one wiki. What
a list leaves out and how a card names an article are a person's decisions, kept in a review table
([below](#the-review-table)). It writes to a wiki only when asked to, with `--publish-list` or
`--publish-cards` and `--confirm` ([Publishing](#publishing)); otherwise it reads only, and it logs
in only to read more at once.

The bot is one jar, run on Java 21 or newer: build it with `sbt botsPopularCli/assembly`, which writes
`bots/popular/cli/target/mediawiki4s-popular.jar`. It can also be built as an executable that needs no
Java ([The native executable](#the-native-executable)), and as
[a desktop app](../../apps/popular-desktop/README.md), the page of `popular ui` in a window of its own.

```bash
JAR=bots/popular/cli/target/mediawiki4s-popular.jar

# The 50 most read articles of a year, with all traffic beside the readers', as a wikitext table
java -jar "$JAR" --wiki {language}.wikipedia --year 2025 --all-traffic --format wiki

# Every article read at least 10,000 times in the period
java -jar "$JAR" --wiki {language}.wikipedia --from 2026-01-01 --to 2026-11-30 \
  --min-views 10000 --format tsv --out articles.tsv

# The same run in a page of the browser ([The local UI](#the-local-ui))
java -jar "$JAR" ui
```

Wikimedia asks every program for a contact in its
[User-Agent](https://foundation.wikimedia.org/wiki/Policy:Wikimedia_Foundation_User-Agent_Policy),
the place it writes to when a program causes trouble. The bot names this project's page. To give your own,
which is better when you run it often or on a server, set it before the start:

```bash
export MEDIAWIKI4S_USER_AGENT="{tool}/{version} ({contact page or address})"
```

A User-Agent set without a contact is refused.

Without credentials the bot reads the wiki anonymously. With a bot password in the environment
(`MEDIAWIKI4S_BOT_USER` as `{account}@{bot name}` and `MEDIAWIKI4S_BOT_PASSWORD`, or an OAuth 2
token in `MEDIAWIKI4S_OAUTH2_TOKEN`) it logs in first, before anything is counted, and reads as that
account. An account with `apihighlimits` (the groups `bot` and `sysop`; for a bot password, with
its "high-volume" grant) asks for 5,000 redirects and 500 page ids or titles a request, ten times
what an anonymous reader or any other account may (500 and 50), and is less likely to be told to
slow down (HTTP 429), which the bot waits out. The first line after the start says which: `reading
anonymously` or `reading as {account}`, with the limits. A count needs no right beyond reading
(publishing needs more: [The account and its rights](#the-account-and-its-rights)), and the bot
logs out at the end.

| Option | Meaning |
|---|---|
| `--wiki NAME` | the wiki, `{language}.{project}`, such as `de.wikipedia` or `uk.wikisource` |
| `--year YYYY`, or `--from DATE --to DATE` | the period, both days included, ending before today (UTC) |
| `--top N` | how many articles (50) |
| `--spare N` | articles counted beyond `--top`, to take the places of those the review leaves out (50) |
| `--min-views N` | instead: every article with at least N views (not with `--spare`) |
| `--all-traffic` | a second column with crawlers and scripts, as the lists up to 2025 were counted |
| `--review FILE` | the review table to apply: what to leave out, the cards' names ([The review table](#the-review-table)) |
| `--review-out FILE` | write the review table, filled with this count, there (it may be `--review`'s file) |
| `--flag-mobile-below P`, `--flag-mobile-above P` | mark an article whose mobile share is under P% (5) or over P% (95) for a person to look at |
| `--format text`, `wiki` or `tsv` | the list's form |
| `--out FILE` | write the list there instead of the standard output |
| `--connections N` | connections to the dumps' site at once, 1 to 3 (3): [the site](https://dumps.wikimedia.org/) caps them at 3 per address and may block a client that uses more. For [a folder of dumps](#on-toolforge), the reads at once, 1 to 3 too |
| `--cards DIR` | also write the list's first articles as SVG cards and a sheet there ([Cards](#cards)) |
| `--card-rows N` | the articles of a card, 1 to 13 (10; with `--cards`, at most `--top`); fewer than 10 keep the sizes of 10 |
| `--bar-width PX` | the longest bar of the Figma template the sheet fills (with `--cards`; the square card's, 952) |
| `--publish-list PAGE` | publish the list on this page of the wiki ([Publishing](#publishing)) |
| `--publish-cards` | upload the cards to Wikimedia Commons (with `--cards`) |
| `--card-prefix TEXT` | what the cards' file names start with (in the wiki's language where the bot has it) |
| `--card-licence TEMPLATE` | the licence template on Commons, by its name or as `{{name}}` (`Cc-by-sa-4.0`) |
| `--card-category NAME` | a category on Commons for the cards, with or without `Category:` (repeatable) |
| `--replace-cards` | upload a new version over a file that is there already |
| `--confirm` | send the writes: without it, publishing only shows what it would do |
| `--cache DIR` | where the wiki's parts of the dumps are kept (`$XDG_CACHE_HOME/mediawiki4s/pageviews`, else `~/.cache/mediawiki4s/pageviews`) |

The list goes to the standard output, and what a person should check to the standard error. Exit
statuses: 0 done, 1 a source failed, a file could not be written or something was not published, 2 a
wrong option (a missing right or credentials for `--confirm` among them), 3 anything else, such as
no connection, and 130 or 143 for a run stopped by Ctrl-C or SIGTERM ([Stopping a
publication](#stopping-a-publication-ctrl-c)). A list that the review leaves short (`list short by
{n}: raise --spare`) ends with 1 before anything is written.

## Cards

`--cards DIR` writes the list's first ten articles (`--card-rows`) as four cards and a sheet, after
the list itself:

- `blue-square.svg` and `blue-story.svg`: the blue look of Wikimedia Ukraine's earlier cards, in
  Montserrat;
- `codex-square.svg` and `codex-story.svg`: the colours and type of
  [Codex](https://doc.wikimedia.org/codex/latest/), Wikimedia's design system, in Noto Sans;
- `cards.csv`: `rank,name,views,bar` for the Figma plugin
  [Google Sheets Sync](https://docs.sheetssync.app/special-data-types.md), each `bar` a width
  such as `612w`.

A square card is 1080 by 1080 pixels, a story 1080 by 1920. A bar's length follows its views. A
name too long for its bar goes onto two lines inside it; on a story the names stand above the bars.
A bar above a longer name is lengthened, so the bars keep the list's order. A name that does not fit
even so is cut with `…` and named on the standard error (`name cut on a card`): give it a shorter
name in the review table's `card_name`.

A card names an article by the review table's `card_name`, else by its item's label on Wikidata in
the wiki's language, else by its title. In Ukrainian a person's name loses its patronymic: three
capitalised words of which exactly one of the last two ends as a patronymic does (`-ич`, `-іч`,
`-івна`, `-ївна`, `-овна`, `-ична`) become the given name and the surname, so
`Шевченко Тарас Григорович` and `Юлія Анатоліївна Свириденко` read `Тарас Шевченко` and
`Юлія Свириденко`; each shortened name is named on the standard error, and a `card_name` is
kept as it is. The title and the footer come from the wiki's language file
([Texts and languages](#texts-and-languages)), English otherwise. The fonts are fetched once from commits pinned with
their SHA-256 and kept under `{cache}/fonts` (both are under the SIL Open Font Licence). The logos
are fetched from Commons as PNG at each run; a logo that cannot be fetched leaves its place empty
and is named on the standard error. When the cards fail, the list is already written: the bot
prints `cards not written: …`, naming the font or address that failed, and ends with status 1 (a
file that cannot be written is named, `card not written: …`, and the others are written); so
does a failed Wikidata lookup (`suggested names not looked up: …`), which leaves the review table
without suggestions, also when no cards were asked for. An
empty list (a `--min-views` that nothing reaches) writes no cards and says so.

The cards name their fonts and do not hold them: open them where Montserrat and Noto Sans are
installed (Figma has both). Each part has an id that Google Sheets Sync can fill (`#title`,
`#period`, `#bar.1` to `#bar.10` (or the card's last row), `#rank.n`, `#name.n`, `#views.n`, `#logo.1`, `#logo.2`,
`#footer`). To fill a Figma template of your own: import `cards.csv` into a Google Sheet, name the
template's layers as the ids, set `--bar-width` to the template's longest bar, and sync.

## Publishing

The bot can publish what it wrote: the list on a page of the counted wiki (`--publish-list PAGE`)
and the cards on Wikimedia Commons (`--publish-cards`, which needs `--cards`). Nothing is sent
without `--confirm`: a run without it is a dry run, which logs in as a run with `--confirm` does
when credentials are set, checks the same rights, and prints what it would publish.

```bash
# The dry run: the page's diff and each card's file name and description page
java -jar "$JAR" --wiki uk.wikipedia --year 2025 --review review-2025.tsv --cards cards-2025/ \
  --publish-list "Вікіпедія:Найпопулярніші статті/2025" --publish-cards \
  --card-category "Example cards"
# The same with --confirm saves the page and uploads the cards
java -jar "$JAR" --wiki uk.wikipedia --year 2025 --review review-2025.tsv --cards cards-2025/ \
  --publish-list "Вікіпедія:Найпопулярніші статті/2025" --publish-cards \
  --card-category "Example cards" --confirm
```

A run publishes after it has written its files (the list, the review table and the cards), the
list first, then the cards, and tells what became of each on the standard error. Something not
published ends the run with status 1; the files are written all the same. With `--publish-list`,
the cards wait for the list: when the list is not saved (refused, or not saved because it has no
articles), no card is uploaded (`cards not published: the list was not saved`), since a card
uploaded then would describe a list its page does not hold, and a later run could not add the link
(a replaced card keeps its first description page). Fix what the line before it names (the page's
markers, a protection, a conflict) and run again: the list and the cards then go up together. A
dry run shows both all the same.

### The account and its rights

`--confirm` publishes as an account, from the same environment as the count
(`MEDIAWIKI4S_BOT_USER` and `MEDIAWIKI4S_BOT_PASSWORD`, `MEDIAWIKI4S_OAUTH2_TOKEN`, or
`MEDIAWIKI4S_ACCOUNT_USER` and `MEDIAWIKI4S_ACCOUNT_PASSWORD`); without credentials it is refused
before anything is sent. A dry run without credentials reads anonymously, and the description pages
it prints name the author as `{account}`. One account publishes on both wikis (a Wikimedia account
is the same on every wiki): it logs in on the counted wiki for the list and on Commons for the
cards, and the rights it needs are checked after the login and before anything is counted, so a
missing right costs no download. A missing right ends the run with status 2, naming the right, the
wiki and the grant a bot password needs for it:

| Right | Wiki | When | The grant in Special:BotPasswords |
|---|---|---|---|
| `edit` | the counted wiki | `--publish-list` | Edit existing pages (`editpage`) |
| `createpage` | the counted wiki | `--publish-list` of a page that does not exist yet | Create, edit, and move pages (`createeditmovepage`) |
| `edit` | Commons | `--publish-cards` | Edit existing pages (`editpage`) |
| `createpage` | Commons | `--publish-cards` | Create, edit, and move pages (`createeditmovepage`) |
| `upload` | Commons | `--publish-cards` | Upload new files (`uploadfile`) |
| `reupload` | Commons | `--replace-cards` | Upload, replace, and move files (`uploadeditmovefile`) |

An upload is also an edit of the file's page: MediaWiki checks `edit` on the file's title before
`upload`
([`UploadBase::authorizeUpload`](https://github.com/wikimedia/mediawiki/blob/master/includes/Upload/UploadBase.php)),
and an edit of a page that does not exist is a creation, which needs `createpage`
([`PermissionManager`](https://github.com/wikimedia/mediawiki/blob/master/includes/Permissions/PermissionManager.php)).
The cards' names are made after the count, so the bot asks for `createpage` with `--replace-cards`
too: a card's name may be new. `--replace-cards` asks for `reupload`, which replaces a file whoever
uploaded it last; MediaWiki lets the file's own last uploader replace it with `reupload-own` alone,
which Upload new files grants
([`GrantPermissions`](https://github.com/wikimedia/mediawiki/blob/master/includes/MainConfigSchema.php)),
but whether the account uploaded each file last is not known before the count, so the bot asks for
the broader right and, without it, stops before counting.

A bot password is made on one wiki and works on every Wikimedia wiki
([Manual:Bot passwords](https://www.mediawiki.org/wiki/Manual:Bot_passwords)), so one with these
grants serves both.

### The list's page

The list is published as the wikitable `--format wiki` writes, whatever `--format` says, between two
markers, `<!-- mediawiki4s-popular -->` and `<!-- /mediawiki4s-popular -->`. What a person writes
around them is theirs and stays as it is:

```text
A person's introduction to the list.

<!-- mediawiki4s-popular -->
{| class="wikitable sortable"
…
|}
<!-- /mediawiki4s-popular -->

A person's notes after the list.
```

- A page that does not exist is created with the list between the markers alone (`createonly`, so
  a page made by someone else since the bot read it is not replaced: run again).
- A page that exists must hold each marker once, the opening one first; otherwise it is refused
  (`{page} not saved: the page must hold … each once`) and left as it was. To start publishing on
  a page a person wrote, add the two markers where the list goes.
- The save is guarded by the revision the bot read, so an edit made in between is never
  overwritten: the wiki merges it, or the bot reads the page again (at most three times).
- The edit summary names the period and the bot, in the wiki's language where the bot has it
  (`popular-publish-summary`, [Texts and languages](#texts-and-languages)).
- A list with no articles (a `--min-views` that nothing reaches) is not saved, so that it does not
  replace the page's previous list with an empty table: `{page} not saved: the list has no
  articles`.

The dry run prints `page {page}:` and the lines that would change, with up to two unchanged lines
on each side (`  ` unchanged, `- ` removed, `+ ` added). The live run prints `saved {page}`,
`{page} unchanged`, or `{page} not saved: {reason}`. A failure whose outcome is not known (no
answer, a server error, or an exception MediaWiki did not expect, `internal_api_error_{Class}`)
ends the run with status 3: the edit may have been saved, so read the page's history before
running again. A stop asked for during that write still ends with 130 (143 for SIGTERM).

### The cards on Commons

The four cards written to `--cards` are uploaded, each under the name
`{prefix} {look} {shape} {period}.svg`: the period is the year, or the first and last day joined by
an en dash (`2026-01-01–2026-11-30`), and the prefix is `--card-prefix`, else the text
`popular-card-file-prefix` (for Ukrainian `Найпопулярніші статті {wiki}`), English for a language without it.
A year of `uk.wikipedia` gives `Найпопулярніші статті uk.wikipedia blue square 2025.svg`,
`… blue story 2025.svg`, `… codex square 2025.svg` and `… codex story 2025.svg`. A prefix is
refused before anything is counted when the wiki would change or refuse the names: a character a
title cannot hold, `/`, `:` or `\`, a Unicode space or a bidi mark, a run of spaces or one at either
end, a lower-case first letter (Commons capitalises it), or a name over 240 bytes.

The published cards hold their texts as the outlines of the fonts' glyphs, so Commons draws them as
the bot did, whichever fonts it has; the cards in the folder keep their texts as text, editable in
Figma. Each card's description page:

```text
=={{int:filedesc}}==
{{Information
|description={{en|1=Most read articles of uk.wikipedia from 2025-01-01 to 2025-12-31, by readers' views.}}{{uk|1=Найпопулярніші статті uk.wikipedia за переглядами читачів з 2025-01-01 до 2025-12-31.}}
|date=2026-01-05
|source=[https://github.com/UkrainianWiki/mediawiki4s mediawiki4s], [[:uk:Вікіпедія:Найпопулярніші статті/2025]]
|author=[[User:ExampleBot|ExampleBot]]
}}

=={{int:license-header}}==
{{Cc-by-sa-4.0}}
{{Wikimedia trademark}}
{{Derived from|Wikipedia-logo-v2.svg|Wikimedia Ukraine logo horiz W.svg}}
[[Category:Example cards]]
```

The description is in English, and in the wiki's language where the bot has it
(`popular-card-description`); the date is the day of the upload; the source links the list's page with
`--publish-list` (by the project's interwiki prefix: none for Wikipedia, `wikt:`, `s:`, `q:`, `b:`,
`n:`, `voy:` or `v:`; no link for another project); the author is the account; `{{Derived from}}`
names the logos the card holds, and `{{Wikimedia trademark}}` marks them; both are left out when it
holds none.

Before any upload the bot asks Commons which of the names exist, and checks every card's texts (see
the known gaps): a refusal of either uploads none of the cards.

- A name that exists is refused (`{name} exists on Commons: give --replace-cards`) unless
  `--replace-cards`, which uploads a new version of the file. A replaced file keeps its description
  page as it is: the dry run says `file {name}: would replace the file there; its description page
  stays as it is`, and the live run `{name}: replaced; its description page stays as it is`. Under
  `--replace-cards` a file that already holds the same bytes is left as it is (`{name} unchanged on
  Commons`).
- Any other warning of Commons (a duplicate of another file, a name once deleted, a bad name) stops
  that upload and every one after it, naming the warnings (`{name} not uploaded: the wiki's
  warnings: …`).
- A refusal of Commons (a protected or blacklisted name, an abuse filter, a file its checks refuse,
  a right missing on that page) stops that upload and every one after it too, naming the refusal's
  code (`{name} not uploaded: ApiError({code})`). A failure whose outcome is not known (no answer,
  a server error, or an exception MediaWiki did not expect, `internal_api_error_{Class}`) ends the
  run with status 3: the card may have been uploaded, so read the file's history before running
  again.

The dry run prints `file {name}:` and the description page of each new card; the live run prints
`uploaded {name}`.

Not published: the sheet (`cards.csv`) and the review table, which stay in the folder for a person.

### Stopping a publication (Ctrl-C)

With `--confirm`, the first Ctrl-C (or SIGTERM) while the bot saves the page or uploads a card asks
it to stop: it says so (`stopping: the write in flight finishes, no other starts`), lets that write
finish, starts no other (the next is told as not saved or not uploaded: `stopped: the operator asked
to stop`), logs out and ends with status 130 (143 for SIGTERM). Anywhere else (during the count,
between two writes), or pressed a second time, Ctrl-C quits at once with 130 (143), without logging
out, as the oversight bot does. A dry run writes nothing (with credentials it logs in, reads the
page and the file names, and logs out), and Ctrl-C quits it at once, without the logout.

## How the views are counted

- **Several files at once:** three dump files are read together, sharing the site's three
  connections, so that one file's search for the wiki overlaps another's download and counting;
  within a file the blocks are decoded, cut into lines, parsed and compressed for the cache on several
  cores. A year of a large wiki downloads in about three minutes and is counted again from the cache
  in under a minute and a half (uk.wikipedia, 2025).
- **Readers' views** rank the list: what Wikimedia's detection takes for people (`user`). They come
  from the [`pageview_complete` dumps](https://dumps.wikimedia.org/other/pageview_complete/readme.html),
  whole months where the period has them and single days elsewhere. Only the wiki's part of each file
  is downloaded, and it is kept as the dump has it, with its counts beside it: a second run over the
  same period reads the network only to see whether a file changed, and a version of the bot that
  counts differently makes its own counts from the kept part, without downloading it again.
- **Redirects and renames are merged**, because the dumps give the id of the page that was shown. A
  page that has since become a redirect (an article merged into another, a title renamed) gives its
  views to the article its target is today. Before ranking, the bot reads every redirect of the wiki
  into the article namespace with the title it names: from the newest dump of the wiki's
  [`redirect` table](https://www.mediawiki.org/wiki/Manual:Redirect_table) on
  [dumps.wikimedia.org](https://dumps.wikimedia.org/) (made
  [once a month](https://meta.wikimedia.org/wiki/Data_dumps)), one download instead of one request
  per 500 redirects, with every change since a day before the dump's run read from the wiki and
  applied. The list is read from the API (`list=allredirects`) instead, and the bot says
  why, when:
  - there is no dump of the last 28 days (the recent changes reach back 30,
    [`$wgRCMaxAge`](https://www.mediawiki.org/wiki/Manual:$wgRCMaxAge));
  - the newest run does not list the `redirect` or the `page` table
    (`no table redirect in the run …`): the bot does not take an older run in its place;
  - the dump cannot be read, or its site fails or is out of reach.

  Since the dumps are made once a month, in the last days before a new run's tables are ready the
  newest run is older than 28 days, and the bot then reads the API's list, which is slower but gives
  the same exact result.

  The count goes on, and the list is as complete, only slower to read. The changes are read so that
  the list is the wiki's as it is now, not as it was on the dump's day:
  - the pages that are redirects now and were made so or edited since (`rcshow=redirect`), each with
    its own title, which leads through it to its target;
  - the edits that turned a redirect into another page, tagged `mw-removed-redirect`, or blanked it,
    tagged `mw-blank` (MediaWiki tests blanking first:
    [`ContentHandler::getChangeType`](https://gerrit.wikimedia.org/g/mediawiki/core/+/refs/heads/master/includes/content/ContentHandler.php));
  - the articles created since, whose titles may now end a chain that led nowhere;
  - the deletion, move, import and merge logs: a deleted page by the id its entry keeps, a page
    restored, moved (both titles: a move may or may not leave a redirect behind), imported (an import
    makes no recent change) or merged asked of the wiki as it is now.

  A log entry of those kinds whose page is hidden from the reader (in practice removed vandalism or
  a suppressed title) is counted and told, and what it changed is not read. The targets of the
  redirects are resolved, each title once and a chain of redirects to its end: offline,
  from the [`page` table](https://www.mediawiki.org/wiki/Manual:Page_table) of the same dump run,
  for every title whose way the two tables finish in the article namespace and no change since
  touched, for all the redirects at once when the list is read, so a later count that day has them
  too; and through the API for the rest of those with views. A redirect loop leads to no article: both the dump's
  tables and the wiki stop where a title repeats, at a redirect. The list and the resolved titles, each with the
  titles it passed, are kept under `{cache}/redirects/` for a day from when the list was read whole;
  a later run that day reads only the changes since and resolves again the titles they touched. A suppressed deletion is in no log an
  anonymous reader sees, so the wiki is also asked about every listed redirect counted toward an
  article that reaches the last place, or that the wiki lists under such an article: a redirect the
  list still has and the wiki no longer does adds nothing, and one the list leads elsewhere gives its
  views where the wiki says. An article's views from all its redirects are therefore known however many there are and
  however few views each has, and the ids are looked up only down to the list's last place. The notes
  give the instant the redirects were read and where from and, for each article of the list whose
  views came from more than one id, those ids' titles and views (`combined:`, the ten most viewed and
  how many more).
- **The total is checked:** the dumps' views of the whole wiki are compared with the
  [REST API](https://doc.wikimedia.org/generated-data-platform/aqs/analytics-api/)'s.
- **All traffic** is asked of the REST API for the article's title and each redirect that leads to it
  today (the wiki's `prop=redirects`).

## On Toolforge

[Toolforge](https://wikitech.wikimedia.org/wiki/Help:Shared_storage) has the dumps in a folder,
`/public/dumps/public`. When that is there, the bot reads both the page views and the redirect tables from
it. Every count, in the page of `popular ui` too, begins with a line that says where they are read:

```text
page views and redirect tables: the dumps in /public/dumps/public
```

Elsewhere it is `page views and redirect tables: the dumps' site`. `MEDIAWIKI4S_DUMPS` names another folder
laid out as the dumps' site is, on any computer; the desktop app reads the variable as well, when it is set
before the app starts. `MEDIAWIKI4S_DUMPS=site` takes the site although the mounted folder is there, as when
the folder is behind it. A variable that names no folder ends the run with status 2 before anything is counted.

A folder is only read, and what it lacks is never downloaded instead:

- without a file of page views the count ends with status 1 and names the file
  (`no such dump file or folder: …`), as it does for one it may not read (`a file could not be read or
  written: …`);
- without the tables, or with an old or a damaged run of them, or tables that may not be read, the redirects
  are read from the wiki's API, as [above](#how-the-views-are-counted), and the bot says why, naming a file
  that could not be read.

The wiki's parts of the page views and their counts are kept under `--cache` from either source. A file of the
folder and the same file of the site count as two versions, so a count that goes over from one to the other
reads the files again. The redirect tables are not kept: from the site they are read as they stream.

## The review table

Some articles are opened by an app, a link on a busy site or a search burst, not by readers; and a
card may need a shorter name than the article's. Those are a person's decisions, made while looking
at the numbers and kept from one list to the next in one TSV file, the review table, which a
spreadsheet (Google Sheets) edits:

```bash
# Count, and write the table filled with what the bot knows
java -jar "$JAR" --wiki uk.wikipedia --year 2026 --review-out review-2026.tsv
# Fill leave_out and card_name in a spreadsheet, download it as TSV, then count again with it
java -jar "$JAR" --wiki uk.wikipedia --year 2026 --review review-2026.tsv \
  --review-out review-2026.tsv --out list-2026.txt --cards cards-2026/
```

| Column | Written by | Meaning |
|---|---|---|
| `place` | the bot | the article's place in the count, before anything is left out |
| `page_id` | the bot | the article's page id, which follows a rename |
| `title` | the bot | the article's title now |
| `readers` | the bot | readers' views in the period |
| `all_traffic` | the bot | all traffic, with `--all-traffic` only |
| `mobile` | the bot | the mobile share, a whole percent |
| `flag` | the bot | `perhaps not readers` when the share is outside `--flag-mobile-below` and `--flag-mobile-above` |
| `suggested_name` | the bot | the name a card would use: the Wikidata label, else the title, without a patronymic |
| `card_name` | a person | the name a card uses instead; empty takes the suggestion |
| `leave_out` | a person | why the article is left out of the list, or `yes` without a reason; `no` keeps it, flagged or not; empty keeps it on the command line, while the page (`popular ui`) leaves a flagged article out until somebody decides |

- The bot counts `--top` + `--spare` articles and writes them in the count's order, left out or not,
  then every row of the table read in whose article this count does not have, with `place` empty, so
  that its decision is kept for another period. A list that loses more articles than `--spare`
  holds is refused before anything is written: raise `--spare`.
- A row of the table read in is matched to an article by `page_id` when it has one, else by `title`
  (`_` read as a space, letter case as written). A row without `page_id` for an article that has
  its own row by `page_id` stops the run before anything is written: delete one of the two from
  the table and run again. The UI's line adds that a count must come before the next decision,
  whose save would write both rows back. The numbers always come from the count: one changed in the table is rewritten by the
  next run.
- An article that the page left out by its limits alone has the flag's text, `perhaps not readers`, in
  `leave_out`. The command line reads it as any reason, so the same table gives the same list; the
  page decides such an article anew by the limits it has then.
- Columns are found by their header, so they may be reordered; the bot writes only its own columns
  back. `title` and `leave_out` must be there; blank lines and lines that start with `#` are skipped,
  and cells are trimmed. Two rows for one article are refused, naming the file.
- The notes name every article left out with its views and reason, each `card_name` used, the rows
  kept from the table that this count does not have, and `list: {n} of {top} articles ({k} left
  out, {s} spare unused)`.

The list of 2025 left these pages out
([the post](http://blog.wikimedia.org.ua/2026/01/13/most-popular-2025/)): a first table for
`uk.wikipedia` may start with these lines.

```text
title	leave_out
Національна суспільна телерадіокомпанія України	technical traffic: left out of the 2025 list
Радіо Свобода	technical traffic: left out of the 2025 list
YouTube	technical traffic: left out of the 2025 list
AWStats	technical traffic: left out of the 2025 list
ChatGPT	technical traffic: left out of the 2025 list
IMGSRC.RU	technical traffic: left out of the 2025 list
```

The wikitable's column headers are in the wiki's language where the bot has them
([Texts and languages](#texts-and-languages)), English otherwise.

## Texts and languages

What the bot writes on a wiki or a card, the list's headers, the cards' words, the edit summary and the
files' descriptions, is kept in the format of MediaWiki's own texts: a JSON file a language in
`bots/popular/core/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/popular/i18n/`. The wiki's language picks
the file. A language without a file, and a text that a file lacks, is written in English.

To add a language:

1. Copy `en.json` to `{language}.json` and translate the texts; `qqq.json` says where each one stands and what
   `$1`, `$2` and `$3` are. A text you leave out stays English. Without the cards' footer their dates and
   numbers are English too.
2. Use no `{{…}}`: this bot fills in names and dates only, so a plural has no number to go by.
3. Add the language to `Labels.Languages` and run `sbt "botsPopular/testOnly *LabelsSpec"`, which names a
   text that cannot be used.

## The local UI

`popular ui` runs the same count in a page of the browser, with the numbers, the flags and the
cards side by side:

```bash
java -jar "$JAR" ui
```

It reads the same environment as the command line (the
User-Agent's contact, the credentials) and prints the page's address,
`popular ui: http://127.0.0.1:{port}/{token}/`, which it opens in the desktop's browser where there
is one; elsewhere, open the printed address. The server listens on `127.0.0.1` only, on a port the
system picks, and every address carries a random token made at the start: a request without it, or
with another `Host`, is refused. It serves until the program is stopped (Ctrl-C).

Two options are for a program that shows the page itself. With `--no-browser` no browser is opened for
the page, the address stands alone on the first line of the standard output, and the bot stops when its
standard input closes, so it ends with the program that started it. `--sign-in-from-input` beside it
has that program keep the sign-in ([below](#signing-in-and-publishing)), a line each: the bot writes
`keep {token}`, answered with `kept` or `not-kept`, and `forget`; the program gives the kept token back
with `sign-in {token}` at the next start, or says `nothing-kept`.

The page has six steps, a tab each. The tab of a step with nothing to show yet cannot be chosen.
Progress opens when a count starts:

1. **Run:** the wiki, by its language and project (the language's field finds one by its code or
   name, and takes a wiki's whole address too), the period, where the current year is counted up to
   yesterday, and how many articles. What you decided in the Review step for this wiki before is used
   again: the bot keeps it in `review-{language}.{project}.tsv` in the folder it was started in, or in
   the file given under "More settings". A path that names nothing (or an empty file) starts a new
   table; the progress's first line says so, or how many decisions the table held.
2. **Progress:** which of the count's five steps runs, how much of it is done, the time so far and,
   once the step has gone on for a few seconds, about how long it still takes; below it, the count's
   lines. One count runs at a time; closing the tab does not stop it, and the page shows where it is
   when opened again. **Stop** ends it: the months and days fetched whole stay on the disk, so the
   next count is quicker, and no list is made.
3. **Review:** every counted article with its numbers and flag, a box **Leave out** with an optional
   reason, and a card name. The box of a flagged article is ticked from the start, so the article is
   left out unless somebody unticks it, which later counts remember. Each decision is saved into the review table as it is made, so the table on disk
   stays the record and a spreadsheet can still edit it between sessions. The limits of the mobile
   share that flag an article can be changed here, without another count; the boxes that nobody
   touched follow them.
4. **Cards:** the cards as they would be written, drawn again after each decision and each change of
   their settings: the rows of a card and, for `cards.csv` alone, the bar width of a Figma template.
   A click opens a card in full, and a link saves it as SVG. What was changed here or
   in the Review step is used by the next count too, until the bot stops.
5. **Write:** the list, the cards and, when asked for, a copy of the review table go into one folder,
   typed or chosen with **Browse…**, which shows the folders of this computer. The files are named by
   the wiki and the period (`list-uk.wikipedia-2025.txt`, `cards-uk.wikipedia-2025/`,
   `review-uk.wikipedia-2025.tsv`), and those of an earlier write for the same period are replaced.
   One that cannot be written does not hold up the others. **Download** saves a single file through
   the browser instead, without a write. Decisions that could not be saved before are saved now, if they
   can be. Nothing is written before this step but the review table.
6. **Publish:** the list on a page of the wiki, the cards on Wikimedia Commons, for an account that is
   signed in or whose credentials the bot was started with.

### Signing in and publishing

"Sign in with Wikimedia" opens Wikimedia's own page in your browser, where you log in and allow the bot
to edit and create pages and to upload and replace files. The bot never sees the password. It hears the
answer on a port of its own on `127.0.0.1` and waits for it for ten minutes. The sign-in lasts until
the bot stops; only [the desktop app](../../apps/popular-desktop/README.md) keeps it for the next start.
While you are signed in, counts read as your account, and a sign-in comes before the credentials of the
environment. Signing out makes the bot forget the sign-in; the permission itself is withdrawn at the wiki, on
[Special:OAuthManageMyGrants](https://meta.wikimedia.org/wiki/Special:OAuthManageMyGrants). When the wiki ends a sign-in by itself, the page says so within a few
seconds.

The Publish step takes what the command line's `--publish-list`, `--publish-cards`, `--card-prefix`,
`--card-licence`, `--card-category` and `--replace-cards` do ([Publishing](#publishing)). "Preview"
shows the same lines as a run without `--confirm`; "Publish", which a preview that went well shows,
writes exactly that. It is refused when a decision or the count has changed since, or when another
account is signed in: preview again. The cards' descriptions link the list's page when the same count's
list was saved from the same page before them. Closing the bot lets a write in flight finish, for four
seconds at most, and starts no other, also when the next one was waiting its turn (writes go ten
seconds apart).

The button is there only when the bot knows its OAuth 2 consumer, the registration that Wikimedia's page
names. `MEDIAWIKI4S_OAUTH2_CLIENT_ID` gives a consumer's id; the bot has none of its own until the
organisation's is registered. To register one, log in on Meta-Wiki and fill in
[Special:OAuthConsumerRegistration/propose/oauth2](https://meta.wikimedia.org/wiki/Special:OAuthConsumerRegistration/propose/oauth2):

| Field | Value |
| --- | --- |
| Owner-only | not ticked |
| OAuth callback URL | `http://127.0.0.1/signed-in`, exactly; the port may differ at each sign-in |
| Client is confidential | not ticked: a program on people's own computers keeps no secret |
| Allowed grant types | authorization code and refresh token |
| Applicable project | all projects |
| Grants | basic rights; edit existing pages; create, edit, and move pages; upload new files; upload, replace, and move files |

Whoever registered a consumer can sign in with it at once; everybody else once Meta's administrators have
approved it ([OAuth for developers](https://www.mediawiki.org/wiki/OAuth/For_Developers),
[the guidelines](https://meta.wikimedia.org/wiki/OAuth_app_guidelines)).

The page loads [htmx](https://htmx.org/) 4.0.2 (BSD-0-Clause) and the stylesheet of
[Codex](https://doc.wikimedia.org/codex/latest/) 2.9.0 (GPL-2.0-or-later), Wikimedia's design
system, from the bot itself, never from another site: their addresses, checksums and licences are
pinned in `ui/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/popular/ui/assets/NOTICE.md`.

## The native executable

The bot compiles ahead of time into one file that starts without Java, with GraalVM Native Image in the
[Liberica Native Image Kit](https://bell-sw.com/liberica-native-image-kit/) 25.0.5.1. Unpack the kit,
then:

```bash
export GRAALVM_HOME={the kit's folder}
sbt botsPopularCli/nativeImage       # bots/popular/cli/target/native/popular, in about 3 minutes
bots/popular/cli/target/native/popular --help
```

It takes the jar's command line and is about 86 MB, the dates and numbers of every language included.
Its build options are in `cli/native-image.args`.

What the bot reaches by name (classes, resources) must be known when it is compiled. That list,
`cli/src/main/resources/META-INF/native-image/ua.org.wikimedia/popular/reachability-metadata.json`, is
recorded, never edited: `sbt botsPopularCli/nativeTrace` runs the jar through a count, the cards, a dry
publication, the local UI, a sign-in and a publication from it under the kit's tracing agent, against an offline stand-in for the sites.
Record it again when a dependency changes.

The same runs check an executable against its jar: the files both write must be equal byte for byte.

```bash
sbt botsPopularCli/Test/assembly
java -jar bots/popular/cli/target/popular-native-check.jar bots/popular/cli/target/native/popular \
  "$JAR" ~/.cache/mediawiki4s/pageviews/fonts
```

CI's workflow `Native` does so on Linux (x64 and arm64), Windows (x64) and, only for a
release's tag and when the workflow is started by hand, macOS (Intel and Apple silicon), since GitHub
often has no free runner for it, and keeps each executable for 7 days; a downloaded one for Linux or macOS needs `chmod +x` first. They
are not signed and not released yet.

## Known gaps

- The native executable's check signs in and publishes from the page, but does not log in with a bot
  password, run the command line's `--confirm` or read the database dump: what only those reach by name would show up as a failure when they run (each was run by hand
  on Linux, on 2026-12-25). There is no executable for Windows on ARM.
- On Windows the executable writes UTF-8: a console of an older code page shows a Cyrillic list
  broken until `chcp 65001`; a file named by `--out` is not affected. Before Windows 10 of 2019
  (1903) the words of its command line must be in the system's own encoding.

- The dumps come a day or two late, a month's file on the first days of the next month.
- A page deleted since the period is listed in the notes, not in the list, and is not joined to the
  article it may have led to: a wrong title that drew readers and was deleted after a rename is
  lost to its article.
- A change hidden from the reader (a log entry of a deletion, move, import or merge whose page is
  hidden) is not read: a redirect it made or unmade keeps its place in the list. The run tells how
  many there were.
- A double redirect (a redirect whose target is itself a redirect) is an error on the wiki, not a
  chain: MediaWiki follows one redirect, so its readers see the middle redirect's page, and the
  dumps count them under that redirect's id. The bot joins that id, like any redirect's, to the
  article at the end of the chain, so those views count toward an article its readers did not see,
  and a reader who followed the link on the redirect's page counts twice. A page that was an article
  in the period and is a redirect now gives its views to the end of its chain too, where the wiki
  will lead once the double redirect is fixed. The wiki lists its double redirects on
  [Special:DoubleRedirects](https://www.mediawiki.org/wiki/Help:Redirects#Double_redirects) and bots
  fix them within days, so these views are few.
- The page and redirect tables of one run are held in memory as rows: the Ukrainian Wikipedia's
  article namespace and redirects take a few gigabytes with the JVM; a larger wiki needs `-Xmx` to
  match.
- Whether Figma keeps an SVG's ids as the names of its layers on import has not been checked; if it
  does not, the layers of a card imported into Figma are named by hand.
- The cards' texts exist in Ukrainian and English only, and a card's title in Ukrainian only for
  Wikipedia.
- A replaced card (`--replace-cards`) keeps its old description page: MediaWiki writes an upload's
  text only on a new file's page ([API:Upload](https://www.mediawiki.org/wiki/API:Upload)), so the
  date, the list's link and the categories stay as the first upload set them until a person edits
  the page. The dry run and the live run say so for each replaced card.
- `--replace-cards` replaces a file of the card's name whoever uploaded it last: the bot does not
  check that its account uploaded the version there. The names hold the prefix, the look, the shape
  and the period, so another's file under one is unlikely, and the dry run names each file it would
  replace.
- Running a finished publication again without `--replace-cards` refuses the cards that are there
  (`{name} exists on Commons: give --replace-cards`) and ends with status 1, even when Commons holds
  the same bytes; to publish the list alone again, leave out `--publish-cards`, or give
  `--replace-cards`, which leaves a file of the same bytes as it is.
- The published cards' outlines place each glyph where the measurer lays it out, left to right:
  there is no bidi reordering, no complex-script shaping and no placing of combining marks (the
  fonts' GPOS mark positioning). So publishing refuses to outline a card whose text holds a
  right-to-left character, a bidi embedding, override or isolate mark, a combining mark (a
  decomposed accent among them), a character of a script that needs shaping (Devanagari, Thai and
  the like), or a character the card's font lacks, naming the file, the character and the text that
  holds it, such as an article's name (`{name}: not published, its text needs shaping the outlines
  lack (…)`). Every card is checked before any upload, so a refusal uploads none; the cards in the
  folder, which keep their texts as text, are not affected. Give such an article a `card_name` the outlines can draw, or
  upload the cards by hand. A composite glyph whose part is placed by matching points rather than
  by an offset has that part drawn at no offset (FontBox reads no such anchors).
- Not there yet: lists of one category or topic, the rule "1,000 views in a day", lists per country.
  Articles popular in Ukraine that the Ukrainian Wikipedia lacks are
  [listed daily](https://uk.wikipedia.org/wiki/Вікіпедія:Проєкт:Популярність/Статті_до_створення/Популярні_в_Україні)
  by another tool.
