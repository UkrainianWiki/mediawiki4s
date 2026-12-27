import { describe, expect, it } from 'vitest'

import type { PublishedFigureView, PublishedFindingView, PublishedSumView } from '../api/types'
import { figure, finding, remark, total } from '../testing/published'
import { cardsOf, explainedCardsOf, linesOf } from './findingCards'

/** The cards as the metrics that each tells and those that it has as seen elsewhere too. */
function shape(findings: PublishedFindingView[], figures: PublishedFigureView[] = []): string[] {
  const words = ({ kind, level, metric }: PublishedFindingView) => `${kind} ${level} ${metric}`
  return cardsOf(findings, figures).map(
    ({ findings, also }) =>
      findings.map(words).join(', ') + (also.length ? ` > ${also.map(words).join(', ')}` : '')
  )
}

const sum = (of: Partial<PublishedSumView> = {}): PublishedSumView => ({
  rows: ['Sum'],
  without: [],
  times: null,
  roundedTo: null,
  ...of
})

/** The published totals of files, by their ids: `rows` and `direction` of `direction 1`. */
const totals = {
  rows: (n: number, of: Partial<PublishedFigureView> = {}) =>
    figure({ id: 'rows', level: 'rows', name: 'direction 1', place: '2025 Results!B9', figure: n, ...of }),
  direction: (n: number, of: Partial<PublishedFigureView> = {}) =>
    figure({
      id: 'direction',
      level: 'direction',
      name: 'direction 1',
      place: '2025 Results!B10',
      figure: n,
      sum: sum(),
      ...of
    }),
  year: (n: number, of: Partial<PublishedFigureView> = {}) =>
    figure({ id: 'year', level: 'year', name: '', place: 'Content: files', figure: n, ...of })
}

const ofRows = { figures: ['rows'] }
const ofYear = {
  level: 'year',
  name: null,
  direction: null,
  place: 'Content: files',
  figures: ['year']
} satisfies Partial<PublishedFindingView>
const ofOne = {
  level: 'direction',
  name: 'direction 1',
  place: '2025 Results!B10',
  figures: ['direction']
} satisfies Partial<PublishedFindingView>

describe('The findings of a report', () => {
  it('are in three groups, in the order in which they came', () => {
    const cards = cardsOf(
      [
        finding({ kind: 'people-parts' }),
        finding({ kind: 'page-and-sheet' }),
        finding({ kind: 'coefficient' }),
        finding({ kind: 'sum-differs' }),
        finding({ kind: 'target-sum' }),
        finding({ kind: 'counted' }),
        finding({ kind: 'only-published', counted: null }),
        finding({ kind: 'only-counted', published: null }),
        finding({ kind: 'target-differs', part: 'target', counted: 90 }),
        finding({ kind: 'target-differs', part: 'target', counted: null })
      ],
      []
    )
    expect(cards.map(({ group, findings }) => `${group} ${findings[0]!.kind}`)).toEqual([
      'report people-parts',
      'report page-and-sheet',
      'report coefficient',
      'report sum-differs',
      'report target-sum',
      'count counted',
      'count only-published',
      'count only-counted',
      'count target-differs',
      'targets target-differs'
    ])
    expect(new Set(cards.map(({ key }) => key)).size).toBe(cards.length)
  })

  it('that share a key are cards of their own, which keep theirs when a figure changes', () => {
    const keysOf = (published: number) =>
      cardsOf([finding({ published }), finding({ published: 5 })], []).map(({ key }) => key)
    expect(new Set(keysOf(100)).size).toBe(2)
    expect(keysOf(101)).toEqual(keysOf(100))
  })

  it('are none for none', () => {
    expect(cardsOf([], [])).toEqual([])
  })
})

