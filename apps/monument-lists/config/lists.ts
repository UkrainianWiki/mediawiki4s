// The countries' lists. Each is a file of the monuments database (sources/) and, beside it, what
// that one does not say: labels, kinds, choices, the form of an id (more/).
import type { Layout } from '../editor/wikitext/change.ts'
import type { RowRules } from '../editor/wikitext/follow.ts'
import { templateNames, type Templates } from '../editor/wikitext/page.ts'
import moreNl from './more/nl_nl.json' with { type: 'json' }
import moreWle from './more/ua-wle_uk.json' with { type: 'json' }
import moreWlm from './more/ua_uk.json' with { type: 'json' }
import sourceNl from './sources/nl_nl.json' with { type: 'json' }
import sourceWle from './sources/ua-wle_uk.json' with { type: 'json' }
import sourceWlm from './sources/ua_uk.json' with { type: 'json' }

const kinds = [
  'text',
  'id',
  'number',
  'photo',
  'commonscat',
  'lat',
  'lon',
  'choice',
  'place',
  'reference',
  'wikidata',
  'flag',
  'hidden'
] as const

/**
 * What a field holds. A `number` is the register's number of a monument, whose repetition is worth
 * a warning, not any figure. A `flag` is set by writing `1`.
 */
export type Kind = (typeof kinds)[number]

export interface Field {
  name: string
  label: Record<string, string>
  kind: Kind
  choices?: { value: string; label: Record<string, string> }[]
  /** Where a value may hold several choices, what joins them. */
  several?: string
}

/** One of the ranges in which the running numbers of ids are given. */
export interface IdSeries {
  from: number
  to: number
  label: Record<string, string>
}

export interface ListConfig {
  id: string
  wiki: string
  /** The language of the wiki's own text. */
  lang: string
  namespaces: number[]
  /** What the wiki calls its file namespace, beside `File` and `Image`. */
  filePrefixes?: string[]
  /** What the wiki calls its category namespace, beside `Category`. */
  categoryPrefixes?: string[]
  templates: Templates
  fields: Field[]
  order: string[]
  /** The fields a screen shows at first, in its order; `order` where a country names none. */
  columns?: string[]
  /** The field of the monument's name, by which a row is told; the first column of text where a country names none. */
  nameField?: string
  idFields: string[]
  idPattern?: string
  /** The length of the part before the running number. */
  idPrefixLength?: number
  /** What stands between that part and the running number. */
  idSeparator?: string
  /** The series of running numbers, the usual one first. */
  idSeries?: IdSeries[]
  /** The category of Commons whose files are sorted by a space and the id. */
  commonsTrackerCategory?: string
  /** What stands before the id on Wikidata. */
  wikidataPrefix?: string
  /** Added to the summary of every save, so that the tool's edits can be told apart. */
  summaryTag?: string
  /** A link to the tool's page, added to the summary beside the hashtag. */
  summaryLink?: string
  /** A change tag of the wiki to mark the edits with, where it has one for the tool. */
  changeTag?: string
  /** The wiki's own words for how a file is shown, beside the English ones. */
  displayOptions?: string[]
  /** Other names of the list's templates, which old versions use; read by the finder alone. */
  aliases?: { row: string[]; header: string[] }
  /** The country's box: south, west, north, east. */
  bounds?: [number, number, number, number]
  references?: { template: string; titlesFrom: string }[]
  /** The field filled for the parts of a complex, which may share a register number. */
  complexField?: string
  /** The field of the street address, held against Wikidata's. */
  addressField?: string
  /** The field of a site's area, in hectares. */
  areaField?: string
  /**
   * The templates that hold a monument's id as their first parameter on the pages of files and
   * categories, on Commons and on the list's wiki, by all their names.
   */
  photoTemplates?: string[]
}

/** What is read of a configuration of the monuments database. */
export interface ErfgoedSource {
  country: string
  lang: string
  project: string
  namespaces?: number[]
  rowTemplate?: string
  headerTemplate?: string
  commonsTrackerCategory?: string
  /** Where the fields of the id go, by their `dest`. */
  primkey?: string | string[]
  fields?: { source: string; dest?: string }[]
}

type FieldMore = Partial<Omit<Field, 'name'>>

/** What a country's own file says beside its source. */
export interface MoreConfig
  extends Pick<
    ListConfig,
    | 'idPattern'
    | 'idPrefixLength'
    | 'idSeparator'
    | 'idSeries'
    | 'wikidataPrefix'
    | 'summaryTag'
    | 'summaryLink'
    | 'changeTag'
    | 'filePrefixes'
    | 'categoryPrefixes'
    | 'displayOptions'
    | 'aliases'
    | 'bounds'
    | 'references'
    | 'complexField'
    | 'addressField'
    | 'areaField'
    | 'photoTemplates'
    | 'nameField'
  > {
  /** The local names of the template namespace. */
  prefixes?: string[]
  /** Other templates of rows in use, beside the source's, which new rows are written with. */
  rows?: string[]
  /** About fields of the source. */
  fields?: Record<string, FieldMore>
  /** Fields that the source lacks. */
  added?: Record<string, FieldMore>
  order?: string[]
  columns?: string[]
}

const kindOfDest: Partial<Record<string, Kind>> = {
  id: 'id',
  lat: 'lat',
  lon: 'lon',
  image: 'photo',
  commonscat: 'commonscat',
  wd_item: 'wikidata'
}

