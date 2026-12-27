// When the list tells that a save has changed ids: once the wiki has the save, and never before.
import { describe, expect, test } from 'vitest'

import { edit, get, scripted, type Expected } from '../testing/wiki.ts'
import type { IdChange } from './idChange.ts'
import {
  between, byId, config, editParams, first, key, latest, listing, newest, saved, text, title
} from './requests.testing.ts'
import { memory } from './testing.ts'
import { useList } from './useList.ts'

const own = { ...config, photoTemplates: ['Monument'] }
const old = text.replace('ID = 1', 'ID = 101')
const sent = old.replace('ID = 101', 'ID = 109')
const change = { from: '101', to: '109', row: ['Mill', 'Mill'] }

async function opened(steps: Expected[], storage = memory(), revision = 1, wikitext = old) {
  const told: [readonly IdChange[], string?][] = []
  const wiki = scripted(first(revision, wikitext), ...steps)
  const list = useList({ list: wiki, commons: wiki, wikidata: wiki }, own, title, storage, {
    onSaved: (...given) => void told.push(given)
  })
  await list.ready
  return { list, told, wiki, storage }
}
async function changed(...steps: Expected[]) {
  const all = await opened(steps)
  all.list.set(all.list.rows.value[0]!.key, 'ID', '109')
  return all
}
const lost: Expected = { ...edit(editParams(1, sent), {}), error: new Error('timeout') }

