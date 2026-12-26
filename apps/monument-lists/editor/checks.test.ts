// @vitest-environment node
import { describe, expect, test } from 'vitest'

import { configFor, listConfig } from '../config/lists.ts'
import { check, type Finding, type RowValues } from './checks.ts'
import { valueProblem } from './wikitext/change.ts'
import { readPage } from './wikitext/page.ts'

const wlm = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!

type Values = Record<string, string>

/** Rows numbered from 0, each with a good id of its own unless it gives one. */
function rows(...given: Values[]): RowValues[] {
  return given.map((values, row) => ({
    row,
    values: new Map(Object.entries({ ID: `99-999-${String(row).padStart(4, '0')}`, ...values }))
  }))
}

const found = (values: Values[], known: { missing?: string[]; orders?: string[] } = {}): Finding[] =>
  check(rows(...values), wlm, {
    missingFiles: new Set(known.missing),
    orders: known.orders && new Set(known.orders)
  })

/** Findings without what a sign tells of its place. */
const bare = (findings: Finding[]) =>
  findings.map(({ at: _a, inValue: _i, text: _t, values: _v, sign: _s, ...finding }) => finding)

const kinds = (...values: Values[]) => found(values).map(f => [f.row, f.kind, f.field])

describe('ids', () => {
  test('a row without one, not one with it', () => {
    expect(found([{ ID: ' ' }, {}])).toEqual([
      { row: 0, field: 'ID', kind: 'id-missing', stops: false }
    ])
    expect(found([{ ID: '<!-- soon -->' }]).map(f => f.kind)).toEqual(['id-missing'])
  })

  test('of a wrong form', () => {
    expect(kinds({ ID: '99-999-001' }, { ID: '99-999-0001<!-- checked -->' })).toEqual([
      [0, 'id-form', 'ID']
    ])
  })

  test('of any form without a pattern', () => {
    const config = { ...wlm, idPattern: undefined }
    expect(check(rows({ ID: '7' }), config, { missingFiles: new Set() })).toEqual([])
  })

  test('shared by rows, each pointing at another', () => {
    const same = { ID: '99-999-0009' }
    expect(found([same, {}, same, same]).map(f => [f.row, f.kind, f.other])).toEqual([
      [0, 'id-twice', 2],
      [2, 'id-twice', 0],
      [3, 'id-twice', 0]
    ])
  })

  test('are never equal when empty', () => {
    expect(found([{ ID: '' }, { ID: '' }]).map(f => f.kind)).toEqual(['id-missing', 'id-missing'])
  })

  test('of several fields are compared whole', () => {
    const config = listConfig({
      country: 'xx',
      lang: 'en',
      project: 'wikipedia',
      rowTemplate: 'Row',
      primkey: ['region', 'id'],
      fields: [
        { source: 'area', dest: 'region' },
        { source: 'No', dest: 'id' }
      ]
    })
    const page = rows(
      { area: 'a', No: '1' },
      { area: 'b', No: '1' },
      { area: 'a', No: '1' },
      { area: '', No: '' },
      { area: '', No: '' }
    )
    const findings = check(page, config, { missingFiles: new Set() })
    expect(findings.map(f => [f.row, f.kind, f.field])).toEqual([
      [0, 'id-twice', 'area'],
      [2, 'id-twice', 'area'],
      [3, 'id-missing', 'area'],
      [4, 'id-missing', 'area']
    ])
  })
})

