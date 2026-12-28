import { describe, expect, test } from 'vitest'

import { applyChanges, ChangeError, valueProblem, type Change, type Source } from './change.ts'
import { readPage, valueOf, type Page, type Param } from './page.ts'

const T = { row: ['Row'], header: ['Head'] }
const source: Source = { kind: 'person' }
const page = (text: string): Page => readPage(text, T)

type Build = (p: Page) => Change
type Place = number | 'start' | null
const set =
  (row: number, field: string, to: string): Build =>
  p => ({ kind: 'set', row, field, from: valueOf(p.rows[row]!, field), to, source })
const del = (row: number): Build => () => ({ kind: 'delete', row, source })
const move =
  (row: number, after: Place, table = 0): Build =>
  () => ({ kind: 'move', row, after, table, source })
const add =
  (after: Place, values: [string, string][], table = 0): Build =>
  () => ({ kind: 'add', after, table, values, source })

function apply(text: string, builds: Build[], order: string[] = []): string {
  const p = page(text)
  return applyChanges(p, builds.map(build => build(p)), { rowTemplate: 'Row', order })
}

test('only the value changes', () =>
  expect(apply('{{Row\n| ID   = 1\n|name= a <!-- c -->\n}}', [set(0, 'ID', '2')])).toBe(
    '{{Row\n| ID   = 2\n|name= a <!-- c -->\n}}'
  ))

test('an empty value keeps its line', () =>
  expect(apply('{{Row\n| ID = 1\n| photo =\n| b = 2\n}}', [set(0, 'photo', 'x.jpg')])).toBe(
    '{{Row\n| ID = 1\n| photo = x.jpg\n| b = 2\n}}'
  ))

test("a new parameter stands by the order, in the row's own layout", () => {
  expect(apply('{{Row\n| ID = 1\n| b = 2\n}}', [set(0, 'name', 'n')], ['ID', 'name', 'b'])).toBe(
    '{{Row\n| ID = 1\n| name = n\n| b = 2\n}}'
  )
  expect(apply('{{Row|ID=1|b=2}}', [set(0, 'name', 'n')], ['ID', 'name', 'b'])).toBe(
    '{{Row|ID=1|name=n|b=2}}'
  )
})

test('keeps CRLF and tabs', () =>
  expect(apply('{{Row\r\n|\tID\t=\t1\r\n}}', [set(0, 'ID', '2')])).toBe('{{Row\r\n|\tID\t=\t2\r\n}}'))

test('adds, deletes and moves whole rows with their line', () => {
  const t = '{{Row\n| ID = 1\n}}\n{{Row\n| ID = 2\n}}\n{{End}}'
  expect(apply(t, [del(0)])).toBe('{{Row\n| ID = 2\n}}\n{{End}}')
  expect(apply(t, [move(0, 1)])).toBe('{{Row\n| ID = 2\n}}\n{{Row\n| ID = 1\n}}\n{{End}}')
  expect(apply(t, [add(0, [['ID', '3']])])).toBe(
    '{{Row\n| ID = 1\n}}\n{{Row\n| ID = 3\n}}\n{{Row\n| ID = 2\n}}\n{{End}}'
  )
})

test('no change gives the same text', () => {
  const text = '== A ==\r\n{{Head}}\n{{Row|a=1|b={{x|y}}}} t <!-- c -->\n{{Row|x}}\n{{Row|a=<ref>'
  expect(apply(text, [])).toBe(text)
  expect(apply(text, [set(0, 'a', '1'), set(0, 'z', '')])).toBe(text)
})

test('refuses a stale "from", a row with a problem and a value that would break the row', () => {
  const p = page('{{Row|a=1}}')
  const change: Change = { kind: 'set', row: 0, field: 'a', from: 'other', to: '2', source }
  expect(() => applyChanges(p, [change], { rowTemplate: 'Row', order: [] })).toThrow(/changed/)
  expect(() => apply('{{Row|x|a=1}}', [set(0, 'a', '2')])).toThrow(/wikitext/)
  for (const v of ['a|b', '}}', '[[a', '<ref>'])
    expect(() => apply('{{Row|name=n}}', [set(0, 'name', v)])).toThrow(/bracket|pipe/)
})

test('tells what is wrong with a value', () => {
  for (const v of ['', 'a', 'a=b', '[[a|b]]', '{{x|y=z}}', '<ref name="a|b">c|d}}</ref>', '<ref/>', '<!-- | -->', 'a{b}c'])
    expect(valueProblem(v), v).toBeNull()
  for (const v of ['a|b', 'a|x=1', '[[a]]|b']) expect(valueProblem(v), v).toBe('pipe')
  for (const v of ['}}', '{{a', '[[a', '{{{a', '<ref>', 'a</ref>', '<!-- a', '<nowiki>']) 
    expect(valueProblem(v), v).toBe('brackets')
})

