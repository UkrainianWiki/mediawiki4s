// What runs on every page view of whoever has the script: the button "Edit the list" on the pages
// that hold one. It leaves at once where there can be none, asks the wiki one thing where there may
// be, and loads the editor only when that is wanted. Nothing here may break the wiki's page.
import { cdxIconTable } from '@wikimedia/codex-icons'

import { agent, framed, tag, toldKey, type Asked, type Editor, type Mw } from './mw.ts'
import { placesOf } from './places.ts'

/** What the loader knows of a country's lists. */
export interface Lists {
  wiki: string
  namespaces: number[]
  /** The names of the templates of a row. */
  rows: string[]
}

export interface Texts {
  edit: string
  loading: string
  failed: string
  /** In a browser that the editor would not run in. */
  old: string
  /** While the page is open in an editor of the wiki. */
  editing: string
}

const templateNamespace = 10
const buttonId = 'ca-monument-lists'

/** Where the skins have the page's actions; MonoBook and the oldest ones have all in the second. */
const portlets = ['p-views', 'p-cactions']

/** The editor as a gadget of its own, which ResourceLoader loads with what it needs. */
const gadget = 'ext.gadget.monument-lists-editor'
const needs = ['vue', '@wikimedia/codex', 'mediawiki.api', 'mediawiki.ForeignApi']

/** The lists that the page may hold: none, unless it is one that can be read and edited now. */
function listsHere(mw: Mw, lists: Lists[]): Lists[] {
  const the = (name: string): unknown => mw.config.get(name)
  const fits =
    !framed() &&
    the('wgUserName') &&
    !the('wgUserIsTemp') &&
    the('wgAction') === 'view' &&
    the('wgIsArticle') &&
    !the('wgDiffNewId') &&
    !the('wgIsRedirect') &&
    the('wgPageContentModel') === 'wikitext' &&
    the('wgArticleId') &&
    the('wgRevisionId') === the('wgCurRevisionId') &&
    the('wgIsProbablyEditable')
  if (!fits) return []
  const { wiki } = placesOf(mw)
  const namespace = the('wgNamespaceNumber') as number
  return lists.filter(one => one.wiki === wiki && one.namespaces.includes(namespace))
}

/** The row templates that the page uses, of those that are asked about. */
async function templatesOf(mw: Mw, rows: string[]): Promise<string[]> {
  const answer = (await new mw.Api(agent).get({
    action: 'query',
    prop: 'templates',
    pageids: mw.config.get('wgArticleId') as number,
    tlnamespace: templateNamespace,
    tltitles: rows.map(name => `Template:${name}`).join('|'),
    tllimit: 'max',
    formatversion: 2
  })) as { query?: { pages?: { templates?: { title: string }[] }[] } }
  const [page] = (answer.query && answer.query.pages) || []
  return ((page && page.templates) || []).map(template => template.title)
}

/** What an address asks for: the editor, maybe at a row. Its text is only ever compared or shown. */
function askedBy(hash: string): Pick<Asked, 'id'> | undefined {
  const found = /^#monument-lists(?:=(.*))?$/.exec(hash)
  if (!found) return undefined
  const [, id] = found
  if (!id) return {}
  try {
    return { id: decodeURIComponent(id) }
  } catch {
    return { id }
  }
}

/** The addresses of the editor's files, which lie beside the loader's. */
export function siblings(own: string | undefined): { script: string; style: string } | undefined {
  if (!own) return undefined
  const beside = (name: string, type: string): string | undefined => {
    const url = new URL(own, location.href)
    const title = url.searchParams.get('title')
    const path = title === null ? url.pathname : title
    if (!path.endsWith('/loader.js')) return undefined
    const sibling = path.replace(/loader\.js$/, name)
    if (title === null) url.pathname = sibling
    else url.searchParams.set('title', sibling)
    if (url.searchParams.has('ctype')) url.searchParams.set('ctype', type)
    // It would name a revision of the loader's page, whatever the title.
    if (url.searchParams.has('oldid')) url.searchParams.delete('oldid')
    return url.href
  }
  const script = beside('monument-lists.js', 'text/javascript')
  const style = beside('monument-lists.css', 'text/css')
  return script && style ? { script, style } : undefined
}

/** Puts a file into the page; settled when it is there. */
function arrived(element: HTMLElement): Promise<void> {
  return new Promise((resolve, reject) => {
    element.addEventListener('load', () => resolve())
    element.addEventListener('error', () => reject(new Error('a file did not load')))
    document.head.append(element)
  })
}

async function editorOf(mw: Mw, own: string | undefined): Promise<Editor> {
  if (mw.monumentLists) return mw.monumentLists
  if (mw.loader.getState(gadget) !== null) {
    await mw.loader.using([gadget])
  } else {
    // Given beforehand where the loader is not a file of its own, or its files lie elsewhere.
    const given = mw.config.get('monumentListsFrom') as string | null | undefined
    const beside = siblings(given || own)
    if (!beside) throw new Error('the address of the loader is not known')
    await mw.loader.using(needs)
    const style = document.createElement('link')
    style.rel = 'stylesheet'
    style.href = beside.style
    const script = document.createElement('script')
    script.src = beside.script
    try {
      await Promise.all([arrived(style), arrived(script)])
    } finally {
      // Without the editor both are asked for again at the next click.
      if (!mw.monumentLists) {
        style.remove()
        script.remove()
      }
    }
  }
  // A page of the wiki that is missing or does not parse comes as an empty script.
  if (!mw.monumentLists) throw new Error('the editor did not come')
  return mw.monumentLists
}

