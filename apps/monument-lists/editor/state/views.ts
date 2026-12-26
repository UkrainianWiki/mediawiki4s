// The rows as the screens show them. A row stays the same object while nothing in it changes, so
// that a screen of many hundred rows draws again only those that did.
import { lockOf, type Change } from '../wikitext/change.ts'
import type { Row } from '../wikitext/page.ts'
import { keyOf, layout, type Entry, type Sheet } from './rows.ts'

export interface RowView {
  /** Tells the row until the page is read again; the actions take it. */
  key: number
  /** As they will be saved. */
  values: ReadonlyMap<string, string>
  table: number
  /** The row's index in the page as read, which changes and conflicts name; none for a new one. */
  row?: number
  added: boolean
  moved: boolean
  /** The fields the person changed, by hand or by a fix; of a new row, those filled. */
  changed: ReadonlySet<string>
  /** Whether a fix, or the person's own wikitext, has written the row. */
  mended?: boolean
  problem?: Row['problem']
  /** Where the row holds other rows inside: they, and the fields that may not be set, or none. */
  locked?: { rows: string[]; fields?: ReadonlySet<string> }
}

type SetChange = Extract<Change, { kind: 'set' }>
type Add = Extract<Change, { kind: 'add' }>

export const valuesOf = (row: Row): Map<string, string> =>
  new Map(row.params.map(param => [param.name, param.value]))

function viewOf(
  sheet: Sheet,
  key: number,
  table: number,
  row: number | undefined,
  entry: Entry | undefined,
  sets: SetChange[]
): RowView {
  if (row === undefined) {
    const { values } = entry!.change as Add
    const filled = values.filter(([, value]) => value !== '').map(([name]) => name)
    const changed = new Set(filled)
    return { key, values: new Map(values), table, added: true, moved: false, changed }
  }
  const read = sheet.page.rows[row]!
  const values = valuesOf(read)
  for (const { field, to } of sets) values.set(field, to)
  const mended = sheet.mended?.get(key)
  const changed = new Set([...(mended ?? []), ...sets.map(set => set.field)])
  const { problem } = read
  const lock = lockOf(sheet.page, read)
  // Each from its opening to the next, or to the row's end.
  const locked = lock && {
    rows: lock.at.map((start, i) => sheet.page.text.slice(start, lock.at[i + 1] ?? read.span.end)),
    ...(lock.fields && { fields: lock.fields })
  }
  return {
    key,
    values,
    table,
    row,
    added: false,
    moved: entry !== undefined,
    changed,
    ...(mended && { mended: true }),
    ...(problem && { problem }),
    ...(locked && { locked })
  }
}

/** Gives the rows of a page with its changes, keeping the objects of the call before. */
export function rowViews(): (sheet: Sheet, entries: Entry[]) => RowView[] {
  /** By key, with what each view was made of. */
  let cache = new Map<number, { view: RowView; made: unknown[] }>()
  return (sheet, entries) => {
    const sets = new Map<number, SetChange[]>()
    for (const { change } of entries) {
      if (change.kind !== 'set') continue
      const there = sets.get(change.row)
      if (there) there.push(change)
      else sets.set(change.row, [change])
    }
    const next: typeof cache = new Map()
    const views = layout(sheet, entries).flatMap((slots, table) =>
      slots.map(({ row, entry }) => {
        const key = row === undefined ? entry!.key! : keyOf(sheet, row)
        const own = row === undefined ? [] : (sets.get(row) ?? [])
        // The values of a new row stay the same list when it is only moved.
        const source = row === undefined ? (entry!.change as Add).values : sheet.page
        const made = [source, table, entry !== undefined, ...own]
        const old = cache.get(key)
        const same =
          old && old.made.length === made.length && old.made.every((m, i) => m === made[i])
        const view = same ? old.view : viewOf(sheet, key, table, row, entry, own)
        next.set(key, { view, made })
        return view
      })
    )
    cache = next
    return views
  }
}
