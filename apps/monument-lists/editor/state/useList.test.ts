import { describe, expect, test } from 'vitest'
import { watch } from 'vue'

import { edit, get, scripted, type Expected } from '../testing/wiki.ts'
import type { WikiApi } from '../wiki/api.ts'
import { readPage, valueOf } from '../wikitext/page.ts'
import {
  answered,
  between,
  byId,
  config,
  content,
  editParams,
  first,
  key,
  latest,
  listing,
  listOf,
  newest,
  revision,
  row,
  saved,
  text,
  title
} from './requests.testing.ts'
import { memory } from './testing.ts'
import { useList, type RowView } from './useList.ts'

function start(wiki: WikiApi, storage = memory(), settings = config) {
  return useList({ list: wiki, commons: wiki, wikidata: wiki }, settings, title, storage)
}

const opened = (wikitext = text, ...more: Expected[]) => openedWith(config, wikitext, ...more)

async function openedWith(settings: typeof config, wikitext: string, ...more: Expected[]) {
  const wiki = scripted(first(1, wikitext), ...more)
  const storage = memory()
  const list = start(wiki, storage, settings)
  await list.ready
  const keys = list.rows.value.map(r => r.key)
  return { wiki, storage, list, keys }
}

type Opened = Awaited<ReturnType<typeof opened>>

const names = (rows: RowView[]): string[] => rows.map(r => r.values.get('name') ?? '')
const namesIn = (wikitext: string): string[] =>
  readPage(wikitext, config.templates).rows.map(r => valueOf(r, 'name'))

describe('reading', () => {
  test('gives the rows and the tables of the page', async () => {
    const { list, wiki } = await opened()
    expect(list.status.value).toBe('ready')
    expect(names(list.rows.value)).toEqual(['Mill', 'Church', 'School'])
    expect(list.tables.value).toEqual([{ heading: 'A' }])
    expect(list.rows.value[0]).toMatchObject({ table: 0, row: 0, added: false, moved: false })
    expect(list.changes.value).toEqual([])
    expect(list.diff()).toBe(text)
    wiki.done()
  })

  test('gives the wikitext of a row as it stands', async () => {
    const broken = '{{Row\n| ID = 4\n| Example.jpg|thumb\n| name = Barn\n}}'
    const { list, wiki } = await opened(`${text}${broken}\n`)
    const view = list.rows.value[3]!
    expect(view.problem).toBe('positional')
    expect(list.wikitext(view.row!)).toBe(broken)
    expect(list.offset(view.row!)).toBe(text.length)
    // As read, whatever has been changed since; nothing for a row that the page lacks.
    list.set(list.rows.value[0]!.key, 'name', 'x')
    expect(list.wikitext(0)).toBe(row('1', 'Mill').trimEnd())
    expect(list.wikitext(9)).toBe('')
    wiki.done()
  })

  test('that fails is told, and can be tried again', async () => {
    let answering = scripted({ ...first(1, text), error: new Error('offline') })
    const list = start({
      get: p => answering.get(p),
      post: p => answering.post(p),
      edit: p => answering.edit(p)
    })
    expect(list.status.value).toBe('loading')
    await list.ready
    expect(list.status.value).toBe('failed')
    expect(list.failure.value).toEqual({ code: undefined })
    answering = scripted(first(1, text))
    await list.reload()
    expect(list.status.value).toBe('ready')
    expect(list.failure.value).toBeNull()
  })

  test('that is overtaken by another does not overwrite it', async () => {
    const answers: ((answer: unknown) => void)[] = []
    const list = start({
      get: () => new Promise(resolve => answers.push(resolve)),
      post: () => Promise.reject(new Error('no post')),
      edit: () => Promise.reject(new Error('no edit'))
    })
    const second = list.reload()
    answers[1]!(answered([revision(2, listOf(row('1', 'Newer')))]))
    await second
    answers[0]!(answered([revision(1, text)]))
    await list.ready
    expect(names(list.rows.value)).toEqual(['Newer'])
    expect(list.status.value).toBe('ready')
  })
})

describe('changes', () => {
  test('a value set is a change, set back it is none', async () => {
    const { list, keys } = await opened()
    list.set(keys[0]!, 'name', 'Old mill')
    expect(list.changes.value).toEqual([
      { kind: 'set', row: 0, field: 'name', from: 'Mill', to: 'Old mill', source: { kind: 'person' } }
    ])
    expect(list.rows.value[0]!.changed).toEqual(new Set(['name']))
    expect(list.diff()).toBe(text.replace('Mill', 'Old mill'))
    list.set(keys[0]!, 'name', 'Mill ')
    expect(list.changes.value).toEqual([])
    expect(list.rows.value[0]!.changed.size).toBe(0)
  })

  test('many values are one action, taken back whole', async () => {
    const { list, keys } = await opened()
    list.set(keys[0]!, 'name', 'x')
    const writes = keys.map(key => ({ key, field: 'town', from: 'Sometown', to: 'Elsewhere' }))
    expect(list.setEach(writes)).toBe('done')
    expect(list.rows.value.map(r => r.values.get('town'))).toEqual(Array(3).fill('Elsewhere'))
    list.undo()
    expect(list.rows.value.map(r => r.values.get('town'))).toEqual(Array(3).fill('Sometown'))
    expect(names(list.rows.value)).toEqual(['x', 'Church', 'School'])
  })

  test.each([
    ['a value is no longer what it was', 'name', 'Mill'],
    ['a row is gone', 'gone', 'Church']
  ])('many values are not written at all where %s', async (_, field, from) => {
    const { list, keys } = await opened()
    if (field === 'gone') list.remove(keys[1]!)
    else list.set(keys[0]!, 'name', 'x')
    const writes = [
      { key: keys[2]!, field: 'name', from: 'School', to: 'b' },
      { key: field === 'gone' ? keys[1]! : keys[0]!, field: 'name', from, to: 'a' }
    ]
    const before = names(list.rows.value)
    expect(list.setEach(writes)).toBe('gone')
    expect(names(list.rows.value)).toEqual(before)
  })

  test('many values are not written into a row with broken markup', async () => {
    const { list, keys } = await opened(listOf(row('1', 'Mill'), '{{Row\n| ID = 2\n| stray\n}}\n'))
    const writes = [{ key: keys[1]!, field: 'name', from: '', to: 'a' }]
    expect(list.setEach(writes)).toBe('gone')
    expect(list.count.value).toBe(0)
  })

  test('what changes nothing is not an action', async () => {
    const { list, keys } = await opened()
    list.set(keys[0]!, 'name', 'x')
    list.set(keys[1]!, 'name', 'Church')
    list.move(keys[1]!, keys[0]!, 0)
    list.move(keys[2]!, null, 0)
    list.move(keys[0]!, 'start', 0)
    list.undo()
    expect(list.changes.value).toEqual([])
  })

  test('an added row is changed and dropped in its own add', async () => {
    const { list, keys } = await opened()
    const added = list.add(keys[0]!, 0)!
    expect(list.rows.value[1]).toMatchObject({ key: added, added: true, table: 0 })
    list.set(added, 'name', 'Bridge')
    list.set(added, 'ID', '4')
    expect(list.changes.value).toEqual([
      {
        kind: 'add',
        after: 0,
        table: 0,
        // In the order of the fields, not of the typing.
        values: [
          ['ID', '4'],
          ['name', 'Bridge']
        ],
        source: { kind: 'person' }
      }
    ])
    list.remove(added)
    expect(list.changes.value).toEqual([])
    list.undo()
    expect(names(list.rows.value)).toEqual(['Mill', 'Bridge', 'Church', 'School'])
  })

  test('a duplicate leaves the fields of one monument alone empty', async () => {
    const whole = row('1', 'Mill', '| item = Q101\n| picture = Mill.jpg\n| gallery = Mills\n')
    const { list, keys } = await opened(listOf(whole, row('2', 'Church')))
    const copy = list.duplicate(keys[0]!)
    expect(copy).toEqual({ kind: 'done', key: list.rows.value[1]!.key })
    expect([...list.rows.value[1]!.values]).toEqual([
      ['ID', ''],
      ['name', 'Mill'],
      ['town', 'Sometown'],
      ['item', ''],
      ['picture', ''],
      ['gallery', '']
    ])
  })

  test('a removed row goes with its other changes', async () => {
    const { list, keys } = await opened()
    list.set(keys[1]!, 'name', 'Chapel')
    list.remove(keys[1]!)
    expect(list.changes.value).toEqual([{ kind: 'delete', row: 1, source: { kind: 'person' } }])
    expect(names(list.rows.value)).toEqual(['Mill', 'School'])
    expect(list.original(1).get('name')).toBe('Church')
    list.set(keys[1]!, 'name', 'late')
    expect(list.changes.value).toHaveLength(1)
  })

  test('rows stand in the order that the saved page will have', async () => {
    const { list, keys } = await opened()
    const [mill, church, school] = keys as [number, number, number]
    const added = (after: number | 'start' | null, name: string): number => {
      const key = list.add(after, 0)!
      list.set(key, 'name', name)
      return key
    }
    added(mill, 'a')
    added(mill, 'b')
    const c = added(null, 'c')
    added(c, 'd')
    added('start', 'e')
    added('start', 'f')
    list.move(school, mill, 0)
    added(school, 'g')
    list.move(church, 'start', 0)
    added(church, 'h')
    list.move(c, school, 0)
    const expected = ['Church', 'h', 'f', 'e', 'Mill', 'School', 'c', 'g', 'b', 'a', 'd']
    expect(names(list.rows.value)).toEqual(expected)
    expect(namesIn(list.diff())).toEqual(expected)
    expect(list.findings.value.filter(found => found.stops)).toEqual([])
  })

  test('a move back to its place leaves no change', async () => {
    const { list, keys } = await opened()
    list.move(keys[2]!, 'start', 0)
    expect(list.rows.value[0]!.moved).toBe(true)
    list.move(keys[2]!, keys[1]!, 0)
    expect(list.changes.value).toEqual([])
  })

  test('a row stays the same object while nothing in it changes', async () => {
    const { list, keys } = await opened()
    const before = list.rows.value
    list.set(keys[1]!, 'name', 'Chapel')
    expect(list.rows.value[0]).toBe(before[0])
    expect(list.rows.value[1]).not.toBe(before[1])
    expect(list.rows.value[2]).toBe(before[2])
    const added = list.add(keys[0]!, 0)!
    const after = list.rows.value
    list.set(keys[2]!, 'name', 'Lyceum')
    expect(list.rows.value[1]).toBe(after[1])
    expect(list.rows.value[2]).toBe(after[2])
    list.move(added, null, 0)
    expect(list.rows.value.at(-1)).toBe(after[1])
  })
})

