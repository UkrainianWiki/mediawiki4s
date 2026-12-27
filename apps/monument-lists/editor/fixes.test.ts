// @vitest-environment node
import { describe, expect, test } from 'vitest'

import { configFor } from '../config/lists.ts'
import { check } from './checks.ts'
import { damage } from './damage.ts'
import { fixesOf, fixesOfValue, signsOf, valueSigns, type Fix, type Sign } from './signs.ts'
import { readPage, type Page } from './wikitext/page.ts'

const wlm = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!

const header = '{{WLM-шапка}}\n'
const row = (body: string, id = '0001'): string => `{{ВЛП-рядок\n|ID = 99-999-${id}\n${body}\n}}`
/** A page of the tested row between two sound ones. */
const before = `${header}${row('|назва = first', '0000')}\n`
const after = `\n${row('|назва = last', '0009')}\n|}`
const around = (tested: string): string => before + tested + after

const read = (text: string): Page => readPage(text, wlm.templates)
const signs = (text: string): Sign[] => signsOf(read(text), wlm)

const apply = (text: string, fix: Fix): string =>
  fix.edits
    .toSorted((a, b) => b.at.start - a.at.start)
    .reduce((left, { at, to }) => left.slice(0, at.start) + to + left.slice(at.end), text)

/** The one sign of a kind that the tested row has, its pieces, and the row after each fix. */
function told(tested: string, kind: Sign['kind']) {
  const text = around(tested)
  const found = signs(text).filter(sign => sign.kind === kind)
  expect(found).toHaveLength(1)
  const sign = found[0]!
  const fixes = fixesOf(read(text), sign, wlm).map(fix => {
    const fixed = apply(text, fix)
    // The sign is gone, none is new, and the other rows are as they were.
    const left = signs(fixed).map(s => s.kind)
    expect(left).not.toContain(kind)
    const known = new Set(signs(text).map(s => s.kind))
    expect(left.filter(k => !known.has(k))).toEqual([])
    expect(fixed.startsWith(before) && fixed.endsWith(after)).toBe(true)
    const result = fixed.slice(before.length, fixed.length - after.length)
    return [fix.kind, fix.safe, result, ...(fix.loses === undefined ? [] : [fix.loses])]
  })
  return { sign, pieces: sign.at.map(({ start, end }) => text.slice(start, end)), fixes }
}

describe('text without a field', () => {
  test('a display option after a photo is taken off', () => {
    const found = told(row('|фото = Example.jpg|thumb\n|назва = a'), 'positional')
    expect(found.pieces).toEqual(['|thumb'])
    expect(found.sign).toMatchObject({ field: 'фото', text: '|thumb' })
    expect(found.fixes[0]).toEqual([
      'remove',
      true,
      row('|фото = Example.jpg\n|назва = a'),
      '|thumb'
    ])
    expect(found.fixes.filter(([, safe]) => safe)).toHaveLength(1)
  })

  test('other text is joined to the value before it, or removed', () => {
    const found = told(row('|назва = a\n| b c\n|адреса = d'), 'positional')
    expect(found.pieces).toEqual(['| b c'])
    expect(found.fixes).toEqual([
      ['join', false, row('|назва = a{{!}} b c\n|адреса = d')],
      ['remove', false, row('|назва = a\n|адреса = d'), '| b c']
    ])
  })

  test('a field name without its = gets one', () => {
    const found = told(row('|назва = a\n|адреса d'), 'positional')
    expect(found.fixes[0]).toEqual(['add-equals', false, row('|назва = a\n|адреса= d')])
  })
})

describe('a doubled field', () => {
  test('with one value written twice, one goes', () => {
    const found = told(row('|назва = a\n|назва = a'), 'duplicate-param')
    expect(found.pieces).toEqual(['назва = a', 'назва = a'])
    expect(found.sign.values).toEqual({ first: 'a', second: 'a', same: true })
    expect(found.fixes).toEqual([['remove', true, row('|назва = a')]])
  })

  test('the empty one goes, wherever it stands', () => {
    expect(told(row('|назва =\n|назва = a'), 'duplicate-param').fixes).toEqual([
      ['remove', true, row('|назва = a')]
    ])
    expect(told(row('|назва = a\n|назва ='), 'duplicate-param').fixes).toEqual([
      ['remove', true, row('|назва = a')]
    ])
  })

  test('two values are for the person to choose', () => {
    const found = told(row('|назва = a\n|назва = b'), 'duplicate-param')
    expect(found.fixes).toEqual([
      ['keep-first', false, row('|назва = a'), 'b'],
      ['keep-second', false, row('|назва = b'), 'a']
    ])
  })
})

