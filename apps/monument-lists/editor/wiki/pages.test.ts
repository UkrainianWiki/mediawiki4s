import { describe, expect, test } from 'vitest'

import { edit, get, scripted } from '../testing/wiki.ts'
import { WikiError, type Params, type WikiApi } from './api.ts'
import {
  readNow,
  readRevision,
  revisionsBetween,
  save,
  UnknownOutcome,
  type Revision
} from './pages.ts'

const title = 'Project:List'
const slot = (content: string) => ({ main: { content } })
const pageid = 101
const pageAnswer = (...revisions: object[]) => ({
  query: { pages: [{ pageid, title, revisions }] }
})
const missing = { query: { pages: [{ title, missing: true }] } }
const gone = { query: { pages: [{ pageid, missing: true }] } }

const newest: Params = { action: 'query', prop: 'info', pageids: pageid }
const newestIs = (lastrevid: number, more = {}) =>
  get(newest, { query: { pages: [{ pageid, title, lastrevid, ...more }] } })
const now: Params = {
  action: 'query',
  prop: 'revisions|info',
  rvprop: 'ids|content',
  rvslots: 'main',
  inprop: 'protection',
  intestactions: 'edit'
}
const content = { prop: 'revisions', rvprop: 'ids|content', rvslots: 'main' }

describe('reading', () => {
  const read = { revid: 7001, slots: slot('text') }
  const revision = { title, page: pageid, id: 7001, text: 'text' }
  const answer = (more = {}) => ({
    query: {
      pages: [{ pageid, title, revisions: [read], protection: [], actions: { edit: true }, ...more }]
    }
  })

  test('the page as it is now, by its title where its id is not known yet', async () => {
    const api = scripted(get({ ...now, titles: title }, answer()))
    expect(await readNow(api, title)).toEqual({ revision })
    api.done()
  })

  test('the page by its id: under another title, and turned into a redirect', async () => {
    const api = scripted(
      get({ ...now, pageids: pageid }, answer({ title: 'Project:Moved' })),
      get({ ...now, pageids: pageid }, answer({ redirect: true }))
    )
    expect((await readNow(api, title, pageid)).revision.title).toBe('Project:Moved')
    expect(await readNow(api, title, pageid)).toEqual({ revision, redirect: true })
    api.done()
  })

  test('a page made anew under the title, and none', async () => {
    const other = answer({ pageid: 102 })
    const api = scripted(
      get({ ...now, pageids: pageid }, gone),
      get({ ...now, titles: title }, other),
      get({ ...now, pageids: pageid }, gone),
      get({ ...now, titles: title }, missing)
    )
    expect(await readNow(api, title, pageid)).toEqual({
      revision: { ...revision, page: 102 },
      remade: true
    })
    await expect(readNow(api, title, pageid)).rejects.toMatchObject({ code: 'missingtitle' })
    api.done()
  })

  test('that the page is protected from the reader, and only then', async () => {
    const protection = [{ type: 'edit', level: 'sysop', expiry: 'infinity' }]
    const told = async (more: object) =>
      readNow(scripted(get({ ...now, titles: title }, answer(more))), title)
    expect(await told({ protection, actions: { edit: false } })).toEqual({ revision, locked: true })
    expect(await told({ protection })).toEqual({ revision })
    // Blocked, for one: that is told at a save, in the wiki's words.
    expect(await told({ actions: { edit: false } })).toEqual({ revision })
  })

  test('a revision by its id', async () => {
    const api = scripted(
      get({ action: 'query', revids: 7000, ...content }, pageAnswer({ revid: 7000, slots: slot('') }))
    )
    expect(await readRevision(api, 7000)).toEqual({ title, page: pageid, id: 7000, text: '' })
    api.done()
  })

  test.each([
    ['an invalid title', { query: { pages: [{ title: 'a[b', invalid: true }] } }, 'invalidtitle'],
    ['an empty title', { batchcomplete: true }, 'invalidtitle'],
    ['another wiki’s title', { query: { interwiki: [{ title: 'de:x' }] } }, 'invalidtitle'],
    ['a special page', { query: { pages: [{ title: 'Special:X', special: true }] } }, 'specialpage']
  ])('%s fails with a code', async (_, answer, code) => {
    const api = scripted(get({ ...now, titles: title }, answer))
    const error = await readNow(api, title).catch((e: unknown) => e)
    expect(error).toBeInstanceOf(WikiError)
    expect(error).toMatchObject({ code })
  })

  test('a revision or a text that is not there fails with its code', async () => {
    const bad = { query: { badrevids: { '1': { revid: 1 } } } }
    const hidden = pageAnswer({ revid: 2, slots: { main: { texthidden: true } } })
    const byId = (id: number) => ({ action: 'query', revids: id, ...content })
    await expect(readRevision(scripted(get(byId(1), bad)), 1)).rejects.toMatchObject({
      code: 'nosuchrevid'
    })
    await expect(readRevision(scripted(get(byId(2), hidden)), 2)).rejects.toMatchObject({
      code: 'texthidden'
    })
  })
})

