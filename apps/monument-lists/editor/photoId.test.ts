import { describe, expect, test } from 'vitest'

import { onlyIdChanged } from './photoGuard.ts'
import { idsIn, replaceId } from './photoId.ts'

const names = { names: ['Monument', "Old's name"], prefixes: ['Шаблон'] }
const from = '01-001-0001'
const to = '01-001-0002'
const change = (text: string, given = to): string | null => replaceId(text, names, from, given)

describe('the id in a photo’s page', () => {
  test('is changed, and every other character stays', () => {
    const page = (id: string): string =>
      `== {{int:filedesc}} ==\n{{Information\n|description={{uk|1=Дім ${from}}} {{Monument|${id}}}\n` +
      `|source={{own}}\n}}\n{{Monument|02-001-0001}}\n{{Other|${from}}}\n[[Category:${from}]]\n`
    expect(change(page(from))).toBe(page(to))
    expect(onlyIdChanged(page(from), page(to), names, from, to)).toBe(true)
  })

  test.each([
    ['with blanks', '{{ monument | 01-001-0001 }}', '{{ monument | 01-001-0002 }}'],
    ['on lines', '{{Monument\n|01-001-0001\n}}', '{{Monument\n|01-001-0002\n}}'],
    ['by number', '{{Monument|1 = 01-001-0001}}', '{{Monument|1 = 01-001-0002}}'],
    ['after others', '{{Monument|category=X|01-001-0001}}', '{{Monument|category=X|01-001-0002}}'],
    ['with a prefix', '{{Шаблон:Monument|01-001-0001}}', '{{Шаблон:Monument|01-001-0002}}'],
    ['by another name', "{{Old's_name|01-001-0001}}", "{{Old's_name|01-001-0002}}"],
    [
      'beside a comment',
      '{{Monument|<!-- 01-001-0001 -->01-001-0001<!-- x -->}}',
      '{{Monument|<!-- 01-001-0001 -->01-001-0002<!-- x -->}}'
    ],
    ['the later of two', '{{Monument|9|1=01-001-0001}}', '{{Monument|9|1=01-001-0002}}'],
    [
      'in every call',
      '{{Monument|01-001-0001}} {{Monument|01-001-0001|x=1}}',
      '{{Monument|01-001-0002}} {{Monument|01-001-0002|x=1}}'
    ]
  ])('is found %s', (_, before, after) => {
    expect(change(before)).toBe(after)
    expect(onlyIdChanged(before, after, names, from, to)).toBe(true)
  })

  test.each([
    ['no call', '01-001-0001'],
    ['another template', '{{Monuments|01-001-0001}}'],
    ['a longer number', '{{Monument|01-001-00011}}'],
    ['a second parameter', '{{Monument|x|01-001-0001}}'],
    ['the first of two, which the wiki passes over', '{{Monument|01-001-0001|1=9}}'],
    ['nowiki', '<nowiki>{{Monument|01-001-0001}}</nowiki>'],
    ['a comment', '<!-- {{Monument|01-001-0001}} -->'],
    ['a comment without an end', '<!-- {{Monument|01-001-0001}}'],
    ['a part that is left out', '<includeonly>{{Monument|01-001-0001}}</includeonly>'],
    ['such a part without an end', '<includeonly>{{Monument|01-001-0001}}'],
    ['an id parted by a comment', '{{Monument|01-001-<!-- x -->0001}}'],
    ['a nested template', '{{Monument|{{x|01-001-0001}}}}'],
    ['a name that a template makes', '{{Monument|01-001-0001|{{x}}=9}}'],
    ['a call without an end', '{{Monument|01-001-0001'],
    ['a parameter of a template', '{{{Monument|01-001-0001}}}'],
    ['a link', '[[Monument|01-001-0001]]']
  ])('is not taken from %s', (_, text) => {
    expect(change(text)).toBeNull()
  })

  test('is not written where it would break the call', () => {
    for (const given of ['', ' ', 'a|b', 'a}}', '1=2', '<!--', 'a\nb', from]) {
      expect(change(`{{Monument|${from}}}`, given)).toBeNull()
    }
  })
})

describe('with the new id there already, the old call is taken out', () => {
  test.each([
    ['with its line', `a\n{{Monument|${from}}}\n{{Monument|${to}}}\nb`, `a\n{{Monument|${to}}}\nb`],
    ['the last line', `{{Monument|${to}}}\n{{Monument|${from}}}`, `{{Monument|${to}}}\n`],
    ['within a line', `|x={{Monument|${to}}}{{Monument|${from}}}\n`, `|x={{Monument|${to}}}\n`],
    ['at the start of a line', `{{Monument|${from}}} {{Monument|${to}}}`, `{{Monument|${to}}}`]
  ])('%s', (_, before, after) => {
    expect(change(before)).toBe(after)
    expect(onlyIdChanged(before, after, names, from, to)).toBe(true)
  })

  test.each([
    ['holds more', `{{Monument|${from}|category=X}}{{Monument|${to}}}`],
    ['stands before a sign that would begin a list', `{{Monument|${from}}}* a\n{{Monument|${to}}}`],
    ['stands before a heading', `{{Monument|${from}}}== a ==\n{{Monument|${to}}}`],
    ['is there twice', `{{Monument|${from}}}{{Monument|${from}}}{{Monument|${to}}}`]
  ])('not where it %s', (_, before) => {
    expect(change(before)).toBeNull()
  })
})

