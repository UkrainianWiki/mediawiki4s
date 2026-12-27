// A made-up `mw` for the tests: what a page of the wiki tells, and a record of what is asked of it.
import type { Editor, Mw } from './mw.ts'
import type { Params } from '../editor/wiki/api.ts'

export const lists = [
  { wiki: 'uk.wikipedia.org', namespaces: [0, 4], rows: ['Example row', 'Old row'] },
  { wiki: 'uk.wikipedia.org', namespaces: [104], rows: ['Nature row'] },
  { wiki: 'nl.wikipedia.org', namespaces: [0], rows: ['Tabelrij'] }
]

/** A page on which the button is to be. */
export const listPage: Record<string, unknown> = {
  skin: 'vector-2022',
  wgServerName: 'uk.wikipedia.org',
  wgUserName: 'ExampleUser',
  wgUserLanguage: 'en',
  wgAction: 'view',
  wgIsArticle: true,
  wgIsRedirect: false,
  wgNamespaceNumber: 4,
  wgPageContentModel: 'wikitext',
  wgPageName: 'Example:List_of_things',
  wgArticleId: 7,
  wgRevisionId: 101,
  wgCurRevisionId: 101,
  wgIsProbablyEditable: true
}

export interface MadeUp {
  mw: Mw
  /** The modules asked for, each call's by a comma. */
  modules: string[]
  requests: Params[]
  told: string[]
  /** Those of them that were closed by the script. */
  closed: string[]
  /** What the constructors of the APIs were given. */
  apis: unknown[][]
}

export function madeUpMw(
  page: Record<string, unknown> = {},
  {
    answer = (): Promise<unknown> =>
      Promise.resolve({
        query: { pages: [{ templates: [{ ns: 10, title: 'Template:Example row' }] }] }
      }),
    using = (_: string[]): Promise<unknown> => Promise.resolve(),
    editor = undefined as Editor | undefined,
    registered = [] as string[]
  } = {}
): MadeUp {
  const values: Record<string, unknown> = { ...listPage, ...page }
  const made: Omit<MadeUp, 'mw'> = { modules: [], requests: [], told: [], closed: [], apis: [] }
  class Api {
    constructor(...given: unknown[]) {
      made.apis.push(given)
    }
    get(params: Params) {
      made.requests.push(params)
      return answer()
    }
    post = this.get
    postWithToken = (_: 'csrf', params: Params) => this.get(params)
  }
  const mw: Mw = {
    config: { get: name => values[name] ?? null },
    loader: {
      using: modules => {
        made.modules.push(modules.join(','))
        return using(modules)
      },
      getState: name => (registered.includes(name) ? 'registered' : null)
    },
    util: {
      addPortletLink: (portlet, href, text, id, tooltip, _accesskey, next) => {
        const list = document.querySelector(`#${portlet} ul`)
        if (!list) return null
        const item = document.createElement('li')
        item.id = id
        const link = document.createElement('a')
        link.href = href
        link.title = tooltip
        const words = document.createElement('span')
        words.textContent = text
        link.append(words)
        item.append(link)
        list.insertBefore(item, next === undefined ? null : list.querySelector(next))
        return item
      },
      addCSS: css => {
        const style = document.createElement('style')
        style.textContent = css
        document.head.append(style)
      },
      getUrl: (page, params) => `/wiki/${page}${params ? `?${new URLSearchParams(params)}` : ''}`
    },
    msg: key => key,
    notify: text => {
      made.told.push(text)
      return Promise.resolve({ close: () => void made.closed.push(text) })
    },
    Api,
    ForeignApi: Api,
    monumentLists: editor
  }
  return { mw, ...made }
}
