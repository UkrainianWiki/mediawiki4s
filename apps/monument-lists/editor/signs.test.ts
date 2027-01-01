// @vitest-environment node
import { describe, expect, test } from 'vitest'

import { configFor, layoutOf } from '../config/lists.ts'
import { nearField, signsOf, valueSigns, type Sign } from './signs.ts'
import { applyChanges } from './wikitext/change.ts'
import { readPage } from './wikitext/page.ts'

const wlm = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!

const valueSigns_ = (field: string, value: string) => valueSigns(field, value, wlm).map(bare)
const header = '{{WLM-шапка}}\n'
const row = (body: string, id = '0001'): string => `{{ВЛП-рядок\n|ID = 99-999-${id}\n${body}\n}}`

/** A sign without its places, which fixes.test.ts tells. */
const bare = ({ at: _a, inValue: _i, text: _t, values: _v, ...sign }: Sign) => sign
const signs = (text: string) => signsOf(readPage(text, wlm.templates), wlm).map(bare)
/** The signs of one row under a header. */
const inRow = (body: string) => signs(header + row(body))

describe('a sound page', () => {
  test('has none', () => {
    const body = [
      '|назва = [[Example|the house]] [http://example.org [[x]]]<ref>a [[ b</ref>',
      '|адреса = <nowiki>[[</nowiki> <!-- ]] --> <ref name=a /> {{x|y}}',
      '|фото = Example house.jpg <!-- [[File:other.jpg]] -->'
    ].join('\n')
    expect(inRow(body)).toEqual([])
    expect(signs(`${header}${row('|назва = a')}\n${row('|назва = b', '0002')}\n|}`)).toEqual([])
  })
})

describe('what the reader refuses', () => {
  test('a row that does not end', () => {
    expect(signs(`${header}{{ВЛП-рядок\n|назва = a`)).toEqual([{ kind: 'unclosed', row: 0 }])
  })

  test('text without a field, after the field before it', () => {
    expect(inRow('|назва = a\n| stray\n|адреса = b')).toEqual([
      { kind: 'positional', row: 0, field: 'назва' }
    ])
    expect(inRow('|адреса = b\n|назва = a\n| stray')).toEqual([
      { kind: 'positional', row: 0, field: 'назва' }
    ])
    expect(signs(`${header}{{ВЛП-рядок| stray |назва = a}}`)).toEqual([
      { kind: 'positional', row: 0 }
    ])
  })

  test('a field given twice', () => {
    expect(inRow('|назва = a\n|назва = b')).toEqual([
      { kind: 'duplicate-param', row: 0, field: 'назва' }
    ])
  })
})

describe('a photo', () => {
  const form = [{ kind: 'photo-form', row: 0, field: 'фото' }]

  test.each([
    '[[File:Example.jpg]]',
    'File:Example.jpg',
    'image : Example.jpg',
    'файл:Example.jpg',
    'Зображення:Example.jpg',
    '<!-- new --> Файл:Example.jpg',
    'Example.jpg{{!}}thumb',
    'Example.jpg]]'
  ])('written as %s', value => {
    expect(inRow(`|фото = ${value}`)).toEqual(expect.arrayContaining(form))
  })

  test('not a name alone, nor a link elsewhere', () => {
    expect(inRow('|фото = Example: a house.jpg\n|назва = [[File:x.jpg]]')).toEqual([])
  })
})

describe('a lost bar', () => {
  test('a line of a value that names a field', () => {
    expect(inRow('|назва = a\n адреса = b')).toEqual([
      { kind: 'lost-bar', row: 0, field: 'назва', name: 'адреса' }
    ])
  })

  test('not a line of another word, nor one in a comment or a template', () => {
    const body = '|назва = a\n x = b\n<!--\nадреса = c\n-->\n{{t\n|адреса = d}}'
    expect(valueSigns_('назва', '{{t|{{u}}\n адреса = d}}')).toEqual([])
    expect(inRow(body)).toEqual([])
  })
})

describe('an unknown field', () => {
  test.each([
    ['назва-учтон', 'назва-уточн'],
    ['папсорт', 'паспорт'],
    ['Фото', 'фото'],
    ['id', 'ID'],
    ['нас пункт', 'нас_пункт'],
    ['адрса', 'адреса']
  ])('%s is near %s', (name, near) => {
    expect(inRow(`|${name} = a`)).toEqual([{ kind: 'unknown-field', row: 0, field: name, near }])
  })

  test('not another word of the same beginning', () => {
    expect(nearField('ref-date', wlm)).toBeUndefined()
  })

  test('near none', () => {
    expect(inRow('|something-else = a')).toEqual([
      { kind: 'unknown-field', row: 0, field: 'something-else' }
    ])
    expect(nearField('zz', wlm)).toBeUndefined()
  })

  test('a number is a place, not a name', () => {
    expect(inRow('|1 = a')).toEqual([])
  })
})

describe('what does not pair in a value', () => {
  const unbalanced = [{ kind: 'unbalanced', field: 'назва' }]

  test.each([
    'a [[b',
    'a]] b',
    ']] a [[',
    'a<ref>b',
    'a<ref name="x">b',
    'a</ref>'
  ])('%s', value => {
    expect(valueSigns_('назва', value)).toEqual(unbalanced)
  })

  test('a comment left open before the end of the page', () => {
    const found = signs(`${header}${row('|назва = a')}\n<!-- ${row('|назва = b', '0002')}`)
    expect(found).toEqual([
      { kind: 'unbalanced', row: 0 },
      { kind: 'commented-out', row: 0 }
    ])
  })
})

