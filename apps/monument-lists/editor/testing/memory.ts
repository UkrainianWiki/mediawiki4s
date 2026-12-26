// A wiki in memory for the tests of the screens and the page of `npm run dev`: pages with their
// revisions, answering the requests that reading and saving a page make, and no other.
import { WikiError, type Params, type WikiApi } from '../wiki/api.ts'

export interface MemoryWiki extends WikiApi {
  /** A new revision of a page, as somebody else would save it. */
  change(title: string, make: (text: string) => string): void
}

interface Saved {
  id: number
  text: string
}

export function memoryWiki(pages: Record<string, string>): MemoryWiki {
  let last = 0
  const revisions = new Map(
    Object.entries(pages).map(([title, text]): [string, Saved[]] => [title, [{ id: ++last, text }]])
  )

  function pageOf(title: string): Saved[] {
    const found = revisions.get(title)
    if (!found) throw new WikiError('missingtitle', `no page ${title}`)
    return found
  }

  function change(title: string, make: (text: string) => string): void {
    const list = pageOf(title)
    list.push({ id: ++last, text: make(list.at(-1)!.text) })
  }

  const answered = (title: string, list: Saved[], content: boolean): unknown => ({
    query: {
      pages: [
        {
          title,
          revisions: list.map(({ id, text }) => ({
            revid: id,
            ...(content && { slots: { main: { content: text } } })
          }))
        }
      ]
    }
  })

  function query(params: Params): unknown {
    const content = String(params.rvprop).includes('content')
    if (params.revids !== undefined) {
      const ids = String(params.revids).split('|').map(Number)
      for (const [title, list] of revisions) {
        const found = list.filter(revision => ids.includes(revision.id))
        if (found.length) return answered(title, found, content)
      }
      return { query: { badrevids: {} } }
    }
    const title = String(params.titles)
    const list = pageOf(title)
    if (params.rvdir !== 'newer') return answered(title, list.slice(-1), content)
    const between = list.filter(
      ({ id }) => id >= Number(params.rvstartid) && id <= Number(params.rvendid)
    )
    return answered(title, between, content)
  }

  return {
    async get(params) {
      if (params.action !== 'query' || params.prop !== 'revisions') {
        throw new WikiError('unknownaction', 'the wiki in memory reads revisions only')
      }
      return query(params)
    },
    async edit(params) {
      const title = String(params.title)
      const before = pageOf(title).at(-1)!.id
      change(title, () => String(params.text))
      return { edit: { result: 'Success', oldrevid: before, newrevid: last } }
    },
    change
  }
}