describe('a misspelt field', () => {
  test('is renamed when the right one is not there', () => {
    const found = told(row('|назва-учтон = a'), 'unknown-field')
    expect(found.pieces).toEqual(['назва-учтон'])
    expect(found.fixes).toEqual([['rename', true, row('|назва-уточн = a')]])
  })

  test('with the right one there, either value is kept', () => {
    const found = told(row('|назва-уточн = a\n|назва-учтон = b'), 'unknown-field')
    expect(found.fixes).toEqual([
      ['keep-first', false, row('|назва-уточн = a'), 'b'],
      ['keep-second', false, row('|назва-уточн = b'), 'a']
    ])
    const empty = told(row('|назва-уточн =\n|назва-учтон = b'), 'unknown-field')
    expect(empty.fixes).toEqual([['keep-second', true, row('|назва-уточн = b')]])
  })
})

describe('a photo in a wrong form', () => {
  test.each([
    ['File:Example.jpg', ['File:'], true],
    ['[[File:Example.jpg|thumb]]', ['[[File:', '|thumb]]'], true],
    ['Example.jpg{{!}}thumb', ['{{!}}thumb'], true],
    ['[[File:Example.jpg|thumb|A house]]', ['[[File:', '|thumb|A house]]'], false]
  ])('%s', (value, pieces, safe) => {
    const found = told(row(`|фото = ${value}`), 'photo-form')
    expect(found.pieces).toEqual(pieces)
    expect(found.fixes[0]!.slice(0, 3)).toEqual(['remove', safe, row('|фото = Example.jpg')])
  })
})

describe('what does not pair', () => {
  test('a link left open in a row that therefore does not end', () => {
    const found = told(row('|назва = [[a b, c'), 'unclosed')
    expect(found.pieces).toEqual(['[['])
    expect(found.fixes).toEqual([
      ['close', false, row('|назва = [[a b]], c')],
      ['unopen', false, row('|назва = a b, c')]
    ])
  })

  test('a row that does not end by itself', () => {
    const found = told('{{ВЛП-рядок\n|ID = 99-999-0001\n|назва = a', 'unclosed')
    expect(found.pieces).toEqual(['{{'])
    expect(found.fixes).toEqual([['close', false, row('|назва = a')]])
  })

  // The row as it was before its `}}` was lost: what is put back leaves no blank behind it.
  test.each([
    ['lines', '{{ВЛП-рядок\n|ID = 99-999-0001\n|назва = a\n'],
    ['lines with blanks after the value', '{{ВЛП-рядок\n|ID = 99-999-0001\n|назва = a  \n'],
    ['lines with an indented end', '{{ВЛП-рядок\n|ID = 99-999-0001\n|назва = a\n  '],
    ['one line', '{{ВЛП-рядок |ID = 99-999-0001 |назва = a ']
  ])('a row whose end alone was taken out: %s', (_, own) => {
    const whole = `${header}${own}}}\n${row('|назва = last', '0009')}\n|}`
    const text = `${header}${own}\n${row('|назва = last', '0009')}\n|}`
    const sign = signs(text).find(one => one.kind === 'unclosed')!
    const [fix] = fixesOf(read(text), sign, wlm)
    expect(apply(text, fix!)).toBe(whole)
    const { changed, fewer, outside } = damage(read(text), read(whole), wlm, { rows: [0] })
    expect([changed, fewer, outside]).toEqual([[], false, false])
  })

  test('brackets that close nothing', () => {
    const found = told(row('|назва = a]] b'), 'unbalanced')
    expect(found.pieces).toEqual([']]'])
    expect(found.fixes).toEqual([['remove', false, row('|назва = a b'), ']]']])
  })

  test('a reference left open', () => {
    const found = told(row('|назва = a<ref name="x">b'), 'unbalanced')
    expect(found.pieces).toEqual(['<ref name="x">'])
    expect(found.fixes).toEqual([
      ['close', false, row('|назва = a<ref name="x">b</ref>')],
      ['unopen', false, row('|назва = ab'), '<ref name="x">']
    ])
  })

  test('a reference that swallows rows', () => {
    const tested = `${row('|назва = b<ref>c')}\n${row('|назва = d<ref>e</ref>', '0002')}`
    const found = told(tested, 'swallowed')
    expect(found.pieces).toEqual(['<ref>'])
    expect(found.fixes.map(([kind]) => kind)).toEqual(['close', 'unopen'])
  })
})

