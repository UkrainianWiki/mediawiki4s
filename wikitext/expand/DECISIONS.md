# Decisions and known gaps of `mediawiki4s-wikitext-expand`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47, and what it does not have. A new decision or gap goes
here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser); how pages are read is in
[the parser's list](../core/DECISIONS.md).

## A call that cannot be expanded

- The whole **outermost** call (or parameter) of the page stays as it is written, not only the part that cannot be expanded: half a table with a call in it
  would be a text that neither MediaWiki nor the page has. Its tags, sort key and title to show are taken back. What it has counted towards the limits is not.
- Such a call is **not failed ahead of time**: `{{#if:x|a|{{#invoke:…}}}}` is `a`, since MediaWiki does not look at the other branch either.
- **A page of another wiki** (`{{w:a}}`) is not asked for, though a wiki that allows it (`$wgEnableScaryTranscluding`) would show it.
- **A special page** (`{{Special:Version}}`) is not expanded. MediaWiki puts in the few that may be, and writes a link for the others.
- A redirect to another wiki counts as a page that is not there.

## Notices and messages

- MediaWiki's notice of an error is in the wiki's language if `ExpansionSite.messages` has its text, else in English, and a problem tells which text was
  missing. A text with a call in it (`{{PLURAL:$1|…}}`) is not filled in: the English one stands for it.
- **A message that a page names** (`{{int:…}}`, `mw.message`, a page `MediaWiki:Key` that is not there) is looked for in `ExpansionSite.messages`, then asked of
  `PageSource.messages`, once a page. One that the wiki lacks is `⧼key⧽`, as in MediaWiki; one that nobody knows about leaves the call as it is written, with the
  problem `MessageNotKnown`. The notices of MediaWiki itself are only looked for in `ExpansionSite.messages`, since they are fetched together.
- **A page `MediaWiki:Key/de`** may show the message `key` in German, for which the source is not asked: that it has no message by the whole key does not
  make the page missing, so the call stays as it is written, with the same problem. `{{int:key/de}}` and `mw.message` do ask by the whole key, for which MediaWiki
  has the German text too: a source that answers `Missing` says that there is none in that language either (the API tells it so), and one that cannot tell leaves the key out.
- **A page may ask its source for `Limits.messages` different messages**, 1,000, where MediaWiki has no bound: each may be a request to a wiki, and a message can name new ones without an end.
  Past that the call stays as it is written, with the problem `OverLimit("messages")`. The messages that the page's own text names by `{{int:}}` are asked for in one question before it is expanded,
  also in a branch that is not taken; those that templates, modules and other messages name are asked for one by one. Links to pages `MediaWiki:…` are not counted: they are one question.
- **A message with calls or tags in it and with `$1`** is read again at each call. All that is read so may have twice `includeBytes` characters; past that the call stays as it is written, with the
  problem `OverLimit("includeBytes")`, where MediaWiki goes on. Any other message is read once, and what has no room is seen to have none, as in MediaWiki.
- **`&#32;`, `&nbsp;`, `&#160;` and `&shy;` in a message** become the characters that they stand for before anything else reads it, as MediaWiki's `MessageCache::get` has it, so a source
  may give the text of the message's page as well as what the API tells.
- The texts of messages count together against `Limits.mostText`, as other texts that are held.

## Marks

- A template that is called again **without arguments** gives the same text, so its tags have the same marks, as in MediaWiki: `tags` has a tag once though
  `marked` has its mark twice.
- `text` has each tag written out as the page has it, with the calls in it as they are written: what they mean is for the extension of the tag.
- A reader of tags (`TagsOfPage`, which the module of the HTML has for footnotes) hears of each tag when its mark is made, as MediaWiki runs extensions then. A template that holds a tag which must be made again at each call
  (a reference) is not kept for its next call. A call that is given up is forgotten by the reader too.
- The text of such a tag is expanded without the arguments of the template around it. A call in it that needs what is not here stays as it is written, with a
  problem at the call that gave the tag; the rest of the text is expanded.

## The state of a page

- A template may ask for the page of the wiki that it is on by `{{/a}}`: it goes by the page that is expanded, not by the template's own name, as in MediaWiki.
- Whether a page has subpages is told by `NamespaceInfo.subpages`.
- A tag inside `{{#tag:nowiki|…}}` is written out. MediaWiki leaves its own mark there (`UNIQ--ref-…-QINU`), which readers then see.

## Numbers

- `#expr`, `#ifeq` and `#switch` calculate, round, compare and write numbers as PHP 8.3 does, with 14 digits. `round` was compared with PHP's on 400,000
  numbers and differed on one, 6.8E-299 to 310 places.
- `sin`, `exp`, `^` and their like come from Java's `Math`, whose last digit may be another than that of the C library: the 14 digits hide it but for a
  number that is nearly a half of the last one.

## The language

- `formatnum`, `plural`, `grammar`, `#time` and `#timef` have the rules of **every language that MediaWiki 1.47 knows** (598 codes), from a table that MediaWiki
  writes itself (`languages/rules.tsv`, `scripts/wikitext-truth.sh save-language-rules`): the digits and signs of a number and its groups, CLDR's rules of plural
  forms, the names of months and days, the formats of dates, and the rules of `{{grammar:}}`. A page reads only the lines of its own languages. A code that is not
  there is the problem `NoLanguage`.
- They are compared with MediaWiki's answers to about 29,000 calls, in all those languages (`SavedLanguagesSpec`), and in Ukrainian and in English also on 60,000 random numbers and
  30,000 random calls of `plural` and `grammar`. No language is left out and no call differs. Two are as odd here as there: in Levantine Arabic (`apc`) a number is read back with the
  digits 1 to 9 as Arabic ones (`{{formatnum:12345|R}}` is `١٢٣٤٥`), and in Colognian (`ksh`) only a whole 1 or 0 has a form of its own, while `1.0`, `1,000`, `-1`, `∞` and
  what is no number have the form of many.
- A number too large for PHP (`{{formatnum:1e400}}`) is `INF` or `∞`, as ICU has it for the language, and a language's own digits are read also on a wiki that writes 0 to 9.
- What looks like a mistake is MediaWiki's: `{{formatnum:1e20}}` stays `1e20` in Ukrainian, and `{{formatnum:12345678901234567890}}` ends with three zeros.
- **The cases of `{{grammar:}}`** are there for the 12 languages whose rules MediaWiki has as data (az et he ka ku mn nb nn rsk ru sv uk). For the 17 whose rules are PHP code
  (bs cu dsb fi ga hsb hu hy kaa kk ksh la os se sl smn tyv, with the languages that take theirs, as `sh` and `vot`) a call is the problem `NoFunction("grammar")`, never a
  word in a wrong case. In any other language the word stays as it is, as in MediaWiki.
- **A wiki may write with the digits 0 to 9 although its language has others** (`$wgTranslateNumerals`), which `siteinfo` does not tell: `ExpansionSite.ownDigits`. The 19 wikis of
  Wikimedia that do are a list kept by hand (`ExpansionSite.ownDigitsOn`).
- **A text for each way of writing** (`-{zh-hans:…; zh-hant:…}-`) is not made into one: on a wiki whose language has several (Chinese, Serbian, Crimean Tatar and 12 more) it stays as
  it is written, with the problem `ScriptConversion` at the call that brought it or at the stretch of the page's own text. A text without the marks is right in the language
  itself, which MediaWiki shows as it is written; for a reader's choice of one way it changes the whole page, which is not here.
- `{{plural:}}` knows a form for one number (`0=none`) but no names of forms: `few=b` is a plain form with that text. So it is
  while `$wgUseLeximorph` is off, as it is by default in 1.47.
- `{{gender:Name|a|b|c}}` is a problem for a name that an account may have, since only the wiki knows what the account has told of itself. For an address, a
  name that no account may have or no name it is the form of somebody who has told nothing. With one form or none it is that form. The names that
  MediaWiki takes for accounts though they look like an address with an empty part (`1:2:3:4:5:6:7:`) are taken for addresses.
- `{{formatnum:abc}}` puts a page into the wiki's category for numbers that cannot be read. `Expansion.categories` does not have it.
- `{{grammar:@metadata|…}}` is a problem: MediaWiki takes the names of the authors of its rules for a rule.

## Dates and times

- `{{#time:}}` reads a date as PHP does, so a **month's name only in English**: `1 січня 2020` is an error in MediaWiki too, while `1 January 2020` is
  not. It writes the names in the wiki's language, or in the one that the call names. The reader was compared with PHP 8.3 on 1.2 million random dates
  and the functions with MediaWiki on 90,000 random calls in Ukrainian and as many in English, with no difference.
- Four digits alone are a year (`{{#time:Y|2020}}`), as MediaWiki has it; for PHP they are an hour and minutes.
- The parts of **other calendars** (`xj`, `xi`, `xm`, `xo`, `xt` with a letter, `xh`, and of `xk` all but the Thai year `xkY`, with which Thai dates are written) are the problem `NoFunction("time")`.
- A third argument of `#time` that is a language MediaWiki does not know (`123`) gives the page's language there. Here it is the problem `NoLanguage`, since which
  ones a wiki knows depends on its extensions.
- The rules of the zones are those of the **Java that runs the module**, which has them from the same database as PHP, but maybe from another year. So they
  differ where a country has changed its clocks lately: Java's of 2026f and PHP's of 2026.1 for Morocco, much of Canada and Cuba, from the end of 2026 on. Before
  1970 some zones differ, which Java's data has merged.
- `I`, whether it is summer time, differs without a problem being told for Ireland, for Namibia from 1990 on and for Morocco from 2018 on.
- At the ends of what a number holds (`@9223372036854775807`) the notice may be the one for a year too large where MediaWiki has that for one too small, or
  the other way round.
- For a time of the expansion outside the years 1 to 9999 whatever goes by it is a problem.
- `T`, the short name of the zone, is a problem where Java and PHP may call it otherwise: before the zones had their present names, in Ukraine
  before July 1990. For the zones of Morocco, Türkiye, Belarus, Guam, Namibia, Palestine and a few islands and stations, and for `CET`, `EET`, `MET` and `WET`
  as names of zones, Java's name may differ from PHP's without a problem being told.
- The names of months and days are the wiki's own messages (`march-gen`, `may_long`) in its own language. For one that the site does not give the usual
  name is taken, and `MessageNotKnown` tells so.
- **`{{#formatdate:}}`** (`FormattedDates`) reads the forms of MediaWiki's `DateFormatter`, with the names of months of the page's language in the first case, whole or short, and writes the one that its second argument
  names. The order that a reader may have chosen in the settings of an account is not known here: it is always the one of a reader without a choice. What MediaWiki does with odd dates is kept: 31 February and
  day 99 are dates, `0 BC` is `--001`, and a date with its month in the genitive (`15 січня 2001`) is none.
- A page's times are counted as in MediaWiki, whose formats may have 6,000 bytes together. A date of more than 1,000 characters is not remembered, so the
  same call written twice counts twice then.

## The start of a line

- A call whose text begins with `{|`, `:`, `;`, `#` or `*` gets a new line before it, unless it stands first in a line. A template that is called at the
  start of a line hands that down to a call that its own text begins with: MediaWiki does so with `$wgUseParsoidParser`, which is on by default since 1.47. A
  wiki that turns it off gives one empty line more there.

## Sizes (`{{PAGESIZE:}}`, `{{REVISIONSIZE}}`)

- **`PageSource.sizes` tells them**, in bytes of UTF-8. Unless a source says otherwise, it asks for the pages' texts. A page that the expansion has read already is not asked for again. One that the
  source does not know about leaves the call as it is written, with the problem `PageNotKnown`.
- **Each page costs one of the page's expensive questions, once**, a special page too. Past the limit the size is 0, as in MediaWiki, with the problem `OverLimit("expensive")`.
- **Gap: the index page of a work** (ProofreadPage) has the sizes of its fields and categories together in MediaWiki, not that of its text. Here a page whose text the expansion has read, or whose source tells no sizes, gives that of the text, without a problem.
- **`Used.sized` has the pages asked about**, since MediaWiki counts them among the page's templates.
- **`{{REVISIONSIZE}}` is the size of the revision** that the page's state names (`PageState.Saved`), else of the text given when that is made into HTML, and 0 in a text that is only expanded,
  as `action=expandtemplates` has it. Whoever renders only a part of a revision, or another text in its name, tells the size of the whole with the state (`size`), as our API does: for a
  redirect, whose first line it takes off, and for `expandtemplates` with `revid`.
- **What a page asks of itself** (`{{PAGESIZE:}}` or `{{REVISIONID:}}` with its own name) is answered from the revision that is expanded, when the state tells that this is the newest
  (`OwnRevision.Newest`): it costs no expensive question, and the page is not listed among its own templates. For an older revision MediaWiki gives the old one's size, but counts and lists it
  (`Older`). A text that is not saved, or whose state tells nothing, is asked about as any other page (`OfSource`).
- **`#ifexist` of a page that was asked for its size or revision is not counted again**, as MediaWiki's cache of links knows then whether there is one.

## Addresses of files (`{{filepath:}}`)

- **It needs `ExpansionSite.files`** (`wiki.site.fileRules`), which `LiveWiki` and `HtmlRenderer` give; without them the call is the problem `NoFunction("filepath")`. What a file is tells
  `PageSource.files`, asked once a page together with the modules' questions. The files that the page's own text names are asked for in one question when the first address is needed, those of a branch
  that is not taken too.
- **A book, a sound or a video in a size**, and a picture without a size of its own, is the problem `NoFile`: which picture there is of it is decided by the wiki's extensions. Without a size the
  address is that of the file. A photo asked for as wide as it is, or wider, has its own address; one asked for by its height alone (`x100`) too.
- **Such a file is none of the page's files**, as in MediaWiki; `Used.askedFor` has it.
- **The marks by which Wikimedia counts where its files are asked from** (`?utm_source=…`) are left out of the address.

## Protections (`{{PROTECTIONLEVEL:}}`, `{{PROTECTIONEXPIRY:}}`)

- **`PageSource.protections` tells them**, asked once for each page, there or not, and only when a call needs it. One that the source does not know about leaves the call as it is written, with the
  problem `PageNotKnown`. The first question about a page is one of the page's expensive ones, and each question about what is no page of the wiki; past the limit the answer is empty.
  `{{PROTECTIONLEVEL:}}` of an action that is not done with such a page (`upload` of one that is no file) does not make the next question free, as in MediaWiki.
- **A protection that has ended is none.** One that has an end makes the page depend on the time (`Used.readsTime`); `Used.guarded` has the pages asked about.
- **The actions are MediaWiki's own**: `edit` and `move` of a page that is there, `upload` of a file, `create` of a page that is not. A wiki may have more (`$wgRestrictionTypes`): of such one without
  a protection `{{PROTECTIONEXPIRY:}}` is empty, where MediaWiki says `infinity`.
- **A protection by another page** (`cascade`) is not told, as in MediaWiki, whose functions for those (`{{CASCADINGSOURCES:}}`) are the problem `NoFunction`.
- **The levels of pending changes** (`{{PENDINGCHANGELEVEL:}}`, of the extension FlaggedRevs) are the problem `NoFunction`.

## When a page was saved and by whom (`{{REVISIONDAY}}`, `{{REVISIONUSER}}`)

- **Of the page itself they are those of the revision that is expanded** (`PageState.Saved.made`), whatever has been saved since. Without a `PageState`, or without `made`, each is the problem
  `NoVariable`.
- **A text that is not saved** is of the time of the expansion, as in MediaWiki. Who will have saved it is the problem `NoVariable("revisionuser")`: MediaWiki has nothing there, and in a preview
  the reader's own name.
- **Of another page `PageSource.revisions` tells it**: its newest revision, for one expensive question a page together with its text and size. A page that is not there has a day and a month of `0`
  and nothing else, as in MediaWiki. A name that is hidden is empty.
- **The time is that of the wiki's zone as its clock is set now** (`$wgLocalTZoffset`), not as it was then: a page saved on a July evening is an hour earlier when it is read in winter, and
  may have another day. `Used.clockOffset` has the offset that was taken, `None` where no such time was: a caller that keeps the page makes it anew when the zone has another one. MediaWiki does
  not, and may show the old hour for as long as its cache keeps the page. The page does not depend on the time by this (`Used.readsTime`), so `action=expandtemplates` gives it no `ttl`, as there.

## What the wiki counts (`{{NUMBEROFARTICLES}}`, `{{NUMBERINGROUP:}}`)

- **`PageSource.numbers` tells them**, asked once a page and only by a page that needs one (`Used.readsNumbers`). Without them the calls are the problems `NoVariable` and `NoFunction`.
- **A group that the source does not name has no members.** The names of groups are read in any case. The groups that an account is in by itself (`user`, `autoconfirmed`, `*`) have none in
  MediaWiki, which counts the rows of the others; the API gives all accounts for `user`, which the functions leave out.
- **The pages of a category** (`{{PAGESINCATEGORY:}}`) come from `PageSource.categorySizes`, asked once a category. A source that does not know them leaves the call as it is written, with the problem
  `NoFunction`. They are never counted from the texts of the pages: most pages have their categories from templates, so the number would be too small without a word.
  - The first question about a category counts towards `Limits.expensive`. Past the limit it has 0 pages for the rest of the page, as in MediaWiki, and modules, which keep their own count, fail.
  - Where the wiki's language has variants, a category without a page of its own is the problem `Variants`: MediaWiki would look for it by its name in the others. So a source that knows the size there, but not whether the category has a page, leaves the call as it is written with the problem `PageNotKnown`. Past the limit this is not asked.
  - These problems, and that of the limit, are told at every call, since a call that is given up takes its problems with it; the source is asked once.
- **The pages of a namespace** (`{{PAGESINNAMESPACE:}}`) are not here: the problem `NoFunction`. A wiki has to allow them (`$wgAllowSlowParserFunctions`).

## Coordinates (`{{#coordinates:}}`)

- **They are as the extension GeoData makes them** on the branch REL1_47, for a wiki that has the function. `Expansion.coordinates` has them, the primary ones first; the text has only the
  errors. The sizes of a place by its type (10 km for a `city`) and the 1,000 m of any other are those of the extension itself, which no `siteinfo` tells.
- **A page may have `Limits.coordinates` of them**, 2,000 as on Wikimedia's wikis, where the extension has 500 by itself. The next one shows the error, those after it nothing, with
  the problem `OverLimit("coordinates")`.
- **An argument is the word for the primary place when it has that word anywhere in it** (`primary school`), in any case, as in MediaWiki.
- **A size past the end of whole numbers** (`dim:99999999999999999km`) is what PHP leaves of it in 64 bits, a negative number too.
- **`prop=coordinates` of a wiki lacks some of them**: when a page is saved, another place that is the primary one's to six digits is not kept. `coordinates` has it, as MediaWiki's own answer for a
  page has. A picture's place that its file tells is not there either.
- **The category of pages with wrong coordinates** is not in `Expansion.categories`, as none is that only finds pages with something in them.
- **A dotless `ı` and a capital `İ` count as an `i`** in the word for the primary place, by Java's rules for case; in MediaWiki they do not.
- **A `{{#coordinates:}}` in an argument of another** leaves the outer one its arguments. GeoData reads all calls with one object, so there the inner call takes the place of what the outer one had read.
- **A number that is not written with the digits 0 to 9 and a point** (`1,5`) is read by the rules of the wiki's language, and where these are not here (`LanguageRules`) its call stays as it is written, with the
  problem `NoLanguage`.

## Functions that write nothing

- `{{SHORTDESC:}}`, `{{#isin:}}`, `{{#assessment:}}`, `{{#related:}}`, `{{#insider:}}`, `{{PAGEBANNER:}}` and `{{noexternallanglinks}}` (also with a `:`) give an empty text, on a wiki that has them, and **what they tell the wiki is not
  kept**: the short description, the place above, the assessments, the pages beside, the languages not to be linked. Their arguments are read as those of any function, so a sort key in one counts, as in MediaWiki, and a
  footnote or a category goes with the text.
- **A banner is not shown** (`{{PAGEBANNER:}}`): MediaWiki's skin puts it above the page, outside the text. A picture that it names is not among the files of the page, where MediaWiki has it, nor is the category
  of pages whose banner has unknown parameters.
- **Whether a function is called with a `#`** no wiki tells. The library knows it of those of Wikimedia's wikis; of another both `{{#name:}}` and `{{name:}}` are taken for its call, and
  stay as they are written with the problem `NoFunction`. So on such a wiki a template of that name with a colon in it is told as a function.

## Parts of pages (`{{#lst:}}`, `{{#lstx:}}`, `{{#lsth:}}`)

- They are those of the extension LabeledSectionTransclusion as MediaWiki 1.47 has it. All 151 saved expansions of Ukrainian, German, Hebrew, Portuguese and English wikis are its own, with the tag's and the attributes' names in the wiki's language
  (`<Abschnitt Anfang=a/>`, `<קטע התחלה=a/>`, `<trecho começo=a/>`).
- **Only tags that the page itself has are seen**, not those that its templates give or that stand in a heading. One in a line that begins with a comment or a mark of transclusion is seen, though the page shows a heading there: the preprocessor sees none. A part that is not there is an empty text without a problem. A begin without an end goes to the end of the page.
- **A tag that begins a part gives what it holds** (`<section begin=a>text</section>`) with `{{#lst:}}`, and not with `{{#lstx:}}`.
- **A page that puts itself in by `{{#lst:}}`** or `{{#lstx:}}` gives the notice of a loop. `{{#lsth:}}` looks for no loop, as in MediaWiki, and neither do the others find one that goes over a redirect: these end by the depth of the expansion.
- **`{{#lsth:}}` reads its text twice**, as MediaWiki does: first by itself, then as what a template gives, where `{{{1}}}` is the heading that was asked for. Its headings are counted from `T-1` within what it gives.
- **The name of a heading** is compared without regard to case in Latin letters alone: `{{#lsth:a|один}}` does not find `== Один ==`.
- **The heading that ends a part at the very start of the page** makes MediaWiki give the page without its last byte. Here the last character goes, where MediaWiki leaves half of a letter that has two bytes.
- **MediaWiki's limit of 1,000,000 nodes is what stops real pages**, here as there: each call counts 2 to 4 for every tag that it passes until it has its part, whatever the tag is, and 1 for every node that it puts in. A page with a call for each of
  300 parts that have 50 templates each comes out whole, and one of 500 parts with a template each has passed it.
- **A bound of our own** comes after it: in one expansion these functions put in and compare at most 20 times `includeBytes` of characters, 42 million with MediaWiki's limits; each line that `{{#lsth:}}` looks at counts as 10, and so does each node past the
  limit of nodes. A call after that stays as it is written, with the problem `OverLimit(includeBytes)`. MediaWiki has only its limit of time there.
- **Gap: a whole page put in many times is not bounded** when it gives little: 2,000 calls of `{{#lst:a}}` without a part, or of `{{:a|x}}`, for a page with 280,000 comments take 6 seconds, and 5,000 take 32. Nothing counts there but the time.
- **Gap: a page that puts itself in by `{{#lsth:}}` to the last depth**, with headings in it, differs there: a heading or two more than MediaWiki gives, or one where it gives only the notice of the depth. 5 of 7,962 pages by chance do, no other differs by these functions.
- **Gap: a page put in again over more than two redirects.** MediaWiki follows two, and shows the third page as the text that it is. But it keeps where it ended, and when the page is asked for again in another frame (another `<pages>`, `{{#lst:}}`), it goes on from there: of scans 7 → 4 → 1 → 3 the first `<pages from=7 to=7/>` shows "REDIRECT", the next one scan 3 (saved case `chain-1`). In one frame, `{{A}} {{A}}` has the same text twice. Here it is always the first. To have it, both of MediaWiki's memories would be needed, by frames, for chains that its special pages list as broken.
- **The category of pages that ask for a part which is not there** is not in `Expansion.categories`, as none is that only finds pages with something in them.

## Scans of a work

What `<pages>` of ProofreadPage needs is here, the tag itself [in `wikitext-html`](../html/DECISIONS.md#scans-of-a-work-pages).

- **Which scans a work has only the source tells** (`PageSource.scans`, by the page of its index), since they follow from its file and its `<pagelist>`. `None` is "not known", which leaves the tag as it is written. `Used.works` has the works that were asked for: a page changes with them when the file does.
- **The namespaces of scans and works** (`ExpansionSite.scanSpaces`) go by their canonical names `Page` and `Index`. Without these they are 250 and 252, and nothing when the wiki does not list `<pages>`. The older numbers of Wikimedia's wikis are not taken: 106 is the index in the English Wikisource and a portal in the French one.
- **How far a scan is proofread** (`ScanText.levelOf`) is read from its text: its `<pagequality>`, or 1 without one. Gap: a text that is stored as JSON, which the extension reads too, and a level by the categories of very old pages.
- **What stands between two scans, and what joins a word that is cut there** (`ExpansionSite.scanJoins`), are settings of a wiki that `siteinfo` does not tell. `ScanJoins.on` knows them of Wikimedia's wikis by their ids, a list kept by hand from [`InitialiseSettings.php`](https://noc.wikimedia.org/conf/InitialiseSettings.php.txt), read on 2027-01-02: the Japanese, the Thai and the Chinese Wikisource put nothing between two scans, and in the Chinese one `__PAGEJOIN__` joins, not a hyphen. Of the extension's other settings there `wgProofreadPageNamespaceIds` is not taken, since the names tell the namespaces; `wgProofreadPageBookNamespaces`, `wmgProofreadPageShowHeaders`, `wgProofreadPageUseStatusChangeTags` and `wgProofreadPageEnableEditInSequence` change nothing that `<pages>` writes, but the tabs, the editor and the log.
- **The language of scans** is told by the source (`PageSource.scanLanguages`), since it follows from the page of their index and a page of settings of the wiki. Each scan is asked about once a page. Without an answer it is the wiki's.
- **What scans call** is told to the source once their texts are there (`PageSource.expectCalled`), so that one far away may ask for the templates together. The texts are read for that as the page reads them later, once, and only until they are longer together than `includeBytes`, since a page puts in no more. Where a tag takes only parts of longer scans (`onlysection`), the templates of the later ones are asked for as they are needed.
- **A text that is expanded as a page of its own** (`TagPage.expandedOn`, for the table of contents of a work) has the title that it is given, tags that nobody reads and comments taken out, as `action=expandtemplates` gives it. It shares the pages and messages that are known with the page around it, and its length counts for what that page holds.
- **A scan that is put in** is its body, without the header and the footer that are saved with it in `<noinclude>`.

## Limits, files and redirects

- A template's text that is longer than `includeBytes` is left out, as in MediaWiki, and is not held while it grows. Any other text, such as an argument, may
  be twenty times as long; past that its outermost call stays as it is written, where MediaWiki goes on until its memory ends.
- `Limits.Default` is MediaWiki's. `Limits.Large` is for pages that MediaWiki cuts: a text of 10 MB from templates and 50 MB in tags; the depths are the same, since they
  take stack.
- The tags that calls make may have so many characters together too, and past that a call that makes one more stays as it is written.
- The texts of places, of indicators and of maps' words are counted together, apart from the tags, and may have so many characters too (`Run.holdBeside`): a template can put one long argument into each of
  a thousand of them. Past that the outermost call stays as it is written, or a tag of the page itself, with the problem `OverLimit("includeBytes")`.
- The notices of `unstripDepth` and `unstripBytes` have the number without the language's blanks or commas (`5000000`).
- `{{#ifexist:Media:a.jpg}}` asks `PageSource.filesExist`, since a file of a shared repository has no page on the wiki. A source that does not tell leaves
  the call as it is written.
  A source that has `files` alone gives such a call the problem too, unless a module has read the file (`mw.title.new('File:…').file`) before it on the page: then it is known.
- No redirect leads to `Special:Mypage` and the five like it (`$wgInvalidRedirectTargets`): such a page is put in as text. They are known by their English
  names only.
- A page of a namespace that the wiki does not let be transcluded (`$wgNonincludableNamespaces`) is put in, where MediaWiki writes a link.
- The control character U+007F becomes `?` in the page as in its templates; `action=expandtemplates` keeps it in the page.

## Names, addresses and the time

- Upper and lower case follow Unicode's own rules, but for the first letter in `{{ucfirst:}}` and `{{lcfirst:}}` on the wikis of the languages for which
  MediaWiki 1.47 has others: `tr`, `az`, `kaa` and those that take `tr`'s (`FirstLetter` of `mediawiki4s-model`). `{{ucfirst:}}` was compared with PHP's on all 2,927 characters that
  have another case. The first letter of a **title** goes by the same rule, but that `ß` stays as it is, as on all of
  Wikimedia's wikis ([their setting](https://github.com/wikimedia/operations-mediawiki-config/blob/master/wmf-config/UcfirstOverrides.php)): a wiki without it writes `Ss`, and none tells which it does.
- On a wiki whose language has variants (`sr`, `zh` and 13 more) MediaWiki looks for a page that is not there by its names in the other variants. The module does
  not: the page is taken for missing, and the problem `Variants` tells so.
- The page of a user without an account is written with the address in one form, as in MediaWiki: `User:2001:db8::1` is `User:2001:DB8:0:0:0:0:0:1`.
- Addresses are those of a wiki whose script is `{scriptpath}/index.php` and whose `$wgFragmentMode` begins with `html5`, without `$wgActionPaths`,
  `$wgVariantArticlePath` or `$wgMainPageIsDomainRoot`. The address of a page of another wiki is the one that the wiki's map of
  prefixes gives (`ExpansionSite.interwiki`); a prefix that is not there is the problem `OtherWiki`.
- **The wiki's own prefixes mean nothing in a title** (`w:en:A` on the wiki that calls itself `w` and `en` is `A`), as in MediaWiki, and one alone is the main page. After such a
  prefix a name of over 255 bytes with its namespace counted in is refused; MediaWiki counts without the namespace, and gives special pages 512.
- **Special pages** are known by the wiki's own list of their names (`ExpansionSite.specialPages`, from `wiki.site.specialPages`). A name that two pages have
  goes to the last one that has it, unless it is the first name of another, as MediaWiki decides it. Whether one that is not listed exists is the problem
  `SpecialPage`: a site made without the list knows none. `siteinfo` gives the pages in the order of the software's own list, while MediaWiki decides by the
  order of the names in the wiki's language, so a name that two pages have further on in their lists may lead to the other of them here.
- `{{:#name:x}}`, which names only a part of a page, stays as it is written; MediaWiki writes `[[:]]`.
- `{{CURRENTYEAR}}` and its like are a problem in a year without four digits.
- A title that a page gives itself (`{{DISPLAYTITLE:}}`) is **HTML**, with the bold and italic, the tags and the styles that MediaWiki lets a title have, all of them
  closed (`TitleTags`). One that is not the page's own, or has a tag that no title may have (`<div>`, `<br>`), is dropped without a problem; MediaWiki
  warns the editor and puts the page into a category, which `Expansion.categories` does not have. It was compared with MediaWiki on 20,000 random titles, with no difference.
  Once formatting has begun again 10,000 times in it, the rest is written without, with the problem `OverLimit("formatting")`.
- The notice of a second sort key, and `{{anchorencode:}}` of such a notice, show nothing where a tag stood. MediaWiki shows its own mark there
  (`UNIQ--ref-…-QINU`).
- `{{#tag:syntaxhighlight|<nowiki>…</nowiki>}}` loses its `<nowiki>`, as on a wiki with the extension SyntaxHighlight.
- U+007F in the site's messages, in its name and in the title of the page becomes `?`, as in a page, so that nothing there can pass for a mark.
- `$wgRestrictDisplayTitle` is taken to be on, and the server's address to have no IPv6 address in it.
- A counter of a limit does not go back when a call is left as it is written, and a mark that MediaWiki numbers through all pages of one process begins at 0 for
  each page here. A page that passes `includeBytes` can so end a call earlier or later than on a wiki.

## The repair of badly nested tags (`expand.tidy`)

- **It is ours, not a library's.** MediaWiki leaves codes of characters as they are written, and wraps loose text in paragraphs while the tree is still being
  changed. A library that gives a finished tree offers neither.
- **It knows the tags that a page can have.** Left out are forms, frames, scripts, `<template>`, `<select>`, `<col>` and `<colgroup>`, which the filter of
  tags does not let through, and the insides of `<svg>` and `<math>`, which only extensions write. They are read as unknown tags.
- **Whether an element of some name is open** is known by counts and not by a search, so that no page can make the repair slow by opening many.
- **Formatted text that is never closed begins again in every paragraph**, by the rules of HTML 5, so a page of 1 MB can ask for hundreds of millions of
  elements. The repair makes 200,000 of them by itself at most, and then leaves the text unformatted and tells the problem `OverLimit("formatting")`. MediaWiki has no such limit and runs out of memory.
- **A comment without an end that begins with `!`** at the end of a page: `<!--!` and `<!---!` are `<!--!-->` and `<!---!-->` in MediaWiki and an empty comment here. All other odd comments of 100,000 random texts are the same.

## The filter of tags (`expand.filter.TagFilter`)

- **Its lists are copied from MediaWiki 1.47**: the tags and attributes that `Sanitizer` lets through. A wiki cannot add to them here, as an extension can
  in MediaWiki.
- **An attribute `data-…` with a Cyrillic `м` or `п` in its name is taken out**, as in MediaWiki, which looks for the wide `＿` (U+FF3F) byte by byte and
  so meets its bytes in other letters.
- **`attr(` many times in one style** is looked at in one pass. MediaWiki's search gives up on such a style and calls it insecure; here it is insecure only
  when it holds what is looked for.
