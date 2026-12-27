import { describe, expect, it } from 'vitest'

import published from '../api/samples/published.json'
import ready from '../api/samples/report-ready.json'
import type {
  PublishedFigureView,
  PublishedFindingView,
  PublishedView,
  ReportData
} from '../api/types'
import { figure, finding } from '../testing/published'
import { wordsFor } from './findingTexts'
import { groupsOf, keyOf, placesOf } from './groups'
import { publishedRowsOf, rowKeysOf } from './publishedRows'
import { programmeKey, treeRowsOf, type TargetCell, type TreeRows } from './targetRows'

const ours = {
  programmes: [
    { id: 'photos', name: 'Example photos', direction: 'contests' },
    { id: 'talks', name: 'Example talks', direction: 'contests' }
  ],
  directions: [{ id: 'contests', name: 'Example contests' }]
}

function viewOf(figures: PublishedFigureView[]): PublishedView {
  const view = structuredClone(published) as unknown as PublishedView
  return { ...view, figures, names: { ...view.names, ours } }
}

/** The rows of `figures` alone, each as its name and its cells. */
function alone(figures: PublishedFigureView[]) {
  const view = viewOf(figures)
  return publishedRowsOf(view, wordsFor(view))
}

function textOf(cells: TargetCell[]): string {
  return cells
    .map(({ figure, published }) => {
      const own = published!.figures.map((one) => (one.note ? `${one.figure} (${one.note})` : one.figure))
      return `${figure.metric} ${published!.isAlone ? '' : `${figure.value} | `}${own.join(', ')}`
    })
    .join('; ')
}

describe('A report without a count', () => {
  it('has its own rows, those that are paired by the names of the project', () => {
    const { rows, places } = alone([
      figure({ level: 'year', name: '', direction: null, figure: 500 }),
      figure({ level: 'direction', name: 'direction 1', ours: ['contests'], figure: 300 }),
      figure({ name: 'Photos of ours', ours: ['photos'] }),
      figure({ name: 'Example walks', ours: [], figure: 7 }),
      figure({ name: 'Example fair', direction: 'Other things', figure: 8 })
    ])
    expect(textOf(rows.whole!.cells)).toBe('files 500')
    expect(rows.directions.map(({ name, cells }) => [name, textOf(cells)])).toEqual([
      ['Example contests', 'files 300'],
      ['Other things', '']
    ])
    expect(rows.programmes.map(({ name, cells }) => [name, textOf(cells)])).toEqual([
      ['Example photos', 'files 100'],
      ['Example walks', 'files 7'],
      ['Example fair', 'files 8']
    ])
    expect(
      groupsOf(rows.programmes, places).map(({ name, parts }) => [name, parts.map((one) => one.name)])
    ).toEqual([
      ['Example contests', ['Example photos', 'Example walks']],
      ['Other things', ['Example fair']]
    ])
  })

  it('has a direction once, however its name is written', () => {
    const total = figure({ level: 'direction', name: 'Content:', direction: null, ours: ['contests'] })
    const paired = alone([total, figure({ name: 'Walks', direction: ' content ' })])
    expect(paired.rows.directions.map(({ id }) => id)).toEqual(['contests'])
    expect(paired.places.map(({ direction }) => direction)).toEqual(['contests'])
    const { rows } = alone([
      { ...total, ours: null },
      figure({ name: 'Walks', direction: 'content' }),
      figure({ name: 'walks', direction: 'Content', place: 'Page' }),
      figure({ name: '"Walks"', direction: 'Content' })
    ])
    expect(rows.directions.map(({ name }) => name)).toEqual(['Content:'])
    // Two programmes of a sheet may differ by quotation marks alone.
    expect(rows.programmes.map(({ name }) => name)).toEqual(['Walks', '"Walks"'])
  })

  it('leaves out targets and the totals of rows', () => {
    const { rows } = alone([figure({ part: 'target' }), figure({ level: 'rows' })])
    expect(rows).toEqual({ whole: undefined, directions: [], programmes: [], loose: [] })
  })

  it('keeps apart programmes of one name in two directions', () => {
    const { rows } = alone([figure(), figure({ direction: 'direction 2' })])
    expect(new Set(rows.programmes.map(({ programme }) => programme)).size).toBe(2)
  })
})