describe('the ids that a save changed are told', () => {
  test('once it is saved', async () => {
    const { list, told, wiki } = await changed(latest(1), saved(1, sent), newest(11, sent))
    expect(told).toEqual([])
    await list.save('s')
    wiki.done()
    expect(told).toEqual([[[change], undefined]])
  })

  test('not where other values were changed', async () => {
    const other = old.replace('Mill', 'x')
    const { list, told } = await opened([latest(1), saved(1, other), newest(11, other)])
    list.set(list.rows.value[0]!.key, 'name', 'x')
    await list.save('s')
    expect(told).toEqual([])
  })

  test('not of a save refused, stale or failed', async () => {
    const refusal = edit(editParams(1, sent), { edit: { result: 'Failure', code: 'spam', info: 'no' } })
    const newer = old.replace('School', 'Lyceum')
    for (const steps of [
      [latest(1), refusal],
      [latest(2), newest(2, newer), listing(1, 2, [1, 2])],
      [{ ...latest(1), error: new Error('offline') }]
    ]) {
      const { list, told } = await changed(...steps)
      await list.save('s')
      expect(told).toEqual([])
    }
  })

  test('of a save whose answer was lost, once it is found on the page', async () => {
    const { list, told, storage } = await changed(latest(1), lost, newest(2, sent), listing(1, 2, [1, 2]))
    await list.save('s')
    expect(told).toEqual([])
    // Nothing of the ids is lost with a reload.
    expect(JSON.parse(storage.getItem(key)!).about.ids).toEqual([change])
    await list.save('s')
    expect(told).toEqual([[[change], undefined]])
  })

  test('also after a new start', async () => {
    const before = await changed(latest(1), lost)
    await before.list.save('s')
    const again = await opened([byId(1, old), listing(1, 2, [1, 2])], before.storage, 2, sent)
    expect(again.list.outcome.value).toMatchObject({ kind: 'saved' })
    expect(again.told).toEqual([[[change], undefined]])
  })

  test('also where the page was edited since', async () => {
    const before = await changed(latest(1), lost)
    await before.list.save('s')
    const steps = [byId(1, old), listing(1, 3, [1, 2, 3]), between([[2, sent]])]
    const { told } = await opened(steps, before.storage, 3, `${sent}later\n`)
    expect(told).toEqual([[[change], undefined]])
  })

  test('not of one that did not arrive', async () => {
    const { list, told } = await changed(latest(1), lost, newest(1, old))
    await list.save('s')
    await list.reload()
    expect(told).toEqual([])
  })

  // The browser sends a request anew by itself where the connection was cut without a byte.
  describe('where the page had the text already', () => {
    const shown = { revision: 1, text: sent, account: 'ExampleUser' }
    const unchanged = edit(
      { ...editParams(1, sent), assertuser: 'ExampleUser' },
      { edit: { result: 'Success', nochange: true } }
    )
    const since = (...revisions: object[]): Expected =>
      get(
        {
          action: 'query', prop: 'revisions', titles: title, rvprop: 'ids|user|comment',
          rvdir: 'newer', rvstartid: 1, rvendid: 3, rvlimit: 'max'
        },
        { query: { pages: [{ pageid: 101, title, revisions }] } }
      )
    const mine = { revid: 3, user: 'ExampleUser', comment: 's' }
    const theirs = { revid: 2, user: 'ExampleOther', comment: 's' }

    test('by this very save, as saved', async () => {
      const { list, told, wiki, storage } = await changed(
        latest(1), unchanged, newest(3, sent), since({ revid: 1 }, mine), byId(3, sent)
      )
      expect(await list.save('s', shown)).toEqual({ kind: 'saved', revision: 3 })
      wiki.done()
      expect(told).toEqual([[[change], 'ExampleUser']])
      expect(storage.length).toBe(0)
    })

    test('by this save over another one, which is told', async () => {
      const { list } = await changed(
        latest(1), unchanged, newest(3, sent), since({ revid: 1 }, theirs, mine), byId(3, sent)
      )
      expect(await list.save('s', shown)).toEqual({ kind: 'saved', revision: 3, over: 2 })
    })

    test('by somebody else, whose save it is said to be', async () => {
      const { list, told } = await changed(
        latest(1), unchanged, newest(3, sent), since({ revid: 1 }, { ...mine, user: 'ExampleOther' })
      )
      expect(await list.save('s', shown)).toEqual({ kind: 'unchanged', already: 'other' })
      expect(told).toEqual([[[change], 'ExampleUser']])
    })

    test('by nobody since, where only the form of its letters differs, as nothing to save', async () => {
      const composed = old.replace('Mill', 'Caf\u00e9')
      const { list, wiki } = await opened([
        latest(1),
        edit(
          { ...editParams(1, old.replace('Mill', 'Cafe\u0301')), assertuser: 'ExampleUser' },
          { edit: { result: 'Success', nochange: true } }
        ),
        newest(1, composed)
      ], memory(), 1, composed)
      list.set(list.rows.value[0]!.key, 'name', 'Cafe\u0301')
      const text = composed.replace('Caf\u00e9', 'Cafe\u0301')
      expect(await list.save('s', { ...shown, text })).toEqual({ kind: 'unchanged' })
      wiki.done()
    })

    test('by a save that the reading does not show yet, as not known whose', async () => {
      const { list, told, wiki } = await changed(latest(1), unchanged, newest(1, old))
      expect(await list.save('s', shown)).toEqual({ kind: 'unchanged', already: 'unknown' })
      wiki.done()
      expect(told).toHaveLength(1)
    })

    test('by whom cannot be told', async () => {
      const failed = { ...since(), error: new Error('offline') }
      const unread = { ...newest(3, sent), error: new Error('offline') }
      for (const steps of [
        [newest(3, sent), failed],
        [newest(3, sent), since({ revid: 1 }, { ...mine, comment: 'x' })],
        [unread]
      ]) {
        const { list, told, wiki } = await changed(latest(1), unchanged, ...steps)
        expect(await list.save('s', shown)).toEqual({ kind: 'unchanged', already: 'unknown' })
        wiki.done()
        expect(told).toHaveLength(1)
      }
    })
  })

  test('before the list forgets its own record of them', async () => {
    const storage = memory()
    const wiki = scripted(first(1, old), latest(1), saved(1, sent), newest(11, sent))
    const held: boolean[] = []
    const list = useList({ list: wiki, commons: wiki, wikidata: wiki }, own, title, storage, {
      onSaved: () => void held.push(storage.getItem(key) !== null)
    })
    await list.ready
    list.set(list.rows.value[0]!.key, 'ID', '109')
    await list.save('s')
    expect(held).toEqual([true])
  })
})
