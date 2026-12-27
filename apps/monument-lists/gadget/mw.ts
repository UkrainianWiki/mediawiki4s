// The part of MediaWiki's `mw` that the script uses, and what its two files share.
import type { MwApi } from '../editor/wiki/api.ts'

/** What the editor is opened with. */
export interface Asked {
  /** The row templates of the page, by which its list's configuration is found. */
  templates: string[]
  /** The id of the row to go to; from the address, so any text. */
  id?: string
}

export interface Editor {
  /** Settles when the editor is closed. */
  open(asked: Asked): Promise<void>
  /** Takes the open editor to the row with an id. */
  goTo(id: string): void
}

/**
 * Whether the page is shown within another one. A site could lay it unseen over its own buttons, and
 * lead the reader's clicks to an edit; the wiki lets its articles be framed, but not its editing.
 */
export const framed = (): boolean => window.top !== window.self

export interface NotifyOptions {
  type?: 'error' | 'warn'
  tag?: string
}

export interface Mw {
  config: { get(name: string): unknown }
  loader: {
    using(modules: string[]): PromiseLike<unknown>
    /** `null` for a module that the wiki does not have. */
    getState(module: string): string | null
  }
  util: {
    addPortletLink(
      portlet: string,
      href: string,
      text: string,
      id: string,
      tooltip: string,
      accesskey?: string,
      next?: string
    ): HTMLElement | null
    addCSS(css: string): void
    getUrl(page: string, params?: Record<string, string>): string
  }
  msg(key: string, ...values: unknown[]): string
  notify(text: string, options?: NotifyOptions): PromiseLike<{ close(): void }>
  Api: new (options: object) => MwApi
  ForeignApi: new (url: string, options: object) => MwApi
  /** Put here by the editor's own file. */
  monumentLists?: Editor
}

/** Told to the wikis with every request; `userAgent` is what mw.Api calls it since 1.44. */
export const agent = {
  userAgent: 'mediawiki4s-monument-lists (https://github.com/UkrainianWiki/mediawiki4s)'
}

/** Where `closed` leaves what the person is to be told after the page is read anew. */
export const toldKey = 'monument-lists-told'

/** Replaces the notice before it, so that they do not pile up. */
export const tag = 'monument-lists'