describe('register numbers', () => {
  const field = 'охоронний номер'

  test('the same in two rows', () => {
    expect(found([{ [field]: '118-Кв' }, { [field]: '119-Кв' }, { [field]: '118-Кв' }])).toEqual([
      { row: 0, field, kind: 'number-twice', stops: false, other: 2 },
      { row: 2, field, kind: 'number-twice', stops: false, other: 0 }
    ])
  })

  test('nothing where there is no number', () => {
    for (const none of ['', 'б/н', '-', '{{n/a|2}}', '<ref name="r1"/>']) {
      expect(kinds({ [field]: none }, { [field]: none }), none).toEqual([])
    }
  })

  test('are compared without references, comments and templates', () => {
    const written = [
      '12<ref name="a1"/>',
      '12<ref>{{x|3}}</ref>',
      '<!-- 5 --> 12{{y|{{z|4}}}}<REF name=b>5</REF >'
    ]
    expect(found(written.map(value => ({ [field]: value }))).map(f => f.kind)).toEqual([
      'number-twice',
      'number-twice',
      'number-twice'
    ])
  })

  test('may be shared by the parts of a complex', () => {
    expect(kinds({ [field]: '7', комплекс: 'begin' }, { [field]: '7' }, { [field]: '7' })).toEqual([])
    expect(kinds({ [field]: '7', комплекс: '<!-- -->' }, { [field]: '7' })).toHaveLength(2)
  })

  test('are all compared without a complex field', () => {
    const config = { ...wlm, complexField: undefined }
    const page = rows({ [field]: '7', комплекс: '1' }, { [field]: '7' })
    expect(check(page, config, { missingFiles: new Set() })).toHaveLength(2)
  })
})

describe('coordinates', () => {
  const lat = 'широта'
  const lon = 'довгота'
  const good = { [lat]: '50.5', [lon]: '30' }

  test('badly written', () => {
    for (const written of ['50,5', '50.', '.5', '+50', '50.5<ref name="a"/>', '50° 30′']) {
      expect(kinds(good, { ...good, [lat]: written }), written).toEqual([[1, 'coord-form', lat]])
    }
    expect(kinds({ ...good, [lat]: '50.5<!-- map -->' })).toEqual([])
  })

  test('outside the country, the one that is out', () => {
    expect(kinds(good, { ...good, [lat]: '10.0' })).toEqual([[1, 'coord-outside', lat]])
    expect(kinds({ ...good, [lon]: '-30.5' })).toEqual([[0, 'coord-outside', lon]])
    expect(kinds({ [lat]: '44.0', [lon]: '40.3' }, { [lat]: '52.5', [lon]: '22.0' })).toEqual([])
  })

  test('anywhere on the globe without bounds, and not off it', () => {
    const config = { ...wlm, bounds: undefined }
    const checked = (latitude: string, longitude: string) =>
      check(rows({ [lat]: latitude, [lon]: longitude }), config, { missingFiles: new Set() }).map(
        f => [f.kind, f.field]
      )
    expect(checked('-90', '180')).toEqual([])
    expect(checked('90.5', '-180')).toEqual([['coord-outside', lat]])
    expect(checked('1000', '181')).toEqual([
      ['coord-outside', lat],
      ['coord-outside', lon]
    ])
  })

  test('only one of two, naming the empty one', () => {
    expect(kinds({ [lat]: '50.5' }, { [lon]: '30.5' }, {})).toEqual([
      [0, 'coord-half', lon],
      [1, 'coord-half', lat]
    ])
    expect(kinds({ [lat]: '50,5' })).toEqual([
      [0, 'coord-form', lat],
      [0, 'coord-half', lon]
    ])
    expect(kinds({ [lat]: '50,5', [lon]: '30' })).toEqual([[0, 'coord-form', lat]])
  })
})

describe('photos', () => {
  test('of a file known to be missing, by its name as MediaWiki reads it', () => {
    const missing = ['File:Old church.jpg']
    const written = [
      'Old church.jpg',
      'old_church.jpg',
      'file: old  church.jpg<!-- gone -->',
      'Old Church.jpg',
      'New church.jpg',
      ''
    ]
    const findings = found(written.map(value => ({ фото: value })), { missing })
    // The third is also told as a name in a wrong form.
    const others = findings.filter(f => f.kind !== 'photo-form')
    expect(others.map(f => [f.row, f.kind, f.field])).toEqual([
      [0, 'file-missing', 'фото'],
      [1, 'file-missing', 'фото'],
      [2, 'file-missing', 'фото']
    ])
  })

  test('keeps a colon that is part of the name', () => {
    const findings = found([{ фото: 'Church: east.jpg' }], { missing: ['East.jpg'] })
    expect(findings).toEqual([])
  })
})

