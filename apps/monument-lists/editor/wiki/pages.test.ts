import { describe, expect, test } from 'vitest'

import { edit, get, scripted } from '../testing/wiki.ts'
import { WikiError, type Params, type WikiApi } from './api.ts'
import {
  latestRevision,
  readRevision,
  revisionsBetween,
  save,
  UnknownOutcome,
  type Revision
} from './pages.ts'

const title = 'Project:List'
const slot = (content: string) => ({ main: { content } })
const pageAnswer = (...revisions: object[]) => ({ query: { pages: [{ title, revisions }] } })

const newest: Params = { action: 'query', prop: 'revisions', titles: title, rvprop: 'ids' }
const content = { prop: 'revisions', rvprop: 'ids|content', rvslots: 'main' }

describe('reading', () => {
  test('the newest revision', async () => {
    const api = scripted(
      get(
        { action: 'query', titles: title, ...content },
        pageAnswer({ revid: 7001, slots: slot('text') })
      )
    )
    expect(await readRevision(api, title)).toEqual({ title, id: 7001, text: 'text' })
    api.done()
  })

  test('a revision by its id', async () => {
    const api = scripted(
      get({ action: 'query', revids: 7000, ...content }, pageAnswer({ revid: 7000, slots: slot('') }))
    )
    expect(await readRevision(api, title, 7000)).toEqual({ title, id: 7000, text: '' })
    api.done()
  })

  test.each([
    ['an invalid title', { query: { pages: [{ title: 'a[b', invalid: true }] } }, 'invalidtitle'],
    ['an empty title', { batchcomplete: true }, 'invalidtitle'],
    ['another wiki’s title', { query: { interwiki: [{ title: 'de:x' }] } }, 'invalidtitle'],
    ['a special page', { query: { pages: [{ title: 'Special:X', special: true }] } }, 'specialpage']
  ])('%s fails with a code', async (_, answer, code) => {
    const error = await latestRevision(scripted(get(newest, answer)), title).catch((e: unknown) => e)
    expect(error).toBeInstanceOf(WikiError)
    expect(error).toMatchObject({ code })
  })

  test('the number of the newest revision', async () => {
    const api = scripted(get(newest, pageAnswer({ revid: 7002 })))
    expect(await latestRevision(api, title)).toBe(7002)
    api.done()
  })

  test('a page, a revision or a text that is not there fails with its code', async () => {
    const missing = { query: { pages: [{ title, missing: true }] } }
    const bad = { query: { badrevids: { '1': { revid: 1 } } } }
    const hidden = pageAnswer({ revid: 2, slots: { main: { texthidden: true } } })
    await expect(latestRevision(scripted(get(newest, missing)), title)).rejects.toMatchObject({
      code: 'missingtitle'
    })
    const byId = (id: number) => ({ action: 'query', revids: id, ...content })
    await expect(readRevision(scripted(get(byId(1), bad)), title, 1)).rejects.toMatchObject({
      code: 'nosuchrevid'
    })
    await expect(readRevision(scripted(get(byId(2), hidden)), title, 2)).rejects.toMatchObject({
      code: 'texthidden'
    })
  })
})

