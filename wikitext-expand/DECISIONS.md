# Decisions and known gaps of `mediawiki4s-wikitext-expand`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47, and what it does not have. A new decision or gap goes
here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser); how pages are read is in
[the parser's list](../wikitext/DECISIONS.md).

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
- A page `MediaWiki:Key` that is not there has the text of the message, from `messages` too; without it the call stays as it is written.

## Marks

- A template that is called again **without arguments** gives the same text, so its tags have the same marks, as in MediaWiki: `tags` has a tag once though
  `marked` has its mark twice.
- `text` has each tag written out as the page has it, with the calls in it as they are written: what they mean is for the extension of the tag.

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

- `formatnum`, `plural` and `grammar` have the rules of **Ukrainian and English**. On a wiki in another language, and in a text of the interface for one
  (`MediaWiki:Sunday/pl`), they are the problem `NoLanguage`.
- They were compared with MediaWiki in each of the two languages on 60,000 random numbers and 30,000 random calls of `plural` and `grammar`, with no
  difference. What looks like a mistake is MediaWiki's: `{{formatnum:1e20}}` stays `1e20` in Ukrainian, and `{{formatnum:12345678901234567890}}` ends with
  three zeros.
- `{{plural:}}` knows a form for one number (`0=none`) but no names of forms: `few=b` is a plain form with that text. So it is
  while `$wgUseLeximorph` is off, as it is by default in 1.47.
- `{{gender:Name|a|b|c}}` is a problem for a name that an account may have, since only the wiki knows what the account has told of itself. For an address, a
  name that no account may have or no name it is the form of somebody who has told nothing. With one form or none it is that form. The names that
  MediaWiki takes for accounts though they look like an address with an empty part (`1:2:3:4:5:6:7:`) are taken for addresses.
- `{{formatnum:abc}}` puts a page into the wiki's category for numbers that cannot be read. `Expansion.categories` does not have it.
- `{{grammar:@metadata|…}}` is a problem: MediaWiki takes the names of the authors of its rules for a rule.

## The start of a line

- A call whose text begins with `{|`, `:`, `;`, `#` or `*` gets a new line before it, unless it stands first in a line. A template that is called at the
  start of a line hands that down to a call that its own text begins with: MediaWiki does so with `$wgUseParsoidParser`, which is on by default since 1.47. A
  wiki that turns it off gives one empty line more there.

## Limits, files and redirects

- A template's text that is longer than `includeBytes` is left out, as in MediaWiki, and is not held while it grows. Any other text, such as an argument, may
  be twenty times as long; past that its outermost call stays as it is written, where MediaWiki goes on until its memory ends.
- The tags that calls make may have so many characters together too, and past that a call that makes one more stays as it is written.
- The notices of `unstripDepth` and `unstripBytes` have the number without the language's blanks or commas (`5000000`).
- `{{#ifexist:Media:a.jpg}}` asks `PageSource.filesExist`, since a file of a shared repository has no page on the wiki. A source that does not tell leaves
  the call as it is written.
- No redirect leads to `Special:Mypage` and the five like it (`$wgInvalidRedirectTargets`): such a page is put in as text. They are known by their English
  names only.
- A page of a namespace that the wiki does not let be transcluded (`$wgNonincludableNamespaces`) is put in, where MediaWiki writes a link.
- The control character U+007F becomes `?` in the page as in its templates; `action=expandtemplates` keeps it in the page.

## Names, addresses and the time

- Upper and lower case follow Unicode's own rules, but for the first letter in `{{ucfirst:}}` and `{{lcfirst:}}` on the wikis of the languages for which
  MediaWiki 1.47 has others: `tr`, `az`, `kaa` and those that take `tr`'s (`Languages`). `{{ucfirst:}}` was compared with PHP's on all 2,927 characters that
  have another case. The first letter of a **title** is `TitleCodec`'s, which has no rule of a language (`i` is `I` in Turkish too) and differs for a few
  letters (`ა`, `ǆ`, `ﬁ`).
- On a wiki whose language has variants (`sr`, `zh` and 13 more) MediaWiki looks for a page that is not there by its names in the other variants. The module does
  not: the page is taken for missing, and the problem `Variants` tells so.
- The page of a user without an account is written with the address in one form, as in MediaWiki: `User:2001:db8::1` is `User:2001:DB8:0:0:0:0:0:1`.
- Addresses are those of a wiki whose script is `{scriptpath}/index.php` and whose `$wgFragmentMode` begins with `html5`, without `$wgActionPaths`,
  `$wgVariantArticlePath` or `$wgMainPageIsDomainRoot`. An address of a page of another wiki is a problem.
- `{{CURRENTYEAR}}` and its like are given for the languages that write them with the digits 0 to 9, and `{{CURRENTTIME}}` for those that write `03:04`; for
  the others the variable is a problem, as it is in a year without four digits. The two lists in `Clock` were measured with 1.47.
- `{{DISPLAYTITLE:}}` with markup or `&`, `<`, `>` in it is a problem: it is read when the page's HTML is made.
- The notice of a second sort key, and `{{anchorencode:}}` of such a notice, show nothing where a tag stood. MediaWiki shows its own mark there
  (`UNIQ--ref-…-QINU`).
- `{{#tag:syntaxhighlight|<nowiki>…</nowiki>}}` loses its `<nowiki>`, as on a wiki with the extension SyntaxHighlight.
- U+007F in the site's messages, in its name and in the title of the page becomes `?`, as in a page, so that nothing there can pass for a mark.
- `$wgRestrictDisplayTitle` is taken to be on, and the server's address to have no IPv6 address in it.
- A counter of a limit does not go back when a call is left as it is written, and a mark that MediaWiki numbers through all pages of one process begins at 0 for
  each page here. A page that passes `includeBytes` can so end a call earlier or later than on a wiki.