describe('several fields of a row', () => {
  test('set at once are one step of undo', async () => {
    const { list } = await opened()
    const key = list.rows.value[0]!.key
    list.setValues(key, [['name', 'Barn'], ['town', 'Elsewhere']])
    expect(list.changes.value).toHaveLength(2)
    list.undo()
    expect(list.changes.value).toEqual([])
    expect(list.canUndo.value).toBe(false)
  })
})

describe('undo', () => {
  test('is there to do only while a step of this reading is kept', async () => {
    const { list, keys } = await opened()
    expect(list.canUndo.value).toBe(false)
    list.set(keys[0]!, 'name', 'x')
    expect(list.canUndo.value).toBe(true)
    list.undo()
    expect(list.canUndo.value).toBe(false)
  })
})

describe('findings', () => {
  test('are those of the checks, with the known data passed in', async () => {
    const two = listOf(row('1', 'Mill', '| picture = No.jpg\n'), row('1', 'b'))
    const { list, keys } = await opened(two)
    expect(list.findings.value.map(f => f.kind)).toEqual(['id-twice', 'id-twice'])
    list.known.value = { missingFiles: new Set(['No.jpg']) }
    expect(list.findings.value[1]).toMatchObject({ row: keys[0], kind: 'file-missing' })
  })

  test('a refusal of a change stands at its row and field', async () => {
    const stray = listOf('{{Row|stray|ID=1|name=Mill}}\n')
    const { list, keys } = await opened(stray)
    list.set(keys[0]!, 'name', 'x')
    expect(list.findings.value).toContainEqual({
      row: keys[0],
      field: 'name',
      kind: 'change-refused',
      reason: 'wikitext',
      stops: true
    })
    expect(list.diff()).toBe(stray)
  })

  test('an unsafe value is found once, and a save with it asks nothing', async () => {
    const { list, keys, wiki } = await opened()
    list.set(keys[0]!, 'name', 'a|b')
    expect(list.findings.value.filter(f => f.stops)).toEqual([
      { row: keys[0], field: 'name', kind: 'value-unsafe', problem: 'pipe', stops: true }
    ])
    expect(await list.save('s')).toEqual({ kind: 'stopped' })
    wiki.done()
  })

  test('a refusal that names no change is of the whole page', async () => {
    // Without the first row the text after it reads as a heading, which moves the second.
    const page = `{{Head}}\n{{Row|ID=1}}== x ==\n{{Row|ID=2}}\n`
    // Not offered on the screen any more, so it is a change that the browser has kept.
    const storage = memory()
    const changes = [{ kind: 'delete', row: 0, source: { kind: 'person' } }]
    storage.setItem(key, JSON.stringify({ version: 1, revision: 1, held: [], changes }))
    const list = start(scripted(first(1, page)), storage)
    await list.ready
    expect(list.findings.value).toEqual([{ kind: 'change-refused', reason: 'wikitext', stops: true }])
  })
})

describe('the summary', () => {
  test('tells in the wiki’s words what was done', async () => {
    const { list, keys } = await opened()
    list.set(keys[0]!, 'name', 'x')
    list.set(keys[0]!, 'town', 'y')
    list.set(keys[1]!, 'ID', '9')
    list.remove(keys[2]!)
    list.set(list.add(null, 0)!, 'name', 'z')
    expect(list.summary()).toBe('name: 1, town: 1, ID: 1; new row; removed 3')
  })
})