describe('the revisions between two', () => {
  const ids: Params = {
    action: 'query',
    prop: 'revisions',
    titles: title,
    rvprop: 'ids',
    rvdir: 'newer',
    rvstartid: 10,
    rvendid: 20,
    rvlimit: 53
  }
  const revisionIds = (...all: number[]) => pageAnswer(...all.map(revid => ({ revid })))

  test('are given oldest first, without the two, over several answers', async () => {
    const texts = { action: 'query', revids: '12|15|17', ...content }
    const api = scripted(
      get(ids, revisionIds(10, 12, 15, 17, 20)),
      get(texts, {
        ...pageAnswer({ revid: 17, slots: slot('c') }, { revid: 12, slots: slot('a') }),
        continue: { rvcontinue: '15', continue: '||' }
      }),
      get({ ...texts, rvcontinue: '15', continue: '||' }, pageAnswer({ revid: 15, slots: slot('b') }))
    )
    expect(await revisionsBetween(api, title, 10, 20)).toEqual([
      { title, id: 12, text: 'a' },
      { title, id: 15, text: 'b' },
      { title, id: 17, text: 'c' }
    ])
    api.done()
  })

  test('are not given when the text of one is hidden', async () => {
    const api = scripted(
      get(ids, revisionIds(10, 12, 15, 20)),
      get(
        { action: 'query', revids: '12|15', ...content },
        pageAnswer(
          { revid: 12, slots: slot('a') },
          { revid: 15, slots: { main: { texthidden: true } } }
        )
      )
    )
    expect(await revisionsBetween(api, title, 10, 20)).toBeNull()
    api.done()
  })

  test('are none when the two follow each other', async () => {
    const api = scripted(get(ids, revisionIds(10, 20)))
    expect(await revisionsBetween(api, title, 10, 20)).toEqual([])
    api.done()
  })

  const between = (count: number) => Array.from({ length: count }, (_, i) => 100 + i)

  test('are 50 at most', async () => {
    const inner = between(50)
    const api = scripted(
      get(ids, revisionIds(10, ...inner, 20)),
      get(
        { action: 'query', revids: inner.join('|'), ...content },
        pageAnswer(...inner.map(revid => ({ revid, slots: slot('t') })))
      )
    )
    expect(await revisionsBetween(api, title, 10, 20)).toHaveLength(50)
    api.done()
  })

  test('are not fetched when there are more', async () => {
    const one = scripted(get(ids, revisionIds(10, ...between(51), 20)))
    expect(await revisionsBetween(one, title, 10, 20)).toBeNull()
    one.done()
    const more = { ...revisionIds(10, ...between(52)), continue: { rvcontinue: 'x' } }
    const many = scripted(get(ids, more))
    expect(await revisionsBetween(many, title, 10, 20)).toBeNull()
    many.done()
  })
})

describe('saving', () => {
  const base: Revision = { title, id: 7001, text: 'old' }
  const asked = get(newest, pageAnswer({ revid: 7001 }))
  const sent: Params = {
    action: 'edit',
    title,
    text: 'new',
    summary: 'a summary',
    baserevid: 7001,
    nocreate: true,
    assert: 'user'
  }
  const saving = (api: WikiApi, text = 'new') => save(api, base, text, 'a summary')
  const failing = (error: Error) => scripted(asked, { method: 'edit', params: sent, error })

  test('sends one edit of the revision that was read', async () => {
    const api = scripted(asked, edit(sent, { edit: { result: 'Success', newrevid: 7002 } }))
    expect(await saving(api)).toEqual({ kind: 'saved', revision: 7002 })
    api.done()
  })

  test('is stale when another revision is the newest, and sends nothing', async () => {
    const api = scripted(get(newest, pageAnswer({ revid: 7005 })))
    expect(await saving(api)).toEqual({ kind: 'stale' })
    api.done()
  })

  test('sends nothing when the text is the same', async () => {
    const api = scripted(asked)
    expect(await saving(api, 'old')).toEqual({ kind: 'unchanged' })
    api.done()
  })

  const success = (oldrevid: number) => ({
    edit: { result: 'Success', oldrevid, newrevid: 7009 }
  })

  test('tells the revision it was saved over when that is not the one read', async () => {
    expect(await saving(scripted(asked, edit(sent, success(7005))))).toEqual({
      kind: 'saved',
      revision: 7009,
      over: 7005
    })
    expect(await saving(scripted(asked, edit(sent, success(7001))))).toStrictEqual({
      kind: 'saved',
      revision: 7009
    })
  })

  test.each([{}, { edit: {} }, { edit: { result: 'Other' } }])(
    'rejects an answer that is neither success nor failure as unknown: %j',
    async answer => {
      const api = scripted(asked, edit(sent, answer))
      await expect(saving(api)).rejects.toBeInstanceOf(UnknownOutcome)
      api.done()
    }
  )

  test('is unchanged when the wiki says so', async () => {
    const api = scripted(asked, edit(sent, { edit: { result: 'Success', nochange: true } }))
    expect(await saving(api)).toEqual({ kind: 'unchanged' })
  })

  test('is stale on an edit conflict', async () => {
    const api = failing(new WikiError('editconflict', 'Edit conflict.'))
    expect(await saving(api)).toEqual({ kind: 'stale' })
    api.done()
  })

  test.each(['blocked', 'protectedpage', 'abusefilter-disallowed', 'assertuserfailed', 'other'])(
    'is refused with the wiki’s message: %s',
    async code => {
      const api = failing(new WikiError(code, `Refused: ${code}.`))
      expect(await saving(api)).toEqual({ kind: 'refused', code, message: `Refused: ${code}.` })
      api.done()
    }
  )

  test('is refused when the answer is a failure, a captcha for one', async () => {
    const captcha = { result: 'Failure', captcha: { type: 'image' } }
    const api = scripted(asked, edit(sent, { edit: captcha }))
    expect(await saving(api)).toEqual({ kind: 'refused', code: 'captcha', message: '' })
    const listed = { result: 'Failure', code: 'spam', info: '<b>Listed</b> link' }
    const other = scripted(asked, edit(sent, { edit: listed }))
    expect(await saving(other)).toEqual({ kind: 'refused', code: 'spam', message: 'Listed link' })
  })

  test('is refused when the page is gone', async () => {
    const api = scripted(get(newest, { query: { pages: [{ title, missing: true }] } }))
    expect(await saving(api)).toMatchObject({ kind: 'refused', code: 'missingtitle' })
    api.done()
  })

  test('rejects without an answer, saying the outcome is unknown, and does not send again', async () => {
    const error = new Error('no answer from the wiki: http')
    const api = failing(error)
    const failed = await saving(api).catch((e: unknown) => e)
    expect(failed).toBeInstanceOf(UnknownOutcome)
    expect(failed).toMatchObject({ cause: error })
    api.done()
  })

  test('rejects when the newest revision cannot be asked, sending nothing', async () => {
    const error = new Error('no answer from the wiki: http')
    const api = scripted({ method: 'get', params: newest, error })
    // Not an unknown outcome: nothing was sent.
    await expect(saving(api)).rejects.toBe(error)
    api.done()
  })
})

