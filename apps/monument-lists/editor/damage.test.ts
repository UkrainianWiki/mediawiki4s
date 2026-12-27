// @vitest-environment node
import { describe, expect, test } from 'vitest'

import { configFor, layoutOf } from '../config/lists.ts'
import { unmeant, type Meant } from './damage.ts'
import { applyChanges, type Change } from './wikitext/change.ts'
import { readPage, valueOf, type Page } from './wikitext/page.ts'

const wlm = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!
const read = (text: string): Page => readPage(text, wlm.templates)

const row = (id: string, more = ''): string =>
  `{{ВЛП-рядок\n|ID = 99-999-${id}\n|назва = [[Ex Town|town ${id}]]\n|широта = -50.25\n` +
  `|довгота = 30.5\n|охоронний номер = 2-Кв\n|фото = House 2.jpg\n|комплекс = 2\n|бали = 2${more}\n}}`
const header = '{{WLM-шапка}}'
const page =
  `== A ==\n${header}\n${row('0001')}\n${row('0002')}\n${row('0003')}\n|}\n` +
  `== B ==\n${header}\n|}\n== C ==\n${header}\n${row('0004')}\n|}\ntail`

const set = (at: number, field: string, to: string): Change => ({
  kind: 'set',
  row: at,
  field,
  from: valueOf(read(page).rows[at]!, field),
  to,
  source: { kind: 'person' }
})
const add = (table: number, after: number | 'start' | null, id = '0009'): Change => ({
  kind: 'add',
  table,
  after,
  values: [
    ['ID', `99-999-${id}`],
    ['назва', 'new']
  ],
  source: { kind: 'person' }
})
const del = (at: number): Change => ({ kind: 'delete', row: at, source: { kind: 'person' } })
const move = (at: number, table: number, after: number | 'start' | null): Change => ({
  kind: 'move',
  row: at,
  table,
  after,
  source: { kind: 'person' }
})

const made = (changes: Change[], text = page): string =>
  applyChanges(read(text), changes, layoutOf(wlm))
const judged = (after: string, meant: Meant[], text = page) => unmeant(read(text), read(after), meant)

describe('what was meant is not refused', () => {
  test.each<[string, Change[]]>([
    ['a value set', [set(1, 'назва', 'other')]],
    ['a value emptied', [set(1, 'фото', '')]],
    ['a new field', [set(1, 'рік', '1900')]],
    ['an empty value filled', [set(1, 'фото', 'x.jpg')]],
    ['added first', [add(0, 'start')]],
    ['added in the middle', [add(0, 0)]],
    ['added last', [add(0, null)]],
    ['added into an empty table', [add(1, null)]],
    ['a deletion', [del(1)]],
    ['all of a table deleted', [del(3)]],
    ['a move within a table', [move(0, 0, 2)]],
    ['a move to the start', [move(2, 0, 'start')]],
    ['a move to where it stands', [move(1, 0, 0)]],
    ['a move between tables', [move(0, 2, null)]],
    ['a move into an empty table', [move(3, 1, null)]],
    [
      'several at once',
      [set(0, 'назва', 'n'), del(1), add(0, 1), add(0, 1, '0008'), move(2, 2, 'start'), add(0, null)]
    ],
    ['a moved row changed too', [set(0, 'бали', '3'), move(0, 2, 3)]]
  ])('%s', (_, changes) => {
    expect(judged(made(changes), changes)).toEqual([])
  })

  test('a move to the place a row has, with a comment before it', () => {
    const text = `${header}\n${row('0001')}\n<!-- gone -->\n${row('0002')}\n|}`
    const changes: Change[] = [move(1, 0, 0)]
    expect(judged(made(changes, text), changes, text)).toEqual([])
  })

  test('in a page with CRLF line ends and a row of one line', () => {
    const text = `${header}\r\n{{ВЛП-рядок|ID=99-999-0001|назва=a}}\r\n|}`
    const changes: Change[] = [
      { kind: 'set', row: 0, field: 'фото', from: '', to: 'x.jpg', source: { kind: 'person' } },
      add(0, null)
    ]
    expect(judged(made(changes, text), changes, text)).toEqual([])
  })
})