describe('the stored changes', () => {
  test('are kept under the title and the revision, and come back', async () => {
    const { list, keys, storage } = await opened()
    list.set(keys[0]!, 'name', 'x')
    list.set(list.add(keys[0]!, 0)!, 'name', 'z')
    expect(JSON.parse(storage.getItem(key)!)).toMatchObject({ revision: 1 })
    const again = start(scripted(first(1, text)), storage)
    await again.ready
    expect(again.changes.value).toEqual(list.changes.value)
    expect(again.rows.value).toHaveLength(4)
  })

  test('of an older revision are reapplied from its text, read by its id', async () => {
    const { list, keys, storage } = await opened()
    list.set(keys[1]!, 'name', 'Chapel')
    const newer = listOf(row('0', 'Well'), row('1', 'Mill'), row('2', 'Church'), row('3', 'School'))
    const wiki = scripted(
      first(3, newer),
      byId(1, text),
      listing(1, 3, [1, 2, 3]),
      between([[2, text]])
    )
    const again = start(wiki, storage)
    await again.ready
    wiki.done()
    expect(again.changes.value).toMatchObject([{ kind: 'set', row: 2, to: 'Chapel' }])
    expect(again.versionsUnused.value).toBe(false)
    // Reading writes nothing: the record stays as it was until the person does something.
    expect(JSON.parse(storage.getItem(key)!)).toMatchObject({ revision: 1 })
    again.set(again.rows.value[0]!.key, 'name', 'Old well')
    expect(JSON.parse(storage.getItem(key)!)).toMatchObject({ revision: 3 })
  })

  const hidden = get({ ...content, revids: 1 }, answered([{ revid: 1, slots: { main: {} } }]))

  test('of an old revision that cannot be read are told beside the list, texts staying', async () => {
    const { list, keys, storage } = await opened()
    list.set(keys[1]!, 'name', 'Chapel')
    const draft = { text: 'half', sign: 0, from: row('1', 'Mill').trimEnd(), alone: true }
    list.keepDrafts([draft], true)
    const before = storage.getItem(key)
    const wiki = scripted(first(3, `${text}x`), hidden)
    const again = start(wiki, storage)
    await again.ready
    wiki.done()
    expect(again.status.value).toBe('ready')
    expect(again.failure.value).toBeNull()
    expect(again.storageFailed.value).toBe(false)
    const kept = { groups: [{ revision: 1, changes: list.changes.value }], rest: [] }
    expect(again.unapplied.value).toEqual([{ what: kept, newer: false }])
    expect(again.drafts.value).toEqual([draft])
    // Nothing is written by the reading: the revision may be readable another time.
    expect(storage.getItem(key)).toBe(before)
    again.set(again.rows.value[0]!.key, 'name', 'x')
    expect(JSON.parse(storage.getItem(key)!)).toMatchObject({ revision: 3, apart: [kept] })
    again.dropUnapplied(again.unapplied.value[0]!)
    expect(storage.getItem(key)).not.toContain('Chapel')
    expect(again.changes.value).toHaveLength(1)
  })

  test('stay as they are while the wiki does not answer, and are taken at the next try', async () => {
    const { list, keys, storage } = await opened()
    list.set(keys[1]!, 'name', 'Chapel')
    const before = storage.getItem(key)
    const newer = `${text}x`
    const silent = { ...byId(1, text), error: new Error('offline') }
    const wiki = scripted(
      first(3, newer),
      silent,
      first(3, newer),
      byId(1, text),
      listing(1, 3, [1, 3])
    )
    const again = start(wiki, storage)
    await again.ready
    expect(again.status.value).toBe('failed')
    expect(again.unapplied.value).toEqual([])
    expect(storage.getItem(key)).toBe(before)
    await again.reload()
    wiki.done()
    expect(again.changes.value).toMatchObject([{ to: 'Chapel' }])
  })

  test('keep what can be read beside a damaged text, and tell of it', async () => {
    const { list, keys, storage } = await opened()
    list.set(keys[1]!, 'name', 'Chapel')
    const draft = { text: 'half', sign: 0, from: row('1', 'Mill').trimEnd(), alone: true }
    const record = JSON.parse(storage.getItem(key)!)
    storage.setItem(key, JSON.stringify({ ...record, drafts: [{ text: 5 }, draft] }))
    const again = start(scripted(first(1, text)), storage)
    await again.ready
    expect(again.changes.value).toEqual(list.changes.value)
    expect(again.drafts.value).toEqual([draft])
    expect(again.storageFailed.value).toBe(false)
    expect(again.unapplied.value).toMatchObject([{ what: { rest: ['{"text":5}'] } }])
  })

  const taken = text.replace('Mill', 'x')

  test('whose change the page has already are removed by the reading that finds it', async () => {
    const closed = await opened()
    closed.list.set(closed.keys[0]!, 'name', 'x')
    const wiki = scripted(first(2, taken), byId(1, text), listing(1, 2, [1, 2]))
    const again = start(wiki, closed.storage)
    await again.ready
    wiki.done()
    expect(again.changes.value).toEqual([])
    expect(closed.storage.getItem(key)).toBeNull()

    const open = await opened(text, newest(2, taken), listing(1, 2, [1, 2]))
    open.list.set(open.keys[0]!, 'name', 'x')
    await open.list.reload()
    open.wiki.done()
    expect(open.storage.getItem(key)).toBeNull()
  })

  test('that another tab has written since they were read are not removed', async () => {
    const a = await opened()
    a.list.set(a.keys[0]!, 'name', 'x')
    const second = scripted(first(1, text), newest(2, taken), listing(1, 2, [1, 2]))
    const b = start(second, a.storage)
    await b.ready
    a.list.set(a.keys[1]!, 'name', 'y')
    const kept = a.storage.getItem(key)
    await b.reload()
    second.done()
    expect(b.changes.value).toEqual([])
    expect(a.storage.getItem(key)).toBe(kept)
  })

  test('of one tab are not removed by another that changed nothing', async () => {
    const newer = `${text}x`
    const a = await opened()
    const b = start(scripted(first(1, text), newest(2, newer)), a.storage)
    await b.ready
    a.list.set(a.keys[0]!, 'name', 'x')
    const kept = a.storage.getItem(key)
    await b.reload()
    expect(a.storage.getItem(key)).toBe(kept)
  })

  test('of one tab are not removed by another whose own write failed', async () => {
    let full = false
    const storage = memory()
    const filling: Storage = {
      ...storage,
      setItem: (name, value) => {
        if (full) throw new Error('the storage is full')
        storage.setItem(name, value)
      }
    }
    const theirs = listOf(row('1', 'Mill'), row('2', 'Chapel'), row('3', 'School'))
    const second = scripted(first(1, text), newest(2, theirs), listing(1, 2, [1, 2]))
    const b = start(second, filling)
    await b.ready
    const other = start(scripted(first(1, text)), filling)
    await other.ready
    other.set(other.rows.value[0]!.key, 'name', 'Water mill')
    const kept = storage.getItem(key)
    full = true
    b.set(b.rows.value[1]!.key, 'name', 'Chapel')
    expect(b.storageFailed.value).toBe(true)
    full = false
    await b.reload()
    second.done()
    expect(b.changes.value).toEqual([])
    expect(storage.getItem(key)).toBe(kept)
  })

  test('taken by a second tab are not written back over what the first did since', async () => {
    const a = await opened()
    a.list.set(a.keys[0]!, 'name', 'x')
    const second = scripted(first(1, text), newest(2, `${text}x`), listing(1, 2, [1, 2]))
    const b = start(second, a.storage)
    await b.ready
    a.list.set(a.keys[1]!, 'name', 'y')
    const kept = a.storage.getItem(key)
    await b.reload()
    second.done()
    expect(a.storage.getItem(key)).toBe(kept)
  })

  test('of another tab that are written over are told in this one, and can be dropped', async () => {
    const a = await opened()
    const b = start(scripted(first(1, text)), a.storage)
    await b.ready
    a.list.set(a.keys[0]!, 'name', 'x')
    b.set(b.rows.value[1]!.key, 'name', 'y')
    expect(b.unapplied.value).toMatchObject([{ what: { other: true } }])
    expect(b.unapplied.value[0]!.what.groups[0]!.changes).toMatchObject([{ row: 0, to: 'x' }])
    b.dropUnapplied(b.unapplied.value[0]!)
    expect(b.unapplied.value).toEqual([])
    b.set(b.rows.value[2]!.key, 'name', 'z')
    expect(b.unapplied.value).toEqual([])
    expect(a.storage.getItem(key)).not.toContain('"apart"')
  })

  test('that could not use the versions between tell it', async () => {
    const { list, keys, storage } = await opened()
    list.set(keys[1]!, 'name', 'Chapel')
    const wiki = scripted(first(3, `${text}x`), byId(1, text), listing(1, 3, [1, 2, 3], true))
    const again = start(wiki, storage)
    await again.ready
    wiki.done()
    expect(again.versionsUnused.value).toBe(true)
  })

  test.each([
    '{',
    '{"version":1,"revision":1,"changes":[{"kind":"delete","row":7,"source":{"kind":"person"}}],"held":[]}'
  ])('that are damaged or of rows the page lacks are kept and told: %s', async stored => {
    const storage = memory()
    storage.setItem(key, stored)
    const list = start(scripted(first(1, text)), storage)
    await list.ready
    expect(list.status.value).toBe('ready')
    expect(list.changes.value).toEqual([])
    expect(list.storageFailed.value).toBe(false)
    expect(list.unapplied.value).toHaveLength(1)
    expect(storage.getItem(key)).toBe(stored)
  })

  test('in a storage that throws are done without', async () => {
    const list = start(scripted(first(1, text)), memory({ broken: true }))
    await list.ready
    list.set(list.rows.value[0]!.key, 'name', 'x')
    expect(list.changes.value).toHaveLength(1)
    expect(list.storageFailed.value).toBe(true)
  })
})