describe('Rows that a total lacks', () => {
  it('are one card for all measures of the same rows', () => {
    expect(
      shape([
        total('rows-left-out', 'files', 10, 30, { A: 20 }),
        total('rows-left-out', 'editors', 5, 8, { A: 3 }, { small: true })
      ])
    ).toEqual(['rows-left-out rows files, rows-left-out rows editors'])
  })

  it('are one card for a total that leaves one out and takes another away', () => {
    expect(
      shape([
        total('rows-left-out', 'files', 10, 35, { A: 20 }),
        total('rows-taken-away', 'files', 10, 35, { B: 5 }),
        total('rows-left-out', 'editors', 5, 8, { A: 3 }),
        total('rows-left-out', 'participants', 7, 10, { A: 2 }),
        total('rows-taken-away', 'participants', 7, 10, { B: 1 }),
        total('rows-taken-away', 'organisers', 5, 6, { B: 1 })
      ])
    ).toEqual([
      'rows-left-out rows files, rows-taken-away rows files, ' +
        'rows-left-out rows participants, rows-taken-away rows participants',
      'rows-left-out rows editors',
      'rows-taken-away rows organisers'
    ])
  })

  it('are cards of their own for other rows, another direction, sheet or part', () => {
    const left = { A: 20 }
    const findings = [
      total('rows-left-out', 'files', 10, 30, left),
      total('rows-left-out', 'editors', 10, 40, { A: 20, B: 10 }),
      total('rows-left-out', 'organisers', 10, 30, left, { name: 'direction 2' }),
      total('rows-left-out', 'participants', 10, 30, left, { place: 'Other!B9' }),
      total('target-sum', 'files', 10, 30, left),
      total('target-sum', 'editors', 10, 30, left, {
        remarks: [remark('takes-away', { names: ['A'] })]
      })
    ]
    expect(cardsOf(findings, [])).toHaveLength(findings.length)
  })

  it('are not joined where no row is named', () => {
    const findings = ['files', 'editors'].map((metric) => total('target-sum', metric, 1, 2, {}))
    expect(cardsOf(findings, [])).toHaveLength(2)
  })

  it('are a small card only when all of it is small', () => {
    const [mixed, small] = cardsOf(
      [
        total('rows-left-out', 'files', 10, 30, { A: 20 }),
        total('rows-left-out', 'editors', 500, 501, { A: 1 }, { small: true }),
        total('rows-taken-away', 'editors', 500, 501, { B: 1 }, { small: true })
      ],
      []
    )
    expect([mixed!.small, small!.small]).toEqual([false, true])
  })
})

describe('The lines of a card', () => {
  /** Each line as its numbers, those of the rows as they are to be added. */
  const lines = (findings: PublishedFindingView[]) =>
    linesOf(cardsOf(findings, [])[0]!).map(({ metric, published, rows, counted, addsUp }) => {
      const each = rows.map(({ name, figure, times }) => `${name} ${times}x${figure}`)
      return `${metric}: ${published} + ${each.join(' + ')} ${addsUp ? '=' : '?'} ${counted}`
    })

  it('are one for a total, with all rows that it lacks', () => {
    expect(
      lines([
        total('rows-left-out', 'files', 1400, 3440, { A: 1520 }),
        total('rows-taken-away', 'files', 1400, 3440, { B: 520 }),
        total('rows-left-out', 'editors', 5, 11, { A: 4 }),
        total('rows-taken-away', 'editors', 5, 11, { B: 2 })
      ])
    ).toEqual(['files: 1400 + A 1x1520 + B 1x520 = 3440', 'editors: 5 + A 1x4 + B 1x2 = 11'])
  })

  it('have a row twice that the total takes away without having added it', () => {
    expect(
      lines([
        total('rows-left-out', 'files', 100, 136, { A: 20 }),
        total('rows-taken-away', 'files', 100, 136, { B: 8 })
      ])
    ).toEqual(['files: 100 + A 1x20 + B 2x8 = 136'])
    expect(
      lines([
        total('target-sum', 'files', 100, 136, { A: 20, B: 8 }, {
          remarks: [remark('takes-away', { names: ['B'] })]
        })
      ])
    ).toEqual(['files: 100 + A 1x20 + B 2x8 = 136'])
  })

  it('add up with rows of only one of both', () => {
    expect(lines([total('rows-left-out', 'files', 10, 30, { A: 20 })])).toEqual([
      'files: 10 + A 1x20 = 30'
    ])
    expect(lines([total('rows-taken-away', 'files', 10, 30, { B: 10 })])).toEqual([
      'files: 10 + B 2x10 = 30'
    ])
  })

  it('tell when the rows do not make the difference, as with a coefficient', () => {
    expect(lines([total('rows-left-out', 'files', 50, 60, { A: 20 })])).toEqual([
      'files: 50 + A 1x20 ? 60'
    ])
  })
})

