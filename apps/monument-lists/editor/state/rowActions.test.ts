// Adding, duplicating, moving and removing rows: what may be done, and that the order seen is the
// order written.
import { describe, expect, test } from 'vitest'

import { listConfig } from '../../config/lists.ts'
import { memoryWiki } from '../testing/memory.ts'
import { readPage, valueOf } from '../wikitext/page.ts'
import { memory } from './testing.ts'
import { useList, type RowView } from './useList.ts'

const config = listConfig(
  {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [
      { source: 'ID', dest: 'id' },
      { source: 'name' },
      { source: 'lat', dest: 'lat' },
      { source: 'lon', dest: 'lon' },
      { source: 'item', dest: 'wd_item' },
      { source: 'picture', dest: 'image' },
      { source: 'gallery', dest: 'commonscat' }
    ]
  },
  {
    idPattern: '^\\d\\d-\\d\\d\\d-\\d\\d\\d\\d$',
    idPrefixLength: 6,
    idSeparator: '-',
    idSeries: [
      { from: 1, to: 4999, label: { en: 'ordinary' } },
      { from: 9001, to: 9999, label: { en: 'complexes' } }
    ]
  }
)
const title = 'List of things'

const row = (id: string, name: string, more = ''): string =>
  `{{Row\n| ID = ${id}\n| name = ${name}\n${more}}}\n`
const table = (heading: string, ...rows: string[]): string =>
  `== ${heading} ==\n{{Head}}\n${rows.join('')}|}\n`
const id = (n: number): string => `99-999-${String(n).padStart(4, '0')}`

/** A row with two written inside a value of it, on its line: at a line's start they would end it. */
const inner = (n: number, name: string): string => `{{Row|ID=${id(n)}|name=${name}}}`
const holder = row(id(3), 'Holder', `| note = see ${inner(4, 'In1')} and ${inner(5, 'In2')}\n`)
const broken = `{{Row\n| ID = ${id(6)}\n| name = Broken\n| stray\n}}\n`
const open = `{{Row\n| ID = ${id(9)}\n| name = Open\n`

const page =
  table('A', row(id(1), 'Mill'), row(id(2), 'Barn'), holder, broken) +
  table('B', row(id(7), 'Kiln'), row(id(8), 'Well'), open)

async function opened(text = page) {
  const wiki = memoryWiki({ [title]: text })
  const list = useList({ list: wiki, commons: wiki, wikidata: wiki }, config, title, memory())
  await list.ready
  const key = (name: string): number =>
    list.rows.value.find(one => one.values.get('name') === name)!.key
  return { list, key }
}

type List = Awaited<ReturnType<typeof opened>>['list']

const seen = (list: List): string[] => 
  list.rows.value
    .filter(one => !list.blank.value.has(one.key))
    .map(one => one.values.get('name') ?? '')
const writtenIn = (text: string): string[] =>
  readPage(text, config.templates).rows.map(one => valueOf(one, 'name'))
const stops = (list: List) => list.findings.value.filter(one => one.stops)

describe('a row added after one that holds others', () => {
  test('is seen where it is written, after the inner rows', async () => {
    const { list, key } = await opened()
    const added = list.add(key('Holder'), 0)!
    list.set(added, 'name', 'New')
    expect(seen(list).slice(2, 6)).toEqual(['Holder', 'In1', 'In2', 'New'])
    expect(writtenIn(list.diff())).toEqual(seen(list))
  })

  test('cannot be put after a row that stands inside another', async () => {
    const { list, key } = await opened()
    expect(list.add(key('In1'), 0)).toBeUndefined()
    expect(list.blocked(key('In1')).add).toEqual({ kind: 'nested' })
    expect(list.count.value).toBe(0)
  })

  test('at the end of a section goes after the holder, though an inner row is last', async () => {
    const { list } = await opened(table('A', row(id(1), 'Mill'), holder))
    const added = list.addAtEnd(0)!
    list.set(added, 'name', 'New')
    expect(seen(list)).toEqual(['Mill', 'Holder', 'In1', 'In2', 'New'])
    expect(writtenIn(list.diff())).toEqual(seen(list))
    expect(stops(list)).toEqual([])
  })
})

