import { DOMWrapper, enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import ready from '../api/samples/report-ready.json'
import type { FigureData, Mark, ProgrammePlace, ReportData } from '../api/types'
import { setLanguage } from '../i18n/messages'
import { allByRole, byRole, text } from '../testing/find'
import { type TargetCell, type TargetRow, targetRowsOf } from './targetRows'
import TargetTree from './TargetTree.vue'

enableAutoUnmount(afterEach)

beforeEach(() => {
  setLanguage('en')
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe(): void {}
      unobserve(): void {}
      disconnect(): void {}
    }
  )
})

function figure(metric: string, value: number | string | null, ...marks: Mark[]): FigureData {
  return { metric, value, marks }
}

function cell(value: number | string | null, target: number | string, percent?: number): TargetCell {
  return {
    figure: figure('files', value),
    target,
    percent: percent ?? null,
    basis: 'count',
    exact: null,
    underOthers: null
  }
}

function row(id: string, cell: TargetCell, activities = 1): TargetRow {
  return {
    programme: id,
    name: `${id} name`,
    cells: [cell],
    activities: Array.from({ length: activities }, (_, at) => ({
      id: `${id}-${at}`,
      name: `${id} activity ${at}`,
      marks: [],
      figures: [figure('files', at)]
    }))
  }
}

function place(id: string, direction: string, section: string | null = null): ProgrammePlace {
  return { id, name: `${id} name`, direction, directionName: `${direction} name`, section }
}

function shown(programmes: TargetRow[], places: ProgrammePlace[], whole?: TargetRow): void {
  mount(TargetTree, {
    props: { whole, programmes, places, year: 2025, label: 'Targets' },
    attachTo: document.body
  })
}

function rows(): string[][] {
  const table = byRole('region', 'Targets').querySelector('table')!
  return [...table.rows].slice(1).map((one) => [...one.cells].map(text))
}

async function press(name: string): Promise<void> {
  await new DOMWrapper(byRole('button', name)).trigger('click')
}

async function onlyBehind(is: boolean): Promise<void> {
  const box = byRole('checkbox', 'Only what is behind its target') as HTMLInputElement
  await new DOMWrapper(box).setValue(is)
}

describe('The tree of the targets', () => {
  const places = [
    place('a', 'One', 'Part'),
    place('b', 'One', 'Part'),
    place('c', 'One'),
    place('d', 'Two')
  ]
  const programmes = [
    row('a', cell(5, 10, 50)),
    row('b', cell(10, 10, 100)),
    row('c', cell(999, 1000, 100)),
    row('d', cell(20, 10, 200))
  ]
  const whole = { ...row('', cell(1034, 1000, 103), 0), name: 'Whole year' }

  it('has the whole year, then the directions, their sections and their programmes', async () => {
    shown(programmes, places, whole)
    expect(rows()).toEqual([
      ['Whole year', '1,034 / 1,000 103%'],
      ['One name 3 programmes'],
      ['Two name 1 programme']
    ])
    await press('One name 3 programmes')
    expect(rows().slice(1)).toEqual([
      ['One name 3 programmes'],
      ['Part 2 programmes'],
      ['a name', '5 / 10 50%'],
      ['b name', '10 / 10 100%'],
      ['c name', '999 / 1,000 100%'],
      ['Two name 1 programme']
    ])
    await press('Part 2 programmes')
    await press('c name')
    expect(rows().slice(2)).toEqual([
      ['Part 2 programmes'],
      ['c name', '999 / 1,000 100%'],
      ['c activity 0', '0'],
      ['Two name 1 programme']
    ])
    expect(byRole('button', 'c name').getAttribute('aria-expanded')).toBe('true')
  })

  it('can show only what is behind its target, with nothing to open first', async () => {
    shown(programmes, places, whole)
    await onlyBehind(true)
    // 999 of 1,000 is behind, whatever its share says.
    expect(rows()).toEqual([
      ['One name 2 programmes'],
      ['Part 1 programme'],
      ['a name', '5 / 10 50%'],
      ['c name', '999 / 1,000 100%']
    ])
    await press('One name 2 programmes')
    expect(rows()).toEqual([['One name 2 programmes']])
    await onlyBehind(false)
    expect(rows()).toHaveLength(3)
  })

  it('says when nothing is behind its target', async () => {
    shown([row('d', cell(20, 10, 200))], places)
    await onlyBehind(true)
    expect(allByRole('table')).toEqual([])
    expect(text(document.body)).toContain('Every target is reached.')
  })

  it('takes numbers beyond those of the browser, and what is not known, as behind or not', async () => {
    shown(
      [
        row('a', cell('9007199254740993', '9007199254740994', 100)),
        row('b', cell(null, 10)),
        row('c', cell(0, 0))
      ],
      []
    )
    await onlyBehind(true)
    expect(rows().map(([name]) => name)).toEqual(['a name', 'b name'])
  })

  it('tells a programme without activities from a number that is not known', () => {
    const failed = row('c', { ...cell(null, 10), figure: figure('files', null, 'incomplete') }, 0)
    shown([row('a', cell(null, 10), 0), row('b', cell(null, 10)), failed], [])
    expect(rows()).toEqual([
      ['a name', 'nothing counted in 2025 Target: 10'],
      ['b name', 'not known Target: 10'],
      ['c name', 'not known, incomplete Target: 10']
    ])
    expect(allByRole('button', 'a name')).toEqual([])
  })

  it('has the share of a bound as one', () => {
    const bound = { ...cell(8, 10, 80), figure: figure('files', 8, 'at-least', 'see-notes') }
    shown([row('a', bound)], [])
    expect(rows()).toEqual([['a name', 'at least 8 / 10 at least 80% see the notes']])
  })

  it('does not take a target as reached by a figure that may be smaller', async () => {
    const atMost = (id: string, value: number, target: number, percent?: number) =>
      row(id, { ...cell(value, target, percent), figure: figure('files', value, 'at-most') })
    shown([atMost('a', 160, 150, 107), atMost('b', 8, 10, 80), atMost('c', 5, 0)], [])
    await onlyBehind(true)
    expect(rows()).toEqual([
      ['a name', 'at most 160 / 150 at most 107% not known whether the target is reached'],
      ['b name', 'at most 8 / 10 at most 80%']
    ])
  })

  it('says what an empty cell means', () => {
    shown([row('a', cell(5, 10, 50))], [])
    expect(text(document.body)).toContain('An empty cell means that')
  })

  it('has the roles of a table also where a narrow window shows it as a list', async () => {
    shown(programmes, places, whole)
    await press('One name 3 programmes')
    await press('c name')
    const table = byRole('region', 'Targets').querySelector('table')!
    expect(table.getAttribute('role')).toBe('table')
    const roles = (selector: string) =>
      new Set([...table.querySelectorAll(selector)].map((one) => one.getAttribute('role')))
    expect(roles('thead, tbody')).toEqual(new Set(['rowgroup']))
    expect(roles('tr')).toEqual(new Set(['row']))
    expect(roles('thead th')).toEqual(new Set(['columnheader']))
    expect(roles('tbody th')).toEqual(new Set(['rowheader']))
    expect(roles('td')).toEqual(new Set(['cell']))
  })

  it('has the programmes that are in no direction last, under a heading', () => {
    shown([row('x', cell(5, 10, 50))], places)
    expect(rows()).toEqual([['Not in the list of programmes'], ['x name', '5 / 10 50%']])
  })

  it('names the measure in each cell, for a window that has no room for the columns', () => {
    shown([row('a', cell(5, 10, 50))], [])
    expect(document.querySelector('td')!.dataset.measure).toBe('Files')
  })
})