test.each([
  ['6|', 'pipe'],
  ['|', 'pipe'],
  ['a|\n', 'pipe'],
  ['[[a|b]]|', 'pipe'],
  ['a| <!-- c -->', 'pipe'],
  ['a\n=b', 'heading'],
  ['=b', 'heading'],
  ['x\n== h ==', 'heading'],
  [' \n=b|c', 'heading'],
  ['{{Row|a=1}}', 'template'],
  ['x {{Head}}', 'template'],
  ['x}', 'brackets'],
  ['{a}', 'brackets'],
  ['{{a}}}', 'brackets'],
  ['a<ref', 'brackets'],
  [' x \r\n', null],
  ['{{a}}', null],
  ['{{{a}}}', null],
  ['a{', null],
  ['a]]', null],
  ['{{x|\n=y}}', null],
  ['<ref>\n=y</ref>', null],
  ['<!--\n=y -->', null],
  ['{{{!}}\n{{!}} a=b\n{{!}}} c', null],
  ['{{{!}}\n{{!}} a=b\n{{!}}}', 'brackets'],
  ['<ref>{{Row}}</ref>', null]
])('the problem of the value %j is %s', (value, problem) => {
  expect(valueProblem(value, T)).toBe(problem)
})

const rowStyles = [
  '{{Row\n| ID = 1\n| name = x\n}}',
  '{{Row|ID=1|name=x}}',
  '{{Row|\n ID = 1 |\n name = x\n}}',
  '{{Row|ID=\n1|name=\nx}}'
]
const tabled = [
  '', 'a', '6|', '|', 'a|\n', '[[a|b]]|', 'a| <!-- c -->', 'a\n=b', '=b', '{{Row|a=1}}', 'x}', '{a}', '{', '}',
  ' x ', '\n\nx\n', '[[a|b]]', '{{a|b}}', '<ref>a|b</ref>', 'a\nb', '{{Head}}', '<ref', '[', ']', '<!--', '-->'
]
const atoms = [
  ...['a', 'b', ' ', '\n', '\r\n', '|', '=', '==', '{', '}', '{{', '}}', '{{{', '}}}', '[', ']', '[[', ']]'],
  ...['<', '>', '/', '<!--', '-->', '<ref>', '</ref>', '<ref', '<nowiki>', '</nowiki>', 'Row', '{{Head}}', '{{Row|']
]

test('every value is named by valueProblem or is applied and read back', () => {
  const pick = random(7)
  const generated = Array.from({ length: 1000 }, () =>
    Array.from({ length: 1 + pick(6) }, () => atoms[pick(atoms.length)]!).join('')
  )
  let applied = 0
  for (const value of [...tabled, ...generated]) {
    const problem = valueProblem(value, T)
    const written = value.replace(/^[ \t\r\n]+|[ \t\r\n]+$/g, '')
    for (const style of rowStyles) {
      const text = `== A ==\n${style}\n${style}\n== B ==\n${style}`
      const builds = [set(0, 'ID', value), set(1, 'name', value), set(1, 'new', value), add(2, [['name', value]], 1)]
      if (problem !== null) {
        for (const build of builds) {
          expect(() => apply(text, [build]), JSON.stringify([value, style])).toThrow(ChangeError)
        }
        continue
      }
      let changed: string
      try {
        changed = apply(text, builds)
      } catch (error) {
        throw new Error(`${JSON.stringify([value, style])}: ${error}`)
      }
      const after = page(changed)
      const read = [[0, 'ID'], [1, 'name'], [1, 'new'], [3, 'name']] as const
      expect(read.map(([row, field]) => valueOf(after.rows[row]!, field)), JSON.stringify([value, style])).toEqual(
        read.map(() => written)
      )
      applied += 1
    }
  }
  expect(applied).toBeGreaterThan(500)
}, 30_000)

function refusal(text: string, builds: Build[], rowTemplate = 'Row') {
  const p = page(text)
  const changes = builds.map(build => build(p))
  try {
    applyChanges(p, changes, { rowTemplate, order: [] })
  } catch (error) {
    expect(error).toBeInstanceOf(ChangeError)
    const { reason, change, message } = error as ChangeError
    return { reason, at: change === undefined ? undefined : changes.indexOf(change), message }
  }
  throw new Error('Nothing was refused')
}