describe('what a row allows', () => {
  test('is nothing but adding beside it, where it holds rows', async () => {
    const { list, key } = await opened()
    const held = { kind: 'held', count: 2 }
    const can = list.blocked(key('Holder'))
    for (const action of ['duplicate', 'remove', 'up', 'down', 'toSection'] as const) {
      expect(can[action]).toEqual(held)
    }
    expect(can.add).toBeUndefined()
    expect(list.duplicate(key('Holder'))).toEqual(held)
    expect(list.remove(key('Holder'))).toEqual(held)
    expect(list.moveBy(key('Holder'), 'up')).toEqual(held)
    expect(list.count.value).toBe(0)
  })

  test('is no moving, copying or removing of a broken row', async () => {
    const { list, key } = await opened()
    expect(list.duplicate(key('Broken'))).toEqual({ kind: 'broken' })
    expect(list.remove(key('Broken'))).toEqual({ kind: 'broken' })
    expect(list.moveBy(key('Broken'), 'up')).toEqual({ kind: 'broken' })
    expect(list.count.value).toBe(0)
  })

  test('is no place after an unclosed row, which a move over it or an add would need', async () => {
    const { list, key } = await opened()
    expect(list.moveBy(key('Well'), 'down')).toEqual({ kind: 'place' })
    expect(list.moveToEnd(key('Mill'), 1)).toEqual({ kind: 'place' })
    expect(list.addAtEnd(1)).toBeUndefined()
    expect(list.blockedEnd(1)).toEqual({ kind: 'place' })
    expect(list.count.value).toBe(0)
  })

  test('the first of a section does not go up, nor the last down', async () => {
    const { list, key } = await opened()
    expect(list.blocked(key('Mill')).up).toEqual({ kind: 'first' })
    expect(list.blocked(key('Kiln')).up).toEqual({ kind: 'first' })
    expect(list.blocked(key('Broken')).down).toEqual({ kind: 'broken' })
    const { list: two, key: of } = await opened(table('A', row('1', 'Mill'), row('2', 'Barn')))
    expect(two.blocked(of('Barn')).down).toEqual({ kind: 'last' })
  })
})

describe('moving', () => {
  test('goes one place up or down, over a holder and its rows together', async () => {
    const { list, key } = await opened()
    expect(list.moveBy(key('Barn'), 'down')).toEqual({ kind: 'done', key: key('Barn') })
    expect(seen(list).slice(0, 6)).toEqual(['Mill', 'Holder', 'In1', 'In2', 'Barn', 'Broken'])
    expect(writtenIn(list.diff())).toEqual(seen(list))
    list.moveBy(key('Barn'), 'up')
    expect(list.count.value).toBe(0)
  })

  test('to another section goes to its end, an empty one too', async () => {
    const { list, key } = await opened(table('A', row(id(1), 'Mill'), row(id(2), 'Barn')) + table('B') + table('C'))
    list.moveToEnd(key('Mill'), 2)
    expect(seen(list).at(-1)).toBe('Mill')
    expect(list.rows.value.at(-1)!.table).toBe(2)
    expect(writtenIn(list.diff())).toEqual(seen(list))
    // Byte for byte: the row's own text is what is written.
    expect(list.diff()).toContain(row(id(1), 'Mill').trimEnd())
  })
})

describe('a duplicate', () => {
  test('has no id, photo, gallery, coordinates or item, and all else', async () => {
    const whole = row(
      '99-999-0001',
      'Mill <!-- kept -->',
      '| lat = 50.1\n| lon = 30.2\n| item = Q101\n| picture = Mill.jpg\n| gallery = Mills\n| own = x\n'
    )
    const { list, key } = await opened(table('A', whole))
    const done = list.duplicate(key('Mill <!-- kept -->'))
    expect(done.kind).toBe('done')
    expect([...list.rows.value[1]!.values]).toEqual([
      ['ID', ''],
      ['name', 'Mill <!-- kept -->'],
      ['lat', ''],
      ['lon', ''],
      ['item', ''],
      ['picture', ''],
      ['gallery', ''],
      ['own', 'x']
    ])
  })
})

describe('a removed row', () => {
  test('stays in its place among the rows listed, and not among those to be saved', async () => {
    const { list, key } = await opened()
    const barn = key('Barn')
    list.remove(barn)
    expect(seen(list)).not.toContain('Barn')
    const listed = list.listed.value.map(one => [one.values.get('name'), one.removed === true])
    expect(listed.slice(0, 3)).toEqual([
      ['Mill', false],
      ['Barn', true],
      ['Holder', false]
    ])
    expect(writtenIn(list.diff())).toEqual(seen(list))
  })

  test('is restored from the row with what was changed and where it was moved', async () => {
    const { list, key } = await opened()
    const barn = key('Barn')
    list.set(barn, 'name', 'Barn2')
    list.moveBy(barn, 'up')
    const before = list.diff()
    list.remove(barn)
    expect(list.restore(barn)).toEqual({ kind: 'done', key: barn })
    expect(list.diff()).toBe(before)
    list.undo()
    expect(list.rows.value.some(one => one.key === barn)).toBe(false)
  })

  test('that was added is gone', async () => {
    const { list, key } = await opened()
    const added = list.add(key('Mill'), 0)!
    list.remove(added)
    expect(list.listed.value.some(one => one.key === added)).toBe(false)
    expect(list.count.value).toBe(0)
  })
})

