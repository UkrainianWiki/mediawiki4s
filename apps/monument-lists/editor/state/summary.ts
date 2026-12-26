// The proposed summary of a save. It has no words of any language: rows by their ids, the names of
// the fields as the wikitext has them, and signs for the rest.
import { keyOf, type Entry, type Sheet } from './rows.ts'
import { valuesOf, type RowView } from './views.ts'

export type Mark = 'add' | 'delete' | 'move' | 'mend'

export interface Edited {
  /** '' for a row without one. */
  id: string
  fields: string[]
  marks: Mark[]
}

const signs: Record<Mark, string> = { add: '+', delete: '−', move: '↕', mend: '✓' }
const rowsNamed = 3
/** MediaWiki counts a summary by code points. */
const longest = 500

const comment = /<!--[\s\S]*?(?:-->|$)/g

/** The changed rows in the order of the changes, each with what was done to it. */
export function editedRows(
  sheet: Sheet,
  rows: RowView[],
  entries: Entry[],
  idFields: string[]
): Edited[] {
  const idOf = (values: ReadonlyMap<string, string>): string => {
    const parts = idFields.map(f => (values.get(f) ?? '').replace(comment, '').trim())
    return parts.some(part => part !== '') ? parts.join('-') : ''
  }
  const views = new Map(rows.map(view => [view.key, view]))
  const edited = new Map<number, Edited>()
  for (const { change, key: added } of entries) {
    const key = change.kind === 'add' ? added! : keyOf(sheet, change.row)
    let row = edited.get(key)
    if (!row) {
      const now = views.get(key)
      // A removed row, or one whose id was emptied, is named by the id it was read with.
      const read = change.kind === 'add' ? '' : idOf(valuesOf(sheet.page.rows[change.row]!))
      row = { id: (now && idOf(now.values)) || read, fields: [], marks: [] }
      edited.set(key, row)
    }
    if (change.kind === 'set') row.fields.push(change.field)
    else row.marks.push(change.kind)
  }
  for (const key of sheet.mended?.keys() ?? []) {
    const now = views.get(key)
    let row = edited.get(key)
    if (!row) edited.set(key, (row = { id: now ? idOf(now.values) : '', fields: [], marks: [] }))
    if (!row.marks.includes('mend')) row.marks.push('mend')
  }
  for (const values of sheet.removed?.values() ?? []) {
    edited.set(-edited.size - 1, { id: idOf(values), fields: [], marks: ['delete'] })
  }
  return [...edited.values()]
}

export function summaryOf(rows: Edited[], link?: string): string {
  const named = rows.slice(0, rowsNamed).map(({ id, fields, marks }) => {
    const what = [...fields, ...marks.map(mark => signs[mark])]
    return `${id || '?'}: ${what.join(', ')}`
  })
  if (rows.length > rowsNamed) named.push('…')
  // A mend of the page's text alone touches no row, which is not to be told as none edited.
  if (rows.length === 0) return ['✓', link].filter(Boolean).join(' ')
  const end = [` (∑ ${rows.length})`, link].filter(Boolean).join(' ')
  const list = [...named.join('; ')]
  const room = longest - [...end].length
  // The number and the link stay whole, and what names the rows is cut.
  const shown = list.length > room ? [...list.slice(0, room - 1), '…'] : list
  return shown.join('') + end
}