describe('saving', () => {
  const sent = text.replace('Mill', 'x')

  async function changed(...more: Expected[]) {
    const opening = await opened(text, ...more)
    opening.list.set(opening.keys[0]!, 'name', 'x')
    return opening
  }

  test('reads the page again, and keeps nothing', async () => {
    const { list, storage, wiki } = await changed(latest(1), saved(1, sent), newest(11, sent))
    expect(await list.save('s')).toEqual({ kind: 'saved', revision: 11 })
    wiki.done()
    expect(list.outcome.value).toEqual({ kind: 'saved', revision: 11 })
    expect(list.changes.value).toEqual([])
    expect(list.revision.value?.id).toBe(11)
    expect(storage.getItem(key)).toBeNull()
  })

  test('over another edit is told', async () => {
    const { list } = await changed(latest(1), saved(1, sent, 5), newest(11, sent))
    expect(await list.save('s')).toEqual({ kind: 'saved', revision: 11, over: 5 })
  })

  test('twice at once is not done, and nothing changes meanwhile', async () => {
    const { list, keys, wiki } = await changed(latest(1), saved(1, sent), newest(11, sent))
    const first = list.save('s')
    expect(await list.save('s')).toEqual({ kind: 'busy' })
    list.set(keys[1]!, 'name', 'late')
    await list.reload()
    expect(await first).toEqual({ kind: 'saved', revision: 11 })
    wiki.done()
  })

  test('without changes asks nothing', async () => {
    const { list, wiki } = await opened()
    expect(await list.save('s')).toEqual({ kind: 'unchanged' })
    wiki.done()
  })

  test('over a page that moved on reapplies and does not save by itself', async () => {
    const newer = text.replace('School', 'Lyceum')
    const { list, wiki } = await changed(latest(2), newest(2, newer), listing(1, 2, [1, 2]))
    expect(await list.save('s')).toEqual({ kind: 'stale' })
    wiki.done()
    expect(names(list.rows.value)).toEqual(['x', 'Church', 'Lyceum'])
    expect(list.status.value).toBe('ready')
  })

  test('refused leaves the changes', async () => {
    const refusal = edit(editParams(1, sent), {
      edit: { result: 'Failure', code: 'spam', info: 'no' }
    })
    const { list, storage, wiki } = await changed(latest(1), refusal)
    expect(await list.save('s')).toEqual({ kind: 'refused', code: 'spam', message: 'no' })
    wiki.done()
    expect(list.changes.value).toHaveLength(1)
    expect(JSON.parse(storage.getItem(key)!)).not.toHaveProperty('sent')
  })

  test('that fails before the edit leaves the changes', async () => {
    const { list } = await changed({ ...latest(1), error: new Error('offline') })
    expect(await list.save('s')).toEqual({ kind: 'failed', code: undefined })
    expect(list.changes.value).toHaveLength(1)
    expect(list.status.value).toBe('ready')
  })

  const lost: Expected = { ...edit(editParams(1, sent), {}), error: new Error('timeout') }

  test('whose answer is lost keeps the changes, frozen, and sends nothing', async () => {
    const { list, keys, wiki } = await changed(latest(1), lost)
    expect(await list.save('s')).toEqual({ kind: 'unknown' })
    wiki.done()
    expect(list.uncertain.value).toBe(true)
    list.set(keys[1]!, 'name', 'late')
    list.undo()
    expect(list.changes.value).toHaveLength(1)
  })

  test('and had arrived is told as saved at the next save, without another edit', async () => {
    const { list, storage, wiki } = await changed(
      latest(1),
      lost,
      // The wiki trims the end of a page.
      newest(2, sent.trimEnd()),
      listing(1, 2, [1, 2])
    )
    await list.save('s')
    expect(await list.save('s')).toEqual({ kind: 'saved', revision: 2 })
    wiki.done()
    expect(list.changes.value).toEqual([])
    expect(list.uncertain.value).toBe(false)
    expect(storage.getItem(key)).toBeNull()
  })

  test('and had arrived under a later edit is told as saved after a new start', async () => {
    const { list, storage } = await changed(latest(1), lost)
    await list.save('s')
    const wiki = scripted(
      first(3, `${sent}later\n`),
      byId(1, text),
      listing(1, 3, [1, 2, 3]),
      between([[2, sent]])
    )
    const again = start(wiki, storage)
    await again.ready
    wiki.done()
    expect(again.outcome.value).toEqual({ kind: 'saved', revision: 3 })
    expect(again.changes.value).toEqual([])
  })

  test.each([
    ['the same revision', [newest(1, text)], 'not-arrived'],
    // Without an account it is not known whose the newer revision is.
    ['a newer one', [newest(2, `${text}x`), listing(1, 2, [1, 2])], 'unknown']
  ])('and settled by a reload is no longer the outcome: %s', async (_, reading, known) => {
    const { list, storage, wiki } = await changed(latest(1), lost, ...reading)
    await list.save('s')
    await list.reload()
    wiki.done()
    expect(list.outcome.value).toBeUndefined()
    expect(list.uncertain.value).toBe(false)
    expect(list.arrival.value).toBe(known)
    expect(JSON.parse(storage.getItem(key)!)).not.toHaveProperty('sent')
  })

  test('and the versions since cannot be had: that it may have arrived is told', async () => {
    const newer = text.replace('School', 'Lyceum')
    const { list, wiki } = await changed(
      latest(1),
      lost,
      newest(2, newer),
      listing(1, 2, [1, 2], true),
      latest(2),
      saved(2, newer.replace('Mill', 'x')),
      newest(12, newer.replace('Mill', 'x'))
    )
    await list.save('s')
    expect(await list.save('s')).toEqual({ kind: 'stale' })
    expect(list.uncertain.value).toBe(false)
    expect(list.arrival.value).toBe('unknown')
    const looked = { revision: 2, text: list.diff(), looked: true }
    await list.save('s', looked)
    expect(list.arrival.value).toBeUndefined()
    wiki.done()
  })

  test('and left in doubt is still so after the page is closed and opened', async () => {
    const newer = `${text}x`
    const { list, storage } = await changed(
      latest(1),
      lost,
      newest(2, newer),
      listing(1, 2, [1, 2])
    )
    await list.save('s')
    await list.reload()
    const again = scripted(first(2, newer))
    const reopened = start(again, storage)
    await reopened.ready
    again.done()
    expect(reopened.arrival.value).toBe('unknown')
  })

  test('and had not arrived is sent when the person saves again', async () => {
    const { list, wiki } = await changed(
      latest(1),
      lost,
      newest(1, text),
      latest(1),
      saved(1, sent),
      newest(11, sent)
    )
    await list.save('s')
    expect(await list.save('s')).toEqual({ kind: 'saved', revision: 11 })
    wiki.done()
  })

  test('that cannot be read after it is told as saved, and the page as not read', async () => {
    const unread = { ...newest(11, sent), error: new Error('offline') }
    const { list } = await changed(latest(1), saved(1, sent), unread)
    expect(await list.save('s')).toEqual({ kind: 'saved', revision: 11 })
    expect(list.status.value).toBe('failed')
    expect(list.rows.value).toEqual([])
  })
})

