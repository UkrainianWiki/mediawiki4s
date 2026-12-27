// What the table tells about each row in words: its warnings at their cells, and at the row's
// number those that have no cell. A row's notes stay the same object while they say the same, so
// that the other rows are not drawn again.
import type { ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import type { MessageKey, Msg } from '../i18n/messages.ts'
import type { ListFinding, RowView } from '../state/useList.ts'
import { signText } from './broken.ts'
import { labelIn, type Column } from '../fields.ts'

export interface Note {
  text: string
  /** Whether the page cannot be saved with it. */
  stops: boolean
  /** It tells what is so, and warns of nothing. */
  calm?: true
  /** The words of the text that name another row, and that row. */
  link?: { label: string; key: number }
  /** Whether there may be a way to mend it from the table. */
  fix?: true
  /** The field, of a warning told in the row's words. */
  field?: string
  /** The fields that may not be set for what this tells of; none named where it is all of them. */
  holds?: readonly string[]
}

export interface RowNotes {
  cells: Partial<Record<string, Note[]>>
  row: Note[]
}

/**
 * What tells the notes of a row or a field from one another while they are drawn anew, by the field
 * and the ways to mend: a warning that a lookup adds before another leaves that one's menu open.
 */
export function noteKeys(notes: readonly Note[]): string[] {
  const seen = new Map<string, number>()
  return notes.map(({ field = '', fix }) => {
    const alike = `${fix ? 'fix' : 'told'} ${field}`
    const count = (seen.get(alike) ?? 0) + 1
    seen.set(alike, count)
    return `${alike} ${count}`
  })
}

/** The value as a warning names it: one line, and not the whole of a long one. */
const named = (value: string): string => {
  const line = value.replace(/\s+/g, ' ').trim()
  return line.length > 24 ? `${line.slice(0, 23)}…` : line
}

const proposalWords = {
  none: 'finding-id-missing-next',
  running: 'finding-id-searching',
  found: 'finding-id-missing-checked',
  lists: 'finding-id-missing-lists',
  candidate: 'finding-id-missing-candidate'
} as const

export function findingText(
  msg: Msg,
  finding: ListFinding,
  numberOf: (key: number) => number,
  value = ''
): string {
  const { kind, problem, reason, other, sign } = finding
  // A refused value may carry the sign of it, for its fixes; the reason is what is told.
  if (sign && kind !== 'value-unsafe') return signText(msg, sign)
  if (kind === 'value-unsafe') {
    return problem === 'pipe'
      ? msg('finding-value-pipe', '{{!}}', named(value))
      : msg(`finding-value-${problem!}`, named(value))
  }
  if (kind === 'change-refused') {
    const why = msg(`finding-refused-${reason!}`)
    return finding.gone === undefined ? why : msg('delete-refused', finding.gone, why)
  }
  if (kind === 'id-missing' && finding.search === 'running') return msg('finding-id-searching')
  if (kind === 'id-missing' && finding.proposal !== undefined) {
    return msg(proposalWords[finding.search ?? 'none'], finding.proposal)
  }
  if (kind === 'id-unchecked') return msg('finding-id-unchecked', finding.id!)
  if (kind === 'id-used' || kind === 'id-changed') {
    const { lists, pages, photos, files = 0, items } = finding.use!
    if (finding.calm) {
      // Files of this wiki alone are not said to be on Commons.
      const where = photos
        ? (items.length ? 'both' : 'photos')
        : files ? (items.length ? 'files-items' : 'files') : 'items'
      return msg(`finding-id-known-${where}`)
    }
    const where = [
      lists.length ? msg('id-used-lists', lists.join(', ')) : '',
      pages ? msg('id-used-pages', pages) : '',
      photos ? msg('id-used-photos', photos) : '',
      files ? msg('id-used-files', files) : '',
      items.length ? msg('id-used-items', items.join(', ')) : ''
    ]
    const key = finding.gone === undefined ? `finding-${kind}` as const : 'finding-id-removed'
    return msg(key, finding.id!, where.filter(Boolean).join('; '))
  }
  if (kind === 'id-twice' || kind === 'number-twice') {
    return msg(`finding-${kind}`, named(value), msg('row-ref', numberOf(other!)))
  }
  // Every other kind is a sign, and was told as one.
  return msg(`finding-${kind}` as MessageKey, named(value))
}

const namedRows = 3

/** The first of the id fields that a row written in a text has. */
export function idIn(text: string, { idFields }: ListConfig): string | undefined {
  for (const field of idFields) {
    // A comment may hold the signs that end a value, and is no part of the id.
    const value = `\\|\\s*${field}\\s*=[ \\t]*((?:<!--[\\s\\S]*?(?:-->|$)|[^|}\\n<])*)`
    const found = shownText(new RegExp(value).exec(text)?.[1] ?? '')
    if (found) return found
  }
  return undefined
}

export function rowNotes(): (
  rows: readonly RowView[],
  findings: readonly ListFinding[],
  columns: readonly Column[],
  config: ListConfig,
  language: string,
  msg: Msg,
  numberOf: (key: number) => number
) => Map<number, RowNotes> {
  let cache = new Map<number, { signature: string; notes: RowNotes }>()
  return (rows, findings, columns, config, language, msg, numberOf) => {
    const shown = new Set(columns.map(column => column.field.name))
    const labels = new Map(config.fields.map(f => [f.name, labelIn(f.label, language, f.name)]))
    const label = (name: string): string => labels.get(name) ?? name
    const made = new Map<number, RowNotes>()
    const notesOf = (key: number): RowNotes => {
      let notes = made.get(key)
      if (!notes) made.set(key, (notes = { cells: {}, row: [] }))
      return notes
    }
    const values = new Map(rows.map(row => [row.key, row.values]))
    const broken = new Set(rows.flatMap(row => (row.problem ? [row.key] : [])))
    for (const { key, changed, added, problem } of rows) {
      // The fields of a new row are all the person's: the row is marked, not they.
      if (added || problem) continue
      for (const name of changed) {
        if (!shown.has(name)) {
          notesOf(key).row.push({ text: msg('row-changed', label(name)), stops: false })
        }
      }
    }
    for (const { key, locked, problem } of rows) {
      // A broken row has no inputs to close.
      if (!locked || problem) continue
      const { fields } = locked
      if (fields?.size === 0) continue
      const ids = locked.rows.slice(0, namedRows).map((text, at) => idIn(text, config) ?? `${at + 1}`)
      const which = locked.rows.length > namedRows ? `${ids.join(', ')}, …` : ids.join(', ')
      const count = locked.rows.length
      const text = fields
        ? msg('field-holds', count, which, [...fields].map(label).join(', '))
        : msg('row-holds', count, which)
      notesOf(key).row.push({ text, stops: false, holds: [...(fields ?? [])] })
    }
    for (const finding of findings) {
      const { row, field, stops, other } = finding
      const calm = finding.calm ? ({ calm: true } as const) : undefined
      if (row === undefined) continue
      // A broken row tells its own signs, over its wikitext.
      if (finding.sign && finding.kind !== 'value-unsafe' && broken.has(row)) continue
      const value = field === undefined ? '' : values.get(row)?.get(field)
      const text = findingText(msg, finding, numberOf, value)
      const link =
        other === undefined ? undefined : { label: msg('row-ref', numberOf(other)), key: other }
      const notes = notesOf(row)
      const mendable =
        finding.sign ||
        finding.kind === 'id-twice' ||
        finding.proposal !== undefined ||
        finding.retry !== undefined
      const fix = mendable ? ({ fix: true } as const) : undefined
      if (field !== undefined && shown.has(field)) {
        ;(notes.cells[field] ??= []).push({ text, stops, link, ...fix, ...calm })
      } else {
        const worded = field === undefined ? text : msg('row-word', label(field), text)
        const at = field !== undefined && { field }
        notes.row.push({ text: worded, stops, link, ...fix, ...calm, ...at })
      }
    }
    const next: typeof cache = new Map()
    for (const [key, notes] of made) {
      const signature = JSON.stringify(notes)
      const old = cache.get(key)
      next.set(key, old?.signature === signature ? old : { signature, notes })
    }
    cache = next
    return new Map([...next].map(([key, { notes }]) => [key, notes]))
  }
}