const three = '{{Row|a=1}}\n{{Row|x|a=2}}\n{{Row|a=3}}\n'
const stale: Build = () => ({ kind: 'set', row: 2, field: 'a', from: 'other', to: '4', source })

test.each<[string, Build, string, RegExp]>([
  ['a bad value', set(2, 'a', 'x|y'), 'value', /value of a has a pipe/],
  ['a stale value', stale, 'stale', /a has changed/],
  ['a row with a problem', set(1, 'a', '4'), 'wikitext', /Row 1 .*wikitext/],
  ['a bad field name', set(2, 'a|b', '4'), 'name', /a\|b/],
  ['a row that is not there', del(9), 'place', /no row 9/],
  ['a table that is not there', add(null, [], 4), 'place', /no table 4/],
  ['a bad value of a new row', add(2, [['b', '}}']]), 'value', /value of b/],
  ['a field named twice', add(2, [['b', '1'], ['b', '2']]), 'name', /b twice/]
])('a refusal names the change at fault: %s', (_, bad, reason, message) => {
  const found = refusal(three, [set(0, 'a', '5'), bad, set(2, 'a', '6')])
  expect(found).toMatchObject({ reason, at: 1 })
  expect(found.message).toMatch(message)
})

test('the read-back check names the row that differs and its change', () => {
  // Only a page without rows takes the name that is given.
  const found = refusal('{{Head}}\n|}\n', [add(null, [['a', '4']])], 'Other')
  expect(found).toMatchObject({ reason: 'wikitext', at: 0 })
  expect(found.message).toMatch(/new row .*wikitext/)
})

test('the read-back check of the tables names no change', () =>
  expect(refusal('{{Row|a=1}}== H ==\n{{Row|a=2}}', [del(0)])).toMatchObject({
    reason: 'wikitext',
    at: undefined
  }))

test('writes a value without the blanks around it', () => {
  expect(apply('{{Row|a=1}}', [set(0, 'a', ' 2\r\n'), add(0, [['a', '\n3 ']])])).toBe('{{Row|a=2}}\n{{Row|a=3}}')
  expect(apply('{{Row|a=1}}', [set(0, 'a', ' 1 '), set(0, 'b', ' ')])).toBe('{{Row|a=1}}')
})

test.each(['', 'a|b', 'a=b', 'a}}', 'a{', ' a', 'a\nb'])('refuses the field name %j', field => {
  expect(() => apply('{{Row|a=1}}', [set(0, field, '2')])).toThrow(/field name/)
  expect(() => apply('{{Row|a=1}}', [add(0, [[field, '2']])])).toThrow(/field name/)
})

test('refuses a new row that names a field twice, or has a value that would break it', () => {
  expect(() => apply('{{Row|a=1}}', [add(0, [['a', '1'], ['a', '2']])])).toThrow(/twice/)
  expect(() => apply('{{Row|a=1}}', [add(0, [['a', 'x|y']])])).toThrow(/pipe/)
})

test('new parameters stand past comments and in a trailing-pipe layout', () => {
  expect(apply('{{Row|<!-- c --> b=2}}', [set(0, 'a', '1')], ['a', 'b'])).toBe(
    '{{Row|a=1|<!-- c --> b=2}}'
  )
  expect(apply('{{Row|\nID=1|\nname=a}}', [set(0, 'x', '2')], ['ID', 'x', 'name'])).toBe(
    '{{Row|\nID=1|\nx=2|\nname=a}}'
  )
})

test('refuses every kind of change of a row with a problem', () => {
  for (const text of ['{{Row|x|a=1}}', '{{Row|a=1|a=2}}', '{{Row|a=1']) {
    for (const change of [set(0, 'a', '3'), del(0), move(0, null)])
      expect(() => apply(text, [change])).toThrow(/wikitext/)
  }
})

test('refuses to add or move a row after an unclosed one', () => {
  const text = '{{Row|a=1}}\n{{Row|a={{x\n}}\n{{Head}}\n'
  expect(() => apply(text, [add(1, [['a', '2']])])).toThrow(/wikitext/)
  expect(() => apply(text, [move(0, 1)])).toThrow(/wikitext/)
  expect(() => apply(text, [add(null, [['a', '2']], 1)])).toThrow(/wikitext/)
})

test('changes the rows around an unclosed one', () => {
  const text = '{{Row|a=1}}\n{{Row|a={{x\n}}\n{{Row|a=2}}\n{{Row|a=3}}\n'
  expect(apply(text, [set(0, 'a', '4'), del(2)])).toBe('{{Row|a=4}}\n{{Row|a={{x\n}}\n{{Row|a=3}}\n')
})