describe('around a row', () => {
  test('braces that close nothing', () => {
    const found = told(`${row('|назва = a')}}}`, 'stray-close')
    expect(found.pieces).toEqual(['}}'])
    expect(found.fixes).toEqual([['remove', false, row('|назва = a'), '}}']])
  })

  test('text on the line of its end', () => {
    const found = told(`${row('|назва = a')} left over  `, 'text-after')
    expect(found.pieces).toEqual(['left over'])
    expect(found.fixes).toEqual([
      ['remove', false, `${row('|назва = a')}   `, 'left over'],
      ['comment', false, `${row('|назва = a')} <!--left over-->  `]
    ])
  })

  test('a long piece is cut in what is told', () => {
    const long = 'word '.repeat(30).trim()
    const found = told(`${row('|назва = a')} ${long}`, 'text-after')
    expect(found.sign.text).toBe(`${long.slice(0, 60)}…`)
  })

  test('a fix that would not mend is not offered', () => {
    // A comment cannot hold the end of one.
    const found = told(`${row('|назва = a')} left --> over`, 'text-after')
    expect(found.fixes.map(([kind]) => kind)).toEqual(['remove'])
  })
})

test('a lost bar is put back, unless the field is there already', () => {
  const found = told(row('|назва = a\n адреса = b'), 'lost-bar')
  expect(found.pieces).toEqual(['адреса ='])
  expect(found.fixes).toEqual([['add-bar', true, row('|назва = a\n |адреса = b')]])
  const twice = told(row('|адреса = c\n|назва = a\n адреса = b'), 'lost-bar')
  expect(twice.fixes).toEqual([])
})

test('the wiki’s own words for how a file is shown are taken off too', () => {
  expect(told(row('|фото = Example.jpg|міні|200пкс'), 'positional').fixes[0]).toMatchObject([
    'remove',
    true,
    row('|фото = Example.jpg'),
    '|міні|200пкс'
  ])
})

test('the sign of a value tells its places in the value too', () => {
  const [sign] = valueSigns('назва', 'a]] b', wlm)
  expect(sign).toMatchObject({ kind: 'unbalanced', at: [], inValue: [{ start: 1, end: 3 }] })
  expect(fixesOfValue('назва', 'a]] b', sign!, wlm)).toEqual([
    { kind: 'remove', edits: [], safe: false, loses: ']]', value: 'a b' }
  ])
})

test('the findings carry the places and the texts; the fixes are asked of them', () => {
  const text = around(row('|назва = a]] b'))
  const page = read(text)
  const rows = page.rows.map(({ index, params }) => ({
    row: index,
    values: new Map(params.map(p => [p.name, p.value]))
  }))
  const known = { missingFiles: new Set<string>() }
  const [finding] = check(rows, wlm, known, page)
  expect(finding!.text).toBe(']]')
  expect(finding!.at!.map(s => text.slice(s.start, s.end))).toEqual([']]'])
  expect(finding!.inValue).toEqual([{ start: 1, end: 3 }])
  expect(finding).not.toHaveProperty('fixes')
  const [fix] = fixesOf(page, { ...finding!, at: finding!.at! } as Sign, wlm)
  expect(apply(text, fix!)).toBe(around(row('|назва = a b')))
  // A value changed since is not the page's: it has places in itself only.
  rows[1]!.values.set('назва', 'z]]')
  const [changed] = check(rows, wlm, known, page)
  expect(changed).toMatchObject({ at: [], inValue: [{ start: 1, end: 3 }] })
  expect(fixesOfValue('назва', 'z]]', changed as Sign, wlm)[0]).toMatchObject({ value: 'z' })
})

