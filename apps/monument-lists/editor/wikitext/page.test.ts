import { describe, expect, test } from 'vitest'

import { readPage, valueOf, type Page, type Row } from './page.ts'

const T = { row: ['Row'], header: ['Head'] }
const one =
  '== A ==\n{{Head}}\n{{Row\n| ID = 99-999-0001\n| name = [[Mill|Old mill]]\n| ref = {{r|5=x|y}}<ref name="a|b">t=1</ref>\n| photo =\n}}\n'

const row = (text: string): Row => readPage(text, T).rows[0]!
const values = (r: Row): [string, string][] => r.params.map(p => [p.name, p.value])
const spansOfRows = (p: Page): string[] => p.rows.map(r => p.text.slice(r.span.start, r.span.end))

test('reads parameters with links, templates and refs whole', () => {
  const p = readPage(one, T)
  expect(p.rows).toHaveLength(1)
  expect(valueOf(p.rows[0]!, 'name')).toBe('[[Mill|Old mill]]')
  expect(valueOf(p.rows[0]!, 'ref')).toBe('{{r|5=x|y}}<ref name="a|b">t=1</ref>')
  expect(valueOf(p.rows[0]!, 'photo')).toBe('')
  expect(p.tables).toEqual([{ heading: 'A', header: { start: 8, end: 16 }, rows: [0] }])
})

test('the parts without a name are told whole', () => {
  const unnamed = (text: string) =>
    row(text).unnamed?.map(({ start, end }) => text.slice(start, end))
  expect(unnamed('{{Row| 1 <!-- x -->|a=b|{{c|d}}|}}')).toEqual([' 1 <!-- x -->', '{{c|d}}', ''])
  expect(unnamed('{{Row|1=a}}')).toBeUndefined()
})

test('every span gives its text back', () => {
  const p = readPage(one, T)
  for (const x of p.rows[0]!.params) {
    expect(one.slice(x.valueSpan.start, x.valueSpan.end)).toBe(x.value)
    expect(one.slice(x.nameSpan.start, x.nameSpan.end)).toBe(x.name)
  }
  expect(spansOfRows(p)).toEqual([one.slice(17, -1)])
  expect(p.text).toBe(one)
})

test.each([
  '<!-- {{Row|ID=1}} -->',
  '<!-- {{Row|ID=1}}',
  '<nowiki>{{Row|ID=1}}</nowiki>',
  '<pre>{{Row|ID=1}}</pre>',
  '<PRE class="a">{{Row|ID=1}}</PRE >',
  '<math>{{Row|ID=1}}</math>',
  '<ref>{{Row|ID=1}}</ref>',
  '<includeonly>{{Row|ID=1}}</includeonly>',
  '{{Rows|ID=1}}',
  '{{ROW|ID=1}}',
  '{{:Row|ID=1}}',
  '{{{Row|ID=1}}}',
  '{{Row{{x}}|ID=1}}'
])('no row in %s', s => expect(readPage(s, T).rows).toEqual([]))

describe('names', () => {
  test('as MediaWiki reads them', () =>
    expect(
      readPage('{{row |ID=1}}{{Template:Row|ID=2}}{{ Row\n|ID=3}}', { row: ['Row'], header: [] }).rows
    ).toHaveLength(3))

  test('with underscores, comments and local prefixes', () => {
    const text = '{{big_row|a=1}}{{Шаблон:Big row|a=2}}{{шаблон : Big_row<!-- c -->|a=3}}{{template:big row}}'
    const p = readPage(text, { row: ['Big row'], header: [], prefixes: ['Шаблон'] })
    expect(p.rows).toHaveLength(4)
  })

  test('a comment before the parameter name is not part of it', () => {
    const r = row('{{Row|<!-- c --> ID <!-- d -->=1}}')
    expect(values(r)).toEqual([['ID', '1']])
  })
})

