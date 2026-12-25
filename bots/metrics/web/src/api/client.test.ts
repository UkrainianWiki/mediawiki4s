import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  ApiFailure,
  check,
  getDocument,
  getNames,
  getProject,
  getRun,
  putSettings,
  startRun,
  stopRun
} from './client'
import project from './samples/project.json'

const fetched = vi.fn<typeof fetch>()

function answers(status: number, body: string, type = 'application/json; charset=utf-8'): void {
  fetched.mockResolvedValue(new Response(body, { status, headers: { 'Content-Type': type } }))
}

const plain = 'text/plain; charset=utf-8'

/** The failure of `call`, which must fail. */
async function failure(call: Promise<unknown>): Promise<ApiFailure> {
  const outcome = await call.then(
    () => undefined,
    (error: unknown) => error
  )
  expect(outcome).toBeInstanceOf(ApiFailure)
  return outcome as ApiFailure
}

beforeEach(() => {
  fetched.mockReset()
  vi.stubGlobal('fetch', fetched)
})

describe('The client', () => {
  it('gives the answer of the API', async () => {
    answers(200, JSON.stringify(project))
    expect(await getProject()).toEqual(project)
  })

  it('takes no answer at all as gone', async () => {
    fetched.mockRejectedValue(new TypeError('no connection'))
    expect(await failure(getRun())).toMatchObject({ kind: 'gone', status: undefined })
  })

  it('takes an answer that breaks off as gone', async () => {
    const broken = new ReadableStream({ start: (sent) => sent.error(new TypeError('cut')) })
    fetched.mockResolvedValue(new Response(broken, { status: 200 }))
    expect((await failure(getRun())).kind).toBe('gone')
  })

  it.each([404, 421])('takes a %i in plain text as gone', async (status) => {
    answers(status, 'not found', plain)
    expect(await failure(getRun())).toMatchObject({ kind: 'gone', status })
  })

  it.each([404, 409])('takes a %i in JSON as refused, with its reason', async (status) => {
    answers(status, '{"why":"a count is running"}')
    expect(await failure(startRun(2025, false, true))).toMatchObject({
      kind: 'refused',
      status,
      why: 'a count is running'
    })
  })

  it.each([400, 405, 413, 500])(
    'takes a %i in plain text as refused, with the text',
    async (status) => {
      answers(status, 'the request is too large', plain)
      expect(await failure(check(2025))).toMatchObject({
        kind: 'refused',
        status,
        why: 'the request is too large'
      })
    }
  )

  it('takes a 200 that is no JSON as gone, since another program has the port', async () => {
    answers(200, '<p>something else</p>', 'text/html')
    expect(await failure(getProject())).toMatchObject({
      kind: 'gone',
      status: 200,
      why: undefined
    })
  })

  it('gives no reason when there is none', async () => {
    answers(500, '', plain)
    expect((await failure(getProject())).why).toBeUndefined()
    answers(500, '{}')
    expect((await failure(getProject())).why).toBeUndefined()
  })

  it('asks relative addresses, by the methods the API takes', async () => {
    const asked = async (call: () => Promise<unknown>): Promise<[unknown, unknown, unknown]> => {
      answers(200, '{}')
      fetched.mockClear()
      await call()
      expect(fetched).toHaveBeenCalledOnce()
      const [address, request] = fetched.mock.calls[0]!
      return [request?.method, address, request?.body]
    }
    expect(await asked(getProject)).toEqual(['GET', 'api/project', undefined])
    expect(await asked(() => putSettings({ zone: 'UTC', language: 'uk' }))).toEqual([
      'PUT',
      'api/project/settings',
      '{"zone":"UTC","language":"uk"}'
    ])
    expect(await asked(() => getDocument('not-people'))).toEqual([
      'GET',
      'api/documents/not-people',
      undefined
    ])
    expect(await asked(() => check(2025))).toEqual(['POST', 'api/check', '{"year":2025}'])
    expect(await asked(() => startRun(2025, true, false))).toEqual([
      'POST',
      'api/runs',
      '{"year":2025,"keep":true,"history":false}'
    ])
    expect(await asked(getRun)).toEqual(['GET', 'api/runs/current', undefined])
    expect(await asked(stopRun)).toEqual(['POST', 'api/runs/current/stop', undefined])
  })

  it('sends a name with its slashes as one segment', async () => {
    answers(200, '{}')
    await getNames('списки/a b#?.txt')
    expect(fetched.mock.calls[0]![0]).toBe(
      `api/names/${encodeURIComponent('списки')}%2Fa%20b%23%3F.txt`
    )
  })

  it('marks every changing request as JSON, a stop without a body too', async () => {
    for (const call of [
      () => putSettings({ zone: 'UTC', language: 'en' }),
      () => check(2025),
      () => startRun(2025, false, true),
      stopRun
    ]) {
      answers(200, '{}')
      fetched.mockClear()
      await call()
      expect(fetched.mock.calls[0]![1]?.headers).toEqual({ 'Content-Type': 'application/json' })
    }
  })
})
