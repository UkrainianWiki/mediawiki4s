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
  /** The page gets another title, with a redirect left under the old one or without. */
  move(title: string, to: string, redirect?: boolean): void
  remove(title: string): void
  /** Another page under a title, the one there before being gone. */
  remake(title: string, text: string): void
  /** Whether the reader may edit a page: `false` as when it was protected. */
  allow(title: string, edit: boolean): void
  /** How many revisions one answer lists at most. */
  listed: number
  /** The account of the session; none where nobody is logged in. */
  account: string | undefined
  /** The reads made, for a test to see what was asked. */
  asked: Params[]
}

/** What the wiki has beside its pages. */
export interface Holdings {
  /** By name without the namespace: the address of a small picture, and what the file's page says. */
  files?: Record<string, { thumb: string; text?: string }>
  /** What the pages of files and categories have beside their text, by title. */
  about?: Record<string, { categories?: string[]; point?: [number, number]; thumb?: string }>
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

interface Held {
  page: number
  list: Saved[]
  locked?: boolean
}

export function memoryWiki(
  pages: Record<string, string>,
  { files = {}, about = {}, articles = [], entities = {} }: Holdings = {}
): MemoryWiki {
  let last = 0
  let numbered = 100
  const made = (text: string, user?: string): Held => ({
    page: ++numbered,
    list: [{ id: ++last, text, user }]
  })
  const held = new Map(Object.entries(pages).map(([title, text]) => [title, made(text)]))

  function pageOf(title: string): Held {
    const found = held.get(title)
    if (!found) throw new WikiError('missingtitle', `no page ${title}`)
    return found
  }
  const titleOf = (page: unknown): string | undefined =>
    [...held].find(([, one]) => one.page === Number(page))?.[0]

  function change(
    title: string,
    make: (text: string) => string,
    by: { user?: string; comment?: string } = { user: 'ExampleOther', comment: '' }
  ): void {
    const { list } = pageOf(title)
    list.push({ id: ++last, text: make(list.at(-1)!.text), ...by })
  }
  /** A revision of the same text, as a wiki makes of a move and of a protection. */
  const noted = (title: string): void => change(title, text => text)

  const reader = () => ({
    userinfo:
      wiki.account === undefined
        ? { id: 0, name: '192.0.2.1', anon: true }
        : { id: 1, name: wiki.account }
  })
  const namespaceOf = (title: string): number =>
    ({ User: 2, File: 6, Category: 14 })[title.split(':')[0]!] ?? 0

  const answered = (title: string, list: Saved[], params: Params, more = false): unknown => {
    const { page, locked, list: all } = pageOf(title)
    const redirect = all.at(-1)!.text.startsWith('#REDIRECT')
    const asks = (name: string): boolean => String(params.rvprop).includes(name)
    return {
      query: {
        pages: [
          {
            pageid: page,
            ns: namespaceOf(title),
            title,
            ...(String(params.prop).includes('info') && {
              lastrevid: all.at(-1)!.id,
              ...(redirect && { redirect }),
              protection: locked ? [{ type: 'edit', level: 'sysop', expiry: 'infinity' }] : [],
              actions: { edit: !locked }
            }),
            ...(String(params.prop).includes('revisions') && {
              revisions: list.map(({ id, text, user, comment }) => ({
                revid: id,
                ...(asks('user') && (user === undefined ? { userhidden: true } : { user })),
                ...(asks('comment') && { comment: comment ?? '' }),
                ...(asks('content') && { slots: { main: { content: text } } })
              }))
            })
          }
        ],
        ...(params.meta === 'userinfo' && reader())
      },
      ...(more && { continue: { rvcontinue: 'more', continue: '||' } })
    }
  }

  function query(params: Params): unknown {
    if (params.revids !== undefined) {
      const ids = String(params.revids).split('|').map(Number)
      for (const [title, { list }] of held) {
        const found = list.filter(revision => ids.includes(revision.id))
        if (found.length) return answered(title, found, params)
      }
      return { query: { badrevids: {} } }
    }
    const title = params.pageids === undefined ? String(params.titles) : titleOf(params.pageids)
    if (title === undefined) return { query: { pages: [{ pageid: params.pageids, missing: true }] } }
    const { list } = pageOf(title)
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
        if (held.has(title)) return { title, imagerepository: 'local' }
        // As a wiki says of a file of a shared repository: not here, but known.
        return name in files
          ? { title, missing: true, known: true, imagerepository: 'shared', imageinfo: imageinfo(name) }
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

  /** The pages of files and categories whose text has what is sought, with all that is asked. */
  function carriers(params: Params): unknown {
    const sought = String(params.gsrsearch).replace(/^insource:"|"$/g, '')
    const pages = [...held].flatMap(([title, { page, list }]) => {
      const { id, text } = list.at(-1)!
      if (![6, 14].includes(namespaceOf(title)) || !text.includes(sought)) return []
      const { categories = [], point, thumb } = about[title] ?? {}
      return [
        {
          pageid: page,
          ns: namespaceOf(title),
          title,
          revisions: [{ revid: id, slots: { main: { content: text } } }],
          categories: categories.map(name => ({ title: `Category:${name}` })),
          ...(point && { coordinates: [{ lat: point[0], lon: point[1] }] }),
          ...(thumb && { imageinfo: [{ thumburl: thumb }] })
        }
      ]
    })
    return pages.length ? { query: { pages } } : {}
  }

  /** How many pages have an id, and their titles; of lists where a template is asked for too. */
  function hits(params: Params): unknown {
    const sought = /insource:"([^"]*)"/.exec(String(params.srsearch))?.[1]
    const spaces = String(params.srnamespace).split('|').map(Number)
    const found = [...held].filter(
      ([title, { list }]) =>
        sought !== undefined &&
        spaces.includes(namespaceOf(title)) &&
        list.at(-1)!.text.includes(sought)
    )
    return {
      query: {
        searchinfo: { totalhits: found.length },
        search: found.map(([title]) => ({ title }))
      }
    }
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
    account: 'ExampleUser',
    async get(params) {
      asked.push(params)
      if (params.action === 'wbgetentities') return items(params)
      if (params.action === 'query') {
        if (params.generator === 'search' && String(params.prop).includes('revisions')) {
          return carriers(params)
        }
        if (params.list === 'search') return hits(params)
        if (/revisions|^info$/.test(String(params.prop))) return query(params)
        if (params.meta === 'userinfo') return { query: reader() }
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
      for (const { list } of held.values()) {
        const from = list.find(revision => revision.id === Number(params.fromrev))
        if (from) return { compare: { body: differenceTable(from.text, String(params['totext-main'])) } }
      }
      throw new WikiError('nosuchrevid', 'no such revision')
    },
    async edit(params) {
      if (params.assert === 'user' && wiki.account === undefined) {
        throw new WikiError('assertuserfailed', 'You are no longer logged in.')
      }
      if (params.assertuser !== undefined && params.assertuser !== wiki.account) {
        throw new WikiError('assertnameduserfailed', 'You are logged in under another name.')
      }
      const title = titleOf(params.pageid)
      if (title === undefined) throw new WikiError('nosuchpageid', 'no page with this number')
      const { list, locked } = pageOf(title)
      if (locked) throw new WikiError('protectedpage', 'This page has been protected.')
      const before = list.at(-1)!.id
      change(title, () => String(params.text), {
        user: wiki.account,
        comment: String(params.summary ?? '')
      })
      return { edit: { result: 'Success', oldrevid: before, newrevid: last } }
    },
    change,
    move(title, to, redirect = true) {
      const moved = pageOf(title)
      held.delete(title)
      held.set(to, moved)
      noted(to)
      if (redirect) held.set(title, made(`#REDIRECT [[${to}]]`))
    },
    remove: title => void held.delete(title),
    remake: (title, text) => void held.set(title, made(text, 'ExampleOther')),
    allow(title, edit) {
      pageOf(title).locked = !edit
      noted(title)
    }
  }
  return wiki
}