describe('values', () => {
  test('= and | inside nested templates, links, arguments and tags do not split', () => {
    const value =
      '{{a|b=c}} [[d|e=f]] {{{g|h=i}}} <ref>j|k=l</ref><ref name="m=n"/> <gallery>\nFile:o.jpg|p=q\n</gallery> <span title=r>s</span>'
    expect(values(row(`{{Row|name=${value}|ID=1}}`))).toEqual([
      ['name', value],
      ['ID', '1']
    ])
  })

  test.each(
    ('abschnitt article-guidance categorytree ce charinsert chem gallery graph hiero imagemap ' +
      'indicator inputbox langconvert languages mapframe maplink math nowiki page-collection phonos ' +
      'poem pre ref references score section source syntaxhighlight templatedata templatestyles ' +
      'timeline includeonly').split(' ')
  )('the content of <%s> splits nothing', tag => {
    const value = `<${tag}>x|y=z}}</${tag}>`
    expect(values(row(`{{Row|a=${value}|b=2}}`))).toEqual([
      ['a', value],
      ['b', '2']
    ])
  })

  test('a table written with {{!}} is one value, and so is an HTML table', () => {
    const value = '{{{!}} class="a"\n{{!}}-\n{{!}} b=c\n{{!}}}\n<table border=1><tr><td>d</td></tr></table>'
    expect(values(row(`{{Row\n|name= ${value}\n|ID=1\n}}`))).toEqual([
      ['name', value],
      ['ID', '1']
    ])
  })

  test('braces in runs', () => {
    const value = '{{{{{x|y}}}|z}}'
    expect(values(row(`{{Row|a=${value}|b=2}}`))).toEqual([
      ['a', value],
      ['b', '2']
    ])
  })

  test('a self-closing ref and an unclosed tag have no body', () => {
    expect(values(row('{{Row|a=<ref name="x"/>|b=<ref>|c=</ref >}}'))).toEqual([
      ['a', '<ref name="x"/>'],
      ['b', '<ref>|c=</ref >']
    ])
    expect(values(row('{{Row|a=<pre>|b=2}}'))).toEqual([
      ['a', '<pre>'],
      ['b', '2']
    ])
  })

  test('a comment inside or at an edge of a value is part of it', () =>
    expect(values(row('{{Row|a= <!-- |x= --> y <!-- z }} --> |b=2}}'))).toEqual([
      ['a', '<!-- |x= --> y <!-- z }} -->'],
      ['b', '2']
    ]))

  test('a no-break space is part of the value', () =>
    expect(valueOf(row('{{Row|a=\u00a0x\u00a0}}'), 'a')).toBe('\u00a0x\u00a0'))

  test.each([
    ['{{Row\n| a =\n| b = 2\n}}', '{{Row\n| a ='.length],
    ['{{Row\n| a =  \t\n}}', '{{Row\n| a =  \t'.length],
    ['{{Row\r\n| a = \r\n}}', '{{Row\r\n| a = '.length],
    ['{{Row|a=}}', '{{Row|a='.length]
  ])('an empty value stands after = on its line: %j', (text, at) =>
    expect(row(text).params[0]!.valueSpan).toEqual({ start: at, end: at })
  )

  test('the last of a repeated name, and nothing for an absent one', () => {
    const r = row('{{Row|a=1|a=2}}')
    expect(valueOf(r, 'a')).toBe('2')
    expect(valueOf(r, 'b')).toBe('')
  })

  test('CRLF and tabs', () => {
    const p = readPage('== B ==\r\n{{Row\r\n|\tID\t=\t1\r\n}}\r\n', T)
    expect(values(p.rows[0]!)).toEqual([['ID', '1']])
    expect(p.tables[0]!.heading).toBe('B')
    expect(p.rows[0]!.layout).toBe('lines')
  })
})

test('tells the layout', () => {
  expect(readPage('{{Row|ID=1|name=a}}', T).rows[0]!.layout).toBe('inline')
  expect(readPage(one, T).rows[0]!.layout).toBe('lines')
  expect(row('{{Row|ID=1|name={{a\n|b}}\n}}').layout).toBe('inline')
  expect(row('{{Row|\nID=1|\nname=a}}').layout).toBe('lines')
})

