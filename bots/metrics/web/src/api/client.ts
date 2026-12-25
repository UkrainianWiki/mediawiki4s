import type {
  CheckView,
  DocumentView,
  NamesView,
  PeopleView,
  ProjectView,
  ReportFile,
  ReportView,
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

/** The report of `year`, and whether it is still what a count would give. */
export function getReport(year: number): Promise<ReportView> {
  return ask('GET', ['reports', `${year}`])
}

/** The text of a file of the report, one of its `files`. */
export async function getReportFile(year: number, name: ReportFile): Promise<string> {
  const answer = await send('GET', ['reports', `${year}`, 'files', name])
  if (answer.ok && answer.type.startsWith('text/plain')) return answer.text
  throw failure(answer)
}

/** Whom the activity of that id counted. */
export function getPeople(year: number, activity: string): Promise<PeopleView> {
  return ask('GET', ['reports', `${year}`, 'people', activity])
}

type Method = 'GET' | 'POST' | 'PUT'

interface Answer {
  ok: boolean
  status: number
  /** Its content type. */
  type: string
  text: string
}

/**
 * The answer to a request of the API, as JSON. It is taken to be what `types.ts` says of it: the bot
 * that serves the page wrote both.
 */
async function ask<A>(method: Method, path: string[], body?: object): Promise<A> {
  const answer = await send(method, path, body)
  const json = parsed(answer.text)
  if (answer.ok && json) return json as A
  throw failure(answer)
}

/** Asks the API. The address is relative to the page's, which holds the token. */
async function send(method: Method, path: string[], body?: object): Promise<Answer> {
  const address = ['api', ...path.map(encodeURIComponent)].join('/')
  try {
    const response = await fetch(address, {
      method,
      // The API takes a changing request only as JSON, one without a body too.
      headers: method === 'GET' ? {} : { 'Content-Type': 'application/json' },
      body: body && JSON.stringify(body)
    })
    return {
      ok: response.ok,
      status: response.status,
      type: response.headers.get('Content-Type') ?? '',
      text: await response.text()
    }
  } catch {
    throw new ApiFailure('gone')
  }
}

/** What an answer that is not the one asked for tells. */
function failure({ ok, status, text }: Answer): ApiFailure {
  const json = parsed(text)
  if (!ok && json) return new ApiFailure('refused', status, reason(json))
  if (ok || status === notFound || status === misdirected) return new ApiFailure('gone', status)
  return new ApiFailure('refused', status, text || undefined)
}

/** The object that `text` is as JSON, as every answer of the API but a report's file is one. */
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
