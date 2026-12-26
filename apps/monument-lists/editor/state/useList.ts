// The state of one edited page, which is all that the screens use: its rows as they will be saved,
// the person's changes, what is wrong with them, and reading and saving the page.
import { computed, shallowRef } from 'vue'

import { layoutOf, type ListConfig } from '../../config/lists.ts'
import type { Known } from '../checks.ts'
import { WikiError } from '../wiki/api.ts'
import type { Apis } from '../wiki/lookups.ts'
import {
  readRevision,
  save as savePage,
  UnknownOutcome,
  type Revision,
  type Saved
} from '../wiki/pages.ts'
import { applyChanges, type Change } from '../wikitext/change.ts'
import { readPage, type Page } from '../wikitext/page.ts'
import type { Conflict } from '../wikitext/reapply.ts'
import {
  readGroups,
  reapplyGroups,
  sameText,
  StoredUnreadable,
  type Carried,
  type Held
} from './carry.ts'
import {
  refusalOf,
  settle,
  type Choice,
  type ListConflict,
  type Pending,
  type Resolution,
  type State
} from './conflicts.ts'
import { findingsOf, type ListFinding } from './findings.ts'
import {
  readRecord,
  recordText,
  removeRecord,
  writeRecord,
  type Group
} from './record.ts'
import {
  addRow,
  moveRow,
  removeRow,
  setValue,
  withField,
  type Entry,
  type Sheet
} from './rows.ts'
import { editedRows, summaryOf } from './summary.ts'
import { rowViews, valuesOf, type RowView } from './views.ts'

export type { Choice, ListConflict, ListFinding, Resolution, RowView }

export type SaveOutcome =
  | Exclude<Saved, { kind: 'stale' }>
  /** The page had moved on: the changes are reapplied to it and nothing is saved. */
  | { kind: 'stale' }
  /** No answer told how the save ended; the next save or reload reads the page first. */
  | { kind: 'unknown' }
  /** Nothing was sent. */
  | { kind: 'failed'; code?: string }
  | { kind: 'stopped' }
  | { kind: 'conflicts' }
  | { kind: 'busy' }

export type Status = 'loading' | 'ready' | 'saving' | 'failed'

interface Base extends Sheet {
  revision: Revision
}

/** What reading the page found: a save that had arrived, or a page that is not the one held. */
type Read = 'arrived' | 'moved' | 'same'

const codeOf = (error: unknown): string | undefined =>
  error instanceof WikiError ? error.code : undefined

/** The fields of these kinds tell one monument from another, so a duplicate leaves them empty. */
const ownKinds = new Set(['id', 'wikidata', 'photo', 'commonscat'])

/**
 * The page is read at once; `ready` is over when that has ended, however it did.
 *
 * The actions do nothing unless `status` is 'ready' and the outcome of no save is open
 * (`uncertain`). Each action is one step of `undo`, a settled conflict too. The history is emptied
 * whenever another reading of the page is taken (a reload that finds a newer revision, a save),
 * since its changes would speak of rows by the old page's numbers.
 *
 * The storage is written by what the person does, and by a reading only when it settles a save
 * whose answer was lost: a tab that changed nothing leaves what another has kept there. A reading
 * that leaves nothing to keep removes the record, if it is still as this tab last had it.
 */
