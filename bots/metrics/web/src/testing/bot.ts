import { vi } from 'vitest'

import checkNone from '../api/samples/check-none.json'
import project from '../api/samples/project.json'
import runIdle from '../api/samples/run-idle.json'

/** An answer of the API: its status and what it holds, or a promise of it. */
export type Reply = [status: number, view: object] | Promise<[status: number, view: object]>

/** A request as the bot got it: the method with the address, and the body. */
interface Request {
  route: string
  body: unknown
}

/**
 * The bot's API for a test, in the place of `fetch`: `replies` holds what each route answers now, by
 * its method and address, and `asked` what was asked. While `running` is false nothing answers.
 */
export class FakeBot {
  running = true
  readonly asked: Request[] = []
  readonly replies: Record<string, (body: unknown) => Reply> = {
    'GET api/project': () => [200, project],
    'POST api/check': () => [200, checkNone],
    'GET api/runs/current': () => [200, runIdle]
  }

  constructor() {
    vi.stubGlobal('fetch', (address: string, init: RequestInit) => this.answer(address, init))
  }

  /** The bodies with which `route` was asked, in order. */
  bodies(route: string): unknown[] {
    return this.asked.filter((one) => one.route === route).map((one) => one.body)
  }

  count(route: string): number {
    return this.bodies(route).length
  }

  private async answer(address: string, init: RequestInit): Promise<Response> {
    const route = `${init.method} ${decodeURIComponent(address)}`
    const body = init.body === undefined ? undefined : JSON.parse(init.body as string)
    this.asked.push({ route, body })
    if (!this.running) throw new TypeError('no connection')
    const reply = this.replies[route]
    if (!reply) throw new Error(`the test has no answer to ${route}`)
    const [status, view] = await reply(body)
    return new Response(JSON.stringify(view), { status })
  }
}