describe('The figures of a cell', () => {
  const cell = (figures: PublishedFigureView[]) => textOf(alone(figures).rows.programmes[0]!.cells)

  it('are one when the page and the sheet have the same', () => {
    expect(cell([figure({ ours: ['photos'] }), figure({ ours: ['photos'], place: 'Page' })])).toBe(
      'files 100'
    )
  })

  it('have their places when the page and the sheet differ', () => {
    expect(
      cell([figure({ ours: ['photos'] }), figure({ ours: ['photos'], place: 'Page', figure: 9 })])
    ).toBe('files 100 (2025 Results, cell B2), 9 (Page)')
  })

  it('have their names when the report has two for one programme', () => {
    expect(
      cell([figure({ ours: ['photos'], name: 'A' }), figure({ ours: ['photos'], name: 'B' })])
    ).toBe('files 100 (A), 100 (B)')
  })

  it('tell of the other programmes that they are of too', () => {
    const { rows } = alone([figure({ ours: ['photos', 'talks'] })])
    expect(rows.programmes.map(({ cells }) => textOf(cells))).toEqual([
      'files 100 (with Example talks)',
      'files 100 (with Example photos)'
    ])
  })
})

describe('A report beside its count', () => {
  const report = ready.report as unknown as ReportData
  const base = { rows: treeRowsOf(report), places: placesOf(report.whole) }
  const [first] = base.rows.programmes
  const counted = first!.cells.find(({ figure }) => figure.value !== null)!
  const of = (
    figures: PublishedFigureView[],
    findings: PublishedFindingView[] = [],
    explained: PublishedFindingView[] = []
  ) => {
    const said = explained.map((finding) => ({ finding, reason: 'told apart' }))
    const view = { ...viewOf(figures), findings, explained: said }
    return publishedRowsOf(view, wordsFor(view), base).rows
  }

  it('has every row of the count, without targets and activities', () => {
    const rows = of([])
    expect(rows.programmes.map(({ name }) => name)).toEqual(base.rows.programmes.map(({ name }) => name))
    expect(rows.loose).toEqual([])
    const cells = [rows.whole!, ...rows.directions, ...rows.programmes].flatMap(({ cells }) => cells)
    expect(cells.filter(({ target }) => target !== null)).toEqual([])
    expect(rows.programmes.flatMap(({ activities }) => activities)).toEqual([])
    // A row of which the report has nothing says so once, by its sentence, and not in each cell.
    expect(cells.filter(({ published }) => published)).toEqual([])
  })

  it('has the published figure in the cell of the count, and tells whether the bot found another', () => {
    const { metric, value } = counted.figure
    const published = (figureThere: number) =>
      of(
        [figure({ id: 'one', ours: [first!.programme], metric, figure: figureThere })],
        figureThere === Number(value) ? [] : [finding({ figures: ['one'] })]
      ).programmes[0]!.cells
    const same = published(Number(value)).find((one) => one.figure.metric === metric)!
    expect(same.published).toEqual({
      figures: [{ figure: Number(value) }],
      isAlone: false,
      isOther: false
    })
    const other = published(Number(value) + 1).find((one) => one.figure.metric === metric)!
    expect(other.published!.isOther).toBe(true)
    expect(other.figure.value).toBe(value)
  })

  describe('marks a figure as another only where the bot found so', () => {
    const { metric, value } = counted.figure
    const another = Number(value) + 1
    const isOther = (rows: TreeRows, of = metric): boolean[] =>
      [...rows.directions, ...rows.programmes]
        .flatMap(({ cells }) => cells)
        .filter(({ figure, published }) => figure.metric === of && published?.figures.length)
        .map(({ published }) => published!.isOther)

    it('not for the pages of a direction, which the count does not have', () => {
      const pages = figure({
        level: 'direction',
        name: 'direction 1',
        ours: [base.rows.directions[0]!.id],
        metric: 'pages_created:wikipedia'
      })
      expect(isOther(of([pages]), pages.metric)).toEqual([false])
    })

    it('not for a number that the bound of the count allows, or that was not compared', () => {
      const one = figure({ ours: [first!.programme], metric, figure: another })
      const other = finding({ name: 'Example talks', figures: ['another'] })
      expect(isOther(of([one], [other]))).toEqual([false])
    })

    it('not for the names of one programme, or the programmes of one name, that make its number', () => {
      const second = base.rows.programmes[1]!.programme
      const names = ['A', 'B'].map((name) => figure({ name, ours: [first!.programme], metric }))
      expect(isOther(of(names))).toEqual([false])
      const joint = figure({ ours: [first!.programme, second], metric, figure: another })
      expect(isOther(of([joint]))).toEqual([false, false])
    })

    it.each(['counted', 'only-published', 'only-counted', 'page-and-sheet'] as const)(
      'for one of a finding, explained or not: %s',
      (kind) => {
        const one = figure({ id: 'one', ours: [first!.programme], metric, figure: another })
        const found = finding({ kind, figures: ['one'] })
        expect(isOther(of([one], [found]))).toEqual([true])
        expect(isOther(of([one], [], [found]))).toEqual([true])
      }
    )

    it('not for one that only the sums of the report are about', () => {
      const one = figure({ id: 'one', ours: [first!.programme], metric, figure: another })
      expect(isOther(of([one], [finding({ kind: 'people-parts', figures: ['one'] })]))).toEqual([false])
    })
  })

  it('has cells for what only one of the two has', () => {
    const cells = of([figure({ ours: [first!.programme], metric: 'objects' })]).programmes[0]!.cells
    const objects = cells.find(({ figure }) => figure.metric === 'objects')!
    expect([objects.figure.value, objects.published!.figures]).toEqual([null, [{ figure: 100 }]])
    const others = cells.filter(({ figure }) => figure.metric !== 'objects')
    expect(others.map(({ published }) => published!.figures)).toEqual(others.map(() => []))
  })

  it('has a row for what is in no programme of the project', () => {
    const { programmes } = of([figure({ name: 'Example fair', ours: [] })])
    expect(programmes.at(-1)!.name).toBe('Example fair')
    expect(programmes).toHaveLength(base.rows.programmes.length + 1)
  })
})

