// What a save changes, as it is told to the person before they agree: every change of a row and
// every stretch of the page written anew, in the order of the page.
import type { ListConfig } from '../../config/lists.ts'
import { unlinked } from '../parts.ts'
import { columnsOf, monumentOf } from '../fields.ts'
import { plain } from '../links.ts'
import type { Change } from '../wikitext/change.ts'
import type { Mend } from '../wikitext/mend.ts'
import type { Page } from '../wikitext/page.ts'
import type { RowView } from './views.ts'

/** A row as it is told: by its id and name. */
export interface Named {
  /** Leads to the row; none for one that is on the screen no more. */
  key?: number
  id: string
  name: string
}

export interface FieldChange {
  field: string
  from: string
  to: string
}

export type ReviewItem =
  | {
      kind: 'row'
      how: 'changed' | 'new' | 'moved' | 'removed'
      row: Named
      /** Of a new row, what it holds. */
      fields: FieldChange[]
      /** Of a moved row: the headings of the sections, and the row it now follows. */
      from?: string
      to?: string
      after?: Named
    }
  /** One value given to one field of many rows. */
  | { kind: 'group'; field: string; to: string; rows: (Named & { from: string })[] }
  /** A stretch of the page's text written anew, in whole lines. */
  | { kind: 'mend'; rows: Named[]; from: string; to: string }

const footnote = /<ref\b[^>]*\/>|<ref\b[\s\S]*?<\/ref\s*>/gi

/** As many rows given one value are told together. */
export const together = 5

export interface Reviewed {
  listed: { value: RowView[] }
  tables: { value: { heading: string }[] }
  changes: { value: Change[] }
  /** The page as read, and with its mends, which the changes speak of. */
  written: () => { read: Page; page: Page; mends: Mend[] } | undefined
}

/** A stretch that differs, in the text as read and in the text now. */
interface Hunk {
  from: [number, number]
  to: [number, number]
}

/** The stretches that the mends, made one after another, write anew. */
function hunksOf(mends: Mend[]): Hunk[] {
  let hunks: Hunk[] = []
  for (const { at, from, to } of mends) {
    const end = at + from.length
    const grown = to.length - from.length
    const touched = hunks.filter(hunk => hunk.to[0] <= end && at <= hunk.to[1])
    const before = hunks.filter(hunk => hunk.to[1] < at)
    const after = hunks.filter(hunk => hunk.to[0] > end)
    // How far a place outside every stretch stands from where it was read.
    const shift = (list: Hunk[]): number =>
      list.reduce((sum, one) => sum + (one.to[1] - one.to[0]) - (one.from[1] - one.from[0]), 0)
    const start = Math.min(at, touched[0]?.to[0] ?? at)
    const stop = Math.max(end, touched.at(-1)?.to[1] ?? end)
    const readStart = touched[0] && touched[0].to[0] <= at ? touched[0].from[0] : start - shift(before)
    const last = touched.at(-1)
    const readStop =
      last && last.to[1] >= end ? last.from[1] : stop - shift([...before, ...touched])
    hunks = [
      ...before,
      { from: [readStart, readStop], to: [start, stop + grown] },
      ...after.map(({ from, to }): Hunk => ({ from, to: [to[0] + grown, to[1] + grown] }))
    ]
  }
  return hunks
}

/** The stretches widened to whole lines, those that then meet made one. */
function lines(hunks: Hunk[], read: string, now: string): Hunk[] {
  const wide: Hunk[] = []
  for (const { from, to } of hunks) {
    // What stands beside a stretch is the same in both texts.
    const back = to[0] - (now.lastIndexOf('\n', to[0] - 1) + 1)
    const whole = now[to[1] - 1] === '\n' && read[from[1] - 1] === '\n'
    const found = now.indexOf('\n', to[1])
    const on = whole ? 0 : (found < 0 ? now.length : found) - to[1]
    const next: Hunk = {
      from: [from[0] - Math.min(back, from[0]), from[1] + on],
      to: [to[0] - back, to[1] + on]
    }
    const last = wide.at(-1)
    if (last && next.to[0] <= last.to[1]) {
      last.from[1] = next.from[1]
      last.to[1] = next.to[1]
    } else wide.push(next)
  }
  return wide
}

/** The id and name by which a row is told, without footnote and links. */
export function namesOf(
  values: ReadonlyMap<string, string>,
  config: ListConfig
): { id: string; name: string } {
  const field = columnsOf(config, config.lang, true).find(column => column.isName)?.field.name
  const written = (values.get(field ?? '') ?? '').replace(footnote, '')
  return {
    id: monumentOf(values, config),
    name: plain(written, config.filePrefixes).split('\n')[0]!
  }
}

