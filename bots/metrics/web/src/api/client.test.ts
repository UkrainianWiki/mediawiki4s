import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  ApiFailure,
  check,
  finishRun,
  getDecisions,
  getDocument,
  getHeldReport,
  getLivePeople,
  getNames,
  getPeople,
  getProject,
  getPublished,
  getReport,
  getReportFile,
  getRun,
  keepPublished,
  putDecision,
  putDirectionPair,
  putExplained,
  putPair,
  putSettings,
  putWorkbook,
  readPublished,
  restoreDecisions,
  saveHeldReport,
  startRun,
  stopRun,
  tellOfActivity
} from './client'
import project from './samples/project.json'
import type { DecisionRequest } from './types'

const fetched = vi.fn<typeof fetch>()

function answers(status: number, body: string, type = 'application/json; charset=utf-8'): void {
  fetched.mockResolvedValue(new Response(body, { status, headers: { 'Content-Type': type } }))
}

const decision: DecisionRequest = {
  version: 'ab12',
  activity: 'photos',
  rule: 'new',
  account: 'ExampleUser',
  verdict: null,
  reason: ''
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

const links = { grant: null, reports: { 2025: 'https://example.org/r' } }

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

  it.each([404, 409, 412])('takes a %i in JSON as refused, with its reason', async (status) => {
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
    expect(await asked(() => putSettings({ zone: 'UTC', language: 'uk', links }))).toEqual([
      'PUT',
      'api/project/settings',
      '{"zone":"UTC","language":"uk","links":{"grant":null,"reports":{"2025":"https://example.org/r"}}}'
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
    expect(await asked(() => startRun(2025, false, true, 2024))).toEqual([
      'POST',
      'api/runs',
      '{"year":2025,"keep":false,"history":true,"targetsOf":2024}'
    ])
    expect(await asked(() => getReport(2025))).toEqual(['GET', 'api/reports/2025', undefined])
    const decisions = 'api/reports/2025/decisions'
    expect(await asked(() => getDecisions(2025))).toEqual(['GET', decisions, undefined])
    expect(await asked(() => putDecision(2025, decision))).toEqual([
      'PUT',
      decisions,
      '{"version":"ab12","activity":"photos","rule":"new","account":"ExampleUser","verdict":null,"reason":""}'
    ])
    expect(await asked(() => restoreDecisions(2025))).toEqual([
      'POST',
      `${decisions}/restore`,
      '{}'
    ])
    expect(await asked(getRun)).toEqual(['GET', 'api/runs/current', undefined])
    expect(await asked(stopRun)).toEqual(['POST', 'api/runs/current/stop', undefined])
    const current = 'api/runs/current'
    expect(await asked(() => tellOfActivity('skip', 'a/b'))).toEqual([
      'POST',
      `${current}/skip`,
      '{"activity":"a/b"}'
    ])
    expect(await asked(finishRun)).toEqual(['POST', `${current}/finish`, '{}'])
    expect(await asked(getHeldReport)).toEqual(['GET', `${current}/report`, undefined])
    expect(await asked(saveHeldReport)).toEqual(['POST', `${current}/report/save`, '{}'])
  })

  it('sends a name with its slashes as one segment', async () => {
    answers(200, '{}')
    await getNames('списки/a b#?.txt')
    expect(fetched.mock.calls[0]![0]).toBe(
      `api/names/${encodeURIComponent('списки')}%2Fa%20b%23%3F.txt`
    )
  })

  it('asks for a published report, reads it and saves what a person says', async () => {
    const pair = { version: 'ab12', figures: 'cd34', name: 'Example walks', direction: null, programmes: [] }
    const direction = { version: 'ab12', figures: 'cd34', name: 'direction 1', directions: null }
    const explained = { version: '', findings: [{ key: 'k', published: 1, counted: null }], reason: 'why' }
    for (const [call, method, path, body] of [
      [() => getPublished(2025), 'GET', '', undefined],
      [() => readPublished(2025), 'POST', '/read', {}],
      [() => keepPublished(2025, 'id'), 'POST', '/keep', { read: 'id' }],
      [() => putPair(2025, pair), 'PUT', '/names', pair],
      [() => putDirectionPair(2025, direction), 'PUT', '/directions', direction],
      [() => putExplained(2025, explained), 'PUT', '/explained', explained],
      [() => putWorkbook(2025, null), 'PUT', '/workbook', { file: null }]
    ] as const) {
      answers(200, '{}')
      fetched.mockClear()
      await call()
      const [address, request] = fetched.mock.calls[0]!
      expect(address).toBe(`api/reports/2025/published${path}`)
      expect(request?.method).toBe(method)
      expect(request?.body).toBe(body && JSON.stringify(body))
    }
  })

  it('sends the id of an activity as one segment', async () => {
    answers(200, '{}')
    await getPeople(2025, 'photos/2025 100%')
    expect(fetched.mock.calls[0]![0]).toBe('api/reports/2025/people/photos%2F2025%20100%25')
    answers(200, '{}')
    await getLivePeople('photos/2025 100%')
    expect(fetched.mock.calls.at(-1)![0]).toBe('api/runs/current/people/photos%2F2025%20100%25')
  })

  it('gives the text of a file of a report as it is, also one that reads as JSON', async () => {
    for (const text of ['{{table}}\n', '{}', '']) {
      answers(200, text, plain)
      expect(await getReportFile(2025, 'report.wiki')).toBe(text)
    }
    expect(fetched.mock.calls[0]![0]).toBe('api/reports/2025/files/report.wiki')
  })

  it('takes a file that is not given as refused, and another kind of answer as gone', async () => {
    answers(404, '{"why":"the report has no such file"}')
    expect(await failure(getReportFile(2025, 'totals.tsv'))).toMatchObject({
      kind: 'refused',
      status: 404,
      why: 'the report has no such file'
    })
    answers(404, 'not found', plain)
    expect((await failure(getReportFile(2025, 'totals.tsv'))).kind).toBe('gone')
    answers(200, '<p>something else</p>', 'text/html')
    expect((await failure(getReportFile(2025, 'totals.tsv'))).kind).toBe('gone')
  })

  it('marks every changing request as JSON, a stop without a body too', async () => {
    for (const call of [
      () => putSettings({ zone: 'UTC', language: 'en', links }),
      () => check(2025),
      () => startRun(2025, false, true),
      () => putDecision(2025, decision),
      () => restoreDecisions(2025),
      stopRun
    ]) {
      answers(200, '{}')
      fetched.mockClear()
      await call()
      expect(fetched.mock.calls[0]![1]?.headers).toEqual({ 'Content-Type': 'application/json' })
    }
  })
})
