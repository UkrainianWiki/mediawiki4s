// Fixes and the person's own wikitext, as changes of the page like any other.
import { describe, expect, test } from 'vitest'

import { listConfig } from '../../config/lists.ts'
import { memoryWiki } from '../testing/memory.ts'
import { memory } from './testing.ts'
import { useList, type Offer } from './useList.ts'

const config = listConfig({
  country: 'xx',
  lang: 'en',
  project: 'wikipedia',
  rowTemplate: 'Row',
  headerTemplate: 'Head',
  primkey: 'id',
  fields: [
    { source: 'ID', dest: 'id' },
    { source: 'name' },
    { source: 'town' },
    { source: 'picture', dest: 'image' }
  ]
})

const title = 'List'
const row = (id: string, name: string, more = ''): string =>
  `{{Row\n| ID = ${id}\n| name = ${name}\n| town = T\n${more}}}\n`
const listOf = (...rows: string[]): string => `{{Head}}\n${rows.join('')}|}\n`
const doubled = (id: string): string => row(id, 'Mill', '| name = Mill\n')

async function open(text: string, storage: Storage = memory(), wiki = memoryWiki({ [title]: text })) {
  const list = useList({ list: wiki, commons: wiki, wikidata: wiki }, config, title, storage)
  await list.ready
  const offers = (at: number): Offer[] => {
    const { key } = list.rows.value[at]!
    return list.findings.value
      .filter(finding => finding.row === key && finding.sign)
      .flatMap(finding => list.offers(finding))
  }
  const safe = (): Offer[] =>
    list.rows.value.flatMap((_, at) => offers(at).filter(offer => offer.fix.safe).slice(0, 1))
  return { list, wiki, offers, safe }
}

const two = listOf(row('1', 'Church'), doubled('2'), row('3', 'School'))

describe('a fix', () => {
  test('is a change: counted, in the text to save, and undone in one step', async () => {
    const { list, offers } = await open(two)
    expect(list.rows.value[1]!.problem).toBe('duplicate-param')
    const [offer] = offers(1)
    expect(offer!.fix.safe).toBe(true)
    const keys = list.rows.value.map(one => one.key)
    expect(list.apply([offer!])).toBe('done')
    expect(list.count.value).toBe(1)
    expect(list.rows.value.map(one => one.key)).toEqual(keys)
    expect(list.rows.value[1]).toMatchObject({ mended: true })
    expect(list.rows.value[1]!.problem).toBeUndefined()
    expect(list.diff()).toBe(listOf(row('1', 'Church'), row('2', 'Mill'), row('3', 'School')))
    expect(list.summary()).toBe('markup mended')
    list.undo()
    expect(list.count.value).toBe(0)
    expect(list.diff()).toBe(two)
    expect(list.rows.value[1]!.problem).toBe('duplicate-param')
  })

  test('goes with the person’s changes of other rows, and of its own row afterwards', async () => {
    const { list, offers } = await open(two)
    const [first, second] = list.rows.value
    list.set(first!.key, 'name', 'Chapel')
    list.apply(offers(1).slice(0, 1))
    list.set(second!.key, 'town', 'U')
    list.set(list.add(second!.key, 0)!, 'name', 'Barn')
    expect(list.diff()).toContain('Chapel')
    expect(list.diff()).toContain('| name = Mill\n| town = U')
    expect(list.count.value).toBe(4)
  })

  test('that reveals rows gives them keys of their own', async () => {
    const swallowing = listOf(row('1', 'a<ref>'), row('2', 'b</ref>'), row('3', 'c'))
    const { list, offers } = await open(swallowing)
    const keys = list.rows.value.map(one => one.key)
    const close = offers(0).find(offer => offer.fix.kind === 'close')!
    expect(list.apply([close])).toBe('done')
    expect(list.rows.value).toHaveLength(3)
    expect(list.rows.value[0]!.key).toBe(keys[0])
    expect(list.rows.value[2]!.key).toBe(keys[1])
    expect(new Set(list.rows.value.map(one => one.key)).size).toBe(3)
  })

  test('of a page that is no longer held is not taken', async () => {
    const { list, offers } = await open(listOf(doubled('1'), doubled('2')))
    const [stale] = offers(1)
    list.apply(offers(0).slice(0, 1))
    expect(list.apply([stale!])).toBe('gone')
    expect(list.count.value).toBe(1)
  })

  test('of a value that the person has typed sets the value', async () => {
    const { list, offers } = await open(listOf(row('1', 'a')))
    list.set(list.rows.value[0]!.key, 'picture', 'x.jpg|thumb')
    expect(list.apply(offers(0).slice(0, 1))).toBe('done')
    expect(list.rows.value[0]!.values.get('picture')).toBe('x.jpg')
    expect(list.diff()).toContain('| picture = x.jpg\n')
  })

  test('many at once are one step', async () => {
    const page = listOf(doubled('1'), row('2', 'b', '| picture = x.jpg|thumb\n'), doubled('3'))
    const { list, safe } = await open(page)
    expect(safe()).toHaveLength(3)
    expect(list.apply(safe())).toBe('done')
    expect(list.diff()).toBe(listOf(row('1', 'Mill'), row('2', 'b', '| picture = x.jpg\n'), row('3', 'Mill')))
    list.undo()
    expect(list.diff()).toBe(page)
  })
})

describe('the person’s own wikitext', () => {
  test('takes the place of the row, as one step', async () => {
    const { list } = await open(two)
    const { key, row: at } = list.rows.value[1]!
    const mine = row('2', 'Windmill').trimEnd()
    expect(list.rewrite(key, mine)).toBe('done')
    expect(list.rows.value[1]!.values.get('name')).toBe('Windmill')
    expect(list.wikitext(at!)).toBe(mine)
    expect(list.rows.value[1]!.changed).toContain('name')
    list.undo()
    expect(list.diff()).toBe(two)
  })
})

describe('a fix is kept', () => {
  test('in the browser, and made again on a newer page that still has its place', async () => {
    const storage = memory()
    const first = await open(two, storage)
    first.list.apply(first.offers(1).slice(0, 1))

    const wiki = memoryWiki({ [title]: two })
    const again = await open(two, storage, wiki)
    expect(again.list.count.value).toBe(1)
    expect(again.list.rows.value[1]!.problem).toBeUndefined()

    wiki.change(title, text => `New text.\n${text.replace('Church', 'Chapel')}`)
    await again.list.reload()
    expect(again.list.count.value).toBe(1)
    expect(again.list.lost.value).toEqual([])
    expect(again.list.diff()).toBe(
      `New text.\n${listOf(row('1', 'Chapel'), row('2', 'Mill'), row('3', 'School'))}`
    )
  })

  test('and told as lost where its place is gone', async () => {
    const { list, wiki, offers } = await open(two)
    list.apply(offers(1).slice(0, 1))
    wiki.change(title, text => text.replace('| name = Mill\n| town', '| name = Barn\n| town'))
    await list.reload()
    expect(list.count.value).toBe(0)
    expect(list.lost.value).toHaveLength(1)
  })

  test('not where the newer page has it already', async () => {
    const { list, wiki, offers } = await open(two)
    list.apply(offers(1).slice(0, 1))
    wiki.change(title, () => listOf(row('1', 'Church'), row('2', 'Mill'), row('3', 'School')))
    await list.reload()
    expect(list.count.value).toBe(0)
    expect(list.lost.value).toEqual([])
  })

})
