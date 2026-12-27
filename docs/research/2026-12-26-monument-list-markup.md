# How the monument lists' markup breaks, and what the editor does to it

The evidence for [the monument lists editor](../superpowers/specs/2026-12-26-monument-lists-editor-design.md), to be shown to the
people who keep the lists before they are asked to try it. Wikipedia's editors have seen an editor save pages with their
markup damaged, so "it is safe" is no answer: each claim here has a number and the way it was measured. Only the breaks of the
lists and the reading and writing back of pages also have a command that measures them again (section 5).

Measured on 2026-12-26 on the Ukrainian Wikipedia: its lists of Wiki Loves Monuments and Wiki Loves Earth, the archived and the special ones
included. No account names were kept.

## 1. How the lists break today, edited by hand

Every version of 4,362 pages was read, 116,474 versions. 1,981 edits (1.7%) left a row or the text beside it broken. The commonest:

| what broke | edits | half mended within | over a year |
|---|---|---|---|
| a photo written as a link or with display options (`Photo.jpg\|thumb`) | 689 | 2 days | 52 |
| text without a field's name in a row | 380 | 14 months | 195 |
| a field written twice | 266 | 6 days | 27 |
| a stray `}}` | 204 | under an hour | 26 |
| a row that is not closed | 111 | under an hour | 3 |

An edit may be in several lines. What spoils the whole page is seen and mended at once; what spoils one value stays. These are slips
in long wikitext, not carelessness, and no comparison with an editor that nobody has used yet.

On that day 112 rows of 45 pages in use were broken: 34 where a value is lost or a field has two, 50 with a needless `|thumb`, 28 with
the same value twice.

## 2. What the editor changes in a page

It reads the page into spans and replaces only the span of the value that the person changed. It does not write the page anew from
what it understood, which is how an editor comes to change what nobody touched.

| claim | tried on | result |
|---|---|---|
| read and written back without a change, a page is the same to the byte | 2,359 pages of 108 sources, 203,853 rows | all the same |
| each row is where another reader finds it | 2,510 broken old versions, 244,920 rows, against this project's Scala parser | they differ only after a `<ref>` without its end; on four such versions the wiki's own page showed the editor's reading right |
| a change goes to the right row when others edited meanwhile | about 284,000 changes a run, replayed over the lists' real history, three runs | none on a wrong row; at most 1.7% asked about |
| the text to save is what was meant | 4,137 right saves on 1,460 lists; 49,147 pages each damaged by one character | no right save refused; every damage found but 45, which were blanks |
| a change waiting over a broken row is not lost | some 13,200 random sessions with such rows | none lost without being told |
| two programs written apart make the same edit | about 580,000 simple edits, against this project's Scala parser | the same but for layout ([more](2026-12-26-editing-broken-wikitext.md)) |

For scale: in June 2015 VisualEditor's own team wrote about 158,000 pages back without a change and 99.95% came back so
([message](https://www.mail-archive.com/wikitech-l@lists.wikimedia.org/msg81569.html)). It rebuilds the text of all of Wikipedia's markup, which is a harder task than
changing a value in a list, so the numbers do not compare the two; they show what kind of trial to ask an editor for.

## 3. What went wrong on the way

- The first version put 30 of some 284,000 changes on a wrong row, 112 when it did not know the versions in between. The causes, a town as the only thing
  shared and ids such as `S/N`, were removed. An earlier statement of ours that there were none was wrong.
- In made-up scenes that are harder than the real history (ids used again for other monuments), about 200 of 25,000 still had
  a change on a wrong row. The list of changes before the save shows it.
- Choosing "this is my row" could at first replace a newer value of somebody else without a word. A review found it before anybody
  used it.
- The first search called tables with headings inside "without a header", mostly falsely. That kind was removed from the numbers above.

## 4. What is not known yet

- No edit has been saved with it yet, neither on a real wiki nor on a trial one.
- Nobody but its makers has used the editor. The numbers are of its parts, on the lists' real text, not of people at work.
- Firefox and Safari have not been tried.
- The other countries' lists were only read and written back, 709 pages of them.

## 5. Measured again

- The lists' breaks: `npm run broken` in `apps/monument-lists` (its README).
- Reading and writing back: `tools/corpus.ts` there.
- The other trials of section 2 were run by scripts that are not in the repository, so their numbers can't be repeated from it yet.