describe('conflicts', () => {
  /** The page moved on while the person had the changes that `make` makes. */
  async function conflicting(
    newer: string,
    make: (opening: Opened) => void,
    settings = config
  ) {
    const opening = await openedWith(settings, text, newest(2, newer), listing(1, 2, [1, 2]))
    make(opening)
    await opening.list.reload()
    opening.wiki.done()
    return opening.list
  }

  const theirs = text.replace('Mill', 'Windmill')
  const church = row('2', 'Church')
  const school = row('3', 'School')
  /** Two rows that are equally like the one the person changed. */
  const twins = listOf(row('1', 'Mill'), row('1', 'Mill'), church, school)
  /** One section made into two, so that the end of the old one is not sure. */
  const split = `== B ==\n{{Head}}\n${row('1', 'Mill')}== C ==\n{{Head}}\n${church}${school}`

  test('a value changed by both is mine or theirs, and save waits', async () => {
    const list = await conflicting(theirs, ({ list, keys }) => list.set(keys[0]!, 'name', 'x'))
    const [conflict] = list.conflicts.value
    expect(conflict).toMatchObject({ reason: 'value', now: 'Windmill', row: 0 })
    expect(conflict!.was.get('name')).toBe('Mill')
    expect(await list.save('s')).toEqual({ kind: 'conflicts' })
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'done' })
    expect(list.conflicts.value).toEqual([])
    expect(list.changes.value).toMatchObject([{ kind: 'set', from: 'Windmill', to: 'x' }])
    list.undo()
    expect(list.conflicts.value).toEqual([conflict])
    expect(list.resolve(conflict!, 'theirs')).toEqual({ kind: 'done' })
    expect(list.conflicts.value).toEqual([])
    expect(list.changes.value).toEqual([])
  })

  test('are kept, and come back after a new start', async () => {
    const opening = await opened(text, newest(2, theirs), listing(1, 2, [1, 2]))
    opening.list.set(opening.keys[0]!, 'name', 'x')
    await opening.list.reload()
    const wiki = scripted(first(2, theirs), byId(1, text), listing(1, 2, [1, 2]))
    const again = start(wiki, opening.storage)
    await again.ready
    wiki.done()
    expect(again.conflicts.value).toMatchObject([{ reason: 'value', now: 'Windmill' }])
  })

  test('with only conflicts left, no summary is proposed', async () => {
    const list = await conflicting(theirs, ({ list, keys }) => list.set(keys[0]!, 'name', 'x'))
    expect(list.changes.value).toEqual([])
    expect(list.summary()).toBe('')
  })

  /** The row of the Mill with a field written twice, which makes it unchangeable. */
  const broken = text.replace(row('1', 'Mill'), row('1', 'Mill', '| town = Other\n'))

  test('over a broken row is asked about once the row is mended, and not made by itself', async () => {
    const list = await conflicting(broken, ({ list, keys }) => list.set(keys[0]!, 'name', 'x'))
    const [conflict] = list.conflicts.value
    expect(conflict).toMatchObject({ reason: 'row-broken', row: 0 })
    const key = list.rows.value[0]!.key
    expect(list.rewrite(key, '', true)).toEqual({ kind: 'renumbers' })
    expect(list.rewrite(key, row('1', 'Mill').trimEnd())).toBe('done')
    expect(list.changes.value).toEqual([])
    const [asked] = list.conflicts.value
    expect(asked).toMatchObject({ reason: 'value', now: 'Mill', row: 0 })
    expect(list.resolve(asked!, 'mine')).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ kind: 'set', to: 'x' }])
    list.undo()
    list.undo()
    expect(list.conflicts.value).toEqual([conflict])
  })

  test.each([
    ['adds a table', (mill: string) => `${mill}== B ==\n{{Head}}`],
    ['takes the row away', () => '']
  ])('while changes wait, a mend that %s is refused', async (_, to) => {
    const list = await conflicting(broken, ({ list, keys }) => {
      list.set(keys[0]!, 'name', 'x')
      list.set(keys[1]!, 'name', 'y')
    })
    const before = list.conflicts.value
    const mill = row('1', 'Mill')
    expect(list.rewrite(list.rows.value[0]!.key, to(mill), true)).toEqual({ kind: 'renumbers' })
    expect(list.conflicts.value).toEqual(before)
  })

  /** The page keeps one row where the mended text starts, and yet the next one passes into it. */
  test('while changes wait, a mend that runs into the next row is refused', async () => {
    // Both rows are left open, the first by a template that takes what would close it.
    const open = (of: string): string => of.replace('}}\n', '')
    const mill = open(row('1', 'Mill').replace('| town', '{{x | town'))
    const newer = text.replace(row('1', 'Mill'), mill).replace(row('2', 'Church'), open(row('2', 'Church')))
    const list = await conflicting(newer, ({ list, keys }) => {
      list.set(keys[1]!, 'name', 'y')
      list.remove(keys[2]!)
    })
    const before = list.conflicts.value
    const ids = list.rows.value.map(r => r.values.get('ID'))
    expect(list.rewrite(list.rows.value[0]!.key, `${mill}}}`, true)).toEqual({ kind: 'renumbers' })
    expect(list.conflicts.value).toEqual(before)
    expect(list.rows.value.map(r => r.values.get('ID'))).toEqual(ids)
  })

  test('while changes wait, a comment left open is mended once they are given up', async () => {
    const newer = text.replace('| name = Mill\n', '| name = Mill\n<!-- ')
    const list = await conflicting(newer, ({ list, keys }) => list.set(keys[0]!, 'name', 'x'))
    const key = list.rows.value[0]!.key
    const mended = row('1', 'Mill') + church + school.trimEnd()
    expect(list.conflicts.value).toMatchObject([{ reason: 'row-broken' }])
    expect(list.rewrite(key, mended)).toEqual({ kind: 'renumbers' })
    expect(list.resolve(list.conflicts.value[0]!, 'theirs')).toEqual({ kind: 'done' })
    expect(list.rewrite(key, mended, true)).toBe('done')
    expect(list.rows.value).toHaveLength(3)
  })

  test('say what the row holds after the person has mended it', async () => {
    const list = await conflicting(theirs, ({ list, keys }) => list.set(keys[0]!, 'name', 'x'))
    const mended = row('1', 'Sawmill').trimEnd()
    expect(list.rewrite(list.rows.value[0]!.key, mended)).toBe('done')
    const [asked] = list.conflicts.value
    expect(asked).toMatchObject({ reason: 'value', now: 'Sawmill', mine: { from: 'Sawmill' } })
    expect(list.resolve(asked!, 'mine')).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ from: 'Sawmill', to: 'x' }])
  })

  test('that are answered together are one step of undo', async () => {
    const both = text.replace('Mill', 'Windmill').replace('Church', 'Windmill')
    const list = await conflicting(both, ({ list, keys }) =>
      list.setValues(keys[0]!, [['name', 'x']]) ?? list.set(keys[1]!, 'name', 'x')
    )
    const all = list.conflicts.value
    expect(all).toHaveLength(2)
    expect(list.resolveAll(all, 'mine')).toEqual({ kind: 'done' })
    expect(list.conflicts.value).toEqual([])
    expect(list.changes.value).toHaveLength(2)
    list.undo()
    expect(list.conflicts.value).toEqual(all)
    expect(list.changes.value).toEqual([])
  })

  test('a row that may be one of several is asked for first', async () => {
    const list = await conflicting(twins, ({ list, keys }) => list.set(keys[0]!, 'name', 'x'))
    const [conflict] = list.conflicts.value
    expect(conflict).toMatchObject({ reason: 'which-row' })
    const candidates = conflict!.candidates!
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'needs-row', candidates })
    expect(list.resolve(conflict!, 'mine', { row: 3 })).toEqual({ kind: 'needs-row', candidates })
    expect(list.changes.value).toEqual([])
    expect(list.resolve(conflict!, 'mine', { row: candidates[1]! })).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ kind: 'set', row: candidates[1], to: 'x' }])
  })

  test('a moved row in doubt is chosen, then its place', async () => {
    const list = await conflicting(twins, ({ list, keys }) => list.move(keys[0]!, null, 0))
    const [conflict] = list.conflicts.value
    const at = conflict!.candidates![0]!
    expect(list.resolve(conflict!, 'mine', { row: at })).toEqual({
      kind: 'needs-place',
      tables: [0]
    })
    const [next] = list.conflicts.value
    expect(next).toMatchObject({ reason: 'which-section', row: at })
    expect(list.resolve(next!, 'mine', { after: null, table: 0 })).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ kind: 'move', row: at, after: null }])
  })

  test('a row to add after one in doubt is given that row', async () => {
    const list = await conflicting(twins, ({ list, keys }) =>
      list.set(list.add(keys[0]!, 0)!, 'name', 'New')
    )
    const [conflict] = list.conflicts.value
    const at = conflict!.candidates![0]!
    expect(list.resolve(conflict!, 'mine', { row: at })).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ kind: 'add', after: at, table: 0 }])
  })

  test('a row whose section is not sure is given a place', async () => {
    const list = await conflicting(split, ({ list }) =>
      list.set(list.add(null, 0)!, 'name', 'New')
    )
    const [conflict] = list.conflicts.value
    expect(conflict).toMatchObject({ reason: 'which-section', tables: [0, 1] })
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'needs-place', tables: [0, 1] })
    expect(list.resolve(conflict!, 'mine', { after: null, table: 1 })).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ kind: 'add', after: null, table: 1 }])
    expect(list.rows.value.at(-1)).toMatchObject({ added: true, table: 1 })
  })

  test('a choice that the page refuses leaves the conflict open', async () => {
    // A row in a heading takes no row beside it, which shows only when the page is read back.
    const newer = `${split}== {{Row|ID=4|name=Sign}} ==\n`
    const list = await conflicting(newer, ({ list }) =>
      list.set(list.add(null, 0)!, 'name', 'New')
    )
    const [conflict] = list.conflicts.value
    expect(conflict!.tables).toEqual([0, 1, 2])
    expect(list.resolve(conflict!, 'mine', { after: null, table: 2 })).toEqual({
      kind: 'refused',
      reason: 'wikitext'
    })
    expect(list.conflicts.value).toEqual([conflict])
    expect(list.changes.value).toEqual([])
    list.undo()
    expect(list.conflicts.value).toEqual([conflict])
  })

  test('a change taken without a question that the page refuses is a finding', async () => {
    const newer = `{{Head}}\n== {{Row|ID=1|name=Mill|town=Sometown}} ==\n${church}${school}`
    const list = await conflicting(newer, ({ list, keys }) =>
      list.set(list.add(keys[0]!, 0)!, 'name', 'New')
    )
    expect(list.conflicts.value).toEqual([])
    // The refusal names no change here, so it is of the whole page.
    expect(list.findings.value).toContainEqual({
      kind: 'change-refused',
      reason: 'wikitext',
      stops: true
    })
  })

  test('a row added after one that went is given a place', async () => {
    const list = await conflicting(listOf(row('1', 'Mill'), school), ({ list, keys }) =>
      list.set(list.add(keys[1]!, 0)!, 'name', 'Bridge')
    )
    const [conflict] = list.conflicts.value
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'needs-place', tables: [0] })
    expect(list.resolve(conflict!, 'mine', { after: null, table: 0 })).toEqual({ kind: 'done' })
    expect(names(list.rows.value)).toEqual(['Mill', 'School', 'Bridge'])
  })

  test('an added row whose id is taken and whose section is not sure keeps its id', async () => {
    const taken = `== B ==\n{{Head}}\n${row('1', 'Mill')}== C ==\n{{Head}}\n${church}${school}${row('4', 'Sign')}`
    const list = await conflicting(taken, ({ list }) => list.set(list.add(null, 0)!, 'ID', '4'))
    const [conflict] = list.conflicts.value
    expect(conflict).toMatchObject({ reason: 'id-taken', tables: [0, 1] })
    expect(list.resolve(conflict!, 'mine', { after: null, table: 0 })).toEqual({ kind: 'done' })
    expect(list.findings.value.map(f => f.kind)).toEqual(['id-twice', 'id-twice'])
  })

  test('a row added after one in doubt may be given a table instead of a row', async () => {
    const list = await conflicting(twins, ({ list, keys }) =>
      list.set(list.add(keys[0]!, 0)!, 'name', 'New')
    )
    const [conflict] = list.conflicts.value
    const { candidates, tables } = conflict!
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'needs-place', tables, candidates })
    expect(list.resolve(conflict!, 'mine', { after: null, table: 0 })).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ kind: 'add', after: null, table: 0 }])
  })

  /** Ids of one form, so that rows with the same id are not taken for rows without one. */
  const numbered = { ...config, idPattern: '^[0-9]+$' }
  /** As `twins`, after a third row of that id which cannot be changed. */
  const brokenTwin = listOf(
    row('1', 'Mill', '| town = Elsewhere\n'),
    row('1', 'Mill'),
    row('1', 'Mill'),
    church,
    school
  )

  test.each([
    ['set', ({ list, keys }: Opened) => list.set(keys[0]!, 'name', 'x')],
    ['delete', ({ list, keys }: Opened) => list.remove(keys[0]!)]
  ])('a %s of a row that has a broken twin asks for the row', async (kind, make) => {
    const list = await conflicting(brokenTwin, make, numbered)
    const [conflict] = list.conflicts.value
    expect(conflict).toMatchObject({ reason: 'which-row', row: 0, candidates: [1, 2] })
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'needs-row', candidates: [1, 2] })
    expect(list.resolve(conflict!, 'mine', { row: 2 })).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ kind, row: 2 }])
  })

  test('a move of a row that has a broken twin asks for the row, then the place', async () => {
    const move = ({ list, keys }: Opened): void => list.move(keys[0]!, null, 0)
    const list = await conflicting(brokenTwin, move, numbered)
    const [conflict] = list.conflicts.value
    expect(conflict).toMatchObject({ reason: 'which-row', row: 0 })
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'needs-row', candidates: [1, 2] })
    // A place is no answer while the row is not known.
    expect(list.resolve(conflict!, 'mine', { after: null, table: 0 })).toEqual({
      kind: 'needs-row',
      candidates: [1, 2]
    })
    expect(list.resolve(conflict!, 'mine', { row: 1 })).toEqual({
      kind: 'needs-place',
      tables: [0]
    })
    const [placing] = list.conflicts.value
    expect(placing).toMatchObject({ reason: 'which-section', row: 1 })
    expect(list.resolve(placing!, 'mine', { after: null, table: 0 })).toEqual({ kind: 'done' })
    expect(list.changes.value).toMatchObject([{ kind: 'move', row: 1, after: null }])
  })

  test('removing a row frees what waited for it, not what waits for those', async () => {
    const list = await conflicting(text.replace('ID = 1', 'ID = 5'), ({ list, keys }) => {
      list.set(keys[0]!, 'ID', '9')
      list.set(keys[1]!, 'ID', '1')
      list.set(keys[2]!, 'ID', '2')
    })
    const [first, second, third] = list.conflicts.value
    expect(second!.because).toBe(first!.change)
    expect(third!.because).toBe(second!.change)
    list.remove(list.rows.value[0]!.key)
    expect(list.resolve(first!, 'mine', { row: 0 })).toEqual({ kind: 'removed' })
    const [freed, waiting] = list.conflicts.value
    expect(freed!.because).toBeUndefined()
    expect(waiting!.because).toBe(freed!.change)
    expect(list.resolve(waiting!, 'mine')).toEqual({ kind: 'waits', for: freed!.change })
  })

  const house = (id: string, name: string, town: string): string =>
    `{{Row\n| ID = ${id}\n| name = ${name}\n| town = ${town}\n}}\n`
  const renameAndMove = (list: Opened['list'], key: number, name: string): void => {
    list.set(key, 'name', name)
    list.set(key, 'town', `${name} town`)
  }
  const valuesAsked = (list: Opened['list']) =>
    list.conflicts.value.map(c => [c.reason, c.now])

  test('choosing a row overwrites no value that was not asked about', async () => {
    // Renumbered, renamed and in another town.
    const newer = listOf(row('1', 'Mill'), house('9', 'Barn', 'Elsewhere'), school)
    const list = await conflicting(newer, ({ list, keys }) => renameAndMove(list, keys[1]!, 'x'))
    const [conflict] = list.conflicts.value
    expect(list.resolve(conflict!, 'mine', { row: 1 })).toMatchObject({ kind: 'done' })
    expect(list.changes.value).toEqual([])
    expect(valuesAsked(list)).toEqual([
      ['value', 'Barn'],
      ['value', 'Elsewhere']
    ])
    list.undo()
    expect(list.conflicts.value.map(c => c.reason)).toEqual([conflict!.reason, conflict!.reason])
  })

  test('the same row chosen for two rows keeps the values of the first', async () => {
    const newer = listOf(row('1', 'Mill'), house('9', 'Barn', 'Elsewhere'))
    const list = await conflicting(newer, ({ list, keys }) => {
      renameAndMove(list, keys[1]!, 'x')
      renameAndMove(list, keys[2]!, 'y')
    })
    const choose = (at: number) => list.resolve(list.conflicts.value[at]!, 'mine', { row: 1 })
    choose(0)
    // The two of the second row are the ones still asking which row they are of.
    choose(2)
    expect(list.changes.value).toEqual([])
    const [xName, xTown, yName] = list.conflicts.value
    list.resolve(xName!, 'mine')
    list.resolve(xTown!, 'mine')
    // Asked over 'Barn', which is no longer what the row has.
    expect(list.resolve(yName!, 'mine')).toMatchObject({ kind: 'done', stayed: [yName!.change] })
    expect(list.changes.value).toMatchObject([{ to: 'x' }, { to: 'x town' }])
    expect(list.conflicts.value.find(c => c.change === yName!.change)).toMatchObject({
      reason: 'value',
      now: 'x'
    })
  })

  test('a value for a row removed meanwhile is not made, and the removal stands', async () => {
    const list = await conflicting(theirs, ({ list, keys }) => list.set(keys[0]!, 'name', 'x'))
    const [conflict] = list.conflicts.value
    list.remove(list.rows.value[0]!.key)
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'removed' })
    expect(list.conflicts.value).toEqual([])
    expect(list.changes.value).toMatchObject([{ kind: 'delete', row: 0 }])
  })

  test('a move of a row removed meanwhile is not made either', async () => {
    const list = await conflicting(split, ({ list, keys }) => list.move(keys[0]!, null, 0))
    const [conflict] = list.conflicts.value
    list.remove(list.rows.value[0]!.key)
    expect(list.resolve(conflict!, 'mine', { after: null, table: 1 })).toEqual({ kind: 'removed' })
    expect(list.changes.value).toMatchObject([{ kind: 'delete', row: 0 }])
  })

  test('a row that is gone cannot be insisted on', async () => {
    const list = await conflicting(listOf(church, school), ({ list, keys }) =>
      list.set(keys[0]!, 'name', 'x')
    )
    const [conflict] = list.conflicts.value
    expect(conflict).toMatchObject({ reason: 'row-gone' })
    expect(list.resolve(conflict!, 'mine')).toEqual({ kind: 'impossible' })
    expect(list.conflicts.value).toHaveLength(1)
  })

  test.each(['mine', 'theirs'] as const)('what waits for one is settled with it: %s', async side => {
    // The id of the deleted row is given to another, which waits since the delete is in conflict.
    const list = await conflicting(text.replace('School', 'Lyceum'), ({ list, keys }) => {
      list.remove(keys[2]!)
      list.set(keys[0]!, 'ID', '3')
    })
    const [first, second] = list.conflicts.value
    expect(second!.because).toBe(first!.change)
    expect(list.resolve(second!, 'mine')).toEqual({ kind: 'waits', for: first!.change })
    expect(list.resolve(first!, side)).toEqual({ kind: 'done' })
    expect(list.conflicts.value).toEqual([])
    expect(list.changes.value.map(c => c.kind).sort()).toEqual(
      side === 'mine' ? ['delete', 'set'] : []
    )
  })
})