describe('what was not meant is refused', () => {
  const meant: Change[] = [set(1, 'рік', '1900')]
  const result = made(meant)
  const second = result.indexOf('99-999-0002')
  /** The result with a part of its second row changed. */
  const tampered = (from: string, to: string): string => {
    const at = result.indexOf(from, second)
    expect(at).toBeGreaterThan(0)
    return result.slice(0, at) + to + result.slice(at + from.length)
  }

  test.each([
    ['-50.25', '-5025'],
    ['-50.25', '50.25'],
    ['-50.25', '-50,25'],
    ['-50.25', '-50.257'],
    ['2-Кв', '2Кв'],
    ['House 2.jpg', 'House 2jpg'],
    ['[[Ex Town|', '[[Ex Twn|'],
    ['|широта = -50.25\n|довгота = 30.5', '|довгота = -50.25\n|широта = 30.5'],
    ['|фото =', '|галерея ='],
    ['\n|бали = 2', ''],
    ['\n}}', '\n}} words'],
    ['\n}}', '\n}}.']
  ])('%j to %j', (from, to) => {
    expect(judged(tampered(from, to), meant)).not.toEqual([])
  })

  test('a blank taken from a parameter that is not set, in the row that is', () => {
    const spaced = page.replaceAll('|бали = 2', '|бали =  2')
    expect(judged(made(meant, spaced).replace('|бали =  2\n}}', '|бали = 2\n}}'), meant, spaced))
      .not.toEqual([])
  })

  test('the id of the row that was meant', () => {
    expect(judged(result.replace('99-999-0002', '999990002'), meant)).not.toEqual([])
  })

  test('a set value that is not the one meant', () => {
    expect(judged(result.replace('= 1900', '= 190'), meant)).not.toEqual([])
    expect(judged(page, meant)).not.toEqual([])
  })

  test('a row deleted too many, too few, or the wrong one', () => {
    const one: Change[] = [del(1)]
    expect(judged(made([del(1), del(2)]), one)).not.toEqual([])
    expect(judged(page, one)).not.toEqual([])
    expect(judged(made([del(2)]), one)).not.toEqual([])
  })

  test('a row added or moved elsewhere than meant', () => {
    expect(judged(made([add(0, 1)]), [add(0, 0)])).not.toEqual([])
    expect(judged(made([add(2, null)]), [add(0, null)])).not.toEqual([])
    expect(judged(made([move(0, 2, null)]), [move(0, 1, null)])).not.toEqual([])
    expect(judged(made([add(0, 0)]).replace('= new', '= nev'), [add(0, 0)])).not.toEqual([])
  })

  test('a row added after the end of its table, or with more than its fields', () => {
    const added: Change[] = [add(0, null)]
    const good = made(added)
    const start = good.indexOf('{{ВЛП-рядок\n|ID = 99-999-0009')
    const end = good.indexOf('}}', start) + 2
    const piece = good.slice(start, end)
    const without = good.slice(0, start) + good.slice(end + 1)
    expect(judged(without.replace('|}\n== B', `|}\n${piece}\n== B`), added)).not.toEqual([])
    expect(judged(good.replace(piece, piece.replace('}}', '|x=1}}')), added)).not.toEqual([])
    expect(judged(good.replace(piece, piece.replace('}}', '| x }}')), added)).not.toEqual([])
    expect(judged(good.replace(piece, piece.replace('}}', '<!-- x -->}}')), added)).not.toEqual([])
  })

  test('a table’s end joined to the row before it', () => {
    const added: Change[] = [add(0, null)]
    const good = made(added)
    expect(judged(good.replace('}}\n|}\n== B', '}}|}\n== B'), added)).not.toEqual([])
  })

  test('text outside the rows, even blanks', () => {
    expect(judged(result.replace('== B ==', '==  B =='), meant)).not.toEqual([])
    expect(judged(result.replace('tail', 'tail.'), meant)).not.toEqual([])
    expect(judged(result.replace('tail', ''), meant)).not.toEqual([])
  })
})