test('a row may be added after a positional one', () =>
  expect(apply('{{Row|x}}', [add(0, [['a', '1']])])).toBe('{{Row|x}}\n{{Row\n| a = 1\n}}'))

test('refuses to change rows that stand one in another', () => {
  const text = '{{Row|a={{Row|a=1}}}}'
  for (const change of [set(1, 'a', '2'), del(0), del(1), add(1, [])])
    expect(() => apply(text, [change])).toThrow(/wikitext/)
})

test('refuses a row or a table that the page lacks', () => {
  expect(() => apply('{{Row|a=1}}', [del(5)])).toThrow(/no row/)
  expect(() => apply('{{Row|a=1}}', [add(null, [], 3)])).toThrow(/no table/)
  expect(() => apply('{{Row|a=1}}\n== B ==\n{{Row|a=2}}', [add(0, [], 1)])).toThrow(/table/)
})

test('adds at the end of a table', () => {
  const t = '== A ==\n{{Head}}\n{{Row|a=1}}\n{{End}}\n== B ==\n{{Head}}\n{{End}}'
  expect(apply(t, [add(null, [['a', '2']])])).toBe(
    '== A ==\n{{Head}}\n{{Row|a=1}}\n{{Row|a=2}}\n{{End}}\n== B ==\n{{Head}}\n{{End}}'
  )
  expect(apply(t, [add(null, [['a', '2'], ['b', '']], 1)])).toBe(
    '== A ==\n{{Head}}\n{{Row|a=1}}\n{{End}}\n== B ==\n{{Head}}\n{{Row\n| a = 2\n| b =\n}}\n{{End}}'
  )
  expect(apply(t, [move(0, null, 1)])).toBe(
    '== A ==\n{{Head}}\n{{End}}\n== B ==\n{{Head}}\n{{Row|a=1}}\n{{End}}'
  )
})

test('a new row takes the layout and spacing of the row it follows', () => {
  expect(apply('{{Row\n|  ID   = 1\n|  name = a\n}}', [add(0, [['ID', '2'], ['name', 'b'], ['c', 'd']])])).toBe(
    '{{Row\n|  ID   = 1\n|  name = a\n}}\n{{Row\n|  ID   = 2\n|  name = b\n|  c = d\n}}'
  )
  expect(apply('{{Row | ID = 1 }}', [add(0, [['ID', '2']])])).toBe('{{Row | ID = 1 }}\n{{Row | ID = 2 }}')
  expect(apply('{{Row\n| ID = 1}}', [add(0, [['ID', '2']])])).toBe('{{Row\n| ID = 1}}\n{{Row\n| ID = 2}}')
})

test('a new row after one without parameters takes the spacing of the nearest', () =>
  expect(apply('{{Row|a=1}}\n{{Row}}', [add(1, [['a', '2']])])).toBe('{{Row|a=1}}\n{{Row}}\n{{Row|a=2}}'))

test('inserted lines end as those of the page', () => {
  expect(apply('{{Row\r\n| a = 1\r\n}}\r\n', [add(0, [['a', '2']])])).toBe(
    '{{Row\r\n| a = 1\r\n}}\r\n{{Row\r\n| a = 2\r\n}}\r\n'
  )
  expect(apply('x\r\n{{Row|a=1}}', [add(0, [['a', '2']])])).toBe('x\r\n{{Row|a=1}}\r\n{{Row|a=2}}')
})

test('a row that shares its line goes without it', () => {
  expect(apply('{{Row|a=1}} text\n{{Row|a=2}}', [del(0)])).toBe(' text\n{{Row|a=2}}')
  expect(apply('{{Row|a=1}}{{Row|a=2}}\n', [move(1, 'start'), del(0)])).toBe('{{Row|a=2}}\n\n')
  // The last row moved to the end stays where it is.
  expect(apply('{{Row|a=1}}{{Row|a=2}}\n', [move(1, null), del(0)])).toBe('{{Row|a=2}}\n')
})

test('a row added after a removed one at the end of the text', () => {
  expect(apply('{{Row|a=1}}', [del(0), add(0, [['a', '2']]), add(0, [['a', '3']])])).toBe(
    '{{Row|a=2}}\n{{Row|a=3}}'
  )
  expect(apply('x {{Row|a=1}}', [del(0), add(0, [['a', '2']])])).toBe('x \n{{Row|a=2}}')
})

test('a row added after one with other text on its line', () => {
  expect(apply('{{Row|a=1}} <!-- c -->\nx', [add(0, [['a', '2']])])).toBe(
    '{{Row|a=1}} <!-- c -->\n{{Row|a=2}}\nx'
  )
  expect(apply('{{Row|a=1}} text', [add(0, [['a', '2']])])).toBe('{{Row|a=1}}\n{{Row|a=2}} text')
})

