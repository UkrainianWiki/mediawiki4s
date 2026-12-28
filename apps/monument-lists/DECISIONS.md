# The monument lists editor: decisions and known gaps

What was decided while building it, where the choice was open, and what it does not do. The reasons at length are in
[the design](../../docs/superpowers/specs/2026-12-26-monument-lists-editor-design.md), the measurements in
[the note on the lists' markup](../../docs/research/2026-12-26-monument-list-markup.md). A new decision or gap goes here.

## Reading and changing the text

- **A broken row** (not closed, a field twice, text without a field) can be changed only by a fix or as wikitext. The parser `mediawiki4s-wikitext` could edit
  rows with a field twice or a stray value without a loss; here the person sees the trouble first, at the cost of a click.
- **A wrong row is worse than a question.** Where it is not certain which row is meant, the person is asked. Fields whose values are common by nature (a place, a
  kind), a value that another row has too, and an id that does not match the config's pattern, such as `S/N`, never tell a row by themselves.
- **"Not found" names the likely rows**, those that fit best, and points to none.
- **A new row has the template's name of the row before it**, else of the first after it: Ukrainian lists use `WLM-рядок` as well as `ВЛП-рядок`. The configuration's
  name is only for a page without rows.
- **The guard before a save** does not compare a new field's place in its row, the template's name in a new row, nor the line ends within a new row.

## Checks

- **A protection number used twice** is told only where the number has a digit (some 3,154 rows have "б/н" and the like) and no row
  with it belongs to a complex, since half the warnings would be noise. A true duplicate within a complex is not seen.
- **The next id** is read from the lists that hold its prefix and checked by the search, which lags behind the newest edits.

- **The shared code names no field or template of a country,** which a test holds (`editor/layers.test.ts`). It does not hold
  what a language writes: the Ukrainian letters for the sides of coordinates and `пкс` for a picture's pixels are in the code, and
  no other language's are read.

## The table and the form

- **A new row with nothing in it is not saved**, nor counted as a change, nor kept by the browser: "Add a row" is one click, and the first editor's trial left an empty row
  on a page so. The review tells of each. It goes when the page is read again.
- **The search finds rows by their template** only by its whole name, or after `{{` by its beginning: a part such as `ряд` would find nearly every row.
- The form keeps the order of the wikitext and shows every field, the empty ones too: people come to fill those.
- A coordinate pair with fewer than three decimals in both numbers is not read as a pair, since a date or a time looks the same; it is typed field by field.
- Shift with a tick box gives the rows between the state of the first one.

## Conflicts and saving

- **Nothing is chosen beforehand**, and closing the dialog decides nothing. An answer pressed within half a second of a new question is not taken, so that a double click
  does not answer two; nothing says so.
- **While questions wait** a row may be mended only so that every other row stays in its place. Of made-up mends about 6% were refused, nearly all of a comment
  without an end; settling the questions first, or giving up the change that asks about that row, frees it.
- **After a save without an answer** the changes are called saved only when each stands on the page. Of such saves that had arrived, 6.6% were told as "not known" in a trial, mostly
  since the wiki rewrites `[[A (b)|]]` when it saves.
  A page whose whole text is the one sent is taken for the person's own save, without a look at whose it is.
- **After reopening** a change that had waited over a mended row may be listed as made, when nothing speaks against it. It is in the list before the save.
- **A row moved to the start of a section** whose heading somebody removed meanwhile may go, unasked, to the start of the section that took one of its rows.
- **Two tabs:** a change undone in one tab while the other still holds it can come back or be gone. What another tab has saved is offered no more once the person
  comes back to this one, or it reads the page.
- **A page is known by its number, not by its title**, and so are the unsaved changes that the browser keeps for it. A page that was moved, once, twice or back, or
  while the editor was closed, has them under whatever title it is opened by, and they are offered once. Moved meanwhile, it is told as moved and nothing goes to the
  old title, where a redirect may stand; the tab that was open changes nothing more, neither on the wiki nor in what is kept.
- **What was kept for a page that is no more** is offered at the page that has its title now, as text or, in a tab that was open, as changes; the wiki is asked first
  whether the page is gone. While the page has another title, it is left for it there. Nothing is removed before it stands in its new place.
- **Some of another tab's changes are told although they are saved:** those of a row in which nothing is as it was, so that it is not recognised, and those made on a
  page that was deleted since, which nobody can read. They are text to copy or to dismiss.
- **Moved to a namespace without the editor**, a page is told so, and the changes are offered as text.
- **Who saved meanwhile is named**, up to three of them, from the page's history, with the difference; the names are never kept. A name that the wiki hides is told as hidden.
- **A page protected meanwhile** is told so before the edit is sent, with the changes as text to copy: such a page has no button afterwards.

- **An old tab** may write a change that another tab has saved back into what the browser keeps, when the person types on in it before coming
  back to the page. That change is then offered once more after a reopening, and is seen to be on the page already, or is asked about. To tell it apart
  while typing, each keystroke would have to read the page anew.

## Photos of a changed ID

These are the only edits beyond the list, so what is not certain is left alone and told.

- **Offered only for what a save changed:** the ids of the saved text against those of the text it was made on, not what was typed. Of a row
  removed with its id the pages are only shown. An id changed twice is offered from what the photos have to what the list has now.
- **Two rows with the same id**, one of which gets another: each offer goes on with the row that it was made for, told by its name, so it never names an id that its row
  does not have. Where the name does not tell (two rows of the same name and id, a name changed by a save in between, a list without names), an offer stays as it was, and the
  offer for the photos that have the shared id already stands beside it. Nothing is ticked by itself in either.
- **A page counts by its own text**, not by the search: a call of a template of `photoTemplates` whose first parameter is the id, as MediaWiki
  reads it (`1=` too, of two the later; comments left out). The names were looked up on 2026-12-27: `Monument Ukraine` and its redirect
  `Пам'ятка України` on [Commons](https://commons.wikimedia.org/wiki/Template:Monument_Ukraine) and on the Ukrainian Wikipedia,
  [`UkrainianNaturalHeritageSite`](https://commons.wikimedia.org/wiki/Template:UkrainianNaturalHeritageSite) on Commons for nature.
  [`Ukrainian monument`](https://commons.wikimedia.org/wiki/Template:Ukrainian_monument) holds the number of another register. A new redirect is to be added by hand.
- **Not seen:** a call within `<ref>` or `<gallery>`, an id that another template or a parameter gives, and a page that the search does not know yet.
- **How the template's name is compared:** by the names of its namespace on the wiki of the page, so `Шаблон:` counts on the Ukrainian Wikipedia and not on Commons.
  Tried on MediaWiki 1.47.1, two calls are taken for one though the wiki shows none: in a branch of `{{#if:}}` that is not taken, and a name with a tab in it. Not
  seen are names written with a leading `:`, with `msg:`, `raw:` or `safesubst:`, with `#`, with a code such as `&nbsp;`, or by another template.
- **Two looks at each change** that share no code: the one that makes it, and a guard that knows only plain forms of a call. The guard finds by itself that the id is
  what the wiki takes for the first parameter: not a second one, nor one that a later `1=` overrides, nor in a call without an end or after an `<includeonly>` without
  one; a call with a tag in it, or with calls and links more than 40 deep, is refused. What the guard does not know is passed over, to be changed by hand. Of 9,000 made-up pages, many of them broken, 3,605 had the old id as MediaWiki 1.47.1 reads
  them: 2,884 were changed, and none of these read otherwise than meant. 242 had both ids and the old call could not be taken out for certain, the guard refused 66, and in 413 the id was not seen, as where
  a template or a parameter within the call gives it.
- **A page with both ids** loses the call of the old one, with its line where nothing else is on it; a call that has other parameters too is left for a person.
  Where the call with the new id is one that the wiki does not show, as in `{{#if:|{{Monument|NEW}}}}{{Monument|OLD}}`, the only one shown is taken out. Taking a call out
  may also join what stood on its two sides: `[{{Monument|OLD}}[x]]` becomes the link `[[x]]`.
- **Whose a photo is** is told by the row's photo and category, the border of the row's item, and the distance. The row's own photo that lies
  too far away speaks against. A category or a photo that another row names too tells nothing between the two, neither for nor against: with no other sign for it the
  photo is not known. A file name in a row means the file that the list shows: where the list's wiki has a file of its own by that name, the name tells nothing of the one
  on Commons, which needs another sign. An area that is not over zero counts as unknown. Without the map server's answer the row's point is used, and the window says so.
- **Nothing is ticked beforehand** when another row or list has or had one of the two ids (as when one save gives A the id B and B the id C), when the new one is of no
  row or of several, or when the search did not say whether other lists have the old one. The rows are those of the saved list, without the changes not saved yet.
- **Another id** given to a photo is only held against the pattern of ids: it may be of a monument of another list.
- **The account** is the one that saved the list. Commons is asked by `mw.ForeignApi` who the person is there, and each edit has `assertuser`, so none goes
  out without an account or under another. After a reload the saver is not known, since no name is kept, and the account of the list's wiki is taken.
- **At least five seconds** lie between two edits, those of other tabs and lists and those refused or left without an answer included: the time of the last is kept by itself
  in the browser, for one wiki whose pages are open, as its storage is. One tab at a time edits, by a lock of the browser (Web Locks, which all
  browsers of the floor have on https); where there is none, no photo is edited, which the window says.
- **The editor dismisses no offer by itself**, only the person does. The search is behind the wiki: on 2026-12-27 none of 50 pages of
  [Commons](https://commons.wikimedia.org/wiki/Special:RecentChanges) edited 1 to 3 minutes before was found by its new text, and all but one of 50 edited 20 minutes before were. So photos just given an id
  that is then changed again are not found at once, and finding none, or changing all that were found, does not tell that none is left. The window says so.
- **While an edit is on its way**, its token asked for included, a save in another tab no longer holds it back: the page gets the id it was approved for, and is offered again by
  the change that took that id's place. If such an edit is then refused or fails, the number of pages taken out does not count it.
- **A browser that keeps nothing** (its storage is full, which the editor says): each tab goes by its own record of the photos. A tab does not see then what another one took
  out, may edit such a page with the id it was approved for, and may write its older record over the newer one once there is room again. The pause between the edits of two tabs is not kept then either.
- **A row that loses its id** (emptied, removed, or given one that does not fit the pattern) while another row keeps the same one changes no offer and takes no waiting page out.
- **An approval is for one page and one new id.** Once a save of the list, in this tab or another, changes that id, the pages still to get it are taken out and not edited: neither
  with the id that was chosen nor, unasked, with the one that came in its place, which may be that of another row with the same id. This is looked at anew right before each edit. The window tells how many were taken out;
  their photos stay offered, by the old id or, where the edit was on its way already, by the one it has given. Pages chosen for an id that the list has no more by then are not begun with.
- **A block, a limit, a lost session or a lost answer ends all**; a page that is protected, deleted, renamed or edited since it was shown is passed over,
  and so is one that a block of some pages alone is of (`blockpartial` in the wiki's answer). A failure within the wiki (`internal_api_error_…`) may come after the
  edit was made, so it counts as a lost answer. After a lost answer the page is read before anything is sent to it. One at which
  the wiki fails so again is passed over, and the others go on. One at which the server gives an HTTP error (5xx) each time
  stops them each time, since that is mostly the whole site; a person can then only drop what is left.
- **A save that the browser sent twice:** where a connection is cut without a byte of an answer, Chromium sends the request again by itself, and the wiki answers that nothing
  was changed. The editor then looks in the history: its own save is told as saved, somebody else's same change as theirs. The photos are offered in either case, since the list has the new ids.
- **An edit of the same account from elsewhere**, a lost one that arrives late among them, may come between the last look at a photo's page and the edit. That gap is
  the way of one request: 5 to 50 ms on a wiki on the same computer, some tenths of a second to be expected on a real one. Nothing is overwritten in it, since the edit names
  the revision it was made on: MediaWiki 1.47.1 joined the two where they were in different lines, refused the second as a conflict where they were in the same one, and made no
  second revision of the same edit. A joined text is one that the guard has not seen.
- **Closing the window or the editor stops the edits** after the one on its way. What is left is kept in the browser under the number of the list's page, and goes on only when the person says so.
- **A page passed over is told only until the window is opened again**; it still has the old id, so looking for the photos finds it once more.
  Not so one passed over because the wiki failed at it twice: that edit may have been made, and then the page is not found again. Its history tells, so look there before
  closing the window.
- **The summary** on Commons is in English, on the list's wiki in its language. The change tag is only put on the latter, since it is one of that wiki.
- **Over 200 pages** are given as a list, for a bot.

## Wikidata

- Only shown. An id is copied only into an empty field, and no value is offered from an item with another monument's id.
- A list whose config has no `wikidataPrefix` (the Dutch one) says that nothing can tell whether the item is of the monument.
- References of statements are not shown.

## Browsers

- **The oldest are Chrome and Edge 110, Firefox 115 and Safari 16**, by the versions of
  [MDN's data](https://github.com/mdn/browser-compat-data) (8.1.14). `toSorted`, `toSpliced`, `toReversed` and `with` of arrays set all three, and the loader
  looks for these. [MediaWiki counts more as modern](https://www.mediawiki.org/wiki/Template:Compatibility_browser), Safari from 12.1 and Chrome 109 among
  them; for those the editor's code would have to be written in an older way throughout.
- **Three things that Firefox 115 or Safari 16.0 lack are not used**, though most browsers have them: a lookbehind in an expression, `:has()` in the styles (a
  menu marks what holds it, `useOpenMark`), and `Intl.Segmenter` without another way. Without the last, in Firefox before 125, a summary that is too long
  may be cut within a joined emoji, never within a letter or its accent.
- **A row of the types' `lib`** (`ES2023`) holds the language's own functions, and the list of `gadget/bundle/floor.ts`, kept by hand, those of browsers and styles.

## The texts

- **The files keep MediaWiki's form** (`{{PLURAL:$1|…}}`, in it `1=…` for one number alone, and `$1`), which translators know, and nothing more of it: a test
  fails for any other. Forty lines read it, by the browser's own `Intl.PluralRules`, which banana-i18n asks too; without that library the script is 24 KB
  smaller (10 KB packed), with the same texts for all numbers tried.
- **A plural goes by the language of the text**, not of the reader: an English text for a reader of Russian says "21 changes". Readers of Rusyn get
  the Ukrainian texts, as before.

## Ours, and what others have

- **Only the rows near the window are drawn, by our own code** (`virtual.ts`). A list of 592 rows was drawn in 0.7 s so, in 6.1 s with every row, and in 11.3 s
  with every row under the browser's `content-visibility: auto`, which spares the painting and not the making of the rows (Chrome 159, 2026-12-27, on a
  machine with other work: read them as proportions). The price is that the browser's own search does not find a row that is not drawn.
- **Vue and Codex are the wiki's own in the script; the site is to have them, with Codex's tokens and icons, from npm in its bundle**, as
  [Codex's guide](https://doc.wikimedia.org/codex/latest/using-codex/developing.html) says.
- **No part of MediaWiki's core is copied** (its titles, messages, notices, widgets): the licence allows it, but each expects `mw`, jQuery and the wiki's data,
  and we alone would follow its fixes.
- **The site is to load nothing from a wiki's `load.php`.** Toolforge's rules [do not forbid it](https://wikitech.wikimedia.org/wiki/Help:Toolforge/Web), though a
  [draft policy](https://wikitech.wikimedia.org/wiki/Wikitech:Cloud_Services_Cross_Site_Policy) asks to keep such loads few. But the
  [promise of stability](https://www.mediawiki.org/wiki/Stable_interface_policy/Frontend) is for code that runs on a wiki, the answer needs the wiki's own
  start-up code, and the wiki would learn who reads the site.
- **A monument's name in a list is the field that its configuration names** (`nameField`), else the first column of text: the Dutch lists have the province's code before it.

## The script on a wiki

What wikis have, looked up on 2026-12-27:

- MediaWiki 1.47.1 has Vue 3.5.13 and Codex 2.7.0; the Ukrainian Wikipedia (1.48.0-wmf.9) Vue 3.5.45 and Codex 2.9.0
  ([its list of libraries](https://raw.githubusercontent.com/wikimedia/mediawiki/wmf/1.48.0-wmf.9/resources/lib/foreign-resources.yaml)).
  Both have every function, component, property and event that the editor uses. `@wikimedia/codex` is offered whole there, with its styles.
- ResourceLoader parses the scripts of gadgets and of wiki pages as ES2019 and puts an error in the place of a newer one
  ([Module.php](https://github.com/wikimedia/mediawiki/blob/wmf/1.48.0-wmf.9/includes/ResourceLoader/Module.php), `validateScriptFile`),
  so that is what the build writes. 1.47's own parser and minifier take the files.
- Only Vector 2022 and Minerva bring Codex's tokens and a dark mode. In Vector legacy, MonoBook and Timeless the light values beside
  the tokens are seen; the build's test holds each to Codex's own.

What was decided:

- **The editor takes the whole page** and hides the rest, rather than lying in a layer that scrolls by itself: the table's sticky parts and its
  drawing of only the rows in sight go by the window. Notices of the wiki stay in sight.
- **It does not open when the wiki's Vue or Codex lacks something it uses**, and names that. The build finds what is used in the templates, so nobody keeps
  a list. The same is done for events. A property whose meaning changed or a slot that is gone is not seen by this.
- **Temporary accounts have no button**, as those who are not signed in.
- **Commons and Wikidata are read without the account**, since nothing there is private. Commons is reached with it only for the photos of a changed id.
- **Nothing in a frame**: the wiki lets its articles be shown within another site's page, where unseen clicks could be led to a save. The loader puts
  no button there, and the editor's file refuses too.
- **The script is written so that saving does not change it**: MediaWiki turns every saved text into Unicode's NFC, by which an expression with a sign that this takes
  apart would no longer be one (one of a library's was so). What would change is written by its number, and the build stops where that would not mean the same.
- **An open menu of fixes stays as it was opened**, though a lookup answers meanwhile. The entries of a settlement's or an order's input still follow what is
  typed, and the wiki's articles come below the page's own a moment later; what is picked there is seen in the input.
- **While VisualEditor or the wiki's own wikitext editor in place is open, a click says to finish that first**, and the editor does not open over what is typed there.
- **Links to the wiki's own pages have the address that the wiki itself gives**, so that they are right on a wiki for trials too.
- **The address leads an open editor to another row**, once a window over the list is closed.
- **The browser's Back**, while the editor is open: when it was opened by a link to `#monument-lists` on the page, the address changes and the editor stays (it goes to
  the row that the earlier address names, if any); when by the button, the wiki's page is left as at any other time. The changes are kept in the browser.
- **The loader is silent when its one question fails**: there is no button then, and nothing says why but the browser's list of requests.
- **In Minerva** the button is an icon, as its neighbours are, and that it loads is said in a notice.
- **In Vector 2022 on a narrow window** the skin itself puts the button into its menu "More".

What it does not do:

- The three files' versions are not compared: old and new ones may meet for the five minutes that browsers keep them.
- `monument-lists.js` is 530 KB (156 KB packed), nearly all of it the editor's own code and texts; both languages are always loaded.
- An address with an id finds the first of several rows with it.

## Not tried

- Wikipedia itself: the script was tried with real saves on a MediaWiki 1.47.1 of our own, in its five skins, with made-up lists and templates. It has no Wikidata, no
  sign-in across wikis and no replicas that lag. No regular editor has used it.
- Firefox, Safari and screen readers.
