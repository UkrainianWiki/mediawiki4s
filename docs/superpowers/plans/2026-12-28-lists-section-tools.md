# Section Tools for the Monument Lists Editor: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Sections of a list can be added, renamed, reordered and removed, and all ticked rows moved to a section, without opening the wikitext.

**Architecture:** A step on a section is made whole on a page and gives a new page with a map of the old rows and tables to the new ones. Steps stand in the same ordered list as mends, before the
changes of rows, so rows, their conflicts and their order go on as today. Against a newer revision each step is made anew there. Removals of sections come last, after the rows.

**Tech Stack:** TypeScript 6, Vue 3 with Codex, vitest, Node 26; no new dependency.

**Spec:** [docs/superpowers/specs/2026-12-28-lists-section-tools-design.md](../specs/2026-12-28-lists-section-tools-design.md)

## Global Constraints

- All paths below are under `apps/monument-lists/`. `editor/` names no country's template, colour or text (`editor/layers.test.ts`); those go to `config/`.
- Every text a person sees is in `editor/i18n/en.json`, `uk.json` and `qqq.json`. No code or test names an account.
- A step is made whole or not at all; one not made is told, with its text to copy, and holds no save up.
- Refused with a reason: moving a section with a broken row, a held row, or anything but rows, `|-` and blank lines; ordering, and removing a parent, where a table has sections of several levels;
  any section tool while conflicts wait; adding, ordering and removing where a section has its own header template.
- No test writes to a wiki. A try on a real page stops every save. Real pages and their history stay in `~/.cache/mediawiki4s/perf/`, never in the repository.
- Before each commit: `npm run check && npm test`. New decisions and gaps go in `DECISIONS.md`.
- Three pull requests, each merged only when the owner approves it. Trial releases follow the second and the third.

## Review Focus

1. **Changes kept by today's editor on a page with an empty section:** its table numbers are of a reading without that section; the row must go where the person put it. (Task 5)
2. **The same heading in both tables of a page, after others' edits:** the step is made on the one the person chose, or told as not made. (Task 6)
3. **A second table inside a comment** (6 pages have one): its headings are no sections and stay as they are. (Task 3)
4. **Undo after a section step made over pending changes:** rows, values, ticks and the removed row's old values are as before the step. (Task 7)
5. **A page with CRLF line ends:** new and moved headings keep them. (Task 4)

## Files

| File | |
|---|---|
| `editor/wikitext/page.ts` | `Table.section`; sections without rows are tables |
| `editor/wikitext/sections.ts` (new) | slots and bodies, `makeStep`, `dropSections`, `nameProblem` |
| `editor/wikitext/made.ts` (new) | `Made = Mend \| Step`, `makeAll`, `madeAnew` for a newer page |
| `editor/sectionGuard.ts` (new) | the independent check of steps and removals, asked by `damage.ts` |
| `editor/state/sectionList.ts` (new) | what the screen and the review need to know of sections |
| `editor/state/useList.ts`, `carry.ts`, `record.ts`, `text.ts`, `left.ts`, `review.ts`, `summary.ts` | the steps in the state, the kept record and the save |
| `editor/ui/MoveRowsDialog.vue`, `SectionName.vue`, `SectionMenu.vue`, `OrderDialog.vue` (new) | the windows |

---

# Pull request 1: moving ticked rows

### Task 1: Many rows moved in one step

**Files:** Modify `editor/state/useList.ts` (beside `planToEnd`), `editor/state/review.ts`, `editor/ui/ReviewDialog.vue`; Test `editor/state/moves.test.ts`, `editor/state/review.test.ts`, `editor/ui/reviewContent.test.ts`

**Interfaces (produces):**

```ts
interface MovePlan { rows: number[]; there: number[]; out: { key: number; why: Blocked }[] }
planMoveTo(keys: readonly number[], table: number): MovePlan   // nothing is changed
moveTo(keys: readonly number[], table: number): Placed | { kind: 'done'; key: number; plan: MovePlan }
// ReviewItem gains
| { kind: 'moves'; to: string; rows: (Named & { from: string })[] }
```