describe('the person’s own wikitext of a row', () => {
  const rows = [1, 2, 3, 4].map(n => row(String(n), `Name ${n}`))
  const page = listOf(...rows)
  const own = (n: number): string => rows[n]!.trimEnd()

  test('is taken when the other rows stay as they were', async () => {
    const { list, keys } = await opened(page)
    expect(list.rewrite(keys[1]!, own(1).replace('Name 2', 'Barn'))).toBe('done')
    expect(names(list.rows.value)).toEqual(['Name 1', 'Barn', 'Name 3', 'Name 4'])
    expect(list.summary()).toBe('markup mended')
  })

  test('that would hide other rows is refused, with which they are', async () => {
    const { list, keys } = await opened(page)
    const made = list.rewrite(keys[1]!, `${own(1)}<!--`)
    expect(made).toEqual({ kind: 'harms', rows: [3, 4], around: true })
    expect(list.count.value).toBe(0)
  })

  test.each([
    ['nothing', '', 0],
    ['two rows', `${own(1)}\n${own(1)}`, 2]
  ])('that leaves %s of the row is asked about first', async (_, to, count) => {
    const { list, keys } = await opened(page)
    expect(list.rewrite(keys[1]!, to)).toEqual({ kind: 'splits', count })
    expect(list.count.value).toBe(0)
    expect(list.rewrite(keys[1]!, to, true)).toBe('done')
    expect(list.rows.value).toHaveLength(3 + count)
  })

  test('that removes the row is told in the summary', async () => {
    const { list, keys } = await opened(page)
    list.rewrite(keys[1]!, '', true)
    expect(list.summary()).toBe('removed 2')
  })
})

