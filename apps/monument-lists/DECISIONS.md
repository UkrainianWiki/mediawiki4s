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
- **The guard before a save** does not compare a new field's place in its row, the template's name in a new row, nor the line ends within a new row.

## Checks

- **A protection number used twice** is told only where the number has a digit (some 3,154 rows have "б/н" and the like) and no row
  with it belongs to a complex, since half the warnings would be noise. A true duplicate within a complex is not seen.
- **The next id** is read from the lists that hold its prefix and checked by the search, which lags behind the newest edits.

## The table and the form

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
- **After reopening** a change that had waited over a mended row may be listed as made, when nothing speaks against it. It is in the list before the save.
- **A row moved to the start of a section** whose heading somebody removed meanwhile may go, unasked, to the start of the section that took one of its rows.
- **Two tabs:** a change undone in one tab while the other still holds it can come back or be gone.

## Wikidata

- Only shown. An id is copied only into an empty field, and no value is offered from an item with another monument's id.
- A list whose config has no `wikidataPrefix` (the Dutch one) says that nothing can tell whether the item is of the monument.
- References of statements are not shown.

## Not tried

- No real save: that comes with the script for the wiki, on a disposable wiki. No regular editor has used it.
- Firefox, Safari and screen readers.
