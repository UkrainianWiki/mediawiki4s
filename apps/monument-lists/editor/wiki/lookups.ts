// What is looked up about the values of rows: photos, orders, the uses of an id and the next free
// one, places and Wikidata's values.
import type { IdSeries, ListConfig } from '../../config/lists.ts'
import { plainText, type WikiApi } from './api.ts'
import { readRevision } from './pages.ts'

/** The wiki of the list, Commons and Wikidata. */
export interface Apis {
  list: WikiApi
  commons: WikiApi
  wikidata: WikiApi
}

export interface Order {
  key: string
  title: string
}

export interface WikidataRow {
  id?: string
  image?: string
  commonscat?: string
  lat?: string
  lon?: string
}

/** The most titles or items that one request may name. */
const namesAtOnce = 50
const filesShown = 50
const titlesShown = 50
const placesShown = 10
const thumbWidth = 250
/** The keys of the category that are asked, so that one of another form does not stop it. */
const keysAsked = 10
/** The most numbers in use that are passed over in search of a free one. */
const mostInUse = 50

const itemNamespace = '0'
const fileAndCategory = '6|14'
const fileNamespace = 6

const comment = /<!--[\s\S]*?(?:-->|$)/g

function chunks<T>(all: T[], size: number): T[][] {
  return Array.from({ length: Math.ceil(all.length / size) }, (_, i) =>
    all.slice(i * size, (i + 1) * size)
  )
}

// A phrase matches words, so it also finds an id inside a longer number. That is not checked: a
// false hit only makes a proposed number be passed over.
const phrase = (id: string): string => `insource:"${id}"`

/** The files of Commons whose text has the id, 50 at most. */
export async function photosFor(apis: Apis, id: string): Promise<{ file: string; thumb: string }[]> {
  if (id === '') return []
  const answer: {
    query?: { pages: { index: number; title: string; imageinfo?: { thumburl: string }[] }[] }
  } = await apis.commons.get({
    action: 'query',
    generator: 'search',
    gsrsearch: phrase(id),
    gsrnamespace: fileNamespace,
    gsrlimit: filesShown,
    prop: 'imageinfo',
    iiprop: 'url',
    iiurlwidth: thumbWidth
  })
  return (answer.query?.pages ?? [])
    .sort((a, b) => a.index - b.index)
    .flatMap(({ title, imageinfo }) =>
      imageinfo === undefined
        ? []
        : [{ file: title.replace(/^File:/, ''), thumb: imageinfo[0]!.thumburl }]
    )
}

interface Titles {
  query: {
    normalized?: { from: string; to: string }[]
    pages: { title: string; missing?: boolean; known?: boolean; invalid?: boolean }[]
  }
}

/** The title to ask for a value; nothing where it names no file. */
function fileTitle(value: string): string | undefined {
  const name = value.replace(comment, '').trim()
  if (name === '') return undefined
  return /^file\s*:/i.test(name) ? name : `File:${name}`
}

/**
 * Which of the files are neither on the wiki of the list nor on Commons, named as given. The wiki
 * of the list is asked alone: it says of a file of Commons that it is missing there but known.
 */
export async function missingFiles(apis: Apis, files: string[]): Promise<Set<string>> {
  const asked = files.flatMap(file => {
    const title = fileTitle(file)
    return title === undefined ? [] : [{ file, title }]
  })
  // A bar would part the name in two, and no file's name has one.
  const titles = [...new Set(asked.map(a => a.title).filter(title => !title.includes('|')))]
  const there = new Set<string>()
  for (const group of chunks(titles, namesAtOnce)) {
    const { query }: Titles = await apis.list.get({ action: 'query', titles: group.join('|') })
    // The wiki answers with titles as it writes them.
    const written = new Map(query.normalized?.map(({ from, to }) => [from, to]))
    const pages = new Map(query.pages.map(page => [page.title, page]))
    for (const title of group) {
      const page = pages.get(written.get(title) ?? title)
      if (page && !page.invalid && (!page.missing || page.known)) there.add(title)
    }
  }
  return new Set(asked.filter(a => !there.has(a.title)).map(a => a.file))
}

