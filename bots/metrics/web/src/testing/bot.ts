import { flushPromises } from '@vue/test-utils'
import { afterEach, vi } from 'vitest'

import checkNone from '../api/samples/check-none.json'
import project from '../api/samples/project.json'
import publishedNone from '../api/samples/published-none.json'
import runIdle from '../api/samples/run-idle.json'

/** An answer of the API: its status and what it holds, a file of a report being its text. */
type Answer = [status: number, view: object | string]
export type Reply = Answer | Promise<Answer>

/** The years that tests show, of each of which is asked how many decisions wait. */
const years = [2023, 2024, 2025, 2026]

/** The budget of a project that has none. */
const budgetNone = {
  version: 'none',
  canSave: true,
  funds: [],
  shown: [],
  sources: [],
  explainedVersion: '',
  page: null,
  ours: { programmes: [], directions: [] },
  activities: [],
  files: [],
  problems: [],
  tables: { version: '', files: [], filesProblem: null, toSaveAgain: [], chosen: [], problem: null },
  unused: [],
  uncounted: {
    paid: { rows: 0, sums: [], unsummed: 0 },
    received: { rows: 0, sums: [], unsummed: 0 }
  },
  ways: [],
  repeated: [],
  allSpent: null,
  rates: [],
  ratesNeeded: [],
  proposedRates: [],
  pairs: [],
  payments: { version: '', noGrant: null, withoutPayment: 0, otherNumber: 0, gone: 0 },
  joined: [],
  categories: { version: '', all: [], unknown: [], offered: [] },
  byCategory: []
}

/** A request as the bot got it: the method with the address, and the body. */
interface Request {
  route: string
  body: unknown
}

let latest: FakeBot | undefined

// Of every test of a file that imports this.
afterEach(() => {
  latest?.verify()
  latest = undefined
})

/**
 * The bot's API for a test, in the place of `fetch`: `replies` holds what each route answers now, by
 * its method and address, and `asked` what was asked. While `running` is false nothing answers. A
 * test in which something was asked that has no reply fails at its end.
 */
export class FakeBot {
  running = true
  readonly asked: Request[] = []
  readonly replies: Record<string, (body: unknown) => Reply> = {
    'GET api/project': () => [200, project],
    'POST api/check': () => [200, checkNone],
    'GET api/runs/current': () => [200, runIdle],
    'GET api/runs/current/live': () => [404, { why: 'there is no report of a count that runs' }],
    'GET api/reports/2025': () => [404, { why: 'there is no report of this year' }],
    ...Object.fromEntries(
      years.map((year): [string, () => Reply] => [
        `GET api/reports/${year}/undecided`,
        () => [200, { undecided: null }]
      ])
    ),
    ...Object.fromEntries(
      years.map((year): [string, () => Reply] => [
        `GET api/reports/${year}/published`,
        () => [200, { ...publishedNone, year }]
      ])
    ),
    ...Object.fromEntries(
      years.map((year): [string, () => Reply] => [
        `GET api/budget/${year}`,
        () => [200, { ...budgetNone, year }]
      ])
    )
  }

  private readonly unanswered: string[] = []

  constructor() {
    latest = this
    vi.stubGlobal('fetch', (address: string, init: RequestInit) => this.answer(address, init))
  }

  /** The bodies with which `route` was asked, in order. */
  bodies(route: string): unknown[] {
    return this.asked.filter((one) => one.route === route).map((one) => one.body)
  }

  count(route: string): number {
    return this.bodies(route).length
  }

  /** Fails when something was asked that has no reply, which the page takes for a stopped bot. */
  verify(): void {
    const routes = this.unanswered.splice(0)
    if (routes.length) throw new Error(`the test has no answer to ${routes.join(', ')}`)
  }

  private async answer(address: string, init: RequestInit): Promise<Response> {
    const route = `${init.method} ${decodeURIComponent(address)}`
    const body = init.body === undefined ? undefined : JSON.parse(init.body as string)
    this.asked.push({ route, body })
    if (!this.running) throw new TypeError('no connection')
    const reply = this.replies[route]
    if (!reply) {
      this.unanswered.push(route)
      throw new Error(`no answer to ${route}`)
    }
    const [status, view] = await reply(body)
    if (typeof view === 'object') return new Response(JSON.stringify(view), { status })
    return new Response(view, { status, headers: { 'Content-Type': 'text/plain; charset=utf-8' } })
  }
}

/** A reply that comes only once the test gives it with `answer`. */
export function held(): { reply: Reply; answer(view: object, status?: number): Promise<void> } {
  let resolve!: (answer: [number, object]) => void
  const reply = new Promise<[number, object]>((done) => (resolve = done))
  return {
    reply,
    answer: async (view, status = 200) => {
      resolve([status, view])
      await flushPromises()
    }
  }
}