describe('a new row’s id', () => {
  const proposal = (list: List, key: number) =>
    list.findings.value.find(one => one.row === key && one.kind === 'id-missing')?.proposal

  test('is proposed as the next free on the page, and not written', async () => {
    const { list, key } = await opened(
      table(
        'A',
        row(id(1), 'Mill'),
        row('99-999-0007<!-- a note -->', 'Barn'),
        row(id(9001), 'Complex')
      )
    )
    const added = list.add(key('Mill'), 0)!
    expect(proposal(list, added)).toBe(id(8))
    expect(list.rows.value[1]!.values.get('ID') ?? '').toBe('')
    // Beside a row of another series, the next of that one.
    expect(proposal(list, list.add(key('Complex'), 0)!)).toBe(id(9002))
  })

  test('counts a removed row’s id as taken', async () => {
    const { list, key } = await opened(table('A', row(id(1), 'Mill'), row(id(2), 'Barn')))
    list.remove(key('Barn'))
    expect(proposal(list, list.addAtEnd(0)!)).toBe(id(3))
  })

  test('takes the prefix of its own section', async () => {
    const { list } = await opened(
      table('A', row('11-111-0005', 'Mill')) + table('B', row('22-222-0003', 'Barn'))
    )
    expect(proposal(list, list.addAtEnd(1)!)).toBe('22-222-0004')
  })

  test('is none where the page does not tell which', async () => {
    const { list } = await opened(
      table('A', row('11-111-0005', 'Mill')) + table('B', row('22-222-0003', 'Barn')) + table('C')
    )
    expect(proposal(list, list.addAtEnd(2)!)).toBeUndefined()
  })
})

/** Numbers below `n`, the same at every run. */
function random(seed: number): (n: number) => number {
  let state = seed
  return n => {
    state = (state * 48271) % 2147483647
    return state % n
  }
}

describe('random actions on rows', () => {
  // Several tables, rows that hold others, broken ones, comments and references.
  const rich =
    table(
      'A',
      row(id(1), 'Mill'),
      row(id(2), 'Barn <!-- c -->'),
      holder,
      broken,
      row(id(10), 'Shed', '| own = a<ref>b\nc</ref>\n')
    ) +
    'text between\n' +
    table(
      'B',
      `{{Row|ID=${id(11)}|name=Inline}}\n`,
      row(id(12), 'Twin', '| stray = 1\n| stray = 2\n'),
      `  ${row(id(13), 'Indented')}`,
      row(id(14), 'Tail').trimEnd() + ' <!-- tail -->\n'
    ) +
    table('C') +
    table('D', row(id(15), 'Ford'), row(id(16), 'Dam')) +
    table('E', row(id(17), 'Last'), open)

  test.each([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12])('keep the page as seen (seed %i)', async seed => {
    const { list } = await opened(rich)
    const next = random(seed * 977)
    const original = new Map(list.rows.value.map(one => [one.key, list.wikitext(one.row!)]))
    const touched = new Set<number>()
    let made = 0
    let count = 0
    const pick = (rows: readonly RowView[]): RowView | undefined =>
      rows.length ? rows[next(rows.length)] : undefined
    for (let step = 0; step < 80; step += 1) {
      const view = pick(list.rows.value)
      const table = next(list.tables.value.length)
      const action = next(9)
      let done = false
      if (action === 0 && view) done = list.add(view.key, view.table) !== undefined
      else if (action === 1) done = list.addAtEnd(table) !== undefined
      else if (action === 2 && view) done = list.duplicate(view.key).kind === 'done'
      else if (action === 3 && view) {
        const way = next(2) ? 'up' : 'down'
        const before = list.rows.value.findIndex(one => one.key === view.key)
        done = list.moveBy(view.key, way).kind === 'done'
        const after = list.rows.value.findIndex(one => one.key === view.key)
        if (done) expect(way === 'up' ? after < before : after > before).toBe(true)
      } else if (action === 4 && view) done = list.moveToEnd(view.key, table).kind === 'done'
      else if (action === 5 && view) done = list.remove(view.key).kind === 'done'
      else if (action === 6) {
        const gone = pick(list.listed.value.filter(one => one.removed))
        done = gone !== undefined && list.restore(gone.key).kind === 'done'
      } else if (action === 7 && view && !view.problem && !view.locked && !view.nested) {
        const before = list.count.value
        const changes = JSON.stringify(list.changes.value)
        list.set(view.key, 'name', `Name ${(count += 1)}`)
        touched.add(view.key)
        done = before !== list.count.value || changes !== JSON.stringify(list.changes.value)
      } else if (action === 8 && made > 0) {
        list.undo()
        made -= 1
      }
      if (done) made += 1

      const text = list.diff()
      const context = `seed ${seed}, step ${step}, action ${action}`
      expect(stops(list), context).toEqual([])
      const read = readPage(text, config.templates).rows
      expect(read.map(one => valueOf(one, 'name')), context).toEqual(seen(list))
      const blank = list.blank.value
      list.rows.value.filter(one => !blank.has(one.key)).forEach((one, at) => {
        const was = original.get(one.key)
        if (was === undefined || touched.has(one.key)) return
        const is = text.slice(read[at]!.span.start, read[at]!.span.end)
        // An unclosed row runs to the next one, whatever that is now.
        if (one.problem === 'unclosed') expect(is.trim().startsWith(was.trim()) || was.startsWith(is), context).toBe(true)
        else expect(is, context).toBe(was)
      })
    }
    while (list.canUndo.value) list.undo()
    expect(list.diff()).toBe(rich)
  })
})