/** The `|key=text` lines of a `#switch`; several keys may stand before one text. */
function switchLines(wikitext: string): Order[] {
  const lines = wikitext.replace(comment, '').matchAll(/^[ \t]*\|([^=[\]{}<>\n]+)=(.*)$/gm)
  return [...lines].flatMap(([, keys = '', text = '']) => {
    // The switch may close on the line of its last case.
    const opened = text.split('{{').length
    const closed = text.split('}}').length
    const title = titleOf(closed > opened ? text.replace(/\}\}\s*$/, '') : text)
    return keys
      .split('|')
      .map(key => key.trim())
      .filter(key => key !== '' && key !== '#default')
      .map(key => ({ key, title }))
  })
}

/** Wikitext as plain text: links as their labels, no tags, no quotes of italics. */
function titleOf(wikitext: string): string {
  return plainText(
    wikitext
      .replace(/\[\[(?:[^[\]|]*\|)?([^[\]]*)\]\]/g, '$1')
      .replace(/\[(?:https?:)?\/\/[^\s\]]+ ?([^\]]*)\]/g, '$1')
      .replace(/'{2,}/g, '')
  )
}

const ordersRead = new WeakMap<WikiApi, Map<string, Promise<Order[]>>>()

/** The documents a reference may name, read from the template's page of the wiki once. */
export function orders(apis: Apis, titlesFrom: string): Promise<Order[]> {
  const read = ordersRead.get(apis.list) ?? new Map<string, Promise<Order[]>>()
  ordersRead.set(apis.list, read)
  let found = read.get(titlesFrom)
  if (found === undefined) {
    found = readRevision(apis.list, titlesFrom).then(({ text }) => switchLines(text))
    read.set(titlesFrom, found)
    found.catch(() => read.delete(titlesFrom))
  }
  return found
}

interface Found {
  query: { searchinfo: { totalhits: number }; search: { title: string }[] }
}

async function search(api: WikiApi, srsearch: string, srnamespace: string, srlimit: number) {
  const { query }: Found = await api.get({
    action: 'query',
    list: 'search',
    srsearch,
    srnamespace,
    srlimit,
    srinfo: 'totalhits',
    srprop: ''
  })
  return { total: query.searchinfo.totalhits, titles: query.search.map(hit => hit.title) }
}

/**
 * Where an id is used: the pages of the list's wiki, how many files and categories of Commons
 * have it, and the items of Wikidata. The search lags behind the newest edits.
 */
