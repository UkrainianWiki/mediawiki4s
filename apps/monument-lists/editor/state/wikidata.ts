// A row held against its Wikidata item: what differs, what is the same, and what can be copied into
// the row. Neither side is taken to be right.
import type { ListConfig } from '../../config/lists.ts'
import { written } from '../coordinates.ts'
import { monumentOf } from '../ui/columns.ts'
import { plain } from '../ui/links.ts'
import type { Statement, WikidataItem, WikidataKey } from '../wiki/lookups.ts'

export interface Offered extends Statement {
  /** The fields that taking the value writes; none where it is only shown. */
  writes: [string, string][]
  /** Metres from the row's point. */
  distance?: number
}

export interface Line {
  key: WikidataKey
  fields: string[]
  /** The row's value as it is written. */
  row: string
  values: Offered[]
  state: 'differs' | 'same' | 'none'
  /** The row's value holds markup or a footnote, which a copied value would take away. */
  marked: boolean
}

export interface Compared {
  lines: Line[]
  /** The ids of the item where none is the row's: it may be the item of another monument. */
  other?: string[]
}

/** Points nearer than this are of one place. */
const sameWithin = 50
const earthRadius = 6_371_000

const comment = /<!--[\s\S]*?(?:-->|$)/g
const footnote = /<ref[^>]*\/>|<ref[\s\S]*?(?:<\/ref>|$)/gi

const text = (value: string): string =>
  value.replace(comment, '').normalize('NFC').replace(/\s+/g, ' ').trim()

/** A file or a category by its name alone, as a wiki takes it. */
function named(value: string): string {
  const name = text(value)
    .replaceAll('_', ' ')
    .replace(/^:?(?:file|image|category|файл|зображення|категорія|bestand|categorie)\s*:\s*/i, '')
  return name.charAt(0).toUpperCase() + name.slice(1)
}

function metres(a: { lat: number; lon: number }, b: { lat: number; lon: number }): number {
  const rad = (degrees: number) => (degrees * Math.PI) / 180
  const half =
    Math.sin(rad(b.lat - a.lat) / 2) ** 2 +
    Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(rad(b.lon - a.lon) / 2) ** 2
  return Math.round(2 * earthRadius * Math.asin(Math.sqrt(half)))
}

const degrees = (value: string): number =>
  text(value) === '' ? NaN : Number(text(value).replace(',', '.'))

export function compared(
  values: ReadonlyMap<string, string>,
  config: ListConfig,
  item: WikidataItem
): Compared {
  const of = (name: string): string => values.get(name) ?? ''
  const fieldOf = (kind: string): string | undefined =>
    config.fields.find(field => field.kind === kind)?.name

  const id = monumentOf(values, config)
  const prefix = config.wikidataPrefix
  const ids = item.claims.id.map(one => one.value)
  const other =
    prefix !== undefined && id !== '' && ids.length > 0 && !ids.includes(prefix + id)
      ? ids
      : undefined

  const lines: Line[] = []
  function line(
    key: WikidataKey,
    fields: string[],
    offered: (statement: Statement) => { same: boolean; writes: [string, string][]; distance?: number }
  ): void {
    const row = fields.map(of).filter(value => value !== '').join(', ')
    const made = item.claims[key].map(statement => {
      const { same, writes, distance } = offered(statement)
      return {
        same,
        value: {
          ...statement,
          // From an item that may be of another monument nothing is offered.
          writes: same || other ? [] : writes,
          ...(distance !== undefined && { distance })
        }
      }
    })
    lines.push({
      key,
      fields,
      row,
      values: made.map(one => one.value),
      state: made.length === 0 ? 'none' : made.some(one => one.same) ? 'same' : 'differs',
      marked: fields.some(name => /<|\{\{|\[\[/.test(of(name).replace(comment, '')))
    })
  }

  const idField = config.idFields.length === 1 ? config.idFields[0] : undefined
  if (idField !== undefined && prefix !== undefined) {
    line('id', [idField], ({ value }) => ({
      same: value === prefix + id,
      // Another id is another monument: it is written only where the row has none.
      writes: id === '' && value.startsWith(prefix) ? [[idField, value.slice(prefix.length)]] : []
    }))
  }
  for (const [key, field] of [
    ['image', fieldOf('photo')],
    ['commonscat', fieldOf('commonscat')]
  ] as const) {
    if (field === undefined) continue
    line(key, [field], ({ value }) => ({
      same: named(of(field)) === named(value),
      writes: [[field, value]]
    }))
  }
  const [lat, lon] = [fieldOf('lat'), fieldOf('lon')]
  if (lat !== undefined && lon !== undefined) {
    const here = { lat: degrees(of(lat)), lon: degrees(of(lon)) }
    line('coordinates', [lat, lon], ({ point }) => {
      const distance = metres(here, point!)
      const known = !Number.isNaN(distance)
      return {
        same: known && distance < sameWithin,
        writes: [
          [lat, written(String(point!.lat))],
          [lon, written(String(point!.lon))]
        ],
        ...(known && { distance })
      }
    })
  }
  const address = config.addressField
  if (address !== undefined) {
    const own = text(plain(of(address).replace(footnote, ''), config.filePrefixes))
    line('address', [address], ({ value }) => ({
      same: own === text(value),
      writes: [[address, value]]
    }))
  }
  return { lines, ...(other && { other }) }
}
