// A wiki in memory for the tests of the screens and the page of `npm run dev`: pages with their
// revisions, answering the requests that reading and saving a page make, and no other.
import { WikiError, type Params, type WikiApi } from '../wiki/api.ts'
import { differenceTable } from './difference.ts'

export interface MemoryWiki extends WikiApi {
  /** A new revision of a page, as somebody else would save it; no user for one that is hidden. */
  change(
    title: string,
    make: (text: string) => string,
    by?: { user?: string; comment?: string }
  ): void
  /** How many revisions one answer lists at most. */
  listed: number
  /** The reads made, for a test to see what was asked. */
  asked: Params[]
}

/** What the wiki has beside its pages. */
export interface Holdings {
  /** By name without the namespace: the address of a small picture, and what the file's page says. */
  files?: Record<string, { thumb: string; text?: string }>
  /** The titles of articles. */
  articles?: string[]
  /** Items of Wikidata by id, with their claims as the wiki gives them; `redirect` is its target. */
  entities?: Record<string, { claims: object; redirect?: string }>
}

interface Saved {
  id: number
  text: string
  user?: string
  comment?: string
}

export function memoryWiki(
  pages: Record<string, string>,
  { files = {}, articles = [], entities = {} }: Holdings = {}
): MemoryWiki {
  let last = 0
  const revisions = new Map(
    Object.entries(pages).map(([title, text]): [string, Saved[]] => [title, [{ id: ++last, text }]])
  )

  function pageOf(title: string): Saved[] {
    const found = revisions.get(title)
    if (!found) throw new WikiError('missingtitle', `no page ${title}`)
    return found
  }

  function change(
    title: string,
    make: (text: string) => string,
    by: { user?: string; comment?: string } = { user: 'ExampleOther', comment: '' }
  ): void {
    const list = pageOf(title)
    list.push({ id: ++last, text: make(list.at(-1)!.text), ...by })
  }

  const answered = (title: string, list: Saved[], params: Params, more = false): unknown => ({
    query: {
      pages: [
        {
          title,
          revisions: list.map(({ id, text, user, comment }) => ({
            revid: id,
            ...(String(params.rvprop).includes('user') &&
              (user === undefined ? { userhidden: true } : { user })),
            ...(String(params.rvprop).includes('comment') && { comment: comment ?? '' }),
            ...(String(params.rvprop).includes('content') && { slots: { main: { content: text } } })
          }))
        }
      ]
    },
    ...(more && { continue: { rvcontinue: 'more', continue: '||' } })
  })

  function query(params: Params): unknown {
    if (params.revids !== undefined) {
      const ids = String(params.revids).split('|').map(Number)
      for (const [title, list] of revisions) {
        const found = list.filter(revision => ids.includes(revision.id))
        if (found.length) return answered(title, found, params)
      }
      return { query: { badrevids: {} } }
    }
    const title = String(params.titles)
    const list = pageOf(title)
    if (params.rvdir !== 'newer') return answered(title, list.slice(-1), params)
    const between = list.filter(
      ({ id }) => id >= Number(params.rvstartid) && id <= Number(params.rvendid)
    )
    const most = Math.min(wiki.listed, Number(params.rvlimit) || wiki.listed)
    return answered(title, between.slice(0, most), params, between.length > most)
  }

  const imageinfo = (name: string) => [{ thumburl: files[name]!.thumb }]

  function fileInfo(params: Params): unknown {
    const pages = String(params.titles)
      .split('|')
      .map(title => {
        const name = title.replace(/^File:/, '')
        // As a wiki says of a file of a shared repository: not here, but known.
        return name in files
          ? { title, missing: true, known: true, imageinfo: imageinfo(name) }
          : { title, missing: true }
      })
    return { query: { pages } }
  }

  function search(params: Params): unknown {
    const sought = String(params.gsrsearch).replace(/^insource:"|"$/g, '')
    const pages = Object.entries(files)
      .filter(([, file]) => file.text?.includes(sought))
      .map(([name], at) => ({ index: at + 1, title: `File:${name}`, imageinfo: imageinfo(name) }))
    return pages.length ? { query: { pages } } : {}
  }

  function prefixed(params: Params): unknown {
    const start = String(params.pssearch).toLocaleLowerCase()
    const found = articles.filter(title => title.toLocaleLowerCase().startsWith(start))
    return { query: { prefixsearch: found.map(title => ({ title })) } }
  }

  function items(params: Params): unknown {
    const made = String(params.ids)
      .split('|')
      .map(id => {
        const found = entities[id]
        if (!found) return [id, { id, missing: '' }]
        const { claims, redirect } = found
        const redirects = redirect && { redirects: { from: id, to: redirect } }
        return [redirect ?? id, { id: redirect ?? id, claims, ...redirects }]
      })
    return { entities: Object.fromEntries(made) }
  }

  const asked: Params[] = []

  const wiki: MemoryWiki = {
    asked,
    listed: 500,
    async get(params) {
      asked.push(params)
      if (params.action === 'wbgetentities') return items(params)
      if (params.action === 'query') {
        if (params.meta === 'userinfo') return { query: { userinfo: { id: 1, name: 'ExampleUser' } } }
        if (params.prop === 'revisions') return query(params)
        if (params.generator === 'search') return search(params)
        if (params.prop === 'imageinfo') return fileInfo(params)
        if (params.list === 'prefixsearch') return prefixed(params)
      }
      throw new WikiError('unknownaction', 'the wiki in memory cannot answer this')
    },
    async post(params) {
      asked.push(params)
      if (params.action !== 'compare') {
        throw new WikiError('unknownaction', 'the wiki in memory cannot answer this')
      }
      for (const list of revisions.values()) {
        const from = list.find(revision => revision.id === Number(params.fromrev))
        if (from) return { compare: { body: differenceTable(from.text, String(params['totext-main'])) } }
      }
      throw new WikiError('nosuchrevid', 'no such revision')
    },
    async edit(params) {
      const title = String(params.title)
      const before = pageOf(title).at(-1)!.id
      change(title, () => String(params.text), {
        user: 'ExampleUser',
        comment: String(params.summary ?? '')
      })
      return { edit: { result: 'Success', oldrevid: before, newrevid: last } }
    },
    change
  }
  return wiki
}
