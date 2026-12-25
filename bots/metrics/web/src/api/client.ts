import type {
  CheckView,
  DocumentView,
  NamesView,
  ProjectView,
  Role,
  RunView,
  Settings
} from './types'

const notFound = 404
const misdirected = 421

/**
 * A request that was not done. `gone`: the bot does not run at this address any more; it gave no
 * answer at all, or one that its API never gives, as another program that has taken the port does.
 * `refused`: it answered that it did not do it, and `why`, in its own words, when it said so.
 */
export class ApiFailure extends Error {
  readonly kind: 'refused' | 'gone'
  readonly status?: number
  readonly why?: string

  constructor(kind: 'refused' | 'gone', status?: number, why?: string) {
    super(why ?? (status === undefined ? 'no answer' : `status ${status}`))
    this.name = 'ApiFailure'
    this.kind = kind
    this.status = status
    this.why = why
  }
}

/** The project as it is now. */
export function getProject(): Promise<ProjectView> {
  return ask('GET', ['project'])
}

/** Saves the settings and gives the project with them. */
export function putSettings(settings: Settings): Promise<ProjectView> {
  return ask('PUT', ['project', 'settings'], settings)
}

export function getDocument(role: Role): Promise<DocumentView> {
  return ask('GET', ['documents', role])
}

/** The list of names `file`, by the name that the register or a problem gives it. */
export function getNames(file: string): Promise<NamesView> {
  return ask('GET', ['names', file])
}

/** The problems of the files for a count of `year`. */
export function check(year: number): Promise<CheckView> {
  return ask('POST', ['check'], { year })
}

/**
 * Starts a count and gives its first state.
 *
 * @param keep whether answers kept from earlier counts are used whatever their age
 * @param history whether the edits are read from the edit history files
 */
export function startRun(year: number, keep: boolean, history: boolean): Promise<RunView> {
  return ask('POST', ['runs'], { year, keep, history })
}

export function getRun(): Promise<RunView> {
  return ask('GET', ['runs', 'current'])
}

export function stopRun(): Promise<RunView> {
  return ask('POST', ['runs', 'current', 'stop'])
}

/**
 * The answer to a request of the API. The address is relative to the page's, which holds the token.
 * The answer is taken to be what `types.ts` says of it: the bot that serves the page wrote both.
 */
async function ask<A>(method: 'GET' | 'POST' | 'PUT', path: string[], body?: object): Promise<A> {
  const address = ['api', ...path.map(encodeURIComponent)].join('/')
  let response: Response
  let text: string
  try {
    response = await fetch(address, {
      method,
      // The API takes a changing request only as JSON, one without a body too.
      headers: method === 'GET' ? {} : { 'Content-Type': 'application/json' },
      body: body && JSON.stringify(body)
    })
    text = await response.text()
  } catch {
    throw new ApiFailure('gone')
  }
  const status = response.status
  const json = parsed(text)
  if (response.ok && json) return json as A
  if (json) throw new ApiFailure('refused', status, reason(json))
  if (response.ok || status === notFound || status === misdirected) {
    throw new ApiFailure('gone', status)
  }
  throw new ApiFailure('refused', status, text || undefined)
}

/** The object that `text` is as JSON, as every answer of the API is one. */
function parsed(text: string): object | undefined {
  try {
    const json: unknown = JSON.parse(text)
    return typeof json === 'object' && json !== null ? json : undefined
  } catch {
    return undefined
  }
}

function reason(json: object): string | undefined {
  return 'why' in json && typeof json.why === 'string' ? json.why : undefined
}
