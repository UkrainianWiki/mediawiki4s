// What the tests of the state ask of a wiki, request by request, and a made-up list to ask about.
import { listConfig } from '../../config/lists.ts'
import { edit, get, type Expected } from '../testing/wiki.ts'

export const config = listConfig(
  {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [
      { source: 'ID', dest: 'id' },
      { source: 'name' },
      { source: 'town' },
      { source: 'item', dest: 'wd_item' },
      { source: 'picture', dest: 'image' },
      { source: 'gallery', dest: 'commonscat' }
    ]
  },
  { fields: { town: { kind: 'place' } } }
)

export const title = 'List of things'
export const key = 'monument-lists:en.wikipedia.org:List of things'

export const row = (id: string, name: string, more = ''): string =>
  `{{Row\n| ID = ${id}\n| name = ${name}\n| town = Sometown\n${more}}}\n`
export const listOf = (...rows: string[]): string => `== A ==\n{{Head}}\n${rows.join('')}`
export const text = listOf(row('1', 'Mill'), row('2', 'Church'), row('3', 'School'))

export const content = { action: 'query', prop: 'revisions', rvprop: 'ids|content', rvslots: 'main' }
export const now = {
  ...content,
  prop: 'revisions|info',
  inprop: 'protection',
  intestactions: 'edit'
}
export const pageid = 101
export const answered = (revisions: unknown[], more = {}) => ({
  query: { pages: [{ pageid, title, revisions, ...more }] }
})
export const revision = (revid: number, wikitext: string) => ({
  revid,
  slots: { main: { content: wikitext } }
})
/** The first reading of the page, which only its title is known of. */
export const first = (revid: number, wikitext: string, more = {}): Expected =>
  get({ ...now, titles: title }, answered([revision(revid, wikitext)], more))
export const newest = (revid: number, wikitext: string, more = {}): Expected =>
  get({ ...now, pageids: pageid }, answered([revision(revid, wikitext)], more))
export const byId = (revid: number, wikitext: string): Expected =>
  get({ ...content, revids: revid }, answered([revision(revid, wikitext)]))
/** What is asked before a save. */
export const latest = (lastrevid: number, more = {}): Expected =>
  get(
    { action: 'query', prop: 'info', pageids: pageid },
    { query: { pages: [{ pageid, title, lastrevid, ...more }] } }
  )
export const listing = (after: number, until: number, ids: number[], more = false): Expected =>
  listingOf(after, until, ids.map(revid => ({ revid, user: 'ExampleOther' })), more)
export const listingOf = (
  after: number,
  until: number,
  revisions: { revid: number; user?: string }[],
  more = false
): Expected => {
  const { query } = answered(revisions)
  return get(
    {
      action: 'query',
      prop: 'revisions',
      titles: title,
      rvprop: 'ids|user|sha1',
      rvdir: 'newer',
      rvstartid: after,
      rvendid: until,
      rvlimit: 53,
      meta: 'userinfo'
    },
    {
      query: { ...query, userinfo: { id: 7, name: 'ExampleUser' } },
      ...(more && { continue: { rvcontinue: 'x' } })
    }
  )
}
export const between = (versions: [number, string][]): Expected =>
  get(
    { ...content, revids: versions.map(([id]) => id).join('|') },
    answered(versions.map(([id, wikitext]) => revision(id, wikitext)))
  )
export const editParams = (base: number, sent: string) => ({
  action: 'edit',
  pageid,
  text: sent,
  summary: 's',
  baserevid: base,
  nocreate: true,
  assert: 'user'
})
export const saved = (base: number, sent: string, oldrevid = base): Expected =>
  edit(editParams(base, sent), { edit: { result: 'Success', oldrevid, newrevid: base + 10 } })
