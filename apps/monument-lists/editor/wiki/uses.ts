// The pages of files and categories that carry a monument's id, and what tells whether they are of
// the monument whose id was changed.
import type { ListConfig } from '../../config/lists.ts'
import { distanceTo, inside, metres, polygonsOf, type MultiPolygon, type Point } from '../geometry.ts'
import { idsIn } from '../photoId.ts'
import type { Params, WikiApi } from './api.ts'
import { cleanId, fileAndCategory, phrase, smallWidth, type Apis } from './lookups.ts'

export type PhotoConfig = Pick<ListConfig, 'photoTemplates' | 'templates'>

export interface Use {
  wiki: 'commons' | 'list'
  page: number
  title: string
  /** A category's page, and no file's. */
  category?: true
  /** The text of the page as it was found. */
  text: string
  ids: string[]
  /** With the namespace, as the wiki writes them. */
  categories: string[]
  thumb?: string
  /** Where the photo was taken, or what it shows. */
  point?: Point
  /** The list's wiki has a file of its own by this name, which is the one that the list shows. */
  hidden?: true
}

/** What a row says of its monument. */
export interface Sight {
  id: string
  photos: string[]
  /** Of Commons. */
  categories: string[]
  point?: Point
  hectares?: number
}

export type Grouped = 'likely' | 'unknown' | 'against' | 'has-new'

/** How far outside a border a photo of the sight may be taken, and how far from a point. */
const outsideMost = 200
const awayMost = 1000

const categoryNamespace = 14
/** The most pages whose texts one answer may bring. */
const pagesAtOnce = 50
const borderWait = 10000

/** The templates of a config as the reader of photos takes them; Commons has no local names of their namespace. */
export const photoNames = ({ photoTemplates = [], templates }: PhotoConfig, wiki: Use['wiki']) => ({
  names: photoTemplates,
  prefixes: wiki === 'list' ? templates.prefixes : []
})

interface Page {
  pageid?: number
  ns: number
  title: string
  revisions?: { slots?: { main: { content?: string } } }[]
  imageinfo?: { thumburl?: string }[]
  categories?: { title: string }[]
  coordinates?: { lat: number; lon: number }[]
}

async function usesOn(api: WikiApi, wiki: Use['wiki'], config: PhotoConfig, id: string): Promise<Use[]> {
  const asked: Params = {
    action: 'query',
    generator: 'search',
    gsrsearch: phrase(cleanId(id)),
    gsrnamespace: fileAndCategory,
    gsrlimit: pagesAtOnce,
    gsrprop: '',
    gsrinfo: '',
    prop: 'revisions|imageinfo|categories|coordinates',
    rvprop: 'ids|content',
    rvslots: 'main',
    iiprop: 'url',
    iiurlwidth: smallWidth,
    cllimit: 'max',
    colimit: 'max',
    coprimary: 'all'
  }
  const found = new Map<number, Page>()
  // A page's parts may come in several answers.
  let more: Params | undefined = {}
  while (more) {
    const answer: { query?: { pages?: Page[] }; continue?: Params } = await api.get({ ...asked, ...more })
    for (const page of answer.query?.pages ?? []) {
      // The wiki of the list finds files of Commons too, which have no page there.
      if (page.pageid === undefined) continue
      const had = found.get(page.pageid)
      found.set(page.pageid, {
        ...had,
        ...page,
        categories: [...(had?.categories ?? []), ...(page.categories ?? [])]
      })
    }
    more = answer.continue
  }
  return [...found].flatMap(([page, { ns, title, revisions, imageinfo, categories = [], coordinates }]): Use[] => {
    const text = revisions?.[0]?.slots?.main.content
    // The search is wide and late: the page's own text decides.
    const ids = text === undefined ? [] : idsIn(text, photoNames(config, wiki))
    if (text === undefined || !ids.includes(id)) return []
    const thumb = imageinfo?.[0]?.thumburl
    const at = coordinates?.[0]
    return [
      {
        wiki,
        page,
        title,
        ...(ns === categoryNamespace && { category: true as const }),
        text,
        ids,
        categories: categories.map(category => category.title),
        ...(thumb !== undefined && { thumb }),
        ...(at && { point: [at.lat, at.lon] as const })
      }
    ]
  })
}