/** A row in one line; '' where it has neither an id nor a name. */
export const inLine = ({ id, name }: { id: string; name: string }): string =>
  [id, name].filter(Boolean).join(' · ')

/** A row in one line, by its values. */
export const titleOf = (values: ReadonlyMap<string, string>, config: ListConfig): string =>
  inLine(namesOf(values, config))

export function reviewOf(list: Reviewed, config: ListConfig): ReviewItem[] {
  const written = list.written()
  if (!written) return []
  const { read, page, mends } = written
  // A new row with nothing in it is not saved.
  const rows = list.listed.value.filter(
    view => !view.added || [...view.values.values()].some(value => value !== '')
  )
  const named = (row: RowView): Named => ({ key: row.key, ...namesOf(row.values, config) })
  const order = config.fields.map(field => field.name)
  const rank = (field: string): number => order.indexOf(field)
  const byRank = (a: FieldChange, b: FieldChange): number => rank(a.field) - rank(b.field)
  const sets = new Map<number, FieldChange[]>()
  const moves = new Set<number>()
  for (const change of list.changes.value) {
    if (change.kind === 'move') moves.add(change.row)
    if (change.kind !== 'set') continue
    const { row, field, from, to } = change
    const of = sets.get(row)
    if (of) of.push({ field, from, to })
    else sets.set(row, [{ field, from, to }])
  }

  // One value given to many rows is told once, where the first of them stands.
  const alike = new Map<string, number>()
  const given = (one: FieldChange): string => JSON.stringify([one.field, one.to])
  for (const fields of sets.values()) {
    for (const one of fields) alike.set(given(one), (alike.get(given(one)) ?? 0) + 1)
  }
  const groups = new Map<string, Extract<ReviewItem, { kind: 'group' }>>()

  const heading = (at: number): string => unlinked(list.tables.value[at]?.heading ?? '') || `${at + 1}`
  const tableOf = (row: number): number => page.tables.findIndex(table => table.rows.includes(row))
  /** Each item with the place among the rows where it is told. */
  const items: { at: number; item: ReviewItem }[] = []

  rows.forEach((view, at) => {
    const isMoved = view.row !== undefined && moves.has(view.row)
    const how = view.added ? 'new' : view.removed ? 'removed' : isMoved ? 'moved' : 'changed'
    if (how === 'new') {
      const fields = [...view.values]
        .filter(([, value]) => value !== '')
        .map(([field, to]) => ({ field, from: '', to }))
        .sort(byRank)
      items.push({ at, item: { kind: 'row', how, row: named(view), fields } })
      return
    }
    const own: FieldChange[] = []
    for (const one of sets.get(view.row!) ?? []) {
      const key = given(one)
      if (alike.get(key)! < together) {
        own.push(one)
        continue
      }
      let group = groups.get(key)
      if (!group) {
        group = { kind: 'group', field: one.field, to: one.to, rows: [] }
        groups.set(key, group)
        items.push({ at, item: group })
      }
      group.rows.push({ ...named(view), from: one.from })
    }
    own.sort(byRank)
    if (how === 'changed' && own.length === 0) return
    const item: ReviewItem = { kind: 'row', how, row: named(view), fields: own }
    if (how === 'moved') {
      const before = rows.slice(0, at).findLast(one => one.table === view.table && !one.removed)
      item.from = heading(tableOf(view.row!))
      item.to = heading(view.table)
      if (before) item.after = named(before)
    }
    items.push({ at, item })
  })

  for (const hunk of lines(hunksOf(mends), read.text, page.text)) {
    const [start, stop] = hunk.to
    const within = rows.filter(view => {
      const span = view.row === undefined ? undefined : page.rows[view.row]!.span
      return span !== undefined && span.start < stop && span.end > start
    })
    // A stretch of no row, such as a table's end, is told before the first row after it.
    const after = rows.findIndex(
      view => view.row !== undefined && page.rows[view.row]!.span.start >= start
    )
    const at = within.length > 0 ? rows.indexOf(within[0]!) : after < 0 ? rows.length : after
    items.push({
      at,
      item: {
        kind: 'mend',
        rows: within.map(named),
        from: read.text.slice(...hunk.from),
        to: page.text.slice(start, stop)
      }
    })
  }
  return items.sort((a, b) => a.at - b.at).map(one => one.item)
}