export async function idTaken(
  apis: Apis,
  config: ListConfig,
  id: string
): Promise<{ lists: string[]; photos: number; items: string[] }> {
  const asked = id.replace(/"/g, '').trim()
  if (asked === '') return { lists: [], photos: 0, items: [] }
  const { namespaces, wikidataPrefix } = config
  const [lists, commons, items] = await Promise.all([
    search(apis.list, phrase(asked), namespaces.join('|'), titlesShown),
    search(apis.commons, phrase(asked), fileAndCategory, 1),
    wikidataPrefix === undefined
      ? undefined
      : search(
          apis.wikidata,
          `haswbstatement:P2186=${wikidataPrefix}${asked}`,
          itemNamespace,
          titlesShown
        )
  ])
  return { lists: lists.titles, photos: commons.total, items: items?.titles ?? [] }
}

/**
 * The next free id of a series: one above the highest of the series on the page and on Commons,
 * or the first above that which nothing uses. It is a proposal, to be checked again before a save.
 */
export async function nextId(
  apis: Apis,
  config: ListConfig,
  prefix: string,
  onPage: string[],
  series: IdSeries | undefined = config.idSeries?.[0]
): Promise<string> {
  const { idPrefixLength, idSeries, idSeparator = '', commonsTrackerCategory } = config
  if (
    idPrefixLength === undefined ||
    idSeries === undefined ||
    series === undefined ||
    commonsTrackerCategory === undefined
  ) {
    throw new Error(`${config.id} can't propose an id`)
  }
  if (prefix.length !== idPrefixLength) throw new Error(`${prefix} is no prefix of an id`)
  const width = String(Math.max(...idSeries.map(s => s.to))).length
  const start = prefix + idSeparator
  const idOf = (number: number): string => start + String(number).padStart(width, '0')
  /** The running numbers of the series among the values that have the form of an id. */
  const numbersIn = (values: string[]): number[] =>
    values.flatMap(value => {
      const id = value.replace(comment, '').trim()
      const digits = id.slice(start.length)
      if (!id.startsWith(start) || digits.length !== width || !/^\d+$/.test(digits)) return []
      const number = Number(digits)
      return number >= series.from && number <= series.to ? [number] : []
    })

  const answer: { query: { categorymembers: { sortkeyprefix: string }[] } } = await apis.commons.get(
    {
      action: 'query',
      list: 'categorymembers',
      cmtitle: `Category:${commonsTrackerCategory}`,
      cmtype: 'file',
      cmprop: 'sortkeyprefix',
      cmsort: 'sortkey',
      cmdir: 'desc',
      // The space after the highest id: without it the files of that id itself are left out.
      cmstartsortkeyprefix: ` ${idOf(series.to)} `,
      cmendsortkeyprefix: ` ${idOf(series.from)}`,
      cmlimit: keysAsked
    }
  )
  const onCommons = answer.query.categorymembers.map(member => member.sortkeyprefix)
  const highest = Math.max(series.from - 1, ...numbersIn(onPage), ...numbersIn(onCommons))
  for (let number = highest + 1; number <= series.to; number++) {
    if (number > highest + mostInUse) {
      throw new Error(`no free id of ${prefix}: ${mostInUse} numbers in use`)
    }
    const { lists, photos, items } = await idTaken(apis, config, idOf(number))
    if (lists.length === 0 && photos === 0 && items.length === 0) return idOf(number)
  }
  throw new Error(`no free id of ${prefix}: the series is full`)
}

/** The articles of the list's wiki whose titles start as typed. */
export async function places(apis: Apis, typed: string): Promise<string[]> {
  const start = typed.trim()
  if (start === '') return []
  const answer: { query: { prefixsearch: { title: string }[] } } = await apis.list.get({
    action: 'query',
    list: 'prefixsearch',
    pssearch: start,
    psnamespace: 0,
    pslimit: placesShown
  })
  return answer.query.prefixsearch.map(page => page.title)
}

interface Claim {
  rank: 'preferred' | 'normal' | 'deprecated'
  mainsnak: { datavalue?: { value: unknown } }
}

interface Entity {
  missing?: unknown
  claims?: Partial<Record<string, Claim[]>>
}

/** The value of the best statement that has one: a preferred over a normal, no deprecated one. */
function best(claims: Claim[] = []): unknown {
  const preferred = claims.filter(claim => claim.rank === 'preferred')
  const ranked = preferred.length ? preferred : claims.filter(claim => claim.rank === 'normal')
  return ranked.find(claim => claim.mainsnak.datavalue)?.mainsnak.datavalue?.value
}

function rowOf({ claims = {} }: Entity): WikidataRow {
  const id = best(claims.P2186) as string | undefined
  const image = best(claims.P18) as string | undefined
  const commonscat = best(claims.P373) as string | undefined
  const at = best(claims.P625) as { latitude: number; longitude: number } | undefined
  return {
    ...(id !== undefined && { id }),
    ...(image !== undefined && { image }),
    ...(commonscat !== undefined && { commonscat }),
    ...(at && { lat: String(at.latitude), lon: String(at.longitude) })
  }
}

/**
 * What Wikidata says of the items, by the ids asked: a redirect has its target's values, a missing
 * item and a value that is no item's id have no entry.
 */
export async function wikidataValues(
  apis: Apis,
  items: string[]
): Promise<Map<string, WikidataRow>> {
  // A number too high for an item's id would fail the whole request.
  const ids = [...new Set(items)].filter(item => /^Q[1-9]\d{0,8}$/.test(item))
  const rows = new Map<string, WikidataRow>()
  for (const group of chunks(ids, namesAtOnce)) {
    const { entities }: { entities: Partial<Record<string, Entity>> } = await apis.wikidata.get({
      action: 'wbgetentities',
      ids: group.join('|'),
      props: 'claims'
    })
    for (const id of group) {
      const entity = entities[id]
      if (entity && entity.missing === undefined) rows.set(id, rowOf(entity))
    }
  }
  return rows
}