describe('the revisions between two', () => {
  const ids: Params = {
    action: 'query',
    prop: 'revisions',
    titles: title,
    rvprop: 'ids|user|sha1',
    rvdir: 'newer',
    rvstartid: 10,
    rvendid: 20,
    rvlimit: 53,
    meta: 'userinfo'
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
    expect((await revisionsBetween(api, title, 10, 20)).versions).toEqual([
      { title, page: pageid, id: 12, text: 'a' },
      { title, page: pageid, id: 15, text: 'b' },
      { title, page: pageid, id: 17, text: 'c' }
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
    expect((await revisionsBetween(api, title, 10, 20)).versions).toBeNull()
    api.done()
  })

  test('are none when the two follow each other', async () => {
    const api = scripted(get(ids, revisionIds(10, 20)))
    expect((await revisionsBetween(api, title, 10, 20)).versions).toEqual([])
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
    expect((await revisionsBetween(api, title, 10, 20)).versions).toHaveLength(50)
    api.done()
  })

  test('are not fetched when there are more', async () => {
    const one = scripted(get(ids, revisionIds(10, ...between(51), 20)))
    expect((await revisionsBetween(one, title, 10, 20)).versions).toBeNull()
    one.done()
    const more = { ...revisionIds(10, ...between(52)), continue: { rvcontinue: 'x' } }
    const many = scripted(get(ids, more))
    expect((await revisionsBetween(many, title, 10, 20)).versions).toBeNull()
    many.done()
  })
})

describe('who saved between two revisions', () => {
  type By = { user?: string; userhidden?: true; sha1hidden?: true }
  const saversOf = async (revisions: (By & { revid: number })[], more = false, name = 'ExampleUser') => {
    const api = scripted(
      get(
        {
          action: 'query',
          prop: 'revisions',
          titles: title,
          rvprop: 'ids|user|sha1',
          rvdir: 'newer',
          rvstartid: 10,
          rvendid: 12,
          rvlimit: 53,
          meta: 'userinfo'
        },
        {
          query: { pages: [{ pageid, title, revisions }], userinfo: { id: 7, name } },
          ...(more && { continue: { rvcontinue: 'x' } })
        }
      ),
      ...(revisions.length > 2 && !more
        ? [
            get(
              { action: 'query', revids: '11', ...content },
              pageAnswer({ revid: 11, slots: slot('t') })
            )
          ]
        : [])
    )
    return (await revisionsBetween(api, title, 10, 12)).savers
  }
  const begun = { revid: 10, user: 'ExampleBefore' }

  test('is each account once, as the wiki names it, and not who made the first', async () => {
    const found = await saversOf([
      begun,
      { revid: 11, user: 'ExampleOther' },
      { revid: 12, user: '192.0.2.7' }
    ])
    expect(found).toEqual({ from: 10, to: 12, names: ['ExampleOther', '192.0.2.7'], all: true })
    const twice = await saversOf([
      begun,
      { revid: 11, user: 'ExampleOther' },
      { revid: 12, user: 'ExampleOther' }
    ])
    expect(twice.names).toEqual(['ExampleOther'])
  })

  test('tells the reader and a hidden name apart from the names', async () => {
    const found = await saversOf([
      begun,
      { revid: 11, user: 'ExampleUser' },
      { revid: 12, userhidden: true }
    ])
    expect(found).toMatchObject({ names: [], own: true, hidden: true })
  })

  test('has no first revision to compare with where that is gone, or its text hidden', async () => {
    const gone = await saversOf([{ revid: 12, user: 'ExampleOther' }])
    expect(gone).toEqual({ to: 12, names: ['ExampleOther'], all: true })
    const hidden = await saversOf([{ ...begun, sha1hidden: true }, { revid: 12, user: 'ExampleOther' }])
    expect(hidden.from).toBeUndefined()
  })

  test('says that there are more than were listed', async () => {
    const found = await saversOf([begun, { revid: 11, user: 'ExampleOther' }], true)
    expect(found).toMatchObject({ names: ['ExampleOther'], all: false })
  })
})

describe('saving', () => {
  const base: Revision = { title, page: pageid, id: 7001, text: 'old' }
  const asked = newestIs(7001)
  const sent: Params = {
    action: 'edit',
    pageid,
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

  test.each([
    ['another revision is the newest', newestIs(7005)],
    ['the page has another title', newestIs(7001, { title: 'Project:Moved' })],
    ['the page is gone', get(newest, gone)]
  ])('is stale when %s, and sends nothing', async (_, answered) => {
    const api = scripted(answered)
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

  test.each(['editconflict', 'nosuchpageid', 'missingtitle', 'pagedeleted'])(
    'is stale when the page is another by the time of the edit: %s',
    async code => {
      const api = failing(new WikiError(code, 'No.'))
      expect(await saving(api)).toEqual({ kind: 'stale' })
      api.done()
    }
  )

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

  test.each(['internal_api_error_DBQueryError', 'internal_api_error', 'unknownerror-editpage'])(
    'is not known where the wiki failed within the edit: %s',
    async code => {
      const error = new WikiError(code, 'x')
      const api = failing(error)
      const failed = await saving(api).catch((e: unknown) => e)
      expect(failed).toBeInstanceOf(UnknownOutcome)
      expect(failed).toMatchObject({ cause: error, answered: true })
      api.done()
    }
  )

  test('is refused by a block of some pages alone, which is told', async () => {
    const api = failing(new WikiError('blocked', 'No.', undefined, true))
    expect(await saving(api)).toEqual({ kind: 'refused', code: 'blocked', message: 'No.', partial: true })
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
  const base = { title, page: pageid, id: 7001, text: 'old' }
  const asked = newestIs(7001)
  const sent = {
    action: 'edit',
    pageid,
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