describe('a save with a tag and as an account', () => {
  const base = { title: 'List', id: 7001, text: 'old' }
  const newest = { action: 'query', prop: 'revisions', titles: 'List', rvprop: 'ids' }
  const asked = get(newest, { query: { pages: [{ title: 'List', revisions: [{ revid: 7001 }] }] } })
  const sent = {
    action: 'edit',
    title: 'List',
    text: 'new',
    summary: 's',
    baserevid: 7001,
    nocreate: true,
    assert: 'user'
  }
  const ok = { edit: { result: 'Success', newrevid: 7002 } }
  const options = { account: 'ExampleUser', tag: 'lists' }
  const tagged = { ...sent, assertuser: 'ExampleUser', tags: 'lists' }
  const failing = (code: string, params: object = tagged) => ({
    ...edit(params as never, {}),
    error: new WikiError(code, 'no')
  })

  test('names both', async () => {
    const api = scripted(asked, edit(tagged, ok))
    expect(await save(api, base, 'new', 's', options)).toEqual({ kind: 'saved', revision: 7002 })
    api.done()
  })

  test.each(['badtags', 'tags-apply-not-allowed-one', 'tags-apply-no-permission'])(
    'is sent again once without a tag that is refused: %s',
    async code => {
      const without = { ...sent, assertuser: 'ExampleUser' }
      const api = scripted(asked, failing(code), edit(without, ok))
      expect(await save(api, base, 'new', 's', options)).toEqual({
        kind: 'saved',
        revision: 7002,
        untagged: true
      })
      api.done()
    }
  )

  test('is not sent again for another refusal', async () => {
    const api = scripted(asked, failing('assertnameduserfailed'))
    expect(await save(api, base, 'new', 's', options)).toEqual({
      kind: 'refused',
      code: 'assertnameduserfailed',
      message: 'no'
    })
    api.done()
  })

  test('is sent no third time', async () => {
    const without = { ...sent, assertuser: 'ExampleUser' }
    const api = scripted(asked, failing('badtags'), failing('badtags', without))
    expect(await save(api, base, 'new', 's', options)).toMatchObject({ code: 'badtags' })
    api.done()
  })
})