describe('references', () => {
  const orders = ['999-2000']
  const referenced = (value: string) => found([{ 'ref-name': value }], { orders })

  test('to an order that is not known', () => {
    expect(referenced('{{нмку2|999-2020}}')).toEqual([
      { row: 0, field: 'ref-name', kind: 'reference-unknown', stops: false }
    ])
    expect(referenced('{{нмку2|999-2000}}')).toEqual([])
  })

  test('however the template is called', () => {
    for (const written of [
      '{{Шаблон:Нмку2 |1 = 999-2020 |стор=1}}',
      '<ref>{{нмку2|999-2020}}</ref>',
      '{{нмку2|999-2000}} {{нмку2|999-2020}} {{нмку2|999-2021}}',
      '{{нмку2}}'
    ]) {
      expect(referenced(written), written).toHaveLength(1)
    }
  })

  test('by the first parameter, wherever it stands', () => {
    for (const known of [
      '{{нмку2|стор=5|1=999-2000}}',
      '{{нмку2|стор=5|999-2000}}',
      '{{нмку2|[[a|b]]=c|999-2000}}',
      '{{нмку2|999-2020|1=999-2000}}',
      '{{x|{{нмку2|999-2000}}}}'
    ]) {
      expect(referenced(known), known).toEqual([])
    }
    for (const unknown of [
      '{{нмку2|стор=5|1=999-2020}}',
      '{{нмку2|стор=5|999-2020}}',
      '{{нмку2|1=999-2000|999-2020}}',
      '{{x|{{нмку2|999-2020}}}}'
    ]) {
      expect(referenced(unknown), unknown).toHaveLength(1)
    }
  })

  test('not where the first parameter cannot be read', () => {
    for (const written of ['{{нмку2|{{x}}}}', '{{нмку2|999-2000{{x|1}}}}', '{{нмку2|1={{{1}}}}}']) {
      expect(referenced(written), written).toEqual([])
    }
  })

  test('unknown with an empty or absent first parameter', () => {
    for (const written of ['{{нмку2|}}', '{{нмку2|стор=5}}', '{{нмку2|1=}}', '{{нмку2']) {
      expect(referenced(written), written).toHaveLength(1)
    }
  })

  test('with everything its first parameter holds, comments aside', () => {
    expect(referenced('{{нмку2|999-2000<nowiki>extra</nowiki>}}')).toHaveLength(1)
    expect(referenced('{{нмку2|999-2000<ref>a|b</ref>}}')).toHaveLength(1)
    expect(referenced('{{нмку2|999-2000<!-- a|b -->}}')).toEqual([])
    expect(referenced('{{нмку2<!-- c -->|999-2000}}')).toEqual([])
    expect(referenced('{{нмку2|<nowiki><!--</nowiki>}}')).toHaveLength(1)
  })

  test('not within nowiki', () => {
    expect(referenced('<nowiki>{{нмку2|999-2020}}</nowiki>')).toEqual([])
    expect(referenced('<!-- <nowiki> -->{{нмку2|999-2020}}<nowiki></nowiki>')).toHaveLength(1)
  })

  test('not of another template, a comment or a field of another kind', () => {
    expect(referenced('{{пкму1|999-2020}} <!-- {{нмку2|999-2020}} -->')).toEqual([])
    expect(found([{ назва: '{{нмку2|999-2020}}' }], { orders })).toEqual([])
  })

  test('none while the orders are not loaded', () => {
    expect(found([{ 'ref-name': '{{нмку2|999-2020}}' }])).toEqual([])
  })
})

describe('values that cannot be written', () => {
  const unsafe = ['[[a', 'a|b', '== a ==', '{{ВЛП-рядок}}']
  const changed = (value: string, fields: string[] = ['назва']) =>
    check([{ ...rows({ назва: value })[0]!, changed: new Set(fields) }], wlm, {
      missingFiles: new Set()
    })

  test('stop the saving, one for each problem', () => {
    const problems = unsafe.map(value => valueProblem(value, wlm.templates))
    expect(new Set(problems)).toEqual(new Set(['brackets', 'pipe', 'heading', 'template']))
    unsafe.forEach((value, i) => {
      expect(bare(changed(value))).toEqual([
        { row: 0, field: 'назва', kind: 'value-unsafe', problem: problems[i], stops: true }
      ])
    })
  })

  test('only where the person changed them', () => {
    expect(changed('a|b', ['рік'])).toEqual([])
    expect(found([{ назва: 'a|b' }])).toEqual([])
    expect(changed('[[a|b]]')).toEqual([])
  })
})