test('changes of one call speak of the rows as read', () => {
  const t = '{{Row|a=1}}\n{{Row|a=2}}\n{{Row|a=3}}\n'
  expect(apply(t, [set(0, 'a', '4'), move(0, 1), set(1, 'a', '5'), del(1)])).toBe(
    '{{Row|a=4}}\n{{Row|a=3}}\n'
  )
  expect(apply(t, [del(0), add(0, [['a', '0']])])).toBe('{{Row|a=0}}\n{{Row|a=2}}\n{{Row|a=3}}\n')
  expect(apply(t, [move(2, 0), add(2, [['a', '4']]), add(2, [['a', '5']])])).toBe(
    '{{Row|a=1}}\n{{Row|a=3}}\n{{Row|a=2}}\n{{Row|a=4}}\n{{Row|a=5}}\n'
  )
  expect(apply(t, [move(1, 1)])).toBe(t)
  expect(apply('{{Row|a=1}}\n{{Row|a=2}}', [del(1), add(1, [['a', '3']])])).toBe('{{Row|a=1}}\n{{Row|a=3}}')
  expect(apply(t, [set(0, 'a', '6'), set(0, 'a', '7')])).toBe('{{Row|a=7}}\n{{Row|a=2}}\n{{Row|a=3}}\n')
})

describe('new parameters', () => {
  const order = ['a', 'b', 'c', 'd']
  test('several, by the order', () =>
    expect(apply('{{Row|b=2}}', [set(0, 'd', '4'), set(0, 'a', '1'), set(0, 'c', '3'), set(0, 'z', '5')], order)).toBe(
      '{{Row|a=1|b=2|c=3|d=4|z=5}}'
    ))
  test('after an empty value that is filled at once', () => {
    expect(apply('{{Row\n| a =\n}}', [set(0, 'a', '1'), set(0, 'b', '2')], order)).toBe(
      '{{Row\n| a = 1\n| b = 2\n}}'
    )
    expect(apply('{{Row\n| z = \n| c = 3\n}}', [set(0, 'z', '1'), set(0, 'b', '2')], order)).toBe(
      '{{Row\n| z = 1\n| b = 2\n| c = 3\n}}'
    )
  })
  test('in a row without any', () =>
    expect(apply('{{Row}}', [set(0, 'a', '1')])).toBe('{{Row\n| a = 1\n}}'))
  test('with = in the value', () =>
    expect(apply('{{Row|a=1}}', [set(0, 'b', 'x=y')])).toBe('{{Row|a=1|b=x=y}}'))
})

test("setting '' keeps the parameter", () =>
  expect(apply('{{Row\n| a = 1\n| b = 2\n}}', [set(0, 'a', '')])).toBe('{{Row\n| a = \n| b = 2\n}}'))

describe('a row put first in its table', () => {
  test('stands before the first row, past what follows the header', () => {
    expect(apply('== A ==\n{{Head}}\n<!-- c -->\n{{Row|a=1}}\n', [add('start', [['a', '2']])])).toBe(
      '== A ==\n{{Head}}\n<!-- c -->\n{{Row|a=2}}\n{{Row|a=1}}\n'
    )
    expect(apply('{{Row\r\n|  a = 1\r\n}}\r\n', [add('start', [['a', '2']])])).toBe(
      '{{Row\r\n|  a = 2\r\n}}\r\n{{Row\r\n|  a = 1\r\n}}\r\n'
    )
    expect(apply('{{Head}}{{Row|a=1}}', [add('start', [['a', '2']]), add('start', [['a', '3']])])).toBe(
      '{{Head}}{{Row|a=2}}\n{{Row|a=3}}\n{{Row|a=1}}'
    )
    expect(apply('{{Row|a=1}}\n{{Row|a=2}}\n', [move(1, 'start')])).toBe('{{Row|a=2}}\n{{Row|a=1}}\n')
  })

  test('of an empty table is its only row, as at its end', () => {
    const text = '{{Head}}\n{{End}}'
    expect(apply(text, [add('start', [['a', '1']])])).toBe(apply(text, [add(null, [['a', '1']])]))
  })

  test('may stand before a row that is not closed', () =>
    expect(apply('{{Head}}\n{{Row|a={{x\n}}', [add('start', [['a', '1']])])).toBe(
      '{{Head}}\n{{Row\n| a = 1\n}}\n{{Row|a={{x\n}}'
    ))
})