describe('The rows of a report', () => {
  const { report } = ready as unknown as { report: ReportData }

  it('have a figure for each measure with a target, by the method where there is none', () => {
    const { whole, programmes } = targetRowsOf(report)
    expect(whole!.cells.map((one) => [one.figure.metric, one.figure.value, one.target])).toEqual([
      ['participants', 104, 200],
      ['new_editors', null, null],
      ['files', 400, 500]
    ])
    expect(programmes.map((one) => one.programme)).toEqual(['training'])
    expect(programmes[0]!.activities.map((one) => one.id)).toEqual(['марафон'])
  })

  it('have all that a programme has, in an older report what its row has', () => {
    const files = { ...report.whole!.targets[2]!, programme: 'contests' }
    const targets = [files, report.whole!.targets[3]!]
    const of = (inAll: boolean) => {
      const programmes = report.whole!.programmes.map((one) => ({
        ...one,
        inAll: inAll ? one.inAll : null
      }))
      const [contests] = targetRowsOf({
        ...report,
        whole: { ...report.whole!, targets, programmes }
      }).programmes
      return contests!.cells[0]!
    }
    expect(of(true).exact?.value).toBe(100)
    expect(of(false).figure.value).toBe(80)
    expect(of(false).exact).toBeNull()
  })

  it('take what counts under others as an estimate only by a coefficient', () => {
    const people = report.whole!.targets[0]!
    const under = { n: 99, programmes: ['Contests'] }
    const roughOf = (metric: string, basis: string, overlap: string) => {
      const reached = { ...people.reached, metric }
      const of = { metric, programme: 'contests', basis, underOthers: under }
      const target = { ...people, ...of, reached }
      const programmes = report.whole!.programmes.map((one) => ({ ...one, overlap }))
      const whole = { ...report.whole!, targets: [target], programmes }
      return targetRowsOf({ ...report, whole }).programmes[0]!.cells[0]!.underOthers?.isRough
    }
    expect(roughOf('editors', 'method', '0.8')).toBe(true)
    expect(roughOf('participants', 'method', '0.8')).toBe(true)
    expect(roughOf('editors', 'method', '1.00')).toBe(false)
    expect(roughOf('editors', 'exact', '0.8')).toBe(false)
    expect(roughOf('new_editors', 'method', '0.8')).toBe(false)
    expect(roughOf('files', 'count', '0.8')).toBe(false)
  })

  it('leave out the whole year without a target of its own', () => {
    const targets = report.whole!.targets.filter(({ programme }) => programme !== null)
    expect(targetRowsOf({ ...report, whole: { ...report.whole!, targets } }).whole).toBeUndefined()
  })
})