describe('The row of a finding', () => {
  const figures = [
    figure({ id: 'photos', ours: ['photos'] }),
    figure({ id: 'fair', name: 'Example fair', direction: 'Other things' }),
    figure({ id: 'one', level: 'direction', name: 'direction 1', ours: ['contests'] })
  ]
  const view = viewOf(figures)
  const { places, rows } = publishedRowsOf(view, wordsFor(view))
  const keys = (of: Parameters<typeof finding>[0]) =>
    rowKeysOf(finding(of), view, { rows, places })

  it('is that of its programme, in its direction', () => {
    expect(keys({ figures: ['photos'] })).toEqual({
      row: programmeKey('photos'),
      direction: keyOf('contests')
    })
    expect(keys({ figures: ['fair'], name: 'Example fair' })!.row).toBe(
      programmeKey(rows.programmes[1]!.programme)
    )
  })

  it('is found by the name for what only the count has', () => {
    expect(keys({ kind: 'only-counted', figures: [] })!.row).toBe(programmeKey('photos'))
    expect(keys({ kind: 'only-counted', figures: [], name: 'Unknown' })).toBeUndefined()
  })

  it('is the one that the report lacks, of two programmes with one name', () => {
    const twins = {
      programmes: [
        { id: 'photos', name: 'Example photos', direction: 'contests' },
        { id: 'other', name: 'Example photos', direction: 'meetings' }
      ],
      directions: [
        { id: 'contests', name: 'Example contests' },
        { id: 'meetings', name: 'Example meetings' }
      ]
    }
    const rowOf = (figures: PublishedFigureView[]) => {
      const of = { ...view, figures, names: { ...view.names, ours: twins } }
      const programmes = twins.programmes.map(({ id }) => ({ programme: id }))
      const places = twins.programmes.map((one) => ({ ...one, section: null, directionName: '' }))
      const found = finding({ kind: 'only-counted', metric: null, direction: null, figures: [] })
      const rows = { directions: [], programmes, loose: [] } as unknown as TreeRows
      return rowKeysOf(found, of, { rows, places })?.row
    }
    expect(rowOf([figure({ ours: ['photos'] })])).toBe(programmeKey('other'))
    expect(rowOf([figure({ ours: ['other'] })])).toBe(programmeKey('photos'))
    // Of both missing nothing tells which is meant.
    expect(rowOf([])).toBeUndefined()
  })

  it('is that of the published name where only a figure of it is missing', () => {
    const figures = [figure({ ours: ['talks'] }), figure({ name: 'Other', ours: ['photos'] })]
    const of = viewOf(figures)
    const found = finding({ kind: 'only-counted', metric: 'editors', figures: [] })
    expect(rowKeysOf(found, of, publishedRowsOf(of, wordsFor(of)))!.row).toBe(programmeKey('talks'))
  })

  it('is that of a direction', () => {
    expect(keys({ level: 'rows', name: 'direction 1' })).toEqual({ row: keyOf('contests') })
  })

  it('is none for the year', () => {
    expect(keys({ level: 'year', name: null })).toBeUndefined()
  })
})