describe('a move of a row to its own place', () => {
  const text = '{{Head}}\n  {{Row|a=1}} <!-- one -->\n<!-- n -->\n {{Row|a=2}}\n\n{{Row|a=3}}'

  test.each<[number, Place]>([
    [0, 0],
    [1, 1],
    [2, 2],
    [1, 0],
    [2, 1],
    [0, 'start'],
    [2, null]
  ])('changes no byte: row %i after %j', (row, after) => {
    expect(apply(text, [move(row, after)])).toBe(text)
    expect(apply(text, [move(row, after), set(row, 'a', '9')])).toBe(text.replace(`a=${row + 1}`, 'a=9'))
  })

  test('still counts among rows put at the same place', () => {
    const t = '{{Row|a=1}}\n{{Row|a=2}}\n'
    expect(apply(t, [move(1, 0), add(0, [['a', '3']])])).toBe('{{Row|a=1}}\n{{Row|a=2}}\n{{Row|a=3}}\n')
    expect(apply(t, [add(null, [['a', '3']]), move(1, null)])).toBe(
      '{{Row|a=1}}\n{{Row|a=3}}\n{{Row|a=2}}\n'
    )
  })
})

test('a moved row keeps its indentation, and the comment after it stays', () => {
  expect(apply('  {{Row|a=1}}\n{{Row|a=2}}\n', [move(0, 1)])).toBe('{{Row|a=2}}\n  {{Row|a=1}}\n')
  expect(apply(' {{Row|a=1}} <!-- c -->\n{{Row|a=2}}\n', [move(0, 1)])).toBe(
    ' <!-- c -->\n{{Row|a=2}}\n {{Row|a=1}}\n'
  )
})

test('500 made-up pages: rows added, moved and deleted stand in the order asked', () => {
  const pick = random(11)
  for (let i = 0; i < 500; i += 1) {
    let last = 0
    const row = (): string => `${pick(3) ? '' : '  '}{{Row|ID=${++last}}}${pick(4) ? '' : ' <!-- c -->'}\n`
    const note = (): string => (pick(5) ? '' : '<!-- n -->\n')
    const text = Array.from(
      { length: 1 + pick(3) },
      () => `{{Head}}\n${Array.from({ length: pick(4) }, () => note() + row()).join('')}`
    ).join('')
    const p = page(text)
    const changes: Change[] = []
    for (let n = 1 + pick(5), c = 0; c < n; c += 1) {
      const kind = p.rows.length ? pick(5) : 0
      const table = pick(p.tables.length)
      const rows = p.tables[table]!.rows
      const places: Place[] = ['start', null, ...rows]
      const after = places[pick(places.length)]!
      const at = pick(Math.max(p.rows.length, 1))
      if (kind === 0) changes.push({ kind: 'add', after, table, values: [['ID', `n${c}`]], source })
      else if (kind === 1) changes.push({ kind: 'delete', row: at, source })
      else changes.push({ kind: 'move', row: at, after, table, source })
    }
    const deleted = new Set(changes.flatMap(c => (c.kind === 'delete' ? [c.row] : [])))
    const moves = new Map(changes.flatMap(c => (c.kind === 'move' ? [[c.row, c] as const] : [])))
    const id = (at: number): string => valueOf(p.rows[at]!, 'ID')
    // Each table: what is put first, then after each place of a row what is put there.
    const meant = p.tables.map((table, t) => {
      const putAt = (place: number | 'start'): string[] =>
        changes.flatMap(c => {
          if ((c.kind !== 'add' && c.kind !== 'move') || c.table !== t) return []
          if (c.kind === 'move' && (moves.get(c.row) !== c || deleted.has(c.row))) return []
          const where = c.after === null ? (table.rows.at(-1) ?? 'start') : c.after
          const here = where === 'start' && table.rows.length === 0 ? 'start' : where
          if (here !== place) return []
          return [c.kind === 'add' ? c.values[0]![1] : id(c.row)]
        })
      return [
        ...putAt('start'),
        ...table.rows.flatMap(at => [...(deleted.has(at) || moves.has(at) ? [] : [id(at)]), ...putAt(at)])
      ]
    })
    const changed = apply(text, changes.map(change => () => change))
    const after = page(changed)
    expect(
      after.tables.map(table => table.rows.map(at => valueOf(after.rows[at]!, 'ID'))),
      JSON.stringify({ text, changes })
    ).toEqual(meant)
    // A row that stays in the page is written as it was.
    for (const at of p.rows.keys()) {
      const { start, end } = p.rows[at]!.span
      if (!deleted.has(at)) expect(changed).toContain(text.slice(start, end))
    }
  }
})