describe('signs of broken markup', () => {
  test('of a value as it stands, without the page', () => {
    const value = { назва: 'a\n адреса = b [[c', фото: 'File:x.jpg', 'назва-учтон': 'a', zzz: 'b' }
    expect(bare(found([value]))).toEqual([
      { row: 0, field: 'назва', kind: 'lost-bar', name: 'адреса', stops: false },
      { row: 0, field: 'назва', kind: 'unbalanced', stops: false },
      { row: 0, field: 'фото', kind: 'photo-form', stops: false },
      { row: 0, field: 'назва-учтон', kind: 'unknown-field', near: 'назва-уточн', stops: false }
    ])
  })

  test('are not told beside what says the same', () => {
    const given = rows({ фото: 'x.jpg|thumb', назва: 'a [[b' }, { фото: 'File:x.jpg' })
    given[0]!.changed = new Set(['фото', 'назва'])
    const known = { missingFiles: new Set(['File:x.jpg']) }
    expect(check(given, wlm, known).map(f => [f.row, f.kind, f.field])).toEqual([
      [0, 'value-unsafe', 'назва'],
      [0, 'value-unsafe', 'фото'],
      [1, 'photo-form', 'фото'],
      [1, 'file-missing', 'фото']
    ])
  })

  test('that only the page tells, when it is given', () => {
    const row = (id: string, body = ''): string => `{{ВЛП-рядок\n|ID = 99-999-${id}${body}\n}}`
    const hidden = `<!--\n${row('0009')}\n-->`
    const page = readPage(`${row('0000', '\n| stray')}}\n${row('0001')}\n${hidden}`, wlm.templates)
    const given = rows({}, {})
    const known = { missingFiles: new Set<string>() }
    expect(check(given, wlm, known)).toEqual([])
    expect(bare(check(given, wlm, known, page))).toEqual([
      { row: 0, field: 'ID', kind: 'positional', stops: false },
      { row: 0, kind: 'stray-close', stops: false },
      { row: 0, kind: 'no-header', stops: false }
    ])
    // A row that is not checked has nothing told of it.
    expect(check(given.slice(1), wlm, known, page)).toEqual([])
  })
})

describe('a page', () => {
  test('gives its findings by row, then by the order of fields', () => {
    const page: Values[] = [
      { фото: 'Gone.jpg', широта: '50,5', довгота: '30', ID: '1' },
      { широта: '10', довгота: '30' }
    ]
    const given = rows(...page).toReversed()
    given[1]!.changed = new Set(['ref-name', 'фото'])
    given[1]!.values.set('ref-name', 'a|b')
    const findings = check(given, wlm, { missingFiles: new Set(['Gone.jpg']) })
    expect(findings.map(f => [f.row, f.field])).toEqual([
      [0, 'ID'],
      [0, 'широта'],
      [0, 'фото'],
      // Not in the order: after those that are.
      [0, 'ref-name'],
      [1, 'широта']
    ])
  })

  test('of many rows is checked in time that grows with their number', () => {
    const page = (count: number) =>
      rows(
        ...Array.from({ length: count }, (_, i) => ({
          ID: `99-${String(Math.floor(i / 10_000)).padStart(3, '0')}-${String(i % 10_000).padStart(4, '0')}`,
          // Every hundredth repeats a number.
          'охоронний номер': `${i % 100 === 0 ? 0 : i}`,
          'ref-name': `{{нмку2|${i}-2020}}`
        }))
      )
    const known = { missingFiles: new Set<string>(), orders: new Set<string>() }
    /** The fastest of three runs, which a busy machine slows the least. */
    const timed = (count: number): number => {
      const given = page(count)
      return Math.min(
        ...[1, 2, 3].map(() => {
          const started = performance.now()
          expect(check(given, wlm, known)).toHaveLength(count + count / 100)
          return performance.now() - started
        })
      )
    }
    const few = timed(5_000)
    // Four times the rows: about four times the time, sixteen were every row compared with every other.
    expect(timed(20_000)).toBeLessThan(11 * few)
  }, 30_000)
})
