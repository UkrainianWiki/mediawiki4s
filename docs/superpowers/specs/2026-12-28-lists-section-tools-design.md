# Section tools for the monument lists editor (design, 28 December 2026)

**Status:** approved by the owner, 28 December 2026. Points marked **(my call)** were decided by the writer of this document and not by the owner.
It adds to [the editor's design](2026-12-26-monument-lists-editor-design.md), whose rules hold here too.

## Intent

The first editor who tried the script on a real list
([the page](https://uk.wikipedia.org/wiki/Вікіпедія:Вікі_любить_пам'ятки/Голодомор/Полтавська_область)) had to regroup it from the old raions to
hromadas and to reorder its sections. The editor cannot do that, so it was done by hand in the wikitext. Changing rows was "already pleasanter"; this is what still
sends people back to the wikitext.

**What the owner decided:** the editor gets tools for sections. Grouping the rows by the main lists is not one of them: it may be a job that a bot does once, and rows
whose place is uncertain may go to a bigger, separate app that knows the monument lists as a whole.

## Goals

1. Add, rename, reorder and remove sections without seeing wikitext.
2. Move all ticked rows to a section, an existing or a new one, in one step.
3. The same safety as for rows: nothing else on the page changes, others' edits are not overwritten, every step can be undone and is listed before the save.

**Non-goals:** proposing a section for a row; sorting sections or rows by name; moving rows to another page; changing the text between sections, the columns or the
colours; dragging with the mouse.

**Anti-goal:** a section tool that sometimes moves a row to the wrong section, or loses a comment beside one, without telling. Where it is not certain, it refuses and says why.

## What was found

The 365 special lists of the Ukrainian Wikipedia with `WLM-рядок`, read on 2026-12-28, the archived lists of the old raions left out:

- **356 have sections**, up to 79 on a page: 4,301 in all, 56 of them without rows. A section has 2 rows in the middle case, 8 or fewer in nine of ten, 276 at most.
- **A section is a row of the same table**, not a heading between two tables (18 headings with rows are of that other kind):

  ```
  |-
  |colspan=9 bgcolor=lightyellow|
  === [[Вікіпедія:Вікі любить пам'ятки/{область}/{район}/{громада}|{район}/{громада}]] ===
  |-
  {{WLM-рядок
  ```

  It varies a little: `colspan` is 9 or 12, the colour may be `AliceBlue`, a blank line may stand before the heading, the last `|-` may be missing.
- **4,085 headings are one link and 216 have none.** 2,754 lead to a list that exists, and 1,966 of these show the last two parts of its title.
- **A heading often stands twice on a page** (1,394 of the 4,301, on 155 pages), since many pages have a second table for the special nomination. Within one table only 16 do.
- **On 14 pages sections have sections**: an oblast's heading (`==`) with its raions (`===`) under it. Such a parent has no rows of its own but is not empty.
- In 24 sections something other than rows stands between them.
- The main lists have hardly any sections: 1,552 of the 1,560 pages with `ВЛП-рядок` have none.

What the editor has today: it shows the headings, ticks a whole section, and moves one row up, down or to the end of another section. It does not show an empty section of this
form, so a row cannot be moved to one. A header template followed at once by a heading row is shown as an untitled "Table N" without rows. When others have saved
meanwhile, it already finds a section again by its heading, its order among those of the same name, and its rows (`tableIn` in `wikitext/follow.ts`).

## Approaches

**What to build.** Three ways were put to the owner: the tools alone; the tools and a button that proposes a section for each row from the main lists; a bot alone.
The owner chose the tools, and the grouping as a possible bot job.

**How to build them (my call):**

| | For | Against |
|---|---|---|
| **New kinds of change, each of a whole section** (chosen) | One step is one change: made whole or not at all. A section is found again by the rules there are. A moved section takes along a row that somebody has just added to it | Every part that knows the kinds of change learns the new ones |
| Headings as mends (`wikitext/mend.ts`), rows as the moves there are | Fewer new kinds | A step falls into pieces, of which a newer revision may take some and not others: a heading twice, or rows under the wrong one. A mend finds a text that stands twice only at its exact old place, and a third of the headings do |
| A section cut and put elsewhere as one stretch | Simple to write | Anybody's edit of one of its rows meanwhile makes the whole step fail |

The second was the first choice of this document, until a check against the code showed what stands against it.

## What people see

**A section's menu,** at its heading, as a row has one:

```
 ☐ Полтавський район/Диканська громада   ⋯          + Add a row
                                          ├ Rename…
                                          ├ Move up
                                          ├ Move down
                                          ├ Add a section below…
                                          └ Remove            (only when it has no rows)
```

What cannot be done says why, as in a row's menu. An empty section is shown, with "no rows" beside its name.

**Ticked rows** get "Move to a section…" beside "Set a field…":

```
 Move 8 rows to a section
 ( ) Полтавський район/Диканська громада
 ( ) Полтавський район/Опішнянська громада
 (•) A new section
     Name   [ Полтавський район/Решетилівська громада      ]
            links to the list …/Решетилівська громада   [no link]
     After  [ Полтавський район/Опішнянська громада      v ]
                                            [Cancel] [Move 8 rows]
```

- The untitled tables without rows are not offered, nor a parent heading.
- The rows go to the section's end, in the order they have on the page. Rows that cannot be moved are left where they are and named with the reason, as the bulk
  field does. Rows that the search hides are counted, as there.
- A section that a move empties stays; the notice after the move offers to remove it, and so does the review **(my call)**: some lists keep empty sections on purpose.
- **A new section goes after** the section of the first ticked row unless the person picks another place **(my call)**. It is a copy
  of the heading row it goes after, with its level; after a parent, of the parent's first section.

**The name (my call):** as the person types, the wiki's lists whose title holds the words are suggested. Picking one writes the link as most lists have it, the last two parts
of the title shown; a name typed without picking is written as plain text. Renaming opens the same field, with the link and its text apart. A name already used
in the same table is told, and allowed. A name that would not be read back as this heading (a line end, `=` at its ends, unclosed brackets) is refused.

**Order of sections…** in the page's menu and in a section's: all sections of the table in a list with up and down buttons, applied as one step. "Move up" and "Move
down" are the same step for one section. A section keeps its rows and stays in its table.

**Before the save** the review has a line for each: "New section X, after Y", "Section renamed: A → B", "Section X moved, now after Y (8 rows)", "Section X removed",
"8 rows moved to X", the rows named when it is opened. The proposed summary names them shortly: "sections: 2 new, 1 renamed; moved 8 rows".

## How it works

- **The reader gives a section without rows too**, with the place where its first row goes, its level, and which table of the wikitext it is in. It does so only for a heading row inside a table
  that is open there; a heading outside a table with no rows stays plain text. A page without such a section reads as before. What today takes every table without rows to have a header
  (`change.ts`, `damage.ts`, `mending.ts`) is changed with it.
- **Four new kinds of change:** a section added (its name, the section it goes after, and a key by which rows are put into it before it is on the page), renamed (from, to), moved (the
  section it goes after, or first in its table) and removed. They name a section of the page as read, as the changes of rows do.
- **They are applied in one order**, whatever order the person made them in: new sections, rows, names, the order of sections, removals. A moved section is the heading row with everything up to
  the next one, as it is by then, so its rows go with it whoever put them there. A section is removed only if it has no rows by then.
- **How a heading row is written** comes from the page, by copying. For a page without any, the country's file says it (`sectionRow` in `config/more/`); without that key no section
  can be added there. The shared code names no country's markup.
- **The kept record** gets a new version number, since an older editor cannot read the new kinds; that one tells of a newer record already. The older record is read as it is.
- **The guard before a save** (`damage.ts`) finds the headings by code of its own, not the reader's: they are those meant, in that order; each row that was not moved is under the heading it was
  under; no text between rows is gone.

**Refused, with the reason told:**

- moving a section that has a broken row, a row held in another, or anything but rows, `|-` and blank lines (24 sections have other text);
- moving sections, and removing a parent, on the 14 pages with sections in sections **(my call)**; renaming, adding, removing an empty lowest section and moving rows work there;
- any section tool while conflicts wait, as mending is today;
- adding, moving and removing where a section is a table of its own, with its own header (10 pages of nature lists). Renaming works there.

**When others edit meanwhile (my call):** a section step is made whole on the newer page or not at all. One that cannot be made is told, with its text to copy, and holds no save up; no new
kind of question is asked.

A section is found again for certain only when it still has its heading and either that heading stands once on both pages, or a row of the section is found in it, or all headings of the page stand
as they did. Otherwise a step on it is not made, and told: two empty sections of one name are not told apart by their order alone.

| Somebody else | What happens |
|---|---|
| changed rows of a section that I moved or renamed | both are kept |
| added a row to a section that I moved | the row goes along |
| added a row to a section that I removed | the section stays, and I am told |
| renamed the section that I renamed otherwise | theirs stays, and I am told |
| renamed or removed the section that I moved, or removed the one that I renamed, so that it is not found for certain | my step is not made, and I am told |
| removed the section that my rows go to, or that my new one goes after | I am asked for a section, as today for rows; a new section goes to the table's end |
| did the same as I | nothing is left to do |

If a move of rows out of a section ends with a row staying there, a removal of that section made in the same sitting is not made either, by the rule above.

## Tests

- Each tool on each way of writing a heading row that was found, the text compared whole.
- Over a copy of all 365 lists: every section renamed and back, moved down and up again, a new one added and removed, each giving the page as it was to the byte; every refusal counted by reason.
- Replayed over the lists' real history, as rows were: no step made in part, no row under a heading other than meant, and no step lost without a word. How many are told as not made is counted.
- An older record, and a newer one read by the editor of today.
- The first editor's page: from its text before the regrouping to the headings and rows of the text after, with the tools alone.
- In a browser on the real page with every save stopped; on a wiki of our own with saves.

## Order of work

1. **Moving ticked rows** to an existing section that has rows, with the grouped line in the review. Useful alone, and needs none of the new kinds.
2. **Sections:** the reader and the guard, then add, rename and remove, and the new section in the move window.
3. **Reordering.**

Each is a pull request of its own; a trial version follows the second and the third.

## Success

An editor regroups a list like the first one without opening the wikitext, and says so. No save changes a row or a text that the review did not name.

## The grouping as a bot job

Not part of this design; it needs its own, and the community's agreement before a run. What was measured for it on 2026-12-28:

- 137 special lists have sections of raions, Kyiv, Crimea and Sevastopol left out, with 4,030 rows that have an id.
- The main list that has the row's id tells the hromada for about 3,280 of them. The rest have mostly numbers of their own (the mills, `88-…`).
- The settlement's link tells about 560 more: where other monuments of that settlement are on one main list only, that list was the right one in 6,675 of 6,683 rows whose id
  tells it too.
- About 180 are left for a person, and some 40 rows have no readable id.

**The uncertain rows** are not for this editor, which sees one page. They may go to the separate app, which could show a row beside its neighbours, its settlement and its other lists. That
app can be [the site of stage 2](2026-12-26-monument-lists-editor-design.md#the-site), which is to have a copy of all lists **(my call)**; its three steps (add data, reconcile, apply) fit:
the proposed section is the data, a person settles the doubtful ones, and the bot or the site writes them. The bot leaves such a row where it is and lists it.

If the bot runs first, the tools serve what it leaves and all later changes; neither waits for the other.

## Left to the builder

- The shapes of the new changes, and how much of applying them is one pass over the text or several.
- The look of the menu and windows, by Codex and the editor's own ones; on a phone the same menu in the short list.
- The keys for the menu of a section, after those of a row.
