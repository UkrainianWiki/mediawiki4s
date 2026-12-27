// The proposed summary of a save, in the wiki's language: what was done, in short. And what is
// added to the person's summary at the save, within the wiki's limit.
import { shownText } from '../checks.ts'
import type { Msg } from '../i18n/messages.ts'
import { keyOf, type Entry, type Sheet } from './rows.ts'
import { valuesOf, type RowView } from './views.ts'

export type Mark = 'add' | 'delete' | 'move' | 'mend'

export interface Edited {
  /** '' for a row without one. */
  id: string
  fields: string[]
  marks: Mark[]
}

const rowsNamed = 3
/**
 * The most that a summary keeps, counted in code points: the wiki cuts off what is beyond it
 * (CommentStore::COMMENT_CHARACTER_LIMIT), and with it what stands at the end.
 */
export const longest = 500

/** The changed rows in the order of the changes, each with what was done to it. */
export function editedRows(
  sheet: Sheet,
  rows: RowView[],
  entries: Entry[],
  idFields: string[]
): Edited[] {
  const idOf = (values: ReadonlyMap<string, string>): string => {
    const parts = idFields.map(f => shownText(values.get(f) ?? ''))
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

/**
 * «Фото: 3, адреса: 1; новий рядок 99-999-0010»: for each field the number of rows that it was
 * changed in, then the rows added, removed and moved.
 */
export function summaryOf(
  rows: Edited[],
  msg: Msg,
  label: (field: string) => string,
  language: string
): string {
  const fields = new Map<string, number>()
  for (const row of rows) {
    for (const field of new Set(row.fields)) fields.set(field, (fields.get(field) ?? 0) + 1)
  }
  // Within the sentence a word starts small; an abbreviation stays as it is.
  const inside = (word: string): string =>
    /^\p{Lu}\p{Ll}/u.test(word) ? word[0]!.toLocaleLowerCase(language) + word.slice(1) : word
  const counts = [...fields].map(([field, count], at) => {
    const name = label(field)
    return `${at === 0 ? name : inside(name)}: ${count}`
  })
  const marked = (mark: Mark): Edited[] => rows.filter(row => row.marks.includes(mark))
  const ids = (of: Edited[]): string => {
    const named = of.flatMap(row => row.id || []).slice(0, rowsNamed)
    const more = of.length - named.length
    if (named.length === 0) return of.length > 1 ? `(${of.length})` : ''
    return named.join(', ') + (more ? ` (+${more})` : '')
  }
  const done = (['add', 'delete', 'move'] as const).flatMap(mark => {
    const of = marked(mark)
    return of.length ? [msg(`summary-${mark}`, of.length, ids(of)).trim()] : []
  })
  // A mend of the page's text alone touches no row.
  if (marked('mend').length > 0 || rows.length === 0) done.push(msg('summary-mend'))
  return [counts.join(', '), ...done].filter(Boolean).join('; ')
}

/** A hashtag, whatever it is glued to before; a longer one is another. */
const tagged = (tag: string): RegExp =>
  new RegExp(`${tag.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?![\\p{L}\\p{N}_])`, 'giu')

/**
 * A text's characters as they are read. Firefox tells them only since 125: before it they are a
 * code point each with the marks set on it, so that a joined emoji may be parted, though never a
 * letter from its accent.
 */
const charactersOf = (text: string): string[] =>
  'Segmenter' in Intl
    ? Array.from(new Intl.Segmenter().segment(text), ({ segment }) => segment)
    : (text.match(/[^]\p{M}*/gu) ?? [])

/** As much of the beginning as `room` code points take, no character of it parted. */
function cut(text: string, room: number): string {
  let kept = ''
  let size = 0
  for (const character of charactersOf(text)) {
    size += [...character].length
    if (size > room) break
    kept += character
  }
  return kept
}

/**
 * The person's summary with the hashtag and the link to the tool at its end, each once. Where
 * the whole is too long for the wiki, what was typed is cut.
 */
export function fullSummary(typed: string, tag?: string, link?: string): string {
  return summaryToSend(typed, tag, link).sent
}

/** The summary as it is sent, and whether anything typed was cut off it. */
export function summaryToSend(
  typed: string,
  tag?: string,
  link?: string
): { sent: string; cut: boolean } {
  let text = typed
  // The link first: it may hold the hashtag.
  if (link) text = text.replaceAll(link, ' ')
  if (tag) text = text.replace(tagged(tag), ' ')
  text = text.replace(/\s+/g, ' ').trim()
  const end = [tag, link].filter(Boolean).join(' ')
  const room = longest - (end ? [...end].length + 1 : 0)
  const over = [...text].length > room
  if (over) text = `${cut(text, room - 1)}…`
  return { sent: [text, end].filter(Boolean).join(' '), cut: over }
}
