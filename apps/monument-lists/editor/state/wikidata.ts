// A row held against its Wikidata item: what differs, what is the same, and what can be copied into
// the row. Neither side is taken to be right.
import type { ListConfig } from '../../config/lists.ts'
import { parseCoordinates, written } from '../coordinates.ts'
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
  /** Something is written as the point of the row, and no point can be read from it. */
  unread?: true
}

export interface Compared {
  lines: Line[]
  /** The ids of the item where none is the row's: it may be the item of another monument. */
  other?: string[]
  /** The list ties no property to its ids: nothing tells whether the item is of this monument. */
  unchecked?: true
}

/** Points nearer than this are of one place. */
const sameWithin = 50
const earthRadius = 6_371_000

const comment = /<!--[\s\S]*?(?:-->|$)/g
const footnote = /<ref[^>]*\/>|<ref[\s\S]*?(?:<\/ref>|$)/gi

const entities: Partial<Record<string, string>> = {
  amp: '&', quot: '"', apos: "'", lt: '<', gt: '>', nbsp: ' '
}

/** A character written by its name or number, as a wiki shows it. */
const unescaped = (value: string): string =>
  value.replace(/&(#x[\da-f]+|#\d+|[a-z]+);/gi, (all, code: string) => {
    if (!code.startsWith('#')) return entities[code.toLowerCase()] ?? all
    const number = Number(code.slice(1).replace(/^x/i, '0x'))
    return number <= 0x10ffff ? String.fromCodePoint(number) : all
  })

const text = (value: string): string =>
  unescaped(value.replace(comment, '')).normalize('NFC').replace(/\s+/g, ' ').trim()

/** A link's `%20` and its like, where they are whole. */
function decoded(value: string): string {
  try {
    return decodeURIComponent(value)
  } catch {
    return value
  }
}

/** A file or a category by its name alone, however it is linked, as a wiki takes it. */
function named(value: string, config: ListConfig): string {
  // The API's English names are known to every wiki, beside its own.
  const namespaces = [
    'File',
    'Image',
    'Category',
    ...(config.filePrefixes ?? []),
    ...(config.categoryPrefixes ?? [])
  ].join('|')
  const prefixes = new RegExp(
    `^(?::\\s*)?(?:commons\\s*:\\s*)?(?:(?:${namespaces})\\s*:\\s*)?`,
    'i'
  )
  const written = text(value)
  const target = /^\[\[([^\]|]*)(?:\|.*)?\]\]$/.exec(written)?.[1] ?? written
  const name = decoded(target).replaceAll('_', ' ').trim().replace(prefixes, '')
  return name.charAt(0).toUpperCase() + name.slice(1)
}

function metres(a: { lat: number; lon: number }, b: { lat: number; lon: number }): number {
  const rad = (degrees: number) => (degrees * Math.PI) / 180
  const half =
    Math.sin(rad(b.lat - a.lat) / 2) ** 2 +
    Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(rad(b.lon - a.lon) / 2) ** 2
  return Math.round(2 * earthRadius * Math.asin(Math.sqrt(half)))
}

/** The point of a row, where its two values say it in one way only. */
function pointOf(lat: string, lon: string): { lat: number; lon: number } | undefined {
  const [a, b] = [text(lat), text(lon)]
  if (a === '' || b === '') return undefined
  const [north, east] = [a, b].map(one => Number(one.replace(',', '.').replace(/^[−–]/, '-')))
  if (Math.abs(north!) <= 90 && Math.abs(east!) <= 180) return { lat: north!, lon: east! }
  // A letter of the other side says that the two do not stand in their places.
  if (/[EW]|сх|зх/i.test(a) || /[NS]|пн|пд/i.test(b)) return undefined
  const read = parseCoordinates(`${a}; ${b}`)
  return read ? { lat: Number(read.lat), lon: Number(read.lon) } : undefined
}

export function compared(
  values: ReadonlyMap<string, string>,
  config: ListConfig,
  item: WikidataItem
): Compared {
  const of = (name: string): string => values.get(name) ?? ''
  const fieldOf = (kind: string): string | undefined =>
    config.fields.find(field => field.kind === kind)?.name

  // A dash or a question mark in the place of an id says that there is none.
  const read = monumentOf(values, config)
  const id = /^[-–—?.\s]*$/.test(read) ? '' : read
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
      same: named(of(field), config) === named(value, config),
      writes: [[field, value]]
    }))
  }
  const [lat, lon] = [fieldOf('lat'), fieldOf('lon')]
  if (lat !== undefined && lon !== undefined) {
    const here = pointOf(of(lat), of(lon))
    line('coordinates', [lat, lon], ({ point }) => {
      const distance = here && metres(here, point!)
      return {
        same: distance !== undefined && distance < sameWithin,
        writes: [
          [lat, written(String(point!.lat))],
          [lon, written(String(point!.lon))]
        ],
        ...(distance !== undefined && { distance })
      }
    })
    const found = lines.at(-1)!
    if (!here && found.values.length > 0 && text(of(lat) + of(lon)) !== '') found.unread = true
  }
  const address = config.addressField
  if (address !== undefined) {
    const own = text(plain(of(address).replace(footnote, ''), config.filePrefixes))
    line('address', [address], ({ value }) => ({
      same: own === text(value),
      writes: [[address, value]]
    }))
  }
  return { lines, ...(other && { other }), ...(prefix === undefined && { unchecked: true as const }) }
}