export function listConfig(source: ErfgoedSource, more: MoreConfig = {}): ListConfig {
  const { prefixes, rows = [], ...own } = more
  const { fields: changed = {}, added = {}, order, ...rest } = own
  const id = `${source.country}_${source.lang}`
  if (source.rowTemplate === undefined) throw new Error(`${id} has no rowTemplate`)
  // A field may be listed several times, once for each place it goes to.
  const dests = new Map<string, string[]>()
  for (const { source: name, dest = '' } of source.fields ?? []) {
    if (name !== '') dests.set(name, [...(dests.get(name) ?? []), dest])
  }
  const primary = [source.primkey ?? []].flat()
  const idFields = primary.map(key => {
    const name = [...dests].find(([, to]) => to.includes(key))?.[0]
    if (name === undefined) throw new Error(`${id}: no field goes to ${key}, a part of the id`)
    return name
  })

  refuse(id, 'unknown fields', Object.keys(changed).filter(name => !dests.has(name)))
  refuse(id, 'fields the source has', Object.keys(added).filter(name => dests.has(name)))
  const fields = [...dests.keys(), ...Object.keys(added)].map((name): Field => {
    // An id of one field is that field; a part of a longer one may be a region or a name.
    const kind =
      idFields.length === 1 && idFields[0] === name
        ? 'id'
        : dests.get(name)?.map(dest => kindOfDest[dest]).find(found => found !== undefined)
    const own = changed[name] ?? added[name]
    return { name, label: { [source.lang]: name }, kind: kind ?? 'text', ...own }
  })
  const names = fields.map(field => field.name)
  refuse(id, 'unknown fields in the order', (order ?? []).filter(name => !names.includes(name)))
  const { columns = [] } = rest
  refuse(id, 'unknown columns', columns.filter(name => !names.includes(name)))
  refuse(id, 'columns given twice', columns.filter((name, i) => columns.indexOf(name) !== i))
  const { complexField, addressField, areaField, nameField, summaryTag, changeTag } = more
  if (summaryTag !== undefined && !/^#[^\s#]+$/.test(summaryTag)) {
    throw new Error(`${id}: summaryTag is no hashtag: ${summaryTag}`)
  }
  if (changeTag !== undefined && !/^[^|]+$/.test(changeTag)) {
    throw new Error(`${id}: changeTag is no name of a tag: ${changeTag}`)
  }
  if (complexField !== undefined && !names.includes(complexField)) {
    refuse(id, 'unknown complex field', [complexField])
  }
  if (addressField !== undefined && !names.includes(addressField)) {
    refuse(id, 'unknown address field', [addressField])
  }
  if (areaField !== undefined && !names.includes(areaField)) {
    refuse(id, 'unknown area field', [areaField])
  }
  if (nameField !== undefined && !names.includes(nameField)) {
    refuse(id, 'unknown name field', [nameField])
  }
  for (const { name, kind, choices = [] } of fields) {
    if (!kinds.includes(kind)) throw new Error(`${id}: ${name} is of an unknown kind, ${kind}`)
    const values = choices.map(choice => choice.value)
    const twice = values.filter((value, i) => values.indexOf(value) !== i)
    refuse(id, `choices given twice for ${name}`, twice)
  }

  const host = source.project === 'commons' ? 'commons.wikimedia' : `${source.lang}.${source.project}`
  return {
    id,
    wiki: `${host}.org`,
    lang: source.lang,
    namespaces: source.namespaces ?? [0],
    templates: {
      row: [source.rowTemplate, ...rows],
      header: source.headerTemplate === undefined ? [] : [source.headerTemplate],
      prefixes: prefixes ?? ['Template']
    },
    fields,
    order: order ?? names,
    idFields,
    commonsTrackerCategory: source.commonsTrackerCategory,
    ...rest
  }
}

function refuse(id: string, what: string, named: string[]): void {
  if (named.length) throw new Error(`${id}: ${what}: ${named.join(', ')}`)
}

// A JSON file's kinds and bounds are typed as any text and any numbers, hence through unknown;
// listConfig checks the kinds.
export const countries = [
  listConfig(sourceWlm, moreWlm as unknown as MoreConfig),
  listConfig(sourceWle, moreWle as unknown as MoreConfig),
  listConfig(sourceNl, moreNl as unknown as MoreConfig)
]

/** The configuration of a page of the wiki that uses these templates. */
export function configFor(wiki: string, templatesOnPage: string[]): ListConfig | undefined {
  return countries.find(config => {
    const templateOf = templateNames(config.templates)
    return config.wiki === wiki && templatesOnPage.some(name => templateOf(name) === 'row')
  })
}

/** The kinds of the fields whose values many monuments of a list share. */
const commonKinds: Kind[] = ['place', 'choice', 'flag', 'reference', 'hidden']

/** What reapply tells the rows of a list by. */
export function rowRules({
  idFields,
  idPattern,
  fields
}: Pick<ListConfig, 'idFields' | 'idPattern' | 'fields'>): RowRules {
  const common = fields.filter(field => commonKinds.includes(field.kind))
  return { idFields, idPattern, commonFields: common.map(field => field.name) }
}

/** How applyChanges writes the rows of a list. */
export function layoutOf({ templates, order }: ListConfig): Layout {
  return { rowTemplate: templates.row[0]!, order }
}
