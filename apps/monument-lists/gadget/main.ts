// The editor on a page of the wiki: it is laid over the page, whose own content is out of sight
// until the editor is closed. The loader opens it; this file knows nothing of how it was loaded.
import * as codex from '@wikimedia/codex'
import * as vue from 'vue'

import { configFor } from '../config/lists.ts'
import { messagesIn } from '../editor/i18n/messages.ts'
import ListEditor from '../editor/ui/ListEditor.vue'
import { apisOf } from './api.ts'
import { framed, tag, toldKey, type Asked, type Mw } from './mw.ts'
import { namesOf, type Component } from './names.ts'
import { placesOf } from './places.ts'

/** What the editor uses of the wiki's modules, found as it is built. */
export interface Needs {
  vue: string[]
  /** The properties of each component, and its events as `names.ts` marks them. */
  codex: Record<string, string[]>
}

/**
 * What the wiki's modules lack of it, by name. A component that is missing would draw nothing, a
 * property that is missing would be passed over, and an event would never come, all without a word.
 */
export function lacking(ofVue: object, ofCodex: object, needs: Needs): string[] {
  const components = ofCodex as Record<string, Component | undefined>
  return [
    ...needs.vue.filter(name => !(name in ofVue)),
    ...Object.entries(needs.codex).flatMap(([name, asked]) => {
      const component = components[name]
      if (!component) return [name]
      const known = namesOf(component)
      return asked.filter(one => !known.has(one)).map(one => `${name}.${one}`)
    })
  ]
}

/** Keeps what is to be told until the page is there again; it may be lost, as storage may fail. */
function keepTold(told: string): void {
  try {
    sessionStorage.setItem(toldKey, told)
  } catch {
    // The changes themselves are not touched by it.
  }
}

let goToId: ((id: string) => void) | undefined

/** Takes the open editor to the row with an id; without an open one it does nothing. */
export const goTo = (id: string): void => goToId?.(id)

/** Opens the editor of the page's list; settled when it is closed. */
export async function open(
  mw: Mw,
  asked: Asked,
  needs: Needs,
  reload = (): void => location.reload()
): Promise<void> {
  // A gadget may load this file without the loader, which asks the same.
  if (framed()) throw new Error('the page is shown in a frame')
  const language = String(mw.config.get('wgUserLanguage') ?? 'en')
  const missing = lacking(vue, codex, needs)
  if (missing.length) {
    const text = messagesIn(() => language)('script-lacks', missing.join(', '))
    mw.notify(text, { type: 'error', tag })
    return
  }
  const config = configFor(placesOf(mw).wiki, asked.templates)
  if (!config) throw new Error('no list is known by the templates of the page')

  const root = document.createElement('div')
  root.className = 'ml-page'
  root.setAttribute('role', 'main')
  root.tabIndex = -1
  const place = document.createElement('div')
  // Codex puts its dialogs here and not at the end of the page, where our styles would not reach.
  const layer = document.createElement('div')
  root.append(place, layer)

  const before = { focused: document.activeElement, top: window.scrollY }
  let saved = false
  let app: vue.App | undefined
  const { classList } = document.documentElement
  const restore = (): void => {
    goToId = undefined
    app?.unmount()
    root.remove()
    classList.remove('ml-open')
    window.scrollTo(0, before.top)
    if (before.focused instanceof HTMLElement) before.focused.focus({ preventScroll: true })
  }

  try {
    await new Promise<void>((resolve, reject) => {
      const close = (told?: string): void => {
        restore()
        // The address that opened the editor would open it again.
        if (location.hash.startsWith('#monument-lists')) {
          history.replaceState(history.state, '', location.pathname + location.search)
        }
        if (saved) {
          if (told) keepTold(told)
          reload()
        } else if (told) mw.notify(told, { tag })
        resolve()
      }
      app = vue.createApp(ListEditor, {
        apis: apisOf(mw),
        config,
        title: String(mw.config.get('wgPageName')).replace(/_/g, ' '),
        page: mw.config.get('wgArticleId') as number,
        address: (page: string, params?: Record<string, string>) => mw.util.getUrl(page, params),
        language,
        openAt: asked.id,
        onSaved: () => (saved = true),
        onClose: close
      })
      app.provide('CdxTeleportTarget', layer)
      // The few words of Codex's own, which come with the wiki's module in the reader's language.
      app.provide('CdxI18nFunction', mw.msg)
      document.body.append(root)
      classList.add('ml-open')
      window.scrollTo(0, 0)
      root.focus({ preventScroll: true })
      try {
        const { goToId: go } = app.mount(place) as InstanceType<typeof ListEditor>
        goToId = id => void go(id)
      } catch (error) {
        reject(error)
      }
    })
  } catch (error) {
    restore()
    throw error
  }
}
