// Which ids a save has changed, by the page as it was read and the text that was sent; and what the
// rows of the list say of their monuments, to tell whose a photo is.
import type { Kind, ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import type { Change } from '../wikitext/change.ts'
import { readPage, valueOf, type Page, type Row } from '../wikitext/page.ts'
import type { Sight } from '../wiki/uses.ts'
import { keyOf, type Sheet } from './rows.ts'

export interface IdChange {
  from: string
  /** None where the id went with its row, or with nothing in its place. */
  to?: string
  /** Another row had or has one of the two: which photo is whose is not known. */
  shared?: true
}

/** An id of a field alone; an id of several fields is on no photo. */
const idField = ({ idFields }: Pick<ListConfig, 'idFields'>): string | undefined =>
  idFields.length === 1 ? idFields[0] : undefined

/** An id by which a search finds no half of the wiki. */
const searchable = (id: string): boolean => (id.match(/\d/g)?.length ?? 0) >= 3

/**
 * The ids that a save changed or removed. `read` is the page as read, `sheet` it with its mends,
 * whose rows the changes name, and `text` what was sent.
 */
export function changedIds(
  read: Page,
  sheet: Sheet,
  changes: readonly Change[],
  text: string,
  config: Pick<ListConfig, 'idFields' | 'idPattern' | 'templates' | 'photoTemplates'>
): IdChange[] {
  const field = idField(config)
  if (field === undefined || !config.photoTemplates?.length) return []
  const shape = config.idPattern === undefined ? undefined : new RegExp(config.idPattern)
  const idOf = (row: Row): string => shownText(valueOf(row, field))
  const had = read.rows.map(idOf)
  const has = readPage(text, config.templates).rows.map(idOf)
  const count = (ids: string[], id: string): number => ids.filter(one => one === id).length

  const now = new Map(sheet.page.rows.map((row, at) => [keyOf(sheet, at), idOf(row)]))
  for (const change of changes) {
    if (change.kind === 'delete') now.delete(keyOf(sheet, change.row))
    else if (change.kind === 'set' && change.field === field) {
      now.set(keyOf(sheet, change.row), shownText(change.to))
    }
  }
  const found = new Map<string, IdChange>()
  had.forEach((from, at) => {
    const to = now.get(sheet.first + at) ?? ''
    if (from === to || !searchable(from)) return
    const still = has.includes(from)
    if (to !== '' && has.includes(to) && (shape?.test(to) ?? true)) {
      const shared = still || count(had, from) > 1 || had.includes(to) || count(has, to) > 1
      found.set(JSON.stringify([from, to]), { from, to, ...(shared && { shared: true as const }) })
    } else if (!still) found.set(JSON.stringify([from]), { from })
  })
  // An id that one of its rows had changed is not gone too.
  const all = [...found.values()]
  return all.filter(one => one.to !== undefined || !all.some(other => other.to && other.from === one.from))
}

/** What each row says of its monument. */
export function sightsOf(
  rows: readonly { values: ReadonlyMap<string, string>; removed?: unknown }[],
  config: Pick<ListConfig, 'idFields' | 'fields' | 'areaField'>
): (Sight & { item?: string })[] {
  const field = idField(config)
  const named = (kind: Kind): string[] =>
    config.fields.filter(one => one.kind === kind).map(one => one.name)
  const [lat, lon, item] = [named('lat')[0], named('lon')[0], named('wikidata')[0]]
  return rows.flatMap(({ values, removed }) => {
    if (removed) return []
    const value = (name: string | undefined): string =>
      name === undefined ? '' : shownText(values.get(name) ?? '')
    const all = (kind: Kind): string[] => named(kind).map(value).filter(Boolean)
    const number = (name: string | undefined): number | undefined => {
      const written = value(name).replace(',', '.')
      const read = /^-?\d+(?:\.\d+)?$/.test(written) ? Number(written) : NaN
      return Number.isFinite(read) ? read : undefined
    }
    const [y, x, hectares] = [number(lat), number(lon), number(config.areaField)]
    const known = /^Q[1-9]\d*$/.exec(value(item))?.[0]
    return [
      {
        id: value(field),
        photos: all('photo'),
        categories: all('commonscat'),
        ...(y !== undefined && x !== undefined && { point: [y, x] as const }),
        // An area of nothing or less is a mistake in the row: it is not known.
        ...(hectares !== undefined && hectares > 0 && { hectares }),
        ...(known && { item: known })
      }
    ]
  })
}
