import { describe, expect, test } from 'vitest'

import { mwApi, plainText, WikiError, type MwApi } from './api.ts'

/** An object like mw.Api that answers every request the same way, and keeps what was asked. */
function answering(outcome: { answer?: unknown; failure?: [unknown, unknown?] }) {
  const asked: unknown[][] = []
  const request = (...args: unknown[]) => {
    asked.push(args)
    return {
      then(done: (answer: unknown) => void, fail: (code: unknown, data?: unknown) => void) {
        if (outcome.failure) fail(...outcome.failure)
        else done(outcome.answer)
      }
    }
  }
  const api: MwApi = { get: request, post: request, postWithToken: request }
  return { api: mwApi(api), asked }
}

const fixed = { format: 'json', formatversion: 2, errorformat: 'html' }

describe('mw.Api as a WikiApi', () => {
  test('posts a long read with the fixed parameters and no token', async () => {
    const { api, asked } = answering({ answer: { compare: {} } })
    expect(await api.post({ action: 'compare' })).toEqual({ compare: {} })
    expect(asked).toEqual([[{ action: 'compare', ...fixed }]])
  })

  test('gets with the fixed parameters', async () => {
    const { api, asked } = answering({ answer: { query: {} } })
    expect(await api.get({ action: 'query' })).toEqual({ query: {} })
    expect(asked).toEqual([[{ action: 'query', ...fixed }]])
  })

  test('edits with a csrf token, leaving the parameters given as they were', async () => {
    const { api, asked } = answering({ answer: { edit: {} } })
    const params = { action: 'edit' }
    await api.edit(params)
    expect(asked).toEqual([['csrf', { action: 'edit', ...fixed }]])
    expect(params).toEqual({ action: 'edit' })
  })

  test('tells a wiki’s error with its code, its message and the message’s HTML', async () => {
    const html = '<p>You are <b>blocked</b>&nbsp;&amp; cannot edit.</p><style>.x{}</style>'
    const failure: [string, unknown] = ['blocked', { errors: [{ code: 'blocked', html }] }]
    const { api } = answering({ failure })
    const error = await api.edit({ action: 'edit' }).catch((e: unknown) => e)
    expect(error).toBeInstanceOf(WikiError)
    expect(error).toMatchObject({ code: 'blocked', message: 'You are blocked & cannot edit.', html })
  })

  test('tells a block that is of some pages alone', async () => {
    const told = async (blockinfo?: object) => {
      const data = { errors: [{ code: 'blocked', html: 'x', ...(blockinfo && { data: { blockinfo } }) }] }
      const { api } = answering({ failure: ['blocked', data] })
      return (await api.edit({}).catch((e: unknown) => e)) as WikiError
    }
    expect((await told({ blockid: 7, blockpartial: true })).partial).toBe(true)
    expect((await told({ blockid: 7, blockpartial: false })).partial).toBeUndefined()
    expect((await told()).partial).toBeUndefined()
  })

  test('tells an error in the older form', async () => {
    const { api } = answering({ failure: ['readonly', { error: { info: 'Read only.' } }] })
    await expect(api.get({})).rejects.toMatchObject({ code: 'readonly', message: 'Read only.' })
  })

  test('tells a request without an answer as no WikiError', async () => {
    for (const code of ['http', 'ok-but-empty']) {
      const { api } = answering({ failure: [code, { textStatus: 'timeout' }] })
      const error = await api.get({}).catch((e: unknown) => e)
      expect(error).not.toBeInstanceOf(WikiError)
      expect(error).toMatchObject({ message: `no answer from the wiki: ${code}` })
    }
  })
})

test('plainText drops markup and joins spaces', () => {
  expect(plainText('<i>a</i>&nbsp;b<br/>c\n &lt;d&gt;')).toBe('a b c <d>')
  expect(plainText('<p>One</p><ul><li>two</li><li>th<b>re</b>e</li></ul>')).toBe('One two three')
})

test('a wiki that answers 429 is told as too busy', async () => {
  const { api } = answering({ failure: ['http', { xhr: { status: 429 }, textStatus: 'error' }] })
  await expect(api.get({})).rejects.toMatchObject({ name: 'WikiError', code: 'ratelimited' })
})