- [ ] **Step 1: Failing tests** in `moves.test.ts`, on a list of sections A (a1 a2 a3), B (b1), C (c1 broken, c2):
  - `moveTo([a3, a1], B)` gives A: a2; B: b1 a1 a3 (the order of the page, not of the ticks), and one `undo()` gives all back.
  - rows of B among the keys are in `there` and stay where they are; a move that has only such rows gives `rows: []` and changes nothing.
  - `planMoveTo([c1, c2], B)` has `out: [{ key: c1, why: { kind: 'broken' } }]` and moves c2.
  - a new, not yet saved row goes along; a removed one is left out.
  - 276 rows moved at once write the page at most twice (count calls of a spied `applyChanges` through the test's `textMaker`), when no row is refused.
- [ ] **Step 2:** `npx vitest run editor/state/moves.test.ts`: the new ones fail with `moveTo is not a function`.
- [ ] **Step 3: Implement.** Filter by `unchangeable`, move the rest by `moveRow` each to the end in page order, then try the whole through `tried`; only where that is refused, add the rows one by one and put the refused in `out` with `{ kind: 'place' }`.
- [ ] **Step 4: Failing test** in `review.test.ts`: five or more rows (`together`) moved to one section, with no other change, give one item `moves` with each row's old heading; a moved row that also has a changed value keeps its own item; four rows keep their own items.
- [ ] **Step 5: Implement** in `reviewOf`, and draw it in `ReviewDialog.vue` as a `<details>` like `group`; `review-moves`: "Moved to “$1”: {{PLURAL:$2|$2 row|$2 rows}}".
- [ ] **Step 6:** both files pass; commit "Many rows moved to a section in one step".

### Task 2: The window, and pull request 1

**Files:** Create `editor/ui/MoveRowsDialog.vue`; Modify `editor/ui/ListEditor.vue` (the bar of ticked rows, beside `SetFieldDialog`); Test `editor/ui/moveRows.test.ts`

**Interfaces:** Consumes `planMoveTo`, `moveTo`. Props: `open`, `targets: RowView[]`, `sections: { value: number; label: string }[]`, `shown: ReadonlySet<number>`, `plan`, `move`, `readonly`, `language`; emits `close`.

- [ ] **Step 1: Failing tests:** the button "Move to a section…" is there with ticked rows on a page with two sections or more; the window lists the sections in page order, and a filter field appears from 12 of them; the primary button says "Move 8 rows" and is off until a section is chosen; rows left out are told by `BulkOut`; "The search does not show 3 of the changing rows." as in the field window; after the move the ticks stay, the window closes and the focus is on the first moved row; it works at a phone's width with `ShortList`.
- [ ] **Step 2:** run them, they fail. **Step 3:** implement, with an untitled table without rows left out of the sections. **Step 4:** they pass.
- [ ] **Step 5:** the guide in `INSTALL.md` gets a paragraph; `npm run check && npm test && npm run build:gadget`; try the built script in Chrome on the first editor's page with every save stopped (the script of `2026-12-28-monument-trial-3`), rows moved and the review read. Commit, open the pull request.

---

# Pull request 2: add, rename and remove

### Task 3: The reader knows sections

**Files:** Modify `editor/wikitext/page.ts`, `editor/wikitext/change.ts` (`spotOf`, `verify`), `editor/damage.ts` (`unmeant`'s place of a put), `editor/state/mending.ts` (`remapped`'s `tableOf`); Test `page.test.ts`, `change.test.ts`, `mending.test.ts`, `text.test.ts`

**Interfaces (produces):**

```ts
interface Section {
  /** The place among the wikitext tables of the page. */
  group: number
  level: number
  /** From the cell's line to the end of the heading's line, its line end left out. */
  span: Span
  /** The wikitext between the `=`, trimmed. */
  title: Span
}
interface Table { heading: string; header?: Span; rows: number[]; section?: Section }
```

A section is a heading whose line comes right after a line `/^\|(?![-}+|])[^\n|]*\|[ \t\r]*$/`, blank lines between allowed, where a header template or `{|` stands before it with no line `|}` since.
On the 365 real lists this rule finds the same 4,301 headings as one that asks for `colspan`.

- [ ] **Step 1: Failing tests** in `page.test.ts`: each form of the design (plain, blank line, right after the header template, `colspan=12`, `AliceBlue`, row right after the heading, CRLF) gives `section` with its level and spans; a section without rows is a table with `rows: []`; one in a comment, one after `|}` and an ordinary heading give none; two tables on a page give groups 0 and 1; a page without empty sections reads as before (the existing tests, unchanged).
- [ ] **Step 2:** they fail. **Step 3:** implement in `tablesOf`, the heading's mark carrying its section.
- [ ] **Step 4: Failing tests** for what took a table without rows to have a header: a row added to an empty section stands after its heading, with a `|-` line before it where the page's other sections have one there, and only before the first of several; moving the last row out of a section leaves it, and `applyChanges` does not refuse; `unmeant` agrees with both and tells a row put under the next heading; `remapped` keeps a move into an empty section when a row elsewhere is mended.
- [ ] **Step 5:** implement (`remapped` finds a headerless table by where its section's span goes), all tests pass, commit "Sections without rows are read".

### Task 4: Making a step

**Files:** Create `editor/wikitext/sections.ts`, `editor/wikitext/sections.test.ts`; Modify `config/lists.ts`, `config/more/ua_uk.json`, `config/more/ua-wle_uk.json`

**Interfaces (produces):**

```ts
/** Tables are told by their index in the page that the step is made on. */
type Step =
  | { step: 'add'; name: string; after: number }
  | { step: 'rename'; table: number; from: string; to: string }
  | { step: 'order'; tables: number[] }          // all sections of one group, as they are to stand
type StepBlock = { kind: 'broken' | 'held' | 'text' | 'levels' | 'own-table' | 'name' | 'form' | 'gone' }
interface Remade { page: Page; rows: number[]; tables: number[] }   // old index -> new index
makeStep(page: Page, step: Step, sectionRow?: string): Remade | StepBlock
dropSections(page: Page, tables: number[]): { page: Page; kept: number[] }   // kept: those with rows
isParent(page: Page, table: number): boolean
nameProblem(name: string, page: Page): 'empty' | 'line' | 'unread' | undefined
// ListConfig gains
sectionRow?: string   // "|colspan=9 bgcolor=lightyellow|\n=== $1 ===", for ua_uk
```

**How a section moves:** the text of a group is cut into slots. A slot begins with the `|-` line right before its cell, if there is one, and that line stays with the slot; the rest up to the next slot is the
section's body, and bodies change places. The last body ends after its last row's line. So no `|-` is made or lost, and a step back gives the same bytes. In the 4,301 sections the line before the cell is `|-`
(4,157) or the header template (143), but for one.

- [ ] **Step 1: Failing tests**, texts compared whole:
  - `add` copies the cell line, blank line, level and following `|-` of the section `after`, after a parent those of its first section, and stands behind the rows of `after`; on a page without sections it takes `sectionRow`; without that key `{ kind: 'form' }`.
  - `rename` changes the bytes of the title alone.
  - `order` with the first section, which has no `|-` before it, moved last, and back: the same bytes; `rows` and `tables` tell every row's and section's new place.
  - `order` is refused with `broken`, `held`, `text` (a comment or `<ref>` between rows of a section that changes place; not of one that stays), `levels`, `own-table`; each only for its reason.
  - `dropSections` takes the slot's `|-` line and body of an empty section, keeps one with rows, and undoes an `add` to the byte.
  - `nameProblem`: `''` is `empty`; a line end is `line`; `= x`, `[[x`, `x -->`, `{{x` are `unread` (told by reading the page made with it); `[[a|b]]`, `Київ (центр)` and a name with an apostrophe are fine.
  - the same with CRLF.
- [ ] **Step 2:** they fail. **Step 3:** implement; `rows` and `tables` come from the permutation, never from comparing texts. **Step 4:** they pass; commit.
- [ ] **Step 5: Over the real lists.** A script in `~/.cache/mediawiki4s/perf/2026-12-28-list-sections/` (`steps.mjs`, run on the built modules, results in its README) makes on each of the 365 lists: every section renamed and back, moved down and up, one added and dropped. Expected: the page's own bytes each time, every refusal counted by its reason, the levels refused on 14 pages. A difference is a bug to mend here, with a test.

### Task 5: Steps in the kept record

**Files:** Create `editor/wikitext/made.ts` and its test; Modify `editor/state/record.ts`, `editor/state/text.ts`, `editor/state/carry.ts` (`mendedPage`); Test `record.test.ts`

**Interfaces (produces):**

```ts
type Made = Mend | Step
makeAll(page: Page, made: readonly Made[], sectionRow?: string): Page | undefined
pagesOf(page: Page, made: readonly Made[], sectionRow?: string): Page[] | undefined   // the page after each
// Group
mends?: Made[]
/** Sections to take off once the rows are made, by their index in the page that `mends` leave. */
dropped?: number[]
export const version = 2
/** The tables of a change as today's editor numbered them, which knew no section without rows. */
fromFirst(page: Page, change: Change): Change
```

- [ ] **Step 1: Failing tests:** a record of version 1 is read, its groups marked `old: true`, and `carry` numbers the tables of their adds and moves by `fromFirst` once the page is at hand (a move to the third section of a page whose second is empty stays in it); a record of version 2 with steps and `dropped` comes back as written; a damaged step sets its group `apart`, as a damaged mend does; the reader of version 1 (kept in the test as a copy of its first check) gives `newer` for version 2.
- [ ] **Step 2:** they fail. **Step 3:** implement; every caller of `mendedText(text, mends)` in `carry.ts` and `text.ts` goes through `makeAll`. **Step 4:** all pass; commit.

### Task 6: Steps on a newer page

**Files:** Modify `editor/wikitext/made.ts`, `editor/state/carry.ts` (`mendsIn`, `steps`, `reapplyGroups`), `editor/state/left.ts`, `editor/state/record.ts` (`isLeft`); Test `carry.test.ts`, `left` cases in `store.test.ts`

**Interfaces (produces):**

```ts
/** The step as it is on the newer page; 'done' where that has it already, 'lost' where it is not sure. */
madeAnew(was: Page, now: Page, step: Step, rules: RowRules): Step | 'done' | 'lost'
// Left gains
sections?: string[][]   // the headings by group, as sent; compared whole
```

A section of `was` is the one of `now` that `tableThrough` (`follow.ts`) gives, and only for certain: with the same heading, and that heading once on both pages, or a row of the section found in it, or all headings of the page as they were. `add`: `done` when a section of that name stands right after it that `was` had not; `after` not found: the end of the group, found by its other sections. `rename`: `done` when the section has the new name. `order`: `lost` when a section that changes place is not found; one that somebody has added stays behind the one it follows.

- [ ] **Step 1: Failing tests**, one for each line of the design's table "When others edit meanwhile", through `reapplyGroups`: the entries, the headings with their rows, and `lost`. Among them: a row added to a section I moved goes along; one added to a section in `dropped` keeps it, told in `lost`; the section renamed by somebody and moved by me is `lost`, and my row moves into it are asked about as `which-section`; with the same heading in both tables, my rename of the second is made on the second after a row above grew, and is `lost` when somebody has removed the first and nothing tells the two apart. Of two empty sections X, the first removed by somebody who added another X after the second: my rename of the first is `lost`, and the second keeps its name.
- [ ] **Step 2:** they fail. **Step 3:** implement. **Step 4: Failing test** in `store.test.ts`: a save whose answer was lost and that only renamed or moved a section is told as arrived when the page has it, and as not arrived when not; then implement `sections` in `leftOf` and `stands`.
- [ ] **Step 5:** all pass; commit.
- [ ] **Step 6: Over the real history.** The replay of `2026-12-26-monument-list-reapply` gets steps made up at random (a fixed seed) on each older revision and carried to the newer one. Expected: no row under a heading other than meant, no step made in part, `made + done + lost` equal to all steps. The share of `lost` goes in the README and in `DECISIONS.md`.

### Task 7: The guard, the save and the state

**Files:** Create `editor/sectionGuard.ts`, `editor/state/sectionList.ts`, with tests; Modify `editor/damage.ts`, `editor/state/text.ts`, `editor/state/useList.ts`; Test `text.test.ts`, `useList.test.ts`

**Interfaces (produces):**

```ts
/** Has a heading reader of its own and uses neither sections.ts nor page.ts for it. */
stepUnmeant(before: string, after: string, step: Step): boolean
dropUnmeant(before: string, after: string, names: string[]): boolean
// Unmeant.what gains 'sections'
interface SectionView { table: number; heading: string; group: number; level: number; rows: number; isParent: boolean; dropped: boolean; isShell: boolean }
type SectionAction = 'rename' | 'up' | 'down' | 'add' | 'remove' | 'order'
// useList
sections: ComputedRef<SectionView[]>
blockedSection(table: number): Partial<Record<SectionAction, StepBlock | { kind: 'waits' | 'rows' | 'first' | 'last' }>>
addSection(name: string, after: number, keys?: readonly number[]): Placed   // with the ticked rows, one step of undo
renameSection(table: number, name: string): Placed
removeSection(table: number): Placed
restoreSection(table: number): Placed
```

- [ ] **Step 1: Failing tests** of the guard: it passes each right step; it catches, by a wrong `apply` given in the test, a heading written twice, a heading lost, two sections changed beside those meant, a row left behind, a comment between rows gone, a title changed in the other table, a section with a row dropped.
- [ ] **Step 2:** implement: the text is cut at the heading cells by the guard's own rule; for `order` the pieces are the same in the order meant, for `add` one more, for `rename` one title differs, for a drop one piece without a row is gone, and all other bytes are equal. `textToSave` gives it each page of `pagesOf`, then asks `unmeant` about the rows, then the drops.
- [ ] **Step 3: Failing tests** of `useList`: a section added with three ticked rows is one step of undo; a rename back to the first name leaves nothing to save; rows, their keys, pending values, new rows and ticks stay through a step, and `undo` gives them back, a removed row's old values too; a section emptied by moves can be removed in the same sitting, and stays if one of the moves is undone or answered "theirs"; `waits` while conflicts wait; a shell (an untitled header without rows before the first section) is `isShell`.
- [ ] **Step 4:** implement; entries are renumbered by `Remade.rows` and `tables`, `dropped` too. **Step 5:** all pass; commit.

### Task 8: Menu, name and new section on the screen

**Files:** Create `editor/ui/SectionMenu.vue`, `editor/ui/SectionName.vue`; Modify `MoveRowsDialog.vue`, `ListTable.vue`, `ShortList.vue`, `ListEditor.vue`, `editor/wiki/lookups.ts`; Test `sectionMenu.test.ts`, `sectionName.test.ts`, `lookups.test.ts`

**Interfaces (produces):** `listTitles(apis: Apis, config: ListConfig, typed: string): Promise<string[]>`; `linkTo(title: string): string`, `[[{title}|{last two parts}]]`; `SectionName` with `v-model: string` (the wikitext of the name), `current?: string`, `taken: string[]`.

- [ ] **Step 1: Failing tests:** the menu has Rename, Move up and Move down (hidden until pull request 3), Add a section below, and Remove only without rows, each blocked one with its reason; it opens by mouse, by Enter and by the menu key on the heading, as a row's; an empty section says "no rows" and can be ticked nowhere; a dropped one is struck through with "Restore"; a shell is not drawn on pages with sections. `SectionName`: titles are asked 300 ms after typing, a late answer to an older text is ignored, a failed one is told and plain text can still be used; picking gives `linkTo`; "no link" gives the text; a name in `taken` of the same table is told and allowed; a `nameProblem` stops the button with its reason; renaming `[[a|b]]` shows link and text apart, and any other markup as wikitext. `MoveRowsDialog`: "A new section" with its name and place, after the section of the first ticked row at first; the notice after a move that emptied a section has a button that removes it.
- [ ] **Step 2:** they fail. **Step 3:** implement, `listTitles` with the wiki's prefix and word search in the namespaces of `config.namespaces`. **Step 4:** they pass; commit.

### Task 9: Review, summary, and pull request 2

**Files:** Modify `editor/state/review.ts`, `editor/state/summary.ts`, `editor/ui/ReviewDialog.vue`, `editor/ui/ListEditor.vue` (what was lost), `DECISIONS.md`, `INSTALL.md`; Test `review.test.ts`, `summary.test.ts`, `reviewContent.test.ts`

**Interfaces (produces):**

```ts
| { kind: 'section'; how: 'new' | 'renamed' | 'moved' | 'removed'; name: string; from?: string; after?: string; rows: number }
sectionNews(read: Page, made: readonly Made[], dropped: readonly number[], sectionRow?: string): SectionItem[]
```

- [ ] **Step 1: Failing tests:** `sectionNews` tells the net result (added and dropped: nothing; renamed twice: once; of a changed order the fewest sections that explain it); the lines are the design's ("New section X, after Y", "Section renamed: A → B", "Section X moved, now after Y (8 rows)", "Section X removed"); an emptied section is told with a button to remove it; rows of a moved section are not told as moved; the summary is "sections: 2 new, 1 renamed; moved 8 rows" in English and has its Ukrainian form; steps do not come up as "markup mended"; a step not made is told in words with the name to copy, and dismissed.
- [ ] **Step 2:** they fail. **Step 3:** implement. **Step 4:** they pass.
- [ ] **Step 5:** `DECISIONS.md` (steps before rows, drops last, version 2, what is refused), `INSTALL.md`; the whole suite, the build, the Chrome try on the first editor's page with every save stopped, and real saves on the wiki in Docker (`2026-12-27-monument-wiki-trial`): add, rename and remove, read back. Commit, open the pull request; after its merge a trial release on the owner's word.

---

# Pull request 3: the order of sections

### Task 10: Ordering

**Files:** Create `editor/ui/OrderDialog.vue`; Modify `editor/state/useList.ts`, `SectionMenu.vue`, `ListEditor.vue`; Test `useList.test.ts`, `editor/ui/order.test.ts`

**Interfaces (produces):** `orderSections(tables: readonly number[]): Placed`; `moveSection(table: number, way: 'up' | 'down'): Placed`. Both make one `order` step, joined with an `order` right before it in the list.

- [ ] **Step 1: Failing tests:** up and down over pending changes in both sections keep every value and row; three moves are three steps of undo and one line in the kept list; an order put back leaves nothing to save; the window lists the sections of one table with their rows' number, its buttons keep the focus on the section they move and tell the new place to a screen reader, and "Apply" is one step of undo; blocked reasons as in Task 4; the menu's two items are shown.
- [ ] **Step 2:** they fail. **Step 3:** implement. **Step 4:** they pass; commit.

### Task 11: The first editor's page, and pull request 3

- [ ] **Step 1:** A script beside the measurements takes the page's text before the regrouping and, by the tools alone (`addSection`, `moveTo`, `renameSection`, `orderSections`, `removeSection`), makes the headings and rows of the text after it. Expected: the same headings in the same order, each with the same rows. What the tools cannot do is told to the owner, not left out.
- [ ] **Step 2:** the real history again with `order` steps; the Chrome try, at a phone's width too; saves on the wiki in Docker.
- [ ] **Step 3:** `INSTALL.md`, `DECISIONS.md`, the README's list of what the editor does; commit, open the pull request; after its merge a trial release on the owner's word.
