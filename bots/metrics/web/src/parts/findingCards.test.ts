import { describe, expect, it } from 'vitest'

import type { PublishedFigureView, PublishedFindingView } from '../api/types'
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

/** The figure of the direction that is made of its total with a coefficient. */
function ofDirection(metric: string, times: number | null, roundedTo: number | null) {
  const sum = { rows: [], without: [], times, roundedTo }
  return figure({ level: 'direction', name: 'direction 1', metric, sum })
}

const ofYear = { level: 'year', name: null, direction: null, place: 'Content: files' } as const
const ofOne = { level: 'direction', name: 'direction 1', place: '2025 Results!B10' } as const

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
  const left = total('rows-left-out', 'files', 173, 193, { A: 20 })
  const direction = finding({ ...ofOne, published: 110, counted: 130 })
  const year = finding({ ...ofYear, published: 240, counted: 260 })

  it('stands on their card where the difference is the same', () => {
    expect(shape([left, direction, year])).toEqual([
      'rows-left-out rows files > counted direction files, counted year files'
    ])
  })

  it('is found by the coefficient and the rounding of the direction', () => {
    const rows = total('rows-left-out', 'files', 148, 178, { A: 30 })
    const by = finding({ ...ofOne, published: 70, counted: 90 })
    expect(shape([rows, by], [ofDirection('files', 0.5, 10)])).toEqual([
      'rows-left-out rows files > counted direction files'
    ])
    expect(shape([rows, by], [ofDirection('files', 0.5, null)])).toHaveLength(2)
    expect(shape([rows, by])).toHaveLength(2)
  })

  it('is found by all that a total lacks, when that is more than these rows', () => {
    const both = [
      total('rows-left-out', 'files', 4094, 4703, { A: 551 }),
      total('rows-taken-away', 'files', 4094, 4703, { B: 58 })
    ]
    const own = finding({ ...ofOne, published: 1000, counted: 1058 })
    const all = finding({ ...ofYear, published: 1000, counted: 1609 })
    expect(shape([...both, own, all])).toEqual([
      'rows-left-out rows files, rows-taken-away rows files > counted year files',
      'counted direction files'
    ])
  })

  it('is not found by a row that is taken away, which makes a total lack twice as much', () => {
    const taken = total('rows-taken-away', 'files', 100, 116, { B: 8 })
    const by = (counted: number) => finding({ ...ofOne, published: 50, counted })
    expect(shape([taken, by(58)])).toHaveLength(2)
    expect(shape([taken, by(66)])).toEqual(['rows-taken-away rows files > counted direction files'])
  })

  it.each([
    ['another number', { counted: 131 }],
    ['the other way', { published: 130, counted: 110 }],
    ['another measure', { metric: 'editors' }],
    ['another direction', { name: 'direction 2' }],
    ['a programme', { level: 'programme' }],
    ['no number of the count', { counted: null, kind: 'only-published' }],
    ['another part', { part: 'target', kind: 'target-differs' }]
  ] as [string, Partial<PublishedFindingView>][])('is not %s', (_, of) => {
    expect(shape([left, { ...direction, ...of }])).toHaveLength(2)
  })

  it('makes no card small or large', () => {
    const small = { ...left, small: true }
    expect(cardsOf([small, year], [])[0]!.small).toBe(true)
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