test('a row followed by other text on the line is a row', () => {
  const p = readPage('{{Row|a=1}} text\n{{Row|a=2}}<!-- c -->', T)
  expect(spansOfRows(p)).toEqual(['{{Row|a=1}}', '{{Row|a=2}}'])
  expect(p.rows.map(r => r.index)).toEqual([0, 1])
})

test('a row inside another template is a row, in text order', () => {
  const p = readPage('{{Box|{{Row|a=1}}\n{{Row|a={{Row|a=2}}}}}}', T)
  expect(p.rows.map(r => valueOf(r, 'a'))).toEqual(['1', '{{Row|a=2}}', '2'])
})

describe('a line that starts with =', () => {
  test('is read to its end as a heading, whose | and = do not split', () =>
    expect(values(row('{{Row\n|a=t\n== x | y=z ==\n|b=2\n}}'))).toEqual([
      ['a', 't\n== x | y=z =='],
      ['b', '2']
    ]))

  test('hides a closer also when it is no heading', () => {
    const text = '{{Row\n|a=t\n==foo|b=2}}\n}}'
    const p = readPage(text, T)
    expect(spansOfRows(p)).toEqual([text])
    expect(values(p.rows[0]!)).toEqual([['a', 't\n==foo|b=2}}']])
  })

  test('has nested templates, which close', () =>
    expect(values(row('{{Row\n|a=t\n== {{x|y}} [[z|w]] ==\n|b=2\n}}'))).toEqual([
      ['a', 't\n== {{x|y}} [[z|w]] =='],
      ['b', '2']
    ]))

  test('a single = separates a name that has none yet', () =>
    expect(values(row('{{Row\n|a\n= v =\n|b=2\n}}'))).toEqual([
      ['a', 'v ='],
      ['b', '2']
    ]))

  test.each([
    ['== A ==', 'A'],
    ['=== A == <!-- c --> ', '= A'],
    ['== A <!-- c --> ==\t<!-- d --><!-- e -->', 'A'],
    ['=====', '='],
    ['== A', ''],
    ['== A == b', '']
  ])('%j heads a table %j', (line, heading) => {
    expect(readPage(`${line}\n{{Row|a=1}}`, T).tables[0]!.heading).toBe(heading)
    expect(readPage(`{{Row|a=1}}\n${line}`, T).tables[0]!.heading).toBe('')
  })
})

describe('unclosed rows', () => {
  test('an unclosed row is a problem and does not swallow the next', () => {
    const p = readPage('{{Row\n| ID = 1\n| name = {{x\n}}\n{{Row\n| ID = 2\n}}', T)
    expect(p.rows.map(r => r.problem)).toEqual(['unclosed', undefined])
    expect(spansOfRows(p)).toEqual(['{{Row\n| ID = 1\n| name = {{x\n}}\n', '{{Row\n| ID = 2\n}}'])
    expect(valueOf(p.rows[0]!, 'name')).toBe('{{x\n}}')
  })

  test.each(['[[a', '{{x|', '{{{x'])('with %s left open', open => {
    const p = readPage(`{{Row\n| a = ${open}\n}}\n{{Row\n| a = 2\n}}`, T)
    expect(p.rows.map(r => r.problem)).toEqual(['unclosed', undefined])
    expect(valueOf(p.rows[1]!, 'a')).toBe('2')
  })

  test('an argument named like a row ends no row and makes none', () => {
    expect(readPage('{{Row|a=\n{{{Row|x}}}\n|b=1}}', T).rows.map(r => r.problem)).toEqual([undefined])
    expect(readPage('{{{Row|x', T).rows).toEqual([])
  })

  test('the last one runs to the end of the text', () => {
    const text = '{{Row|a=<!-- x }}\n{{Row|a=2}}'
    const p = readPage(text, T)
    expect(p.rows.map(r => r.problem)).toEqual(['unclosed'])
    expect(p.rows[0]!.span).toEqual({ start: 0, end: text.length })
  })

  test('a heading inside its span still heads the next rows', () => {
    const p = readPage('== A ==\n{{Row|a={{x}}\n== B ==\n{{Row|a=2}}', T)
    expect(p.tables).toEqual([
      { heading: 'A', rows: [0] },
      { heading: 'B', rows: [1] }
    ])
  })
})