describe('rows hidden inside a row', () => {
  const held = listOf(
    row('1', 'Mill<ref name="x">'),
    row('2', 'Church'),
    row('3', 'School<ref>a</ref>')
  )

  test('a change of the holder is refused and stops the save', async () => {
    const { list, keys } = await opened(held)
    list.set(keys[0]!, 'name', 'Barn')
    expect(list.findings.value).toContainEqual(
      expect.objectContaining({ kind: 'change-refused', reason: 'held', stops: true })
    )
    expect(list.diff()).toBe(held)
  })

  test('the holder is not duplicated, which would write its rows twice', async () => {
    const { list, keys } = await opened(held)
    expect(list.duplicate(keys[0]!)).toEqual({ kind: 'held', count: 2 })
    expect(list.count.value).toBe(0)
  })

  test('wikitext without them is not taken', async () => {
    const { list, keys } = await opened(held)
    expect(list.rows.value[0]!.locked).toEqual({ rows: expect.any(Array) })
    const without = row('1', 'Mill').trimEnd()
    expect(list.rewrite(keys[0]!, without, true)).toEqual({ kind: 'held', count: 2 })
    expect(list.count.value).toBe(0)
  })
})

describe('a mend whose place is gone', () => {
  const broken = listOf(row('1', 'Mill'), row('2', 'Church'))
  const moved = listOf(row('1', 'Mill'), row('2', 'Chapel'))

  test('is kept with its text until it is dismissed', async () => {
    const { list, keys, storage, wiki } = await opened(broken, newest(2, moved), listing(1, 2, [1, 2]))
    const mine = list.wikitext(1).replace('Church', 'Barn')
    list.rewrite(keys[1]!, mine)
    await list.reload()
    expect(list.lost.value).toEqual([expect.objectContaining({ to: mine })])
    expect(storage.getItem(key)).toContain('Barn')
    wiki.done()

    const again = start(scripted(first(2, moved)), storage)
    await again.ready
    expect(again.lost.value).toHaveLength(1)
    again.dismiss(again.lost.value[0]!)
    expect(again.lost.value).toEqual([])
    expect(storage.getItem(key)).toBeNull()
  })
})