describe('a reference without its own >', () => {
  test('takes no other line with it, and is completed', () => {
    const tested = row('|назва = a\n|ref-name = <ref name="x"/\n|адреса = b <br>\n|рік = c')
    const found = told(tested, 'unbalanced')
    expect(found.pieces).toEqual(['<ref name="x"/'])
    expect(found.fixes[0]).toEqual([
      'close',
      false,
      row('|назва = a\n|ref-name = <ref name="x"/>\n|адреса = b <br>\n|рік = c')
    ])
    for (const [, , result] of found.fixes) expect(result).toContain('|адреса = b <br>\n|рік = c')
  })

  test('the piece ends before the next bar, and what has no name is only removed', () => {
    const found = told(row('|ref-name = <ref name=|рік = c\n|адреса = b <br>'), 'unbalanced')
    expect(found.pieces).toEqual(['<ref name='])
    for (const [, , result] of found.fixes) expect(result).toContain('|адреса = b <br>')
  })

  test('a reference with nothing after it is closed by itself', () => {
    const found = told(row('|назва = a\n|ref-name = <ref name="x">\n|адреса = b'), 'unbalanced')
    expect(found.fixes[0]).toEqual([
      'close',
      false,
      row('|назва = a\n|ref-name = <ref name="x"/>\n|адреса = b')
    ])
  })
})

describe('a fix is tried on the whole page', () => {
  const swallowing = [row('|назва = <ref>a', '0001'), row('|назва = b', '0002')]

  test('a closing that would take rows with it is not offered', () => {
    const tested = [...swallowing, row('|назва = <ref>c', '0003'), row('|назва = d</ref>', '0004')]
    const text = around(tested.join('\n'))
    const sign = signs(text).find(s => s.kind === 'swallowed')!
    for (const fix of fixesOf(read(text), sign, wlm)) {
      const after = read(apply(text, fix))
      expect(after.rows.length).toBeGreaterThan(read(text).rows.length)
    }
    expect(fixesOf(read(text), sign, wlm).length).toBeGreaterThan(0)
  })

  test('one of several open references is enough', () => {
    const tested = [
      row('|назва = <ref>a', '0001'),
      row('|назва = <ref>b', '0002'),
      row('|назва = c', '0003'),
      row('|назва = d</ref>', '0004')
    ].join('\n')
    const text = around(tested)
    const sign = signs(text).find(s => s.kind === 'swallowed')!
    const fixes = fixesOf(read(text), sign, wlm)
    expect(fixes.length).toBeGreaterThan(0)
    const held = (t: string): number =>
      signs(t).reduce((sum, s) => sum + (s.kind === 'swallowed' ? s.count! : 0), 0)
    for (const fix of fixes) expect(held(apply(text, fix))).toBeLessThan(held(text))
  })

  test('other rows changed, text outside them and words gone are told by damage', () => {
    const text = around(row('|назва = a b\n|адреса = c'))
    const before = read(text)
    const changed = (to: string) => damage(before, read(to), wlm, { rows: [1] })
    expect(changed(text.replace('a b', 'a'))).toEqual({
      changed: [],
      fewer: false,
      outside: false,
      lost: ['b']
    })
    expect(changed(text.replace('= last', '= least')).changed).toEqual([2])
    expect(changed(text.replace(header, '{{WLM-шапка}} x\n')).outside).toBe(true)
    expect(changed(text.replace(`${row('|назва = last', '0009')}\n`, '')).fewer).toBe(true)
    expect(changed(text.replace('a b\n|адреса', 'a b\n |адреса')).lost).toEqual([])
  })
})