test('the ids of a page are those of its calls', () => {
  const text = `{{Monument|${from}}}{{monument|1= 9 }}<!--{{Monument|8}}-->{{Monument}}{{Monument|{{x}}}}{{Monument|${from}}}`
  expect(idsIn(text, names)).toEqual([from, '9'])
})

describe('the guard refuses', () => {
  const before = `x ${from} <!-- {{Monument|${from}}} -->\n{{Monument|${from}}}{{Monument|9}}{{Other|${from}}}`
  test.each([
    ['nothing changed', before],
    ['another place changed', before.replace(from, to)],
    ['a comment changed', before.replace(`{{Monument|${from}`, `{{Monument|${to}`)],
    ['another template changed', before.replace(`{{Other|${from}`, `{{Other|${to}`)],
    ['another id gone', before.replace(`${from}}}{{Monument|9}}`, `${to}}}`)],
    ['more changed', before.replace(`${from}}}{{Monument|9`, `${to}}}{{Monument|8`)],
    ['a letter more', `${before.replace(`${from}}}{{Monument`, `${to}}}{{Monument`)} `],
    ['the call taken out with no other in its place', before.replace(`\n{{Monument|${from}}}`, '\n')]
  ])('%s', (_, after) => {
    expect(onlyIdChanged(before, after, names, from, to)).toBe(false)
  })

  // Each has the id changed, and nothing else.
  test.each([
    ['a second parameter', '{{Monument|X|ID}}'],
    ['the second after an empty one', '{{Monument||ID}}'],
    ['one overridden by a number', '{{Monument|ID|1=9}}'],
    ['one overridden by a number with blanks', '{{Monument|ID|a={{x|y}}|\n 1 = 9}}'],
    ['one overridden by a later one without a number', '{{Monument|1=ID|9}}'],
    ['another number', '{{Monument|2=ID}}'],
    ['a parameter that a template may name', '{{Monument|ID|{{x}}=9}}'],
    ['a number beside a tag', '{{Monument|ID|<b/>1=9}}'],
    ['a number behind a tag that is closed at once', '{{Monument|ID<ref name=a/>|1=9<ref>x</ref>}}'],
    ['a call within a link', '{{Monument|x=[[a|1=ID]]}}'],
    ['a call without an end', '{{Monument|ID|[[a}}'],
    ['a parameter of a template', '{{{Monument|ID}}}'],
    ['a call after <includeonly> without an end', '<includeonly>{{Monument|ID}}'],
    ['the same with a blank', 'a <includeonly >b\n{{Monument|ID}}']
  ])('the id of %s', (_, text) => {
    const [had, has] = [text.replace('ID', from), text.replace('ID', to)]
    expect(onlyIdChanged(had, has, names, from, to)).toBe(false)
  })

  test.each([
    ['a number before it', '{{Monument|2=9|x=[y]|ID|3={{z|1=9}}|[[File:a|1=b]]}}'],
    ['a number that overrides', '{{Monument|9|1=ID|x=1}}'],
    ['a part that is left out, with an end', '<includeonly>x</includeonly>{{Monument|ID}}']
  ])('not the first parameter with %s', (_, text) => {
    const [had, has] = [text.replace('ID', from), text.replace('ID', to)]
    expect(onlyIdChanged(had, has, names, from, to)).toBe(true)
  })

  test('an id that would be more than one', () => {
    for (const given of ['9|1=8', '9}}', 'a=9', '<!--']) {
      expect(onlyIdChanged(`{{Monument|${from}}}`, `{{Monument|${given}}}`, names, from, given), given).toBe(false)
    }
  })

  test('takes a shorter id in two calls', () => {
    const page = (id: string): string => `{{Monument|${id}}} {{Monument|${id}}}`
    expect(onlyIdChanged(page('01-001-00012'), page('1'), names, '01-001-00012', '1')).toBe(true)
  })

  test('a call taken out with something beside it', () => {
    const page = `a {{Monument|${from}}} b\n{{Monument|${to}}}`
    expect(onlyIdChanged(page, `a b\n{{Monument|${to}}}`, names, from, to)).toBe(false)
    expect(onlyIdChanged(page, `a  b\n{{Monument|${to}}}`, names, from, to)).toBe(true)
  })
})

/** Numbers that seem random and are the same in every run. */
function numbers(seed: number): (below: number) => number {
  let state = seed
  return below => {
    state = (state + 0x6d2b79f5) | 0
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state)
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed
    return ((mixed ^ (mixed >>> 14)) >>> 0) % below
  }
}