/**
 * Whether the editor runs here: these came with Chrome 110, Firefox 115 and Safari 16, and nothing
 * that it uses is newer (`bundle/floor.ts`). By what the browser has, as its name may say anything.
 */
const capable = (): boolean =>
  ['toSorted', 'toSpliced', 'toReversed', 'with'].every(name => name in Array.prototype)

/**
 * Whether VisualEditor or its wikitext mode is open over the page, which it marks from the click
 * that loads it on: laid over it, our editor would hide what is typed there.
 */
const editedHere = (): boolean => document.documentElement.classList.contains('ve-activated')

const minerva = (mw: Mw): boolean => mw.config.get('skin') === 'minerva'

interface Button {
  link: HTMLElement
  say(text: string): void
}

function buttonIn(mw: Mw, text: string): Button | undefined {
  let item: HTMLElement | null = null
  for (const portlet of portlets) {
    if (!item) {
      item = mw.util.addPortletLink(portlet, '#', text, buttonId, text, undefined, '#ca-history')
    }
  }
  const link = item && item.querySelector('a')
  if (link) {
    if (minerva(mw)) {
      // Minerva shows icons only there, and puts an empty one into the link.
      const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 20">${cdxIconTable}</svg>`
      const image = `url("data:image/svg+xml,${encodeURIComponent(svg)}")`
      mw.util.addCSS(
        `#${buttonId} .minerva-icon{-webkit-mask-image:${image};mask-image:${image}}`
      )
    }
    return {
      link,
      say: words => {
        const inner = link.querySelector('span:not(.minerva-icon)') || link
        inner.textContent = words
        link.title = words
      }
    }
  }
  const content = document.querySelector('#mw-content-text')
  if (!content) return undefined
  const button = document.createElement('button')
  button.type = 'button'
  button.className = 'cdx-button ml-open-list'
  button.textContent = text
  content.before(button)
  return { link: button, say: words => (button.textContent = words) }
}

/** The DOM is needed for the button, and a script may run before it is there. */
const ready = (): Promise<unknown> =>
  document.readyState === 'loading'
    ? new Promise(resolve => document.addEventListener('DOMContentLoaded', resolve))
    : Promise.resolve()

/** What the editor told as it was closed, when the page was read anew at once. */
function tellKept(mw: Mw): void {
  const told = sessionStorage.getItem(toldKey)
  if (!told) return
  sessionStorage.removeItem(toldKey)
  mw.notify(told, { tag })
}

/**
 * Starts the script on a page; what it gives ends it. `own` is the address of the loader's file,
 * where it has one.
 */
export function start(
  mw: Mw,
  lists: Lists[],
  texts: Record<string, Texts>,
  own: string | undefined
): () => void {
  let ended = false
  let atHash = (): void => {}

  async function offer(here: Lists[]): Promise<void> {
    await mw.loader.using(['mediawiki.api', 'mediawiki.util'])
    const templates = await templatesOf(mw, here.flatMap(one => one.rows))
    if (!templates.length) return
    await ready()
    if (ended) return
    const text = texts[String(mw.config.get('wgUserLanguage'))] || texts.en!
    const button = buttonIn(mw, text.edit)
    if (!button) return

    let busy = false
    /** What the editor is opened with: while it loads, the address may come to name another row. */
    let asked: Pick<Asked, 'id'> = {}
    const open = async (now: Pick<Asked, 'id'>): Promise<void> => {
      if (busy) return
      if (!capable()) {
        mw.notify(text.old, { type: 'error', tag })
        return
      }
      if (editedHere()) {
        mw.notify(text.editing, { type: 'warn', tag })
        return
      }
      asked = now
      busy = true
      button.say(text.loading)
      const notice = minerva(mw) && mw.notify(text.loading, { tag })
      try {
        const editor = await editorOf(mw, own)
        if (notice) void notice.then(one => one.close())
        await editor.open({ templates, ...asked })
      } catch (error) {
        console.error('monument-lists:', error)
        mw.notify(text.failed, { type: 'error', tag })
      }
      busy = false
      button.say(text.edit)
    }
    button.link.addEventListener('click', event => {
      event.preventDefault()
      void open({})
    })
    atHash = () => {
      const now = askedBy(location.hash)
      if (!now) return
      if (!busy) void open(now)
      else if (now.id) {
        asked = now
        if (mw.monumentLists) mw.monumentLists.goTo(now.id)
      }
    }
    window.addEventListener('hashchange', atHash)
    atHash()
    // Last, since a browser may refuse its storage.
    tellKept(mw)
  }

  try {
    const here = listsHere(mw, lists)
    // Without an answer there is no button, as on any other page.
    if (here.length) offer(here).catch(() => {})
  } catch {
    // The page is the wiki's; whatever is odd about it is not to be told on every view.
  }
  return () => {
    ended = true
    window.removeEventListener('hashchange', atHash)
  }
}