// The count of rows is the guard's own: it does not ask why a row is not read.
describe('rows that are in the text but read as no row', () => {
  const held = `${header}\n${row('0001', '\n|x = a<ref name="n">')}\n${row('0002')}\n${row('0003', '\n|x = <ref>c</ref>')}\n|}`
  const lost = held.replace(/a<ref name="n">[\s\S]*<\/ref>/, 'z')

  test('a value replaced with rows inside it is told', () => {
    const before = read(held)
    const meant: Meant[] = [{ kind: 'set', row: 0, field: 'x', to: 'z' }]
    expect(unmeant(before, read(lost), meant)).toContainEqual({ what: 'held', count: 2 })
  })

  test.each(['<!-- ', '<nowiki>', '<gallery>', '{{x|', '[['])('%s left open loses none unseen', open => {
    const text = `${header}\n${row('0001', `\n|x = ${open}`)}\n${row('0002')}\n|}`
    const before = read(text)
    const after = read(`${header}\n|}`)
    expect(unmeant(before, after, [])).toContainEqual({ what: 'held', count: 2 })
  })

  test('a mend that takes rows with the one it replaces is told', () => {
    const before = read(held)
    const { start, end } = before.rows[0]!.span
    const from = held.slice(start, end)
    const meant: Meant[] = [{ kind: 'mend', at: start, from, to: row('0001') }]
    const after = read(held.slice(0, start) + row('0001') + held.slice(end))
    expect(unmeant(before, after, meant)).toEqual([{ what: 'held', count: 2 }])
  })

  test('a row deleted on purpose is no loss, and one brought back is none', () => {
    const before = read(page)
    const gone = applyChanges(before, [del(1)], layoutOf(wlm))
    expect(unmeant(before, read(gone), [{ kind: 'delete', row: 1 }])).toEqual([])
    const at = held.indexOf('a<ref name="n">')
    const to = held.slice(0, at) + 'a<ref name="n"/>' + held.slice(at + 'a<ref name="n">'.length)
    const mend: Meant = { kind: 'mend', at, from: 'a<ref name="n">', to: 'a<ref name="n"/>' }
    expect(unmeant(read(held), read(to), [mend])).toEqual([])
  })
})

describe('a value cleared where it stood on the line under its name', () => {
  const under = (value: string): string =>
    `${header}\n${row('0001', `\n|опис =\n${value}\n|рік = 1900`)}\n|}`
  const clear = (text: string): Change => ({
    kind: 'set',
    row: 0,
    field: 'опис',
    from: valueOf(read(text).rows[0]!, 'опис'),
    to: '',
    source: { kind: 'person' }
  })

  test.each(['House.jpg', ' House.jpg', '{{!}}'])('%s goes, and the save is not refused', value => {
    const text = under(value)
    const change = clear(text)
    expect(judged(made([change], text), [change], text)).toEqual([])
  })

  test('the last value of a row may be cleared so', () => {
    const text = `${header}\n{{ВЛП-рядок\n|ID = 99-999-0001\n|опис =\n x\n}}\n|}`
    const change = clear(text)
    expect(judged(made([change], text), [change], text)).toEqual([])
  })

  test('nothing but line ends may differ', () => {
    const text = under('x')
    const change = clear(text)
    const after = made([change], text).replace('|рік = 1900', 'y\n|рік = 1900')
    expect(judged(after, [change], text)).not.toEqual([])
    const other = made([change], text).replace('|рік = 1900', '| рік = 1900')
    expect(judged(other, [change], text)).not.toEqual([])
  })

  test('a value that is replaced takes no line end with it', () => {
    const text = under('x')
    const change: Change = { ...(clear(text) as Extract<Change, { kind: 'set' }>), to: 'z' }
    const after = made([change], text).replace('z\n|рік', 'z|рік')
    expect(judged(after, [change], text)).not.toEqual([])
  })
})

test('a row written more often than meant is told', () => {
  const extra = '<!-- {{ВЛП-рядок|ID=1}} -->'
  const meant: Change[] = [
    { kind: 'add', table: 0, after: null, values: [['x', 'y']], source: { kind: 'person' } }
  ]
  const after = page.replace(`${row('0003')}\n`, `${row('0003')}\n{{ВЛП-рядок\n|x=y${extra}\n}}\n`)
  expect(judged(after, meant)).toEqual([{ what: 'rows', count: 1 }])
})