describe('around the rows', () => {
  test('a brace left over, and text on the line of the end', () => {
    expect(signs(`${header}${row('|назва = a')}}`)).toEqual([{ kind: 'stray-close', row: 0 }])
    expect(signs(`${header}${row('|назва = a')}\n}}`)).toEqual([{ kind: 'stray-close', row: 0 }])
    expect(signs(`${header}${row('|назва = a')} left over`)).toEqual([
      { kind: 'text-after', row: 0 }
    ])
  })

  test('rows in a comment', () => {
    const hidden = `<!--\n${row('|назва = b', '0002')}\n-->`
    expect(signs(`${header}${row('|назва = a')}\n${hidden}`)).toEqual([
      { kind: 'commented-out', row: 0 }
    ])
  })

  test('rows in nowiki or pre are text', () => {
    const shown = `<pre>${row('|назва = b', '0002')}</pre><nowiki>{{ВЛП-рядок}}</nowiki>`
    expect(signs(`${header}${row('|назва = a')}\n${shown}`)).toEqual([])
  })

  test('a table without its header, once, by its first row', () => {
    const rows = `${row('|назва = a')}\n${row('|назва = b', '0002')}`
    expect(signs(`== One ==\n${rows}`)).toEqual([{ kind: 'no-header', row: 0 }])
  })

  test('headings in a cell of one table need no header each', () => {
    const cell = '|-\n|colspan="9"|\n=== Two ===\n|-\n'
    const page = `{|\n${header}${row('|назва = a')}\n${cell}${row('|назва = b', '0002')}\n|}`
    expect(signs(page)).toEqual([])
  })

  test('a table after one that ended needs its own header', () => {
    const second = `${row('|назва = b', '0002')}\n${row('|назва = c', '0003')}\n|}`
    expect(signs(`${header}${row('|назва = a')}\n |}\n== Two ==\n${second}`)).toEqual([
      { kind: 'no-header', row: 1 }
    ])
    // Neither the end of a template nor a commented one ends a table.
    const kept = `${header}${row('|назва = a')}\n{{t\n|}}\n<!--\n|}\n-->\n== Two ==\n`
    expect(signs(kept + row('|назва = b', '0002'))).toEqual([])
  })

  test('a name of a row with something after it, which the wiki does not show', () => {
    const lost = '{{ВЛП-рядок   дублікат ID 99-999-0002\n|назва = b\n}}'
    expect(signs(`${header}${row('|назва = a')}\n${lost}`)).toContainEqual({
      kind: 'row-name',
      row: 0,
      name: 'дублікат ID 99-999-0002'
    })
    expect(signs(`${header}${row('|назва = a')}\n<!--${lost}--> {{ВЛП-рядок-x}}`)).toEqual([])
  })

  test('rows that an unclosed reference swallows, at the row that holds them', () => {
    const page = [
      header + row('|назва = a'),
      row('|назва = b<ref>c', '0002'),
      row('|назва = d', '0003'),
      row('|назва = e<ref>f</ref>', '0004')
    ].join('\n')
    expect(signs(page).filter(sign => sign.kind === 'swallowed')).toEqual([
      { kind: 'swallowed', row: 1, count: 2 }
    ])
  })

  test('a comment on the last line of a row does not hide the text after it', () => {
    expect(signs(`${header}${row('|назва = a')} <!-- x --> left`)).toEqual([
      { kind: 'text-after', row: 0 }
    ])
    expect(signs(`${header}${row('|назва = a')}<!-- x -->\n}}`)).toEqual([
      { kind: 'stray-close', row: 0 }
    ])
    expect(signs(`${header}${row('|назва = a')} <!-- x -->\n|}`)).toEqual([])
  })

  test('a start of a row that the page does not have', () => {
    const inner = '{{ВЛП-рядок|назва = a {{ВЛП-рядок|назва = [[b}}'
    expect(signs(header + inner)).toContainEqual({ kind: 'swallowed', row: 0, count: 1 })
    expect(signs(`${header}${row('|назва = a')}\n{{{ВЛП-рядок}}}`)).toEqual([])
  })
})

test('a row of the other template keeps its name when changed or moved, and gives it to a new one', () => {
  const old = (id: string, name: string): string =>
    `{{WLM-рядок\n|ID = 99-999-${id}\n|назва = ${name}\n}}`
  const page = readPage(`${header}${old('0001', 'a')}\n${old('0002', 'b')}\n`, wlm.templates)
  expect(page.rows).toHaveLength(2)
  const source = { kind: 'person' } as const
  const changed = applyChanges(
    page,
    [
      { kind: 'set', row: 0, field: 'назва', from: 'a', to: 'z', source },
      { kind: 'move', row: 0, table: 0, after: 1, source },
      { kind: 'add', table: 0, after: null, values: [['назва', 'n']], source }
    ],
    layoutOf(wlm)
  )
  expect(changed.match(/\{\{[^\n|]*-рядок/g)).toEqual(['{{WLM-рядок', '{{WLM-рядок', '{{WLM-рядок'])
  expect(changed.indexOf('0002')).toBeLessThan(changed.indexOf('= z'))
})