describe('many fixes at once', () => {
  const twice = '{{Row\n| ID = 1\n| name = a\n| name = a\n| ID = 1\n}}\n'
  const safe = (list: Opened['list']) =>
    list.findings.value.flatMap(finding => list.offers(finding).filter(o => o.fix.safe))

  test('make those whose pieces only touch', async () => {
    const { list } = await opened(`== A ==\n{{Head}}\n${twice}`)
    expect(safe(list)).toHaveLength(2)
    expect(list.apply(safe(list))).toBe('done')
    expect(list.findings.value.filter(f => f.sign)).toEqual([])
  })

  test('tell which of them are left for later', async () => {
    const { list } = await opened(`== A ==\n{{Head}}\n${twice}`)
    const [first] = safe(list)
    expect(list.apply([first!, first!])).toEqual({ kind: 'left', offers: [first] })
  })
})

test('while the page is read again after a save, no change is counted', async () => {
  const sent = text.replace('Mill', 'x')
  const { list, keys } = await opened(text, latest(1), saved(1, sent), newest(11, sent))
  list.set(keys[0]!, 'name', 'x')
  const counted: number[] = []
  const stop = watch(list.status, status => status === 'loading' && counted.push(list.count.value), {
    flush: 'sync'
  })
  await list.save('s')
  stop()
  expect(counted).toEqual([0])
})

describe('a save of what was shown', () => {
  const sent = text.replace('Mill', 'x')
  const changed = async (settings = config, ...more: Expected[]) => {
    const opening = await openedWith(settings, text, ...more)
    opening.list.set(opening.keys[0]!, 'name', 'x')
    return opening
  }

  test('sends it, with the tag and the link in the summary and the account asserted', async () => {
    const settings = { ...config, summaryTag: '#tag', summaryLink: '[[L]]', changeTag: 'lists' }
    const params = {
      ...editParams(1, sent),
      summary: 's #tag [[L]]',
      assertuser: 'ExampleUser',
      tags: 'lists'
    }
    const { list, wiki } = await changed(
      settings,
      latest(1),
      edit(params, { edit: { result: 'Success', oldrevid: 1, newrevid: 11 } }),
      newest(11, sent)
    )
    const shown = { revision: 1, text: list.diff(), account: 'ExampleUser' }
    expect(await list.save('s', shown)).toEqual({ kind: 'saved', revision: 11 })
    wiki.done()
  })

  test.each([
    ['text', { revision: 1, text: 'another' }],
    ['revision', { revision: 2, text: sent }]
  ])('sends nothing when the %s is another now', async (_, shown) => {
    const { list, wiki } = await changed()
    expect(await list.save('s', shown)).toEqual({ kind: 'changed' })
    wiki.done()
  })
})

describe('a new row with nothing in it', () => {
  test('stays on the screen and is no change', async () => {
    const { list, keys } = await opened()
    const made = list.add(keys[0]!, 0)!
    expect(list.rows.value.map(r => r.key)).toEqual([keys[0], made, keys[1], keys[2]])
    expect([...list.blank.value]).toEqual([made])
    expect(list.changes.value).toEqual([])
    expect(list.count.value).toBe(0)
    expect(list.diff()).toBe(text)
    expect(list.summary()).toBe('')
    expect(list.canUndo.value).toBe(true)
  })

  test('counts once something is written, and no more once that is emptied', async () => {
    const { list, keys } = await opened()
    const made = list.add(keys[0]!, 0)!
    list.set(made, 'name', 'Barn')
    expect(list.count.value).toBe(1)
    expect(list.blank.value.size).toBe(0)
    expect(list.diff()).toContain('| name = Barn')
    list.set(made, 'name', ' ')
    expect(list.count.value).toBe(0)
    expect(list.diff()).toBe(text)
  })

  test('is left out of a save of other changes', async () => {
    const sent = text.replace('Mill', 'Old mill')
    const { list, keys, wiki } = await opened(
      text,
      latest(1),
      saved(1, sent),
      newest(11, sent)
    )
    list.add(keys[0]!, 0)
    list.set(keys[0]!, 'name', 'Old mill')
    expect(list.count.value).toBe(1)
    expect(await list.save('s')).toMatchObject({ kind: 'saved' })
    expect(names(list.rows.value)).toEqual(['Old mill', 'Church', 'School'])
    wiki.done()
  })

  test('is not kept by the browser, nor taken from what an older version kept', async () => {
    const { list, keys, storage } = await opened()
    list.add(keys[0]!, 0)
    list.set(keys[0]!, 'name', 'Old mill')
    const kept = JSON.parse(storage.getItem(key)!) as { changes: { kind: string }[] }
    expect(kept.changes.map(change => change.kind)).toEqual(['set'])
    const old = { kind: 'add', after: 0, table: 0, values: [], source: { kind: 'person' } }
    storage.setItem(key, JSON.stringify({ ...kept, changes: [...kept.changes, old] }))
    const again = start(scripted(first(1, text)), storage)
    await again.ready
    expect(names(again.rows.value)).toEqual(['Old mill', 'Church', 'School'])
  })

  test('that an older version kept with a move past it makes no move', async () => {
    const { list, keys, storage } = await opened()
    list.set(keys[0]!, 'name', 'Old mill')
    const kept = JSON.parse(storage.getItem(key)!) as { changes: unknown[] }
    const source = { kind: 'person' }
    const old = [
      { kind: 'add', after: 0, table: 0, values: [], source },
      { kind: 'move', row: 0, after: 0, table: 0, source }
    ]
    storage.setItem(key, JSON.stringify({ ...kept, changes: old }))
    const again = start(scripted(first(1, text)), storage)
    await again.ready
    expect(again.count.value).toBe(0)
    expect(again.diff()).toBe(text)
  })

  test('that another row was moved past makes no move', async () => {
    const { list, keys } = await opened()
    list.add(keys[0]!, 0)
    list.moveBy(keys[0]!, 'down')
    expect(list.count.value).toBe(0)
    expect(list.diff()).toBe(text)
    list.moveBy(keys[0]!, 'down')
    expect(list.count.value).toBe(1)
    expect(namesIn(list.diff())).toEqual(['Church', 'Mill', 'School'])
  })
})