/** All pages of files and categories that carry an id, those of Commons first. */
export async function usesOf(apis: Apis, config: PhotoConfig, id: string): Promise<Use[]> {
  if (!config.photoTemplates?.length || cleanId(id) === '') return []
  const all = await Promise.all([
    usesOn(apis.commons, 'commons', config, id),
    usesOn(apis.list, 'list', config, id)
  ])
  return all.flat()
}

/** The border of a Wikidata item as OpenStreetMap has it; null where none is known. */
export async function borderOf(item: string, server: string): Promise<MultiPolygon | null> {
  if (!/^Q[1-9]\d*$/.test(item)) return null
  try {
    const answer = await fetch(`${server}?getgeojson=1&ids=${item}`, {
      credentials: 'omit',
      signal: AbortSignal.timeout(borderWait)
    })
    return answer.ok ? polygonsOf(await answer.json()) : null
  } catch {
    return null
  }
}

/** A title without its namespace, as the wiki compares them. */
export function plainTitle(title: string): string {
  const name = title.replace(/^[^:]*:/, '').replace(/[ _]+/g, ' ').trim().normalize('NFC')
  return name.charAt(0).toUpperCase() + name.slice(1)
}

const namesOf = (names: readonly string[]): Set<string> => new Set(names.map(name => plainTitle(`:${name}`)))

/** Marks the files of Commons in whose place the list shows a file of its own wiki. Only names that a row has matter. */
export async function markHidden(list: WikiApi, uses: readonly Use[], rows: readonly Sight[]): Promise<Use[]> {
  const named = namesOf(rows.flatMap(({ photos }) => photos))
  const told = (use: Use): boolean =>
    use.wiki === 'commons' && !use.category && named.has(plainTitle(use.title))
  const names = uses.filter(told).map(({ title }) => title)
  const local = new Set<string>()
  for (let at = 0; at < names.length; at += pagesAtOnce) {
    const titles = names.slice(at, at + pagesAtOnce).join('|')
    const answer: { query?: { pages?: (Page & { imagerepository?: string })[] } } =
      await list.get({ action: 'query', titles, prop: 'imageinfo', iiprop: '' })
    for (const { title, imagerepository } of answer.query?.pages ?? []) {
      if (imagerepository === 'local') local.add(plainTitle(title))
    }
  }
  return uses.map(use => (told(use) && local.has(plainTitle(use.title)) ? { ...use, hidden: true } : use))
}

/** How far a photo was taken from its sight: from the border, else from the point. */
export function farFrom(use: Use, row: Sight, border: MultiPolygon | null): number | undefined {
  if (!use.point) return undefined
  if (border) return distanceTo(use.point, border)
  return row.point && metres(use.point, row.point)
}

/**
 * Whether a page is of the monument of `row`, which has its new id: a sign against wins over one
 * for. A category or a photo that another row names too tells nothing between the two. `rows` are
 * all of the list.
 */
export function groupOf(use: Use, row: Sight, rows: readonly Sight[], border: MultiPolygon | null): Grouped {
  if (use.ids.includes(row.id)) return 'has-new'
  const others = rows.filter(one => one !== row)
  const title = plainTitle(use.title)
  // The rows name categories of Commons alone.
  const within = use.wiki === 'commons' ? [...(use.category ? [title] : []), ...use.categories.map(plainTitle)] : []
  const [photos, categories] = [namesOf(row.photos), namesOf(row.categories)]
  const theirs = {
    photos: namesOf(others.flatMap(one => one.photos)),
    categories: namesOf(others.flatMap(one => one.categories))
  }
  const shown = !use.category && !use.hidden
  const isPhoto = shown && photos.has(title)
  const ofOther =
    (shown && !isPhoto && theirs.photos.has(title)) ||
    within.some(name => theirs.categories.has(name) && !categories.has(name))
  const away = farFrom(use, row, border)
  const most = border ? outsideMost : awayMost + Math.sqrt(((row.hectares ?? 0) * 10000) / Math.PI)
  if (ofOther || (away !== undefined && away > most)) return 'against'
  if (isPhoto && !theirs.photos.has(title)) return 'likely'
  if (within.some(name => categories.has(name) && !theirs.categories.has(name))) return 'likely'
  const alone = border && !others.some(({ point }) => point && inside(point, border))
  return alone && use.point && inside(use.point, border) ? 'likely' : 'unknown'
}