test('of made-up pages in every form each change passes the guard and leaves the rest', () => {
  const next = numbers(12)
  const pick = <T>(all: readonly T[]): T => all[next(all.length)]!
  const id = (): string => pick([from, from, to, to, '02-002-0002', '01-001-00011', ''])
  const call = (): string => {
    const name = pick(['Monument', 'monument', ' Monument ', "Old's_name", 'Шаблон:Monument', 'Monuments', 'Mon<!---->ument'])
    const value = pick([id(), ` ${id()} `, `<!-- ${from} -->${id()}`, `1=${id()}`, ` 1 = ${id()}\n`, `{{x|${id()}}}`, `<nowiki>${id()}</nowiki>`])
    const more = pick(['', '', '', '|category=Y', '|1=9', `|2=${from}`, '|', '|{{x}}=1', '|a={{x|b}}'])
    return `{{${name}|${value}${more}}}`
  }
  const piece = (): string =>
    pick([
      call, call, call,
      () => `<!-- ${call()} -->`, () => `<nowiki>${call()}</nowiki>`, () => `<pre>${call()}</pre>`,
      () => `<includeonly>${call()}</includeonly>`, () => `{{Information|description=${call()}\n|date=${from}}}`,
      () => ` ${from} `, () => '\n', () => '\n* ', () => '[[File:a.jpg|thumb|', () => ']]', () => '}}', () => '{{',
      () => '{{{', () => '<!--', () => '<nowiki>', () => '== a ==\n', () => '|', () => '=', () => 'word '
    ])()
  let changed = 0
  let out = 0
  let refused = 0
  for (let n = 0; n < 20000; n++) {
    const text = Array.from({ length: 1 + next(9) }, piece).join('')
    const made = change(text)
    if (made === null) continue
    // The guard may refuse more than the writer does; what it lets by must be right.
    if (!onlyIdChanged(text, made, names, from, to)) {
      refused++
      continue
    }
    const had = idsIn(text, names)
    if (had.includes(to)) out++
    else changed++
    const ids = idsIn(made, names)
    expect(ids, text).toContain(to)
    expect(ids, text).not.toContain(from)
    expect(new Set(ids), text).toEqual(new Set(had.map(one => (one === from ? to : one))))
  }
  // What stands beside a comment or a template in the same call.
  expect(refused).toBeLessThan(changed / 3)
  expect(changed).toBeGreaterThan(1400)
  expect(out).toBeGreaterThan(25)
})

describe('a long page made to hold up the reader', () => {
  const call = `{{Monument|${from}}}`
  /** The fastest of three runs, which a busy machine slows the least. */
  const timed = (text: string, passes: boolean): number =>
    Math.min(
      ...[1, 2, 3].map(() => {
        const started = performance.now()
        expect(idsIn(text, names)).toContain(from)
        const made = change(text)
        expect(made).not.toBeNull()
        expect(onlyIdChanged(text, made!, names, from, to)).toBe(passes)
        return performance.now() - started
      })
    )
  test.each<[string, (many: number) => string, boolean]>([
    ['of tags that hide', many => '<includeonly>x</includeonly>'.repeat(many) + call, true],
    ['of tags without an end', many => '<ref>'.repeat(many) + call, true],
    ['of tags that nothing closes', many => call + '<includeonly '.repeat(many), true],
    ['of tags within a tag', many => `${'<ref '.repeat(many)}></ref>${call}`, true],
    ['of comments without an end in a call', many => `{{Monument|${from}|<nowiki>${'<!--'.repeat(many)}</nowiki>}}`, false],
    ['of blanks', many => `{{Monument|1${' '.repeat(5 * many)}x}}{{Monument|a${' '.repeat(5 * many)}b=1|${from}}}`, true],
    ['of calls beside calls', many => call.repeat(many), true],
    ['of calls within calls', many => `{{Monument|${from}|`.repeat(many / 4) + '}}'.repeat(many / 4), false]
  ])('%s is read and looked at in time that grows with its length', (_, text, passes) => {
    const few = timed(text(4000), passes)
    // Ten times the length: about ten times the time, a hundred were it read anew at each place.
    expect(timed(text(40000), passes)).toBeLessThan(40 * Math.max(few, 1))
  }, 60_000)

  test('is cut at the first tag that nothing closes, and no earlier', () => {
    const old = `{{Monument|${from}}}`
    for (const [text, ids] of [
      [`<includeonly>a</includeonly>${old}<includeonly>b`, [from]],
      [`<includeonly>a</includeonly><includeonly>b${old}`, []],
      [`<includeonly>a<includeonly>b</INCLUDEONLY >${old}`, [from]],
      [`<includeonly/>${old}`, []],
      [`<includeonlyx>${old}`, [from]],
      [`<includeonly </includeonly>${old}`, []],
      [`<includeonly ${old}`, [from]]
    ] as const) expect(idsIn(text, names)).toEqual(ids)
  })
})