export function useList(apis: Apis, config: ListConfig, title: string, storage: Storage) {
  const storageKey = `monument-lists:${config.wiki}:${title}`
  const written = layoutOf(config)

  const base = shallowRef<Base>()
  const entries = shallowRef<Entry[]>([])
  const pending = shallowRef<Pending[]>([])
  const status = shallowRef<Status>('loading')
  /** The text of a save that may or may not have arrived. */
  const sent = shallowRef<string>()
  const outcome = shallowRef<SaveOutcome>()
  const failure = shallowRef<{ code?: string; stored?: Group } | null>(null)
  const arrivalUnknown = shallowRef(false)
  const storageFailed = shallowRef(false)
  const versionsUnused = shallowRef(false)
  /** What has been looked up for the checks. */
  const known = shallowRef<Known>({ missingFiles: new Set() })

  /** The states before each step, the last step last. */
  const history = shallowRef<State[]>([])
  let nextKey = 0
  let reads = 0
  let saving = false
  /** Whether the storage has been taken in, so that it is not taken twice. */
  let restored = false
  /** The record as this tab last read or wrote it. */
  let seen: string | null = null
  const newKey = (): number => nextKey++

  function persist(sending = sent.value): void {
    const held = new Map<number, Change[]>()
    for (const { revision, conflict } of pending.value) {
      held.set(revision, [...(held.get(revision) ?? []), conflict.change])
    }
    const record = {
      revision: base.value?.revision.id ?? 0,
      changes: entries.value.map(entry => entry.change),
      held: [...held].map(([revision, changes]) => ({ revision, changes })),
      ...(sending !== undefined && { sent: sending })
    }
    // After a failed write the storage may hold another tab's record, which is not ours to remove.
    if (writeRecord(storage, storageKey, record)) seen = recordText(storage, storageKey)
    else storageFailed.value = true
  }

  /** The pages that the conflicts speak of, to reapply them again when the page moves on. */
  let origins = new Map<number, Page>()

  /** The changes to carry to a newer page: those in memory, or else those stored. */
  function held(): { groups: Held[]; sent?: string } {
    const current = base.value
    if (current) {
      const revisions = [...new Set(pending.value.map(p => p.revision))]
      const conflicted = revisions.map(revision => ({
        revision,
        page: origins.get(revision),
        changes: pending.value.filter(p => p.revision === revision).map(p => p.conflict.change)
      }))
      const own = {
        revision: current.revision.id,
        page: current.page,
        changes: entries.value.map(entry => entry.change)
      }
      return { groups: [...conflicted, own], sent: sent.value }
    }
    if (restored) return { groups: [] }
    const { stored, failed } = readRecord(storage, storageKey)
    if (failed) storageFailed.value = true
    // What cannot be read is left as it is: it may be of a newer version of the editor.
    seen = stored ? recordText(storage, storageKey) : null
    return stored ? { groups: [...stored.held, stored], sent: stored.sent } : { groups: [] }
  }

  /** A reading has found that the save with no answer is not there, or that it cannot tell. */
  function unsettle(): void {
    if (outcome.value?.kind === 'unknown') outcome.value = undefined
  }

  /** Reads the newest revision and carries the changes to it. `anew` takes it in any case. */
  async function load(anew = false): Promise<Read | undefined> {
    const run = ++reads
    status.value = 'loading'
    try {
      const fresh = await readRevision(apis.list, title)
      if (run !== reads) return undefined
      const current = base.value
      if (!anew && current && current.revision.id === fresh.id) {
        const unanswered = sent.value !== undefined
        const arrived = sent.value !== undefined && sameText(fresh.text, sent.value)
        if (arrived) {
          entries.value = []
          history.value = []
          outcome.value = { kind: 'saved', revision: fresh.id }
        }
        sent.value = undefined
        failure.value = null
        status.value = 'ready'
        if (unanswered) {
          unsettle()
          persist()
        }
        return arrived ? 'arrived' : 'same'
      }
      const page = readPage(fresh.text, config.templates)
      const { groups, sent: unanswered } = held()
      const { read, arrived, unchecked, dropped } = await readGroups(
        apis.list,
        title,
        config,
        fresh,
        page,
        groups,
        unanswered
      )
      if (run !== reads) return undefined
      if (dropped) storageFailed.value = true
      take(fresh, page, arrived ? [] : read)
      if (unchecked) arrivalUnknown.value = true
      if (arrived) outcome.value = { kind: 'saved', revision: fresh.id }
      if (unanswered !== undefined) {
        unsettle()
        persist()
      } else if (entries.value.length === 0 && pending.value.length === 0 && seen !== null) {
        // The page has every change already: kept longer, they would be asked about again.
        if (!removeRecord(storage, storageKey, seen)) storageFailed.value = true
      }
      return arrived ? 'arrived' : 'moved'
    } catch (error) {
      if (run !== reads) return undefined
      failure.value = {
        code: codeOf(error),
        ...(error instanceof StoredUnreadable && { stored: error.stored })
      }
      // What was read before is still good to work on, unless it was to be replaced.
      if (anew) base.value = undefined
      status.value = base.value ? 'ready' : 'failed'
      return undefined
    }
  }

  function take(revision: Revision, page: Page, read: Carried[]): void {
    const sheet = { revision, page, first: nextKey }
    nextKey += page.rows.length
    const carried = reapplyGroups(sheet, read, config, written, newKey)
    base.value = sheet
    entries.value = carried.entries
    pending.value = carried.pending
    origins = carried.origins
    versionsUnused.value = carried.versionsUnused
    history.value = []
    restored = true
    sent.value = undefined
    failure.value = null
    status.value = 'ready'
  }

  const views = rowViews()
  const rows = computed(() => (base.value ? views(base.value, entries.value) : []))
  const tables = computed(() => (base.value?.page.tables ?? []).map(({ heading }) => ({ heading })))
  const changes = computed(() => entries.value.map(entry => entry.change))
  const conflicts = computed(() => pending.value.map(p => p.conflict))
  const revision = computed(() => base.value?.revision)

  const findings = computed(() =>
    base.value
      ? findingsOf(base.value, rows.value, entries.value, written, config, known.value)
      : []
  )

  const editable = (): Base | undefined =>
    status.value === 'ready' && sent.value === undefined ? base.value : undefined

  function act(next: Partial<State>): void {
    const before = { entries: entries.value, pending: pending.value }
    const after = { ...before, ...next }
    if (after.entries === before.entries && after.pending === before.pending) return
    history.value = [...history.value, before]
    entries.value = after.entries
    pending.value = after.pending
    persist()
  }

  /** One action of the person, made of steps on the changes. */
  function edit(step: (sheet: Base, list: Entry[]) => Entry[]): void {
    const sheet = editable()
    if (sheet) act({ entries: step(sheet, entries.value) })
  }

  const set = (row: number, field: string, to: string): void =>
    edit((sheet, list) => setValue(sheet, list, written.order, row, field, to))

  /** Several fields of a row at once, as one step. */
  const setValues = (row: number, values: [string, string][]): void =>
    edit((sheet, list) =>
      values.reduce(
        (made, [field, to]) => setValue(sheet, made, written.order, row, field, to),
        list
      )
    )

  const setMany = (keys: number[], field: string, to: string): void =>
    edit((sheet, list) =>
      keys.reduce((made, key) => setValue(sheet, made, written.order, key, field, to), list)
    )

  /** The values go to the rows in turn; what there is more of is left out. */
  const paste = (keys: number[], field: string, values: string[]): void =>
    edit((sheet, list) =>
      keys
        .slice(0, values.length)
        .reduce(
          (made, key, i) => setValue(sheet, made, written.order, key, field, values[i]!),
          list
        )
    )

  /** The key of the row made, when one is. */
  function insert(
    after: number | 'start' | null,
    table: number,
    values: [string, string][]
  ): number | undefined {
    const key = nextKey
    const before = entries.value
    edit((sheet, list) => addRow(sheet, list, key, values, after, table))
    if (entries.value === before) return undefined
    nextKey += 1
    return key
  }

  const add = (after: number | 'start' | null, table: number): number | undefined =>
    insert(after, table, [])

  function duplicate(key: number): number | undefined {
    const view = rows.value.find(row => row.key === key)
    if (!view) return undefined
    // In the order the row is written in, a field it lacked going where applyChanges puts it.
    let values = [...(view.row === undefined ? view.values : original(view.row))]
    for (const [name, value] of view.values) {
      values = withField(values, written.order, name, value)
    }
    const own = new Set(config.fields.filter(f => ownKinds.has(f.kind)).map(f => f.name))
    return insert(
      key,
      view.table,
      values.map(([name, value]) => [name, own.has(name) ? '' : value])
    )
  }

  const remove = (row: number): void => edit((sheet, list) => removeRow(sheet, list, row))

  /** A move after a row goes into that row's table, whatever `table` says. */
  const move = (row: number, after: number | 'start' | null, table: number): void =>
    edit((sheet, list) => moveRow(sheet, list, row, after, table))

  const canUndo = computed(() => history.value.length > 0 && editable() !== undefined)

  function undo(): void {
    if (!editable()) return
    const before = history.value.at(-1)
    if (!before) return
    history.value = history.value.slice(0, -1)
    entries.value = before.entries
    pending.value = before.pending
    persist()
  }

  function resolve(conflict: Conflict, side: 'mine' | 'theirs', choice?: Choice): Resolution {
    const sheet = editable()
    if (!sheet) return { kind: 'busy' }
    const state = { entries: entries.value, pending: pending.value }
    const { resolution, next } = settle(sheet, state, conflict, side, choice, written, newKey)
    if (next) act(next)
    return resolution
  }

  /** Forgets every change, the kept ones too. A save that is running is not stopped. */
  function drop(): void {
    if (status.value === 'loading' || status.value === 'saving') return
    entries.value = []
    pending.value = []
    history.value = []
    sent.value = undefined
    arrivalUnknown.value = false
    restored = true
    persist()
  }

  /** The text of the page as it would be saved; as read while the changes are refused. */
  function diff(): string {
    const sheet = base.value
    if (!sheet) return ''
    if (refusalOf(sheet, changes.value, written)) return sheet.page.text
    return applyChanges(sheet.page, changes.value, written)
  }

  /** The values of a row of the page as read, by the index that changes name. */
  function original(row: number): ReadonlyMap<string, string> {
    const read = base.value?.page.rows[row]
    return read ? valuesOf(read) : new Map()
  }

  /** Where a row of the page as read begins in the page's text. */
  const offset = (row: number): number => base.value?.page.rows[row]?.span.start ?? 0

  /** A row of the page as read, as it stands in the wikitext; '' for none. */
  function wikitext(row: number): string {
    const page = base.value?.page
    const span = page?.rows[row]?.span
    return span ? page!.text.slice(span.start, span.end) : ''
  }

  function summary(): string {
    const sheet = base.value
    if (!sheet) return ''
    const edited = editedRows(sheet, rows.value, entries.value, config.idFields)
    return summaryOf(edited, config.summaryLink)
  }

  async function attempt(summaryText: string): Promise<SaveOutcome> {
    if (sent.value !== undefined) {
      const read = await load()
      if (read === undefined) return { kind: 'failed', code: failure.value?.code }
      if (read === 'arrived') return outcome.value!
      if (read === 'moved') return { kind: 'stale' }
    }
    const sheet = base.value!
    if (pending.value.length > 0) return { kind: 'conflicts' }
    if (findings.value.some(finding => finding.stops)) return { kind: 'stopped' }
    if (entries.value.length === 0) return { kind: 'unchanged' }
    const text = applyChanges(sheet.page, changes.value, written)
    status.value = 'saving'
    // Kept before it is sent, so that a page closed meanwhile can still tell whether it arrived.
    persist(text)
    let result: Saved
    try {
      result = await savePage(apis.list, sheet.revision, text, summaryText)
    } catch (error) {
      status.value = 'ready'
      const unanswered = error instanceof UnknownOutcome
      if (unanswered) sent.value = text
      persist()
      return unanswered ? { kind: 'unknown' } : { kind: 'failed', code: codeOf(error) }
    }
    if (result.kind === 'saved' || result.kind === 'unchanged') {
      arrivalUnknown.value = false
      entries.value = []
      history.value = []
      persist()
      await load(true)
      return result
    }
    persist()
    if (result.kind === 'stale') await load()
    else status.value = 'ready'
    return result
  }

  async function save(summaryText: string): Promise<SaveOutcome> {
    if (saving || status.value !== 'ready') return { kind: 'busy' }
    saving = true
    outcome.value = undefined
    try {
      const result = await attempt(summaryText)
      outcome.value = result
      return result
    } finally {
      saving = false
    }
  }

  /** Reads the page again; not while a save runs, which reads it itself. */
  async function reload(): Promise<void> {
    if (!saving) await load()
  }

  return {
    ready: reload(),
    rows,
    tables,
    changes,
    findings,
    conflicts,
    status,
    revision,
    /** How the last save ended, or one that a later reading found to have arrived. */
    outcome,
    /**
     * Why the last reading of the page failed; `stored` when it is the revision of the stored
     * changes that cannot be read, with all of them, to be shown before `drop`.
     */
    failure,
    /** True from a save whose answer was lost until the page has been read again. */
    uncertain: computed(() => sent.value !== undefined),
    /**
     * A save with no answer may have arrived, and the versions that would tell could not be had:
     * the person is to check the rows they added. Until the next save that ends well, or `drop`.
     */
    arrivalUnknown,
    /** The storage threw or held what cannot be read; the editor goes on without it. */
    storageFailed,
    /** The versions saved in between were not used to follow the rows. */
    versionsUnused,
    known,
    set,
    setValues,
    setMany,
    paste,
    add,
    duplicate,
    remove,
    move,
    undo,
    canUndo,
    resolve,
    drop,
    diff,
    original,
    wikitext,
    offset,
    summary,
    save,
    reload
  }
}