test('marks a repeated and a positional parameter', () =>
  expect(readPage('{{Row|a=1|a=2}}{{Row|x|a=1}}', T).rows.map(r => r.problem)).toEqual([
    'duplicate-param',
    'positional'
  ]))

test('marks a repeated long name', () => {
  const name = 'n'.repeat(300)
  expect(row(`{{Row|${name}=1|${name}=2}}`).problem).toBe('duplicate-param')
  expect(row(`{{Row|${name}=1|${name}x=2}}`).problem).toBeUndefined()
})

test('an empty part is no parameter', () => {
  const r = row('{{Row|a=1||<!-- c -->\n|b=2|\n}}')
  expect(r.problem).toBeUndefined()
  expect(values(r)).toEqual([
    ['a', '1'],
    ['b', '2']
  ])
})

test('tables by header and heading', () => {
  const text = [
    '{{Row|a=0}}',
    '== A == <!-- c -->',
    '{{Head}}',
    '{{Row|a=1}}',
    '{{Head|x}}',
    '{{Row|a=2}}',
    "=== [[B|b]] ===",
    '{{Head}}',
    '== C ==',
    '{{Row|a=3}}'
  ].join('\n')
  const p = readPage(text, T)
  expect(p.tables.map(t => [t.heading, t.header && text.slice(t.header.start, t.header.end), t.rows])).toEqual([
    ['', undefined, [0]],
    ['A', '{{Head}}', [1]],
    ['A', '{{Head|x}}', [2]],
    ['[[B|b]]', '{{Head}}', []],
    ['C', undefined, [3]]
  ])
})

// About 500 KB each, of shapes that a careless reader takes quadratic time over.
test.each<[string, string, number]>([
  ['unclosed tags and rows', '{{Row|a=<ref>|b=1}}\n'.repeat(20_000) + '{{Row|a=[[x}}\n'.repeat(5_000), 25_000],
  ['rows above many open braces', '{{\n'.repeat(80_000) + '{{Row}}\n'.repeat(32_000), 32_000],
  ['rows nested in unnamed parts', '{{Row|'.repeat(62_000) + '}}'.repeat(62_000), 62_000],
  ['rows nested in values', '{{Row|a='.repeat(50_000) + '}}'.repeat(50_000), 50_000],
  ['rows nested in names', '{{Row|'.repeat(50_000) + '=}}'.repeat(50_000), 50_000],
  ['one run of braces', '{'.repeat(250_000) + '}'.repeat(250_000), 0],
  ['comments opened on a heading line', '=' + '=<!--'.repeat(100_000), 0],
  ['tags that never end', '<ref '.repeat(100_000), 0],
  ['tags that end far away', '<ref '.repeat(100_000) + '/>', 0]
])('reads %s in time', (_, text, rows) => {
  const started = performance.now()
  expect(readPage(text, T).rows).toHaveLength(rows)
  expect(performance.now() - started).toBeLessThan(3_000)
})

// `-{` is language conversion markup, and MediaWiki pairs it with `}-` only.
describe('conversion markup', () => {
  const two = (value: string): Page => readPage(`{{Row|a=${value}}}\n{{Row|a=2}}\n`, T)

  test.each(['-{x}-', '-{zh-hans:a|zh-hant:b}-', '-{a}}b}-', 'x--{y}-', '-{{{p|d}}}', '-{{t}}', 'a-}b'])(
    'leaves the row whole around %s',
    value => {
      const p = two(value)
      expect(p.rows.map(r => r.problem)).toEqual([undefined, undefined])
      expect(valueOf(p.rows[0]!, 'a')).toBe(value)
    }
  )

  test.each(['-{', '-{x}', '-{{{p}}'])('left open by %s, it keeps the row from ending', value => {
    const p = two(value)
    expect(p.rows[0]!.problem).toBe('unclosed')
    expect(p.rows).toHaveLength(2)
    expect(valueOf(p.rows[1]!, 'a')).toBe('2')
  })
})