describe('a move that leaves its row where it was read', () => {
  const steps: Record<string, (list: Awaited<ReturnType<typeof opened>>['list'], key: number) => void> = {
    'added below, the row moved down, the new one down': (list, key) => {
      const made = list.add(key, 0)!
      list.moveBy(key, 'down')
      list.moveBy(made, 'down')
    },
    'added below, the row moved down, the new one removed': (list, key) => {
      const made = list.add(key, 0)!
      list.moveBy(key, 'down')
      list.remove(made)
    }
  }
  const after = { 'alone on its line': '', 'with a comment after it': ' <!-- c -->' }

  for (const [where, tail] of Object.entries(after)) {
    for (const [how, take] of Object.entries(steps)) {
      test(`is dropped, ${where}: ${how}`, async () => {
        const second = row(id(2), 'Barn').trimEnd() + `${tail}\n`
        const text = table('A', row(id(1), 'Mill'), second, row(id(3), 'Well'))
        const { list } = await opened(text)
        const key = list.rows.value[1]!.key
        take(list, key)
        expect(list.rows.value.find(one => one.key === key)!.moved).toBeFalsy()
        expect(list.findings.value.filter(one => one.stops)).toEqual([])
        if (list.count.value === 0) expect(list.diff()).toBe(text)
        expect((await list.save('')).kind).not.toBe('unmeant')
      })
    }
  }
})

describe('a row moved below one that is then removed', () => {
  test('stays where it was put, is saved, and comes back below it', async () => {
    const { list } = await opened(
      table('A', row(id(1), 'Mill'), row(id(2), 'Barn'), row(id(3), 'Well'))
    )
    const [, barn, well] = list.rows.value
    list.moveBy(barn!.key, 'down')
    list.remove(well!.key)
    list.restore(well!.key)
    expect(seen(list)).toEqual(['Mill', 'Well', 'Barn'])
    list.remove(well!.key)
    expect((await list.save('')).kind).toBe('saved')
    expect(seen(list)).toEqual(['Mill', 'Barn'])
  })
})

describe('a row whose removal would break the page', () => {
  // With a heading right after it on one line, what is left would not be a table's end.
  const tight = `== A ==\n{{Head}}\n${row(id(1), 'Mill')}${row(id(2), 'Barn').trimEnd()}== B ==\n{{Head}}\n${row(id(3), 'Kiln')}`

  test('is told so beforehand, and is not removed', async () => {
    const { list, key } = await opened(tight)
    expect(list.blocked(key('Barn')).remove).toEqual({ kind: 'remove' })
    expect(list.remove(key('Barn'))).toEqual({ kind: 'remove' })
    expect(list.count.value).toBe(0)
  })
})

describe('the sections of a row', () => {
  test('are tried when asked for, not as its menu is opened', async () => {
    const { list, key } = await opened(table('A', row(id(1), 'Mill')) + table('B', open))
    expect(list.blocked(key('Mill')).toSection).toBeUndefined()
    expect(list.sectionsFor(key('Mill'))).toEqual([])
  })
})