/** mulberry32: the same numbers on every run. */
function random(seed: number): (below: number) => number {
  let state = seed
  return below => {
    state = (state + 0x6d2b79f5) | 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return (((t ^ (t >>> 14)) >>> 0) % below)
  }
}

const values = ['x', 'Old mill', '[[Mill|old]]', '{{r|5=x|y}}', '<ref name="a|b">t=1</ref>', 'a <!-- |c= --> b', 'k=l', '']
const between = ['', '<!-- {{Row|a=0}} -->\n', '{{Note|x|y=z}}\n', 'text<ref>a|b</ref>\n', '== H ==\n{{Head}}\n']
const fields = ['ID', 'name', 'photo', 'ref']

function madeUpPage(pick: (below: number) => number): string {
  const oneOf = (from: string[]): string => from[pick(from.length)]!
  const eol = pick(4) === 0 ? '\r\n' : '\n'
  const rows = Array.from({ length: 1 + pick(5) }, () => {
    const lines = pick(2) === 0
    const space = pick(2) === 0 ? ' ' : ''
    const params = fields
      .slice(0, 1 + pick(fields.length))
      .map(field => `|${space}${field}${space}=${space}${oneOf(values)}`)
    return lines ? `{{Row${eol}${params.join(eol)}${eol}}}${eol}` : `{{Row${params.join('')}}}${eol}`
  })
  return rows.map(row => oneOf(between) + row).join('') + oneOf(between)
}

/** The text without the values of the given parameters. */
function cut(p: Page, changed: Set<string>): string {
  const spans = p.rows.flatMap(row =>
    row.params.filter(param => changed.has(`${row.index} ${param.name}`)).map((param: Param) => param.valueSpan)
  )
  return spans.reduceRight((text, span) => text.slice(0, span.start) + text.slice(span.end), p.text)
}

test('500 made-up pages: only the values set change', () => {
  const pick = random(2026)
  for (let i = 0; i < 500; i += 1) {
    const before = page(madeUpPage(pick))
    const wanted = new Map<string, string>()
    const changes = Array.from({ length: 1 + pick(5) }, (): Change => {
      const row = before.rows[pick(before.rows.length)]!
      const param = row.params[pick(row.params.length)]!
      const to = values[pick(values.length)]!
      wanted.set(`${row.index} ${param.name}`, to)
      return { kind: 'set', row: row.index, field: param.name, from: param.value, to, source }
    })
    const after = page(applyChanges(before, changes, { rowTemplate: 'Row', order: fields }))
    expect(after.rows).toHaveLength(before.rows.length)
    for (const row of before.rows) {
      const read = after.rows[row.index]!.params.map(p => [p.name, p.value])
      expect(read).toEqual(row.params.map(p => [p.name, wanted.get(`${row.index} ${p.name}`) ?? p.value]))
    }
    const changed = new Set(wanted.keys())
    expect(cut(after, changed)).toBe(cut(before, changed))
  }
})

/** The text between the rows, without blanks. */
function around(p: Page): string {
  return p.rows
    .reduceRight((text, row) => text.slice(0, row.span.start) + text.slice(row.span.end), p.text)
    .replace(/\s/g, '')
}

test('500 made-up pages: rows added, deleted and moved', () => {
  const pick = random(12)
  for (let i = 0; i < 500; i += 1) {
    const before = page(madeUpPage(pick))
    const anyRow = (): number => pick(before.rows.length)
    const gone = new Set<number>()
    let added = 0
    const builds = Array.from({ length: 1 + pick(4) }, (): Build => {
      const row = anyRow()
      const anchor = anyRow()
      const table = before.tables.findIndex(t => t.rows.includes(anchor))
      const kind = pick(3)
      if (kind === 0) {
        gone.add(row)
        return del(row)
      }
      if (kind === 1) {
        added += 1
        return add(anchor, [['ID', 'new']], table)
      }
      return move(row, anchor, table)
    })
    const changes = builds.map(build => build(before))
    const after = page(applyChanges(before, changes, { rowTemplate: 'Row', order: fields }))
    expect(after.rows).toHaveLength(before.rows.length - gone.size + added)
    expect(around(after)).toBe(around(before))
  }
})

test('a row moved twice stands where the last move puts it', () => {
  const t = '{{Row|a=1}}\n{{Row|a=2}}\n{{Row|a=3}}\n'
  expect(apply(t, [move(0, 2), move(0, 1)])).toBe('{{Row|a=2}}\n{{Row|a=1}}\n{{Row|a=3}}\n')
})