describe('a link', () => {
  test.each([
    ['[[a]', '[[a]]'],
    ['[[a] b', '[[a]] b'],
    ['[[a|b]', '[[a|b]]']
  ])('%s is completed with the one missing bracket', (value, mended) => {
    const found = told(row(`|назва = ${value}`), 'unclosed')
    expect(found.fixes[0]).toEqual(['close', false, row(`|назва = ${mended}`)])
  })

  test.each(['[[[a]]', 'a [[b]]]', '[[[[a]]'])('%s gets no third bracket', value => {
    const text = around(row(`|назва = ${value}`))
    for (const sign of signs(text)) {
      for (const fix of fixesOf(read(text), sign, wlm)) {
        expect(apply(text, fix)).not.toContain(']]]')
      }
    }
  })
})

describe('a field name alone', () => {
  test.each(['широта', 'wikidata'])('%s gets its = first', name => {
    const found = told(row(`|назва = a\n|${name}`), 'positional')
    expect(found.fixes[0]).toEqual(['add-equals', false, row(`|назва = a\n|${name}=`)])
  })

  test.each(['ID', 'широта', 'довгота', 'охоронний номер', 'wikidata'])(
    'nothing is joined to %s',
    name => {
      const found = told(row(`|назва = a\n|${name} = 1\n| b`), 'positional')
      expect(found.fixes.map(([kind]) => kind)).not.toContain('join')
    }
  )
})

describe('one break is told once', () => {
  test.each(['[[a', '<!-- a'])('%s', value => {
    const kinds = signs(around(row(`|назва = ${value}`))).map(s => s.kind)
    expect(kinds).toContain('unclosed')
    expect(kinds).not.toContain('unbalanced')
  })

  test('a comment is not closed after the row has ended', () => {
    const text = around(row('|назва = a <!-- b'))
    for (const sign of signs(text)) {
      for (const fix of fixesOf(read(text), sign, wlm)) {
        const after = read(apply(text, fix))
        expect(after.rows).toHaveLength(3)
        expect(after.rows.every(r => r.problem === undefined)).toBe(true)
      }
    }
  })
})

describe('a row template with its name run on', () => {
  const broken = '{{ВЛП-рядок ID = 99-999-0005\n|назва = x\n}}'

  test('is told at the broken one, and gets its bar', () => {
    const text = around(broken)
    const sign = signs(text).find(s => s.kind === 'row-name')!
    expect(sign.row).toBe(1)
    const fixes = fixesOf(read(text), sign, wlm)
    expect(fixes.map(f => [f.kind, f.safe])).toEqual([['add-bar', true]])
    expect(apply(text, fixes[0]!)).toBe(around(broken.replace('рядок ID', 'рядок |ID')))
  })
})

test('a row start that another follows is taken off', () => {
  const text = around(`{{ВЛП-рядок\n${row('|назва = a')}`)
  const sign = signs(text).find(s => s.kind === 'row-name')!
  const [fix] = fixesOf(read(text), sign, wlm)
  expect(fix).toMatchObject({ kind: 'remove', safe: false, loses: '{{ВЛП-рядок' })
  expect(apply(text, fix!)).toBe(around(row('|назва = a')))
})

test('a photo given as the address of its page on Commons gets its name', () => {
  const found = told(
    row('|фото = https://commons.wikimedia.org/wiki/File:Old_house%2C_1.jpg'),
    'photo-form'
  )
  expect(found.fixes).toEqual([
    [
      'remove',
      false,
      row('|фото = Old house, 1.jpg'),
      'https://commons.wikimedia.org/wiki/File:Old_house%2C_1.jpg'
    ]
  ])
})

test('a row whose end is missing before the next row of the table ends there', () => {
  const tested = '{{ВЛП-рядок\n|ID = 99-999-0001\n|назва = a\n|-'
  const found = told(tested, 'unclosed')
  expect(found.fixes[0]).toEqual(['close', false, row('|назва = a') + '\n|-'])
})

