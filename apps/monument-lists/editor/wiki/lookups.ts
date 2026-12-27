// What is looked up about the values of rows: photos, orders, the uses of an id and the next free
// one, places and Wikidata's values.
import type { IdSeries, ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import { partsFrom, unlinked, type Part } from '../parts.ts'
import { readPage, valueOf } from '../wikitext/page.ts'
import { plainText, type Params, type WikiApi } from './api.ts'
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
/** The width of the picture beside a file's name, in a table and in a form. */
const smallWidth = 120
/** The keys of the category that are asked, so that one of another form does not stop it. */
const keysAsked = 10
/** The most parts of the category that are asked while none holds a key of an id. */
const mostParts = 5
/** The most numbers in use that are passed over in search of a free one. */
const mostTried = 3

const itemNamespace = '0'
const fileAndCategory = '6|14'
const fileNamespace = 6

const comment = /<!--[\s\S]*?(?:-->|$)/g

function chunks<T>(all: T[], size: number): T[][] {
  return Array.from({ length: Math.ceil(all.length / size) }, (_, i) =>
    all.slice(i * size, (i + 1) * size)
  )
}

/** An id as it can stand in a phrase of the search. */
const cleanId = (id: string): string => id.replace(/"/g, '').trim()

// A phrase matches words, so it also finds an id inside a longer number. That is not checked: a
// false hit only makes a proposed number be passed over.
const phrase = (id: string): string => `insource:"${id}"`

/** The files of Commons whose text has the id, 50 at most; some have no thumbnail. */
export async function photosFor(
  apis: Apis,
  id: string
): Promise<{ file: string; thumb?: string }[]> {
  const sought = cleanId(id)
  if (sought === '') return []
  const answer: {
    query?: { pages: { index: number; title: string; imageinfo?: { thumburl?: string }[] }[] }
  } = await apis.commons.get({
    action: 'query',
    generator: 'search',
    gsrsearch: phrase(sought),
    gsrnamespace: fileNamespace,
    gsrlimit: filesShown,
    prop: 'imageinfo',
    iiprop: 'url',
    iiurlwidth: thumbWidth
  })
  return (answer.query?.pages ?? [])
    .sort((a, b) => a.index - b.index)
    .map(({ title, imageinfo }) => {
      const thumb = imageinfo?.[0]?.thumburl
      return { file: title.replace(/^File:/, ''), ...(thumb !== undefined && { thumb }) }
    })
}

interface Titles {
  query: {
    normalized?: { from: string; to: string }[]
    pages: {
      title: string
      missing?: boolean
      known?: boolean
      invalid?: boolean
      imageinfo?: { thumburl?: string }[]
    }[]
  }
}

/** The title to ask for a value; nothing where it names no file. */
function fileTitle(value: string): string | undefined {
  // The composed form, as the wiki keeps titles.
  const name = value.replace(comment, '').normalize('NFC').trim()
  if (name === '') return undefined
  return /^file\s*:/i.test(name) ? name : `File:${name}`
}

/**
 * Which of the files are neither on the wiki of the list nor on Commons, and a small picture of
 * those that have one, both named as given. The wiki of the list is asked alone: it says of a file
 * of Commons that it is missing there but known, and gives its picture too.
 */
export async function lookUpFiles(
  apis: Apis,
  files: string[]
): Promise<{ missing: Set<string>; thumbs: Map<string, string> }> {
  const asked = files.flatMap(file => {
    const title = fileTitle(file)
    return title === undefined ? [] : [{ file, title }]
  })
  // A bar would part the name in two, and no file's name has one.
  const titles = [...new Set(asked.map(a => a.title).filter(title => !title.includes('|')))]
  const there = new Map<string, string | undefined>()
  for (const group of chunks(titles, namesAtOnce)) {
    const { query }: Titles = await apis.list.get({
      action: 'query',
      titles: group.join('|'),
      prop: 'imageinfo',
      iiprop: 'url',
      iiurlwidth: smallWidth
    })
    // The wiki answers with titles as it writes them.
    const written = new Map(query.normalized?.map(({ from, to }) => [from, to]))
    const pages = new Map(query.pages.map(page => [page.title, page]))
    for (const title of group) {
      const page = pages.get(written.get(title) ?? title)
      if (page && !page.invalid && (!page.missing || page.known)) {
        there.set(title, page.imageinfo?.[0]?.thumburl)
      }
    }
  }
  return {
    missing: new Set(asked.filter(a => !there.has(a.title)).map(a => a.file)),
    thumbs: new Map(
      asked.flatMap(({ file, title }) => {
        const thumb = there.get(title)
        return thumb === undefined ? [] : [[file, thumb] as const]
      })
    )
  }
}

const switchStart = /\{\{\s*#switch\s*:/i

/** The parts of the first `#switch` between its bars, without what the switch is by. */
function switchParts(wikitext: string): Part[] {
  const start = switchStart.exec(wikitext)
  return start === null ? [] : partsFrom(wikitext, start.index + start[0].length).slice(1)
}

/** The keys of a `#switch` with their texts; a key without one has that of the next. */
function switchCases(wikitext: string): Order[] {
  const cases: Order[] = []
  let waiting: string[] = []
  for (const { text, equals } of switchParts(wikitext.replace(comment, ''))) {
    if (equals === undefined) {
      waiting.push(text)
      continue
    }
    const title = titleOf(text.slice(equals + 1))
    for (const key of [...waiting, text.slice(0, equals)].map(k => k.trim())) {
      if (key !== '' && key !== '#default') cases.push({ key, title })
    }
    waiting = []
  }
  // What still waits is the switch's default.
  return cases
}

/** Wikitext as plain text: links as their labels, no tags, no quotes of italics. */
function titleOf(wikitext: string): string {
  return plainText(
    unlinked(wikitext)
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
    found = readRevision(apis.list, titlesFrom).then(({ text }) => switchCases(text))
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
 * Where an id is used: how many pages of the list's wiki have it, and which of them are lists, with
 * a row template; how many files and categories of Commons; which items of Wikidata. A page that is
 * no list may be an archived one, whose ids are former ids of monuments. The search lags behind the
 * newest edits.
 */
export async function idTaken(
  apis: Apis,
  config: ListConfig,
  id: string
): Promise<{ pages: number; lists: string[]; photos: number; items: string[] }> {
  const asked = cleanId(id)
  if (asked === '') return { pages: 0, lists: [], photos: 0, items: [] }
  const { namespaces, templates, wikidataPrefix } = config
  const inNamespaces = namespaces.join('|')
  // Bots' reports and talk of the project name ids too. The bar is the search's "or".
  const listed = `${phrase(asked)} hastemplate:"${templates.row.join('|')}"`
  const [pages, lists, commons, items] = await Promise.all([
    search(apis.list, phrase(asked), inNamespaces, 1),
    search(apis.list, listed, inNamespaces, titlesShown),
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
  return {
    pages: pages.total,
    lists: lists.titles,
    photos: commons.total,
    items: items?.titles ?? []
  }
}

interface Members {
  query: { categorymembers: { sortkeyprefix: string }[] }
  continue?: Params
}

interface Listed {
  query?: {
    searchinfo?: { totalhits: number }
    pages?: { title: string; revisions?: { slots: { main: { content?: string } } }[] }[]
  }
  continue?: Params
}

/**
 * The ids that the lists have under a prefix, read from the pages that one search finds with it;
 * `complete` unless there are more such pages than are read, or the text of one does not come.
 * Numbers in use are so found with few requests, where one asked of each in turn is many, and the
 * search soon says it is too busy.
 */
export async function idsOnLists(
  apis: Apis,
  config: ListConfig,
  prefix: string
): Promise<{ ids: string[]; complete: boolean }> {
  const { namespaces, templates, idFields } = config
  const start = cleanId(prefix)
  const asked = {
    action: 'query',
    generator: 'search',
    gsrsearch: `${phrase(start)} hastemplate:"${templates.row.join('|')}"`,
    gsrnamespace: namespaces.join('|'),
    gsrlimit: titlesShown,
    gsrinfo: 'totalhits',
    gsrprop: '',
    prop: 'revisions',
    rvprop: 'content',
    rvslots: 'main'
  }
  const ids: string[] = []
  const named = new Set<string>()
  const read = new Set<string>()
  let more: Params | undefined = {}
  // The pages' texts may come in parts. More pages than one search gives are not asked for.
  for (let part = 0; more && !('gsroffset' in more) && part < mostParts; part++) {
    const answer: Listed = await apis.list.get({ ...asked, ...more })
    for (const page of answer.query?.pages ?? []) {
      named.add(page.title)
      const content = page.revisions?.[0]?.slots.main.content
      if (content === undefined) continue
      read.add(page.title)
      for (const row of readPage(content, templates).rows) {
        const id = shownText(valueOf(row, idFields[0]!))
        if (id.startsWith(start)) ids.push(id)
      }
    }
    more = answer.continue
  }
  const complete = more === undefined && [...named].every(title => read.has(title))
  return { ids, complete }
}

/**
 * The next free id of a series: one above the highest of the series among `onPage` and on Commons,
 * or the first above that which nothing uses, of a few. `taken` is told of each found in use, so
 * that it is known though the search then fails. It is a proposal, to be checked before a save.
 */
export async function nextId(
  apis: Apis,
  config: ListConfig,
  prefix: string,
  onPage: string[],
  series: IdSeries | undefined = config.idSeries?.[0],
  taken: (id: string) => void = () => {}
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
      const id = shownText(value)
      const digits = id.slice(start.length)
      if (!id.startsWith(start) || digits.length !== width || !/^\d+$/.test(digits)) return []
      const number = Number(digits)
      return number >= series.from && number <= series.to ? [number] : []
    })

  const asked = {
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
  /** The numbers of the first part of the category that holds any, the highest first. */
  const numbersOnCommons = async (): Promise<number[]> => {
    let more: Params | undefined = {}
    for (let part = 0; more && part < mostParts; part++) {
      const answer: Members = await apis.commons.get({ ...asked, ...more })
      const keys = answer.query.categorymembers.map(member => member.sortkeyprefix)
      const numbers = numbersIn(keys)
      if (numbers.length) return numbers
      // With cmcontinue the wiki ignores the lower end: a key below it means that Commons has no
      // id in the range. A file without a key sorts by its title, above all of them.
      if (keys.some(key => key !== '' && key < asked.cmendsortkeyprefix)) return []
      more = answer.continue
    }
    if (more) throw new Error(`no free id of ${prefix}: no key of an id in ${mostParts} parts`)
    return []
  }
  const onCommons = await numbersOnCommons()
  for (const number of onCommons.slice(0, 1)) taken(idOf(number))
  const highest = Math.max(series.from - 1, ...numbersIn(onPage), ...onCommons)
  for (let number = highest + 1; number <= series.to; number++) {
    if (number > highest + mostTried) {
      throw new Error(`no free id of ${prefix}: ${mostTried} numbers in use`)
    }
    // Any page, not the lists alone: an archived list's ids are not to be given again.
    const { pages, photos, items } = await idTaken(apis, config, idOf(number))
    if (pages === 0 && photos === 0 && items.length === 0) return idOf(number)
    taken(idOf(number))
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
  qualifiers?: Record<string, unknown>
}

interface Entity {
  missing?: unknown
  redirects?: { from: string; to: string }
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

/** What is compared of an item, by the property that each is. */
const properties = {
  id: 'P2186',
  image: 'P18',
  commonscat: 'P373',
  coordinates: 'P625',
  address: 'P6375'
} as const

export type WikidataKey = keyof typeof properties

export interface Statement {
  value: string
  point?: { lat: number; lon: number }
  /** The language of a text, where it is not the one asked for. */
  lang?: string
  preferred?: true
  /** It has qualifiers, which may narrow what it says. */
  qualified?: true
}

export interface WikidataItem {
  /** The item that answered: another than the one asked, where that is a redirect. */
  item: string
  redirected?: true
  claims: Record<WikidataKey, Statement[]>
}

function statementOf(claim: Claim): Statement | undefined {
  const value = claim.mainsnak.datavalue?.value
  if (value === undefined || claim.rank === 'deprecated') return undefined
  const more = {
    ...(claim.rank === 'preferred' && { preferred: true as const }),
    ...(claim.qualifiers && Object.keys(claim.qualifiers).length && { qualified: true as const })
  }
  if (typeof value === 'string') return { value, ...more }
  const { latitude, longitude, text, language } = value as Partial<{
    latitude: number
    longitude: number
    text: string
    language: string
  }>
  if (text !== undefined) return { value: text, lang: language, ...more }
  if (latitude === undefined || longitude === undefined) return undefined
  return { value: `${latitude}, ${longitude}`, point: { lat: latitude, lon: longitude }, ...more }
}

/**
 * All that an item says of what a row is compared by, asked of Wikidata once; nothing where there
 * is no such item. Of the texts, those of `language` where it has any.
 */
export async function wikidataItem(
  apis: Apis,
  item: string,
  language: string
): Promise<WikidataItem | undefined> {
  const { entities }: { entities: Record<string, Entity> } = await apis.wikidata.get({
    action: 'wbgetentities',
    ids: item,
    props: 'claims'
  })
  const entity = Object.values(entities)[0]
  if (!entity || entity.missing !== undefined) return undefined
  const claims = Object.fromEntries(
    Object.entries(properties).map(([key, property]) => [
      key,
      (entity.claims?.[property] ?? []).flatMap(claim => statementOf(claim) ?? [])
    ])
  ) as WikidataItem['claims']
  const own = claims.address.filter(one => one.lang === language)
  if (own.length) claims.address = own.map(({ lang: _, ...statement }) => statement)
  return {
    item: entity.redirects?.to ?? item,
    ...(entity.redirects && { redirected: true as const }),
    claims
  }
}

/** The account that the wiki sees in this session: its name, or that nobody is logged in. */
export async function account(
  apis: Apis
): Promise<{ name: string; anonymous?: undefined } | { anonymous: true; name?: undefined }> {
  const answer: { query: { userinfo: { name: string; anon?: boolean } } } = await apis.list.get({
    action: 'query',
    meta: 'userinfo'
  })
  const { name, anon } = answer.query.userinfo
  return anon ? { anonymous: true } : { name }
}

export interface DiffPart {
  text: string
  changed?: true
}

export type DiffLine =
  /** Where the lines after it stand, in the wiki's words. */
  | { kind: 'place'; text: string }
  | { kind: 'context' | 'removed' | 'added'; parts: DiffPart[] }

/** The text of a cell of the difference, with what the wiki marks as changed in it. */
function partsOf(cell: Element): DiffPart[] {
  const parts: DiffPart[] = []
  for (const node of (cell.querySelector('div') ?? cell).childNodes) {
    const text = node.textContent ?? ''
    if (text === '') continue
    const changed = node.nodeName === 'DEL' || node.nodeName === 'INS'
    parts.push(changed ? { text, changed } : { text })
  }
  return parts
}

/**
 * The rows of the wiki's difference table as data. Only the text is taken from it, so that no
 * markup of the answer reaches the page; a parsed document runs no script and loads nothing.
 */
function diffLines(body: string): DiffLine[] {
  const parsed = new DOMParser().parseFromString(`<table><tbody>${body}</tbody></table>`, 'text/html')
  const lines: DiffLine[] = []
  for (const row of parsed.querySelectorAll('tr')) {
    const cell = (kind: string): Element | null => row.querySelector(`td.diff-${kind}`)
    const place = cell('lineno')
    const context = cell('context')
    if (place) lines.push({ kind: 'place', text: (place.textContent ?? '').trim() })
    else if (context) lines.push({ kind: 'context', parts: partsOf(context) })
    else {
      const removed = cell('deletedline')
      const added = cell('addedline')
      if (removed) lines.push({ kind: 'removed', parts: partsOf(removed) })
      if (added) lines.push({ kind: 'added', parts: partsOf(added) })
    }
  }
  if (lines.length === 0 && body.trim() !== '') throw new Error('the difference cannot be read')
  return lines
}

/**
 * What a save of the text would change in the revision, as the wiki compares them, with what it
 * does to a text before saving it, such as signatures.
 */
export async function compare(
  apis: Apis,
  revision: number,
  text: string,
  language: string
): Promise<DiffLine[]> {
  const answer: { compare: { body: string } } = await apis.list.post({
    action: 'compare',
    fromrev: revision,
    toslots: 'main',
    'totext-main': text,
    topst: true,
    prop: 'diff',
    uselang: language
  })
  return diffLines(answer.compare.body)
}