describe('rows held inside a row', () => {
  const ref =
    '{{Row\n|ID = 1\n|name = a<ref name="x">\n|year = 1\n}}\n{{Row\n|ID = 2\n}}\n{{Row\n|ID = 3\n|name = b<ref>c</ref>\n|year = 3\n}}\n'
  const commented = '{{Row\n|ID = 1\n|name = a<!-- {{Row|ID=8}} -->\n|year = 1\n}}\n{{Row\n|ID = 2\n}}\n'

  const refusal = (text: string, build: Build): ChangeError => {
    try {
      apply(text, [build])
    } catch (error) {
      return error as ChangeError
    }
    throw new Error('made')
  }

  test.each([
    ['set of the field that holds them', set(0, 'name', 'z')],
    ['set of another field', set(0, 'year', '9')],
    ['delete', del(0)],
    ['move', move(0, null)]
  ])('a row with rows in a reference refuses %s', (_, build) => {
    const error = refusal(ref, build)
    expect(error.reason).toBe('held')
    expect(error.held).toHaveLength(2)
  })

  test('rows in a comment keep their field, the row’s place, and leave the other fields free', () => {
    for (const build of [set(0, 'name', 'z'), del(0), move(0, null)]) {
      expect(refusal(commented, build).reason).toBe('held')
    }
    expect(apply(commented, [set(0, 'year', '9')])).toContain('|year = 9')
  })

  test.each(['-{', 'a -{x'])('a value that leaves %s open is refused', value =>
    expect(valueProblem(value)).toBe('brackets')
  )

  test('whole conversion markup stands in a value', () =>
    expect(valueProblem('-{a|b}-')).toBeNull())
})

describe('the name of a new row', () => {
  const both = { row: ['Row', 'Old row'], header: ['Head'], prefixes: ['Template'] }
  const added = (text: string, after: Place, table = 0): string => {
    const p = readPage(text, both)
    const change: Change = { kind: 'add', after, table, values: [['ID', '9']], source }
    return applyChanges(p, [change], { rowTemplate: 'Row', order: [] })
  }

  test('is that of the row before it, as it is written there', () => {
    expect(added('{{Old row\n| ID = 1\n}}\n{{Row\n| ID = 2\n}}\n', 0)).toBe(
      '{{Old row\n| ID = 1\n}}\n{{Old row\n| ID = 9\n}}\n{{Row\n| ID = 2\n}}\n'
    )
    expect(added('{{Old row\n| ID = 1\n}}\n{{Row\n| ID = 2\n}}\n', 1)).toContain('{{Row\n| ID = 9')
    expect(added('{{Template:old_row <!-- a|b -->|ID=1}}\n', 0)).toContain('{{Template:old_row|ID=9')
  })

  test('is that of the next row where none is before it', () =>
    expect(added('== A ==\n{{Head}}\n{{Old row|ID=1}}\n', 'start')).toContain('{{Old row|ID=9'))

  test('in a section without rows is that of the section before', () =>
    expect(added('{{Head}}\n{{Old row|ID=1}}\n|}\n{{Head}}\n|}\n', null, 1)).toMatch(
      /\{\{Head\}\}\n\{\{Old row\s*\| ID = 9/
    ))

  test('goes by the order that moved and removed rows leave', () => {
    const p = readPage('{{Old row\n| ID = 1\n}}\n{{Row\n| ID = 2\n}}\n', both)
    const by = (...changes: Change[]): string =>
      applyChanges(p, changes, { rowTemplate: 'Other', order: [] })
    const made = (after: Place): Change => ({
      kind: 'add', after, table: 0, values: [['ID', '9']], source
    })
    const moved = (row: number, after: Place): Change => ({
      kind: 'move', row, after, table: 0, source
    })
    // Below the second row, which was moved to the start, and above it there.
    expect(by(moved(1, 'start'), made('start'))).toBe(
      '{{Row\n| ID = 2\n}}\n{{Row\n| ID = 9\n}}\n{{Old row\n| ID = 1\n}}\n'
    )
    expect(by(made('start'), moved(1, 'start'))).toContain('{{Row\n| ID = 9')
    // At the end, after the first row, which was moved there.
    expect(by(moved(0, 1), made(1))).toContain('{{Old row\n| ID = 9')
    expect(by({ kind: 'delete', row: 0, source }, made(0))).toContain('{{Row\n| ID = 9')
    expect(
      by({ kind: 'delete', row: 0, source }, { kind: 'delete', row: 1, source }, made(1))
    ).toContain('{{Row\n| ID = 9')
  })

  test('on a page without rows is that of the configuration', () =>
    expect(added('{{Head}}\n|}\n', null)).toMatch(/\{\{Row\s*\| ID = 9/))
})