describe('a fix leaves its row ending', () => {
  test('no photo fix while its link is unclosed', () => {
    const text = around(row('|фото = [[Файл:X.jpg\n|галерея ='))
    const found = signs(text)
    expect(found.map(s => s.kind)).toContain('unclosed')
    for (const sign of found.filter(s => s.kind === 'photo-form')) {
      expect(fixesOf(read(text), sign, wlm)).toEqual([])
      expect(fixesOfValue('фото', '[[Файл:X.jpg\n|галерея =\n}}', sign, wlm)).toEqual([])
    }
    const close = fixesOf(read(text), found.find(s => s.kind === 'unclosed')!, wlm)
    expect(apply(text, close[0]!)).toContain('|галерея =')
  })

  test('no other fix is offered in a row that stays unclosed', () => {
    const text = around(row('|назва = [[a\n|нзва = b'))
    for (const sign of signs(text).filter(s => s.kind !== 'unclosed')) {
      for (const fix of fixesOf(read(text), sign, wlm)) {
        expect(read(apply(text, fix)).rows.every(r => r.problem !== 'unclosed')).toBe(true)
      }
    }
  })
})

describe('what a fix tells and offers', () => {
  test('keeping one of two values names only the other as lost', () => {
    const text = around(row('|wikidata = Q101\n|wikidata = Q102'))
    const fixes = fixesOf(read(text), signs(text).find(s => s.kind === 'duplicate-param')!, wlm)
    expect(fixes.map(f => [f.values!.value, f.loses])).toEqual([
      ['Q101', 'Q102'],
      ['Q102', 'Q101']
    ])
  })

  test('a reference tag is not taken out where that joins two texts into a number', () => {
    const text = around(row('|охоронний номер = 2033-Пл<ref>131'))
    const fixes = signs(text).flatMap(s => fixesOf(read(text), s, wlm))
    expect(fixes.map(f => f.kind)).not.toContain('unopen')
    expect(fixes.map(f => f.kind)).toContain('close')
  })

  test('a closing tag without its > gets it', () => {
    const text = around(row('|назва = a<ref>131</ref'))
    const fixes = signs(text).flatMap(s => fixesOf(read(text), s, wlm))
    const mended = fixes.map(fix => apply(text, fix))
    expect(mended).toContain(text.replace('131</ref', '131</ref>'))
    expect(mended.join()).not.toContain('</ref</ref>')
  })

  test('a reference that swallows rows is not told as unbalanced too', () => {
    const tested = [row('|назва = <ref>a', '0001'), row('|назва = b</ref>', '0002')].join('\n')
    const found = signs(around(tested))
    const at = found.find(s => s.kind === 'swallowed')!.at[0]!.start
    expect(found.filter(s => s.kind === 'unbalanced' && s.at.some(a => a.start === at))).toEqual([])
  })
})

describe('a sign of another page', () => {
  const doubled = around(row('|назва = a\n|назва = a'))

  test('has no fix, though the row stands at the same index', () => {
    const [sign] = signs(doubled)
    expect(fixesOf(read(doubled), sign!, wlm)).not.toEqual([])
    const moved = doubled.replace('|назва = first', '|назва = first, longer')
    expect(fixesOf(read(moved), sign!, wlm)).toEqual([])
  })

  test('of a value that is another has none either', () => {
    const [sign] = valueSigns('фото', 'x.jpg|thumb', wlm)
    expect(fixesOfValue('фото', 'x.jpg|thumb', sign!, wlm)).not.toEqual([])
    expect(fixesOfValue('фото', 'longer name.jpg|thumb', sign!, wlm)).toEqual([])
  })
})

describe('a template left open inside a row that has its end', () => {
  test('is the one marked, and is closed at the end of its field', () => {
    const found = told(row('|назва = {{lang|en|Mill\n|фото = x.jpg'), 'unclosed')
    expect(found.pieces).toEqual(['{{'])
    expect(found.sign.at[0]!.start).toBeGreaterThan(before.length + 10)
    expect(found.fixes[0]).toEqual([
      'close',
      false,
      row('|назва = {{lang|en|Mill}}\n|фото = x.jpg')
    ])
  })

  test('is not looked for where the row’s own end is missing', () => {
    const text = around('{{ВЛП-рядок\n|ID = 99-999-0001\n|назва = {{a|b}}')
    const sign = signs(text).find(one => one.kind === 'unclosed')!
    expect(sign.at[0]!.start).toBe(before.length)
  })
})
