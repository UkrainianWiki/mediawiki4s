# Monument lists editor, stage 1: the editor as a user script. Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A script for uk.wikipedia.org that opens a WLM or WLE list page as a table and saves changed rows, without anybody touching wikitext.

**Architecture:** One npm project, `apps/monument-lists`. `editor/` is pure TypeScript (spans of the wikitext, changes as data, checks) under Vue components, and knows no surrounding; it reaches a wiki only through the interface `WikiApi`. `gadget/` is the shell for a wiki page; `config/` holds the countries' files. Changes are data (`Change`) with their source, so that stage 3's bulk runs can apply theirs with the same code.

**Tech Stack:** Node 26, TypeScript 6.0.3, Vue 3.5, `@wikimedia/codex` 2.9.0, Vite 8, vitest 5, banana-i18n 2.4.1; the versions of `bots/metrics/web/package.json`.

**Spec:** [docs/superpowers/specs/2026-12-26-monument-lists-editor-design.md](../specs/2026-12-26-monument-lists-editor-design.md)

## Global Constraints

- A change replaces only the span of its value; every other character sent equals the one read.
- No field name, template name or id form of a country outside `config/`.
- `vue` and `@wikimedia/codex` come from the wiki (`mw.loader`) and are not in the bundle. The wiki had Vue 3.5.45 on 2026-12-26.
- Checks warn; only a value that `valueProblem` names stops a save.
- Stage 1 writes nothing to Wikidata and needs no server.
- Interface texts in `en.json`, `uk.json` and `qqq.json`, every key in all three.
- No account names, personal contacts, local paths or real people's data in the repository; made-up fixtures (`ExampleUser`, ids of the prefix `99-999`).
- No test writes to a real wiki. Nothing is posted on a wiki by an agent.
- Pull requests as CLAUDE.md says: squash, merged only on the owner's approval of that one. One pull request each: tasks 1 to 3, 4 to 6, 7 to 9, 10 and 11, 12.

## Review Focus

1. A row with a table, a gallery, a `<ref>` or a nested template holding `|` and `=` in a value: the value is one, and the row stays whole (task 1).
2. A page with Windows line ends, tabs or no line end after the last row: kept as they are (task 2).
3. Two rows with one id, one of them changed: only that row changes, also after a conflict (task 3).
4. The session ends or the account is blocked between opening and saving: the changes stay, and the wiki's message is shown (task 6).
5. A list of 592 rows on a slow computer: typing in a cell does not wait for the whole table (task 8).

---

### Task 1: The project, and reading a page