describe('What follows from rows that a total lacks', () => {
  const left = total('rows-left-out', 'files', 173, 193, { A: 20 }, ofRows)
  const scale = sum({ times: 0.65, roundedTo: 10 })
  const direction = finding({ ...ofOne, published: 110, counted: 130 })
  const year = finding({ ...ofYear, published: 240, counted: 260 })
  const other = totals.direction(130, { id: 'other', name: 'direction 2', sum: null })
  const sheet = [totals.rows(173), totals.direction(110, { sum: scale }), other]
  const joined = 'rows-left-out rows files > counted direction files, counted year files'
  const apart = 'counted year files'

  it('stands on their card where the totals are made of the one that lacks them', () => {
    expect(shape([left, direction, year], [...sheet, totals.year(240)])).toEqual([joined])
  })

  it('is on a card of its own where only the difference is the same', () => {
    expect(shape([left, direction, year])).toHaveLength(3)
    // The year is made of the other direction alone.
    const alone = totals.year(240, { sum: sum({ rows: ['direction 2'] }) })
    const second = { ...other, figure: 240 }
    const figures = [totals.rows(173), totals.direction(110, { sum: scale }), second, alone]
    expect(shape([left, direction, year], figures)).toEqual([
      'rows-left-out rows files > counted direction files',
      apart
    ])
    // Neither does a number tell that is not what the directions make.
    expect(shape([left, year], [...sheet, totals.year(241)])).toContain(apart)
  })

  it('is found by the formula of the year, or by that of the sheet for the number of the page', () => {
    const third = totals.direction(5, { id: 'third', name: 'direction 3', sum: null })
    const formula = sum({ rows: ['Direction 1', 'direction 2'] })
    const own = [...sheet, third, totals.year(240, { sum: formula })]
    expect(shape([left, direction, year], own)).toEqual([joined])
    const inSheet = totals.year(240, { id: 'in sheet', place: '2025 Results!B20', sum: formula })
    expect(shape([left, direction, year], [...sheet, third, totals.year(240), inSheet])).toEqual([joined])
    expect(shape([left, year], [...sheet, third, totals.year(240)])).toContain(apart)
    const twice = sum({ rows: ['direction 1', 'direction 2'], without: ['direction 1'] })
    expect(shape([left, year], [...sheet, totals.year(130, { sum: twice })])).toContain(apart)
  })

  it('is found by the coefficient and the rounding of the direction', () => {
    const rows = total('rows-left-out', 'files', 148, 178, { A: 30 }, ofRows)
    const by = finding({ ...ofOne, published: 70, counted: 90 })
    const joinedBy = (times: number | null, roundedTo: number | null) =>
      shape([rows, by], [totals.rows(148), totals.direction(70, { sum: sum({ times, roundedTo }) })])
    expect(joinedBy(0.5, 10)).toEqual(['rows-left-out rows files > counted direction files'])
    expect(joinedBy(0.5, null)).toHaveLength(2)
    expect(joinedBy(null, null)).toHaveLength(2)
  })

  it('is not found where the direction does take the rows', () => {
    const own = finding({ ...ofOne, published: 173, counted: 193 })
    const by = (rows: string[]) =>
      shape([left, own], [totals.rows(173), totals.direction(173, { sum: sum({ rows }) })])
    expect(by(['B'])).toHaveLength(1)
    expect(by(['B', 'a'])).toHaveLength(2)
  })

  it('is found by all that a total lacks, when that is more than these rows', () => {
    const both = [
      total('rows-left-out', 'files', 4094, 4703, { A: 551 }, ofRows),
      total('rows-taken-away', 'files', 4094, 4703, { B: 58 }, ofRows)
    ]
    const own = finding({ ...ofOne, published: 4094, counted: 4152 })
    const all = finding({ ...ofYear, published: 4094, counted: 4703 })
    const figures = [totals.rows(4094), totals.direction(4094), totals.year(4094)]
    expect(shape([...both, own, all], figures)).toEqual([
      'rows-left-out rows files, rows-taken-away rows files > counted year files',
      'counted direction files'
    ])
  })

  it('is not found by a row that is taken away, which makes a total lack twice as much', () => {
    const taken = total('rows-taken-away', 'files', 100, 116, { B: 8 }, ofRows)
    const by = (counted: number) =>
      shape(
        [taken, finding({ ...ofOne, published: 100, counted })],
        [totals.rows(100), totals.direction(100)]
      )
    expect(by(108)).toHaveLength(2)
    expect(by(116)).toEqual(['rows-taken-away rows files > counted direction files'])
  })

  it('is on a card of its own when two totals that lack rows are in its figure', () => {
    const second = total('rows-left-out', 'files', 130, 150, { C: 20 }, {
      name: 'direction 2',
      figures: ['other']
    })
    expect(shape([left, second, year], [...sheet, totals.year(240)])).toEqual([
      'rows-left-out rows files',
      'rows-left-out rows files',
      apart
    ])
  })

  it.each([
    ['another number', { counted: 131 }],
    ['the other way', { published: 130, counted: 110 }],
    ['another measure', { metric: 'editors' }],
    ['another direction', { name: 'direction 2', figures: ['other'] }],
    ['a programme', { level: 'programme' }],
    ['no number of the count', { counted: null, kind: 'only-published' }],
    ['another part', { part: 'target', kind: 'target-differs' }]
  ] as [string, Partial<PublishedFindingView>][])('is not %s', (_, of) => {
    expect(shape([left, { ...direction, ...of }], sheet)).toHaveLength(2)
  })

  it('makes no card small or large', () => {
    const cards = cardsOf([{ ...left, small: true }, year], [...sheet, totals.year(240)])
    expect(cards.map(({ small }) => small)).toEqual([true])
  })
})

