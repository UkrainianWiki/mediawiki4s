// How the editor reaches a wiki. Only mwApi knows of MediaWiki's mw.Api; another surrounding
// brings its own maker of a WikiApi.

export type Params = Record<string, string | number | boolean>

export interface WikiApi {
  /** A read, answered in the form of formatversion 2. */
  get(params: Params): Promise<any>
  /** A read that sends more than an address can hold. */
  post(params: Params): Promise<any>
  /** A change: the csrf token is added. */
  edit(params: Params): Promise<any>
}

/** An error that the wiki answered with. */
export class WikiError extends Error {
  readonly code: string
  /** The wiki's message as it sent it: HTML that nothing has sanitised. */
  readonly html?: string
  /** Of a block: it is of some pages alone, and the account may edit others. */
  readonly partial?: true

  constructor(code: string, message: string, html?: string, partial?: true) {
    super(message)
    this.name = 'WikiError'
    this.code = code
    this.html = html
    this.partial = partial
  }
}

/** The elements whose edges part words. */
const parting =
  'address, article, aside, blockquote, br, caption, center, dd, div, dl, dt, figure, figcaption, ' +
  'h1, h2, h3, h4, h5, h6, header, footer, hr, li, ol, p, pre, section, table, td, th, tr, ul'

/** The text of a piece of HTML. A parsed document runs no script and loads nothing. */
export function plainText(html: string): string {
  const { body } = new DOMParser().parseFromString(html, 'text/html')
  for (const element of body.querySelectorAll('style, script')) element.remove()
  for (const element of body.querySelectorAll(parting)) {
    element.before(' ')
    element.after(' ')
  }
  return (body.textContent ?? '').replace(/\s+/g, ' ').trim()
}

/** What mw.Api answers a request with: a promise whose failure has two arguments. */
interface Answering {
  then(done: (answer: unknown) => void, fail: (code: unknown, data?: unknown) => void): unknown
}

/** The part of mw.Api and mw.ForeignApi that is used. */
export interface MwApi {
  get(params: Params): Answering
  post(params: Params): Answering
  /** Adds the token, and tries once more with a new one when it was bad. */
  postWithToken(type: 'csrf', params: Params): Answering
}

interface Reported {
  code?: string
  html?: string
  info?: string
  data?: { blockinfo?: { blockpartial?: boolean } }
}

function failure(code: unknown, data: unknown): Error {
  // mw.Api gives the status of an answer that was not of the API beside its 'http'.
  const status = (data as { xhr?: { status?: number } } | undefined)?.xhr?.status
  if (code === 'http' && status === 429) return new WikiError('ratelimited', '')
  const answer = data as { errors?: Reported[]; error?: Reported } | undefined
  const reported = answer?.errors?.[0] ?? answer?.error
  if (reported === undefined) return new Error(`no answer from the wiki: ${String(code)}`)
  const { html, info = '', data: more } = reported
  const partial = more?.blockinfo?.blockpartial ? true : undefined
  return new WikiError(String(code), html === undefined ? info : plainText(html), html, partial)
}

export function mwApi(api: MwApi): WikiApi {
  // A copy each time, since mw.Api changes what it is given.
  const fixed = (params: Params): Params => ({
    ...params,
    format: 'json',
    formatversion: 2,
    errorformat: 'html'
  })
  const settled = (request: Answering): Promise<unknown> =>
    new Promise((resolve, reject) => {
      request.then(resolve, (code, data) => reject(failure(code, data)))
    })
  return {
    get: params => settled(api.get(fixed(params))),
    post: params => settled(api.post(fixed(params))),
    edit: params => settled(api.postWithToken('csrf', fixed(params)))
  }
}