**Files:**
- Create: `apps/monument-lists/{package.json,package-lock.json,.node-version,tsconfig.json,vite.config.ts}`, after `bots/metrics/web`'s
- Create: `apps/monument-lists/editor/wikitext/page.ts`
- Test: `apps/monument-lists/editor/wikitext/page.test.ts`
- Modify: `.github/workflows/build.yml` (a step "Monument lists editor" after "Metrics page": `npm ci --ignore-scripts --no-fund --no-audit`, `npm run check`, `npm test`; its lock file added to the cache's paths)

**Interfaces:**
- Produces:

```ts
export interface Span { start: number; end: number }            // offsets in Page.text, end exclusive
export interface Param { name: string; value: string; nameSpan: Span; valueSpan: Span }  // value trimmed; valueSpan is the trimmed value, or an empty span where one would stand
export interface Row { index: number; span: Span; params: Param[]; layout: 'lines' | 'inline'; problem?: 'unclosed' | 'positional' | 'duplicate-param' }
export interface Table { heading: string; header?: Span; rows: number[] }
export interface Page { text: string; rows: Row[]; tables: Table[] }
export interface Templates { row: string[]; header: string[]; prefixes?: string[] }   // the template namespace's local names
export function readPage(text: string, templates: Templates): Page
export function valueOf(row: Row, field: string): string        // '' when absent; the last of a repeated name, as MediaWiki has it
```

- [ ] **Step 1: Write the failing tests**

```ts
const T = { row: ['Row'], header: ['Head'] }
const one = '== A ==\n{{Head}}\n{{Row\n| ID = 99-999-0001\n| name = [[Mill|Old mill]]\n| ref = {{r|5=x|y}}<ref name="a|b">t=1</ref>\n| photo =\n}}\n'
test('reads parameters with links, templates and refs whole', () => {
  const p = readPage(one, T)
  expect(p.rows).toHaveLength(1)
  expect(valueOf(p.rows[0]!, 'name')).toBe('[[Mill|Old mill]]')
  expect(valueOf(p.rows[0]!, 'ref')).toBe('{{r|5=x|y}}<ref name="a|b">t=1</ref>')
  expect(valueOf(p.rows[0]!, 'photo')).toBe('')
  expect(p.tables).toEqual([{ heading: 'A', header: { start: 8, end: 16 }, rows: [0] }])
})
test('every span gives its text back', () => {
  const p = readPage(one, T)
  for (const x of p.rows[0]!.params) expect(one.slice(x.valueSpan.start, x.valueSpan.end)).toBe(x.value)
})
test.each(['<!-- {{Row|ID=1}} -->', '<nowiki>{{Row|ID=1}}</nowiki>', '<pre>{{Row|ID=1}}</pre>', '{{Rows|ID=1}}'])('no row in %s', s =>
  expect(readPage(s, T).rows).toEqual([]))
test('names as MediaWiki reads them', () =>
  expect(readPage('{{row |ID=1}}{{Template:Row|ID=2}}{{ Row\n|ID=3}}', { row: ['Row'], header: [] }).rows).toHaveLength(3))
test('tells the layout', () => {
  expect(readPage('{{Row|ID=1|name=a}}', T).rows[0]!.layout).toBe('inline')
  expect(readPage(one, T).rows[0]!.layout).toBe('lines')
})
test('an unclosed row is a problem and does not swallow the next', () => {
  const p = readPage('{{Row\n| ID = 1\n| name = {{x\n}}\n{{Row\n| ID = 2\n}}', T)
  expect(p.rows.map(r => r.problem)).toEqual(['unclosed', undefined])
})
test('marks a repeated and a positional parameter', () =>
  expect(readPage('{{Row|a=1|a=2}}{{Row|x|a=1}}', T).rows.map(r => r.problem)).toEqual(['duplicate-param', 'positional']))
```

- [ ] **Step 2: Run them:** `npm test -- page` in `apps/monument-lists`. Expected: FAIL, `readPage` is not defined.
- [ ] **Step 3: Implement `page.ts`.** One pass with a stack of `{{`, `{{{`, `[[`; skip comments, `nowiki`, `pre`, `ref` attributes and `math` whole. A row still open where a line begins with another row's `{{` is `unclosed`, ends there, and reading goes on from there. A local prefix of the template namespace (`Шаблон:`) counts as `Template:`; `Template` itself always counts, whatever `prefixes` holds.
- [ ] **Step 4: Run `npm test -- page` and `npm run check`.** Expected: PASS, no type errors.
- [ ] **Step 5: Commit** `Monument lists: read a list page into spans`.

### Task 2: Changing a page

**Files:** Create `editor/wikitext/change.ts`; test `editor/wikitext/change.test.ts`.

**Interfaces:**
- Consumes: `readPage`, `Page`, `Row` of task 1.
- Produces:

```ts
export type Source = { kind: 'person' } | { kind: 'data'; name: string; record?: string }   // stage 3 fills 'data'
export type Change =
  | { kind: 'set'; row: number; field: string; from: string; to: string; source: Source }
  | { kind: 'add'; after: number | 'start' | null; table: number; values: [string, string][]; source: Source }  // after null: the end of the table
  | { kind: 'delete'; row: number; source: Source }
  | { kind: 'move'; row: number; after: number | 'start' | null; table: number; source: Source }
export interface Layout { rowTemplate: string; order: string[] }
export function applyChanges(page: Page, changes: Change[], layout: Layout): string
```

- [ ] **Step 1: Write the failing tests.** With `page('…')` for `readPage(…, T)` and `set(row, field, to)` a helper that fills `from` from the page:

```ts
test('only the value changes', () =>
  expect(apply('{{Row\n| ID   = 1\n|name= a <!-- c -->\n}}', [set(0, 'ID', '2')])).toBe('{{Row\n| ID   = 2\n|name= a <!-- c -->\n}}'))
test('an empty value keeps its line', () =>
  expect(apply('{{Row\n| ID = 1\n| photo =\n| b = 2\n}}', [set(0, 'photo', 'x.jpg')])).toBe('{{Row\n| ID = 1\n| photo = x.jpg\n| b = 2\n}}'))
test('a new parameter stands by the order, in the row\'s own layout', () => {
  expect(apply('{{Row\n| ID = 1\n| b = 2\n}}', [set(0, 'name', 'n')], ['ID', 'name', 'b'])).toBe('{{Row\n| ID = 1\n| name = n\n| b = 2\n}}')
  expect(apply('{{Row|ID=1|b=2}}', [set(0, 'name', 'n')], ['ID', 'name', 'b'])).toBe('{{Row|ID=1|name=n|b=2}}')
})
test('keeps CRLF and tabs', () =>
  expect(apply('{{Row\r\n|\tID\t=\t1\r\n}}', [set(0, 'ID', '2')])).toBe('{{Row\r\n|\tID\t=\t2\r\n}}'))
test('adds, deletes and moves whole rows with their line', () => {
  const t = '{{Row\n| ID = 1\n}}\n{{Row\n| ID = 2\n}}\n{{End}}'
  expect(apply(t, [del(0)])).toBe('{{Row\n| ID = 2\n}}\n{{End}}')
  expect(apply(t, [move(0, 1)])).toBe('{{Row\n| ID = 2\n}}\n{{Row\n| ID = 1\n}}\n{{End}}')
  expect(apply(t, [add(0, [['ID', '3']])])).toBe('{{Row\n| ID = 1\n}}\n{{Row\n| ID = 3\n}}\n{{Row\n| ID = 2\n}}\n{{End}}')
})
test('no change gives the same text', () => expect(apply(anyText, [])).toBe(anyText))
test('refuses a stale "from", a row with a problem and a value that would break the row', () => {
  expect(() => applyChanges(p, [{ ...c, from: 'other' }], layout)).toThrow(/changed/)
  expect(() => apply('{{Row|x|a=1}}', [set(0, 'a', '2')])).toThrow(/wikitext/)
  for (const v of ['a|b', '}}', '[[a', '<ref>']) expect(() => apply(t1, [set(0, 'name', v)])).toThrow(/bracket|pipe/)
})
```

- [ ] **Step 2: Add a property test** in the same file: 500 pages built from a fixed seed (rows in both layouts, comments, refs, nested templates between and inside rows), each with 1 to 5 random `set`s; after `applyChanges`, reading the result gives the new values, every other parameter's value is unchanged, and the text with the changed value spans cut out equals the old text with its cut out.
- [ ] **Step 3: Run `npm test -- change`.** Expected: FAIL, `applyChanges` is not defined.
- [ ] **Step 4: Implement.** Changes become replacements of spans, applied from the end of the text. Spacing around `=` for a new parameter copies the row's nearest parameter, and so does a value put where none stood; the changes of one call all speak of the rows as read: a moved row carries its own `set`s, a deleted one drops them, and an `add` or `move` after a row stands where that row stood; a value that is `|` inside `[[…]]` or `{{…}}` is balanced and allowed. `export function valueProblem(value: string, templates?: Templates): 'brackets' | 'pipe' | 'heading' | 'template' | null` is the one rule for a value, and task 5 uses it. Every refusal is a `ChangeError` with its `change` and a `reason`. `after` is a row, `'start'` (first in the table) or `null` (last).
- [ ] **Step 5: Run `npm test` and `npm run check`; commit** `Monument lists: change only the spans of the changed values`.

### Task 3: Conflicts, and the test against every list

**Files:** Create `editor/wikitext/reapply.ts`, `tools/corpus.ts`; tests `editor/wikitext/reapply.test.ts`; modify `package.json` (script `corpus`).

**Interfaces:**
- Produces:

```ts
export interface Conflict {
  change: Change          // as the person made it, on the old page
  reason: 'value' | 'id-taken' | 'row-gone' | 'which-row'
  now?: string            // the value the field, or the taken id, has on the fresh page
  row?: number            // the row on the fresh page, when it is known
  mine?: Change           // the change as it would be made on the fresh page; absent when a row or a place must be chosen first
  candidates?: number[]   // for which-row: the fresh rows it may be, the likeliest first; for an add, or a move with a `row`, the rows it may stand after; not on a change that waits for another
  because?: Change        // the change that this one waits for
}
export function reapply(old: Page, fresh: Page, changes: Change[], idFields: string[]): { changes: Change[]; conflicts: Conflict[] }
```

- [ ] **Step 1: Write the failing tests:** a change follows its row when rows were added above it; another field of the same row changed by somebody else is no conflict; the same field changed to another value is `value` with `now`; the same field already at the wanted value drops the change; a row gone is `row-gone`; of two rows with one id the one whose other values agree is taken, and `which-row` when both agree equally; an `add` whose id now exists is `id-taken` with that id.
- [ ] **Step 2: Run** `npm test -- reapply`. Expected: FAIL. **Step 3: Implement**; rows are found by the values of `idFields` and confirmed by their other values, a doubtful pairing being `which-row` (the design's "Edit conflicts" has the rules).
- [ ] **Step 4: Write `tools/corpus.ts`,** run as `npm run corpus -- {folder} {config}`, the second a JSON file `{ "templates": Templates, "idFields": string[] }`. It reads every `*.jsonl` of the folder (lines with `title` and `text`) and prints per file the pages, rows and `problem`s, and fails when `applyChanges(page, [])` differs from the text, or when setting each row's first filled non-id field to `ZZ` and back does not give the text again (rows with a `problem` are counted, not changed). With `--compare {file}` (lines `{title, rows: [[name, value]…][]}`) it also prints the pages whose rows or values differ from that reading.
- [ ] **Step 5: Run it** over the cached lists of the measurement folder (`2026-12-26-monument-lists`, 1,650 pages) and the comparison made by MediaWiki's preprocessor there. Expected: no difference in the text; 116,192 WLM rows; every difference in values explained in the pull request. Up to eight pages of each of the other sources are read the same way. The texts and the scripts that fetched them are kept outside the repository.
- [ ] **Step 6: Commit** `Monument lists: reapply changes to a newer revision, and check every list`.

### Task 4: The countries' files

**Files:** Create `config/lists.ts`, `config/sources/{ua_uk,nl_nl}.json` (copied unchanged from labs-tools-heritage, MIT, its commit and licence in `config/sources/README.md`), `config/sources/ua-wle_uk.json` (ours, same format), `config/more/{ua_uk,ua-wle_uk,nl_nl}.json`; test `config/lists.test.ts`.

**Interfaces:**
- Produces:

```ts
export type Kind = 'text' | 'id' | 'number' | 'photo' | 'commonscat' | 'lat' | 'lon' | 'choice' | 'place' | 'reference' | 'wikidata' | 'flag' | 'hidden'
export interface Field { name: string; label: Record<string, string>; kind: Kind; choices?: { value: string; label: Record<string, string> }[] }
export interface ListConfig {
  id: string; wiki: string; namespaces: number[]; templates: Templates; fields: Field[]; order: string[]
  idFields: string[]; idPattern?: string; idPrefixLength?: number   // the part before the running number; 'UA-' on Wikidata is wikidataPrefix
  wikidataPrefix?: string; summaryLink?: string; bounds?: [number, number, number, number]
  references?: { template: string; titlesFrom: string }[]
}
export function listConfig(source: ErfgoedSource, more?: MoreConfig): ListConfig
export function configFor(wiki: string, templatesOnPage: string[]): ListConfig | undefined
```

- [ ] **Step 1: Write the failing tests:** without a `more` file, `nl_nl` has the id field `objrijksnr`, `lat` and `lon` of their kinds, `image` a `photo`, `commonscat` a `commonscat`, `wd_item` a `wikidata`, every other field `text` with its name as label, `order` the source's; the same source field listed twice (`назва`) is one field; `ua_uk` has the values below; `configFor('uk.wikipedia.org', ['ВЛП-рядок'])` is WLM, with `ВЛЗ-рядок` WLE; an unknown template gives `undefined`.
- [ ] **Step 2: Implement, with these values for Ukraine:**
  - WLM `order`: `ID, wikidata, назва, назва-уточн, рік, комплекс, нас_пункт, тип-нп, адреса, сорт-адреса, широта, довгота, охоронний номер, тип, ref-type, галерея, фото, бали` (the order in 36,069 rows, with the two rarer fields beside their kin). `idPattern` `^\d\d-\d{3}-\d{4}$`, `idPrefixLength` 6, `wikidataPrefix` `UA-`, bounds `44.0, 22.0, 52.5, 40.3`. `тип`: choices of a kind (`А І М Х НТ СП Л МБ`) and a degree (`нац місц щв`), several joined by `, `. `тип-нп`: `С М Т Щ`. `комплекс`: `1 begin 2 end begin3 3 begin4 4`. `виключений` a flag written `1`. `бали` hidden. `ref-type`, `ref-name`, `ref-number`, `ref-address`, `ref-place`, `ref-year` references, with `{ template: 'нмку2', titlesFrom: 'Шаблон:Нмку' }`.
  - WLE: template `ВЛЗ-рядок`, header `ВЛЗ-шапка`, `order` `ID, wikidata, назва, постанова, розташування, користувач, площа, широта, довгота, тип, підтип, фото, галерея`, `скасовано` a flag, the same id form and bounds, no `wikidataPrefix` (its items carry no id).
- [ ] **Step 3: Run `npm test -- lists`,** expected PASS; `npm run corpus` over WLM and WLE with these files prints the fields that no file names (expected: only misspelt ones, each in a few rows). **Step 4: Commit** `Monument lists: the countries' files, Ukraine's and one with rows on a line`.

### Task 5: Checks

**Files:** Create `editor/checks.ts`; test `editor/checks.test.ts`.

**Interfaces:**
- Produces: `export interface Finding { row: number; field?: string; kind: 'id-missing' | 'id-form' | 'id-twice' | 'number-twice' | 'coord-form' | 'coord-outside' | 'coord-half' | 'file-missing' | 'reference-unknown' | 'value-unsafe'; problem?: ValueProblem; stops: boolean; other?: number }` and `export function check(rows: RowValues[], config: ListConfig, known: { missingFiles: Set<string>; orders?: Set<string> }): Finding[]`, where `RowValues = { row: number; values: Map<string, string> }`.

- [ ] **Step 1: Write a failing test for each kind,** with one row that raises it and one near it that does not: `99-999-001` is `id-form`; a number `118-Кв` in two rows is `number-twice` in both, an empty number in two rows is nothing; latitude `50,5` is `coord-form`; `10.0` is `coord-outside`; a latitude without a longitude is `coord-half`; `{{нмку2|999-2020}}` not among `orders` is `reference-unknown`; only `value-unsafe` has `stops: true`, and there is one for each kind that `valueProblem(value, config.templates)` gives, for values the person changed.
- [ ] **Step 2: Implement, run `npm test -- checks`, commit** `Monument lists: checks of a page's rows`.

### Task 6: The wiki: reading, looking up, saving

**Files:** Create `editor/wiki/api.ts`, `editor/wiki/pages.ts`, `editor/wiki/lookups.ts`; modify `editor/wikitext/reapply.ts`; tests beside them, over a scripted `WikiApi` in `editor/testing/wiki.ts`.

**Interfaces:**
- Produces:

```ts
export interface WikiApi { get(params: Params): Promise<any>; edit(params: Params): Promise<any> }  // edit adds the csrf token; a wiki's error rejects with WikiError
export class WikiError extends Error { code: string; html?: string }
export interface Revision { title: string; id: number; text: string }
export function readRevision(api: WikiApi, title: string, id?: number): Promise<Revision>   // the newest without an id
export function latestRevision(api: WikiApi, title: string): Promise<number>
export function revisionsBetween(api: WikiApi, title: string, after: number, until: number): Promise<Revision[] | null>   // oldest first, neither end; null when over 50
export type Saved = { kind: 'saved'; revision: number } | { kind: 'unchanged' } | { kind: 'stale' } | { kind: 'refused'; code: string; message: string }
export function save(api: WikiApi, base: Revision, text: string, summary: string): Promise<Saved>
export interface Apis { list: WikiApi; commons: WikiApi; wikidata: WikiApi }
export function photosFor(apis: Apis, id: string): Promise<{ file: string; thumb: string }[]>
export function missingFiles(apis: Apis, files: string[]): Promise<Set<string>>
export function orders(apis: Apis, titlesFrom: string): Promise<{ key: string; title: string }[]>
export function nextId(apis: Apis, config: ListConfig, prefix: string, onPage: string[], series?: IdSeries): Promise<string>   // the first of config.idSeries without one
export function idTaken(apis: Apis, config: ListConfig, id: string): Promise<{ lists: string[]; pages: number; photos: number; items: string[] }>   // `lists` to show, `pages` any page of the namespaces
export function places(apis: Apis, typed: string): Promise<string[]>
export function wikidataValues(apis: Apis, items: string[]): Promise<Map<string, WikidataRow>>   // id, image, commonscat, lat, lon
```

- [ ] **Step 1: Write the failing tests:** `save` asks for the newest revision first and gives `stale` when it is not `base.id`, sending no edit; it sends `baserevid`, `nocreate`, `text`, `summary` and `assert=user`; `blocked`, `protectedpage`, `abusefilter-disallowed`, `assertuserfailed`, `captcha` become `refused` with the wiki's message; `editconflict` is `stale`; a request without an answer rejects and is not sent again. `orders` reads `|630-2020=Наказ …` lines of the template's text into 1 key each and strips markup from titles. `nextId` for `99-999` with 0007 on the page and 0015 as the highest key of the Commons category gives `99-999-0016`, and 0017 when a list, a photo or an item has 0016; 9001 on the page does not move the ordinary series, and the series from 9001 goes on from it; it fails when a request fails, when the series is full or after 50 numbers in use, and never gives a guess. `missingFiles` asks in groups of 50 and counts a file on Commons as present.
- [ ] **Step 2: Implement.** An id's running numbers go in series, which `ListConfig` gets as `idSeries?: IdSeries[]` (`{ from: number; to: number; label }`): WLM 0001 to 4999, then 9001 to 9999 for complexes and rows added by editors; WLE 5001 to 8999. A next id is one more than the highest of its series on the page (unsaved rows too) and on Commons, and is given only when no list, photo or item has it, else the one after is tried. The highest on Commons is one request, `list=categorymembers` of the tracker category (`commonsTrackerCategory` of the source; its files' sort keys are a space and the id) by `cmsort=sortkey`, `cmdir=desc`, `cmstartsortkeyprefix`, `cmendsortkeyprefix`, `cmlimit=1`: a district has up to 39,000 photos, too many for a search. A use is looked for by `insource:"99-999-0016"` in the config's namespaces and in files and categories on Commons, and on Wikidata by `haswbstatement:P2186=UA-99-999-0016` where the config has a `wikidataPrefix`. `reapply` gets a last, optional parameter `between: Page[]`: rows are followed from each page to the next by the same rules, a row that is in doubt at any step is in doubt, an id that left the page and returned on another row is not the old row's, and values are compared between the first and the last page only; tests: an id changed in one version and the name in the next is followed, an id deleted in one and given to another monument in the next is not taken. Wikidata's `P2186`, `P18`, `P373`, `P625` come from `wbgetentities`, 50 a request, `props=claims`.
- [ ] **Step 3: Run `npm test -- wiki`, commit** `Monument lists: read, look up and save`.

### Task 7: The state of an edited page

**Files:** Create `editor/state/useList.ts`; test `editor/state/useList.test.ts`.

**Interfaces:**
- Consumes: tasks 1 to 6.
- Produces: `export function useList(apis: Apis, config: ListConfig, title: string, storage: Storage)` giving refs `rows`, `tables`, `changes`, `findings`, `conflicts`, `status` (`'loading' | 'ready' | 'saving' | 'failed'`), and `set(row, field, to)`, `setMany(rows, field, to)`, `paste(rows, field, values)`, `add(after, table)`, `duplicate(row)`, `remove(row)`, `move(row, after, table)`, `undo()`, `diff(): string` (the new text), `summary(): string`, `save(summary)`, `resolve(conflict, 'mine' | 'theirs')`, `drop()`.

- [ ] **Step 1: Write the failing tests:** setting a value back to what was read removes the change; `undo` takes back a `setMany` whole; `duplicate` leaves `ID`, `wikidata`, `фото` and `галерея` empty (by kind, not by name); changes are in `storage` under the title and the revision, and come back after a reload; those of an older revision are reapplied from that revision's text, read by its id; every `reapply` gets the pages of `revisionsBetween` (none when that is `null`) and `commonFields(config)`, and its `versionsIgnored` is told; a `saved` with `over` is told too, and the page read again; a `stale` save reapplies, shows conflicts and does not save by itself; after `refused` or a failure without an answer the changes stay; after a save the page is read again and the stored changes are gone; `save` with a stopping finding is refused before any request; a `ChangeError` from `applyChanges` becomes a finding at its row and field and is never thrown to the screen; `resolve(conflict, 'mine')` makes the conflict's `mine`, or, without one, asks for the row (one of its `candidates`) or the place first; `'theirs'` drops the change; either settles what waited `because` of it; a refusal that names no change is a finding of the whole page; a move to the row's own place is no change. The summary names up to three rows by id and the fields, then the number of rows, ends with the link given as `config.summaryLink` (optional, a field of `ListConfig`), and is at most 500 characters.
- [ ] **Step 2: Implement, run `npm test -- useList`, commit** `Monument lists: the state of an edited page`.

### Task 8: The table and the row form

**Files:** Create `editor/ui/{ListEditor,ListTable,RowForm,FieldInput}.vue`, `editor/ui/inputs/{PhotoInput,CoordinateInput,ChoiceInput,PlaceInput,ReferenceInput}.vue`, `editor/coordinates.ts`, `editor/i18n/{messages.ts,en.json,uk.json,qqq.json}`; tests beside them; `dev/index.html` with a made-up page and a `WikiApi` in memory (`npm run dev`), the first version to click through.

**Interfaces:**
- Consumes: `useList`, `ListConfig`, `Apis`.
- Produces: `<ListEditor :apis :config :title :language @close />`; `parseCoordinates(text: string): { lat: string; lon: string } | null`.

- [ ] **Step 1: Write the failing tests:** `parseCoordinates` reads `50.4501, 30.5234`, `50,4501 30,5234`, `50°27'00"N 30°31'24"E` and an address of OpenStreetMap or Google Maps with a point, and gives at most 6 decimals; it gives `null` for one number. A click on a cell shows its input, Enter commits, Escape leaves it as it was, Tab goes to the next cell; a click on the row's number opens the form with every field of the config and every unknown field of the row; choosing order `630-2020` appends `{{нмку2|630-2020}}` to what the field holds; ticking three rows and setting one field changes three; pasting three lines on ticked rows shows the pairs first; a row with a `problem` shows its wikitext and no inputs; under 640 px only the list and the form are shown; the language files have the same keys (as `bots/metrics/web/src/i18n/messages.test.ts`).
- [ ] **Step 2: Test the size:** with 592 rows mounted, a key pressed in a cell renders no other row (counted with a render counter in `ListTable`'s row component).
- [ ] **Step 3: Implement.** Codex components only (`CdxTable` is not used for the body, since it renders every row again). A row is a component of its own, and rows out of view are not mounted. The coordinate input has fields, paste, and a link that opens the point on the wiki's map tool; its small map is `maps.wikimedia.org` tiles, tried in step 4, and is left out with a note in the pull request if those refuse a gadget.
- [ ] **Step 4: Look at it** with `npm run dev`, by keyboard alone, at 360 px, in dark mode, and in both languages; screenshots go in the pull request. **Step 5: Commit** `Monument lists: the table and the row form`.

### Task 9: Review, save, conflicts and Wikidata's differences

**Files:** Create `editor/ui/{ReviewDialog,ConflictDialog,FindingsPanel,WikidataPanel}.vue`; tests beside them.

- [ ] **Step 1: Write the failing tests:** the review lists each change by the row's id and name, the field's label, old and new; the wikitext difference is asked of the wiki (`action=compare`, `totext-main`) only on a click; the summary can be changed; saving is off with a stopping finding and names it; warnings do not stop it; a conflict shows both values and saves nothing until each is settled, then shows the review again; a refusal shows the wiki's message as text, never as HTML; the Wikidata panel shows the values that differ side by side, "use this value" makes a `Change` with the source `Wikidata`, and nothing is sent to Wikidata.
- [ ] **Step 2: Implement, run `npm test`, commit** `Monument lists: review, save and conflicts`.

> **Done otherwise than written (tasks 7 to 9).** `commonFields(config)` became `rowRules(config)`. Added on the owner's word or by findings: signs of broken markup,
> their fixes and the guard before a save (`editor/{signs,fixes,damage}.ts`), candidates for a row that is not found, the photo search in the cell, the gallery as a column,
> the wikitext difference shown at first with a switch, the hashtag in the summary, and the rule for a save without an answer. The design and
> [DECISIONS.md](../../../apps/monument-lists/DECISIONS.md) have them as built.

### Task 10: The script for the wiki

**Files:** Create `gadget/main.ts`, `gadget/api.ts`, `vite.gadget.config.ts`, `apps/monument-lists/README.md`; tests `gadget/main.test.ts`, `gadget/bundle.test.ts`.

**Interfaces:**
- Consumes: `ListEditor`, `configFor`, `WikiApi`.
- Produces: `npm run build:gadget` writes `dist/gadget/{monument-lists.js,monument-lists.css,loader.js}`.

- [ ] **Step 1: Write the failing tests:** the button appears for a page whose templates (`mw.config` and one `prop=templates` request) have a config, in view mode, for a signed-in reader, and not on an old revision or a page they may not edit; `ListEditor` is not loaded before the click; `gadget/api.ts` turns a rejection of `mw.Api` into `WikiError`, uses `mw.ForeignApi` for Commons and Wikidata, and `edit` uses `postWithEditToken`; the bundle holds neither Vue nor Codex (no `createElementBlock` definition, under 250 KB) and no `eval`.
- [ ] **Step 2: Implement.** `loader.js` is the only file a person's `common.js` names; it calls `mw.loader.using(['vue', '@wikimedia/codex', 'mediawiki.api', 'mediawiki.ForeignApi'])` after the click, then loads the bundle. The build maps the imports `vue` and `@wikimedia/codex` to the loader's `require`.
- [ ] **Step 3: Try it on the disposable wiki** (`scripts/mediawiki-container.sh up`; MediaWiki 1.47 has both modules): a page with made-up rows and templates, open, change, add, save, and a conflict made by a second edit in between; the credentials never printed. The steps and what was seen go in the pull request.
- [ ] **Step 4: Write the README:** what it does, building it, trying it, how a wiki's interface administrator would make it a gadget (`Name[ResourceLoader|dependencies=vue,@wikimedia/codex,mediawiki.api,mediawiki.ForeignApi]`), how to add a country, and the known gaps. **Step 5: Commit** `Monument lists: the script for the wiki`.

### Task 11: A second country, and the documentation

**Files:** Modify `config/more/nl_nl.json`, `README.md`, `CLAUDE.md` (the module's paragraph, the npm commands, the known gaps); create `config/nl.test.ts` with three made-up one-line rows.

- [ ] **Step 1:** With `nl_nl` and no `more` file but labels, the made-up page is read, a value changed, a row added on one line and a wrong latitude reported; the test holds those four. A field name of Ukraine in `editor/` fails a test that searches the folder's sources for every field name of `config/sources/ua*.json` with a letter beyond ASCII.
- [ ] **Step 2:** `npm run corpus` over the fetched Dutch pages: no difference in the text.
- [ ] **Step 3:** Run every check: `npm run check`, `npm test`, `npm run build:gadget`, `python3 scripts/check-private-strings.py --all`. Expected: all pass. **Step 4: Commit** `Monument lists: a second country, and the documentation`.

### Task 12: The photos of a changed id

A pull request of its own, after task 11. **Files:** Create `editor/wiki/uses.ts`, `editor/state/useIdChange.ts`, `editor/ui/IdChangeDialog.vue`; tests beside them; modify `config/more/ua_uk*.json` (`photoTemplates`, a new optional field of `ListConfig`, the names of the templates that hold the id on Commons and on the wiki), `editor/checks.ts` (kind `id-changed`, a warning with the number of uses).

**Interfaces:**
- Produces: `borderOf(item: string): Promise<MultiPolygon | null>` (`https://maps.wikimedia.org/geoshape?getgeojson=1&ids={item}`; a refusal or no answer is `null`, and the distance from the point is used), `usesOf(apis, config, id): Promise<{ wiki: 'commons' | 'list'; title: string; thumb?: string; ids: string[]; categories: string[]; point?: [number, number] }[]>`, `groupOf(use, row, rows, border: MultiPolygon | null): 'likely' | 'unknown' | 'against' | 'has-new'` and `replaceId(text, templates, from, to): string | null`, which changes only the first parameter of a call of one of `photoTemplates` that equals `from`, and gives `null` when there is none.

- [ ] **Step 1: Write the failing tests:** `replaceId` keeps every other character, a second template with another id and an id in the description's text; the offer comes only after the list is saved and never after a refused save; the groups `likely` (the row's photo, or in its Commons category, or inside its border when no other row's point is), `unknown`, `against` (in another row's category, or too far: over 200 m outside the sight's border, else over 1 km plus the radius of the row's area from its point) and `has-new` (the new id already, alone or beside the old one), a sign against winning over one for; only `likely` is ticked, and nothing when another row still has the old id; a whole group is ticked at once; a photo can be given another id typed or chosen from the page's rows; for one with both ids the old call is taken out, not turned into a second equal one; each page is read, changed and saved by its base revision with `nocreate`; a page whose id was changed meanwhile is passed over; one refusal does not stop the others, but a block or a rate limit does; stopping leaves a list of what is left, which comes back after a reload; over 200 uses give the list and no edits; nothing is sent to Wikidata, whose item and new value are shown.
- [ ] **Step 2: Implement, run `npm test`, try it on the disposable wiki, commit** `Monument lists: the photos of a changed id`.

## After stage 1

The owner and the team show the first version to the regular editors (task 8's `npm run dev` page is enough for that, before tasks 9 to 11 settle the screens) and put the script on the wiki. Stage 3's matching has its own design, which begins with the trial's results (the design's "Matching has a design of its own").