describe('Editors and participants of one programme', () => {
  const editors = finding({ metric: 'editors', published: 117, counted: 234 })
  const participants = finding({ metric: 'participants', published: 147, counted: 264 })

  it('are one card when they differ by the same people', () => {
    expect(shape([editors, finding(), participants])).toEqual([
      'counted programme editors, counted programme participants',
      'counted programme files'
    ])
  })

  it.each([
    ['another number of people', { counted: 265 }],
    ['the other way', { published: 264, counted: 147 }],
    ['another programme', { name: 'Example talks' }],
    ['a programme of this name in another direction', { direction: 'direction 2' }],
    ['another measure', { metric: 'new_editors' }],
    ['a direction', { level: 'direction' }]
  ] as [string, Partial<PublishedFindingView>][])('are two for %s', (_, of) => {
    expect(shape([editors, { ...participants, ...of }])).toHaveLength(2)
  })
})

describe('Explained findings', () => {
  it('are one card when they were explained as one', () => {
    const [files, organisers, editors] = ['files', 'organisers', 'editors'].map((metric) =>
      total('rows-left-out', metric, 10, 30, { A: 20 })
    )
    const cards = explainedCardsOf(
      [
        { finding: files!, reason: 'told apart' },
        { finding: organisers!, reason: 'told apart' },
        { finding: editors!, reason: 'a guess' }
      ],
      []
    )
    expect(cards.map(({ reason, card }) => [reason, card.findings.length])).toEqual([
      ['told apart', 2],
      ['a guess', 1]
    ])
  })
})
