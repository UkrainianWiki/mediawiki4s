import { DOMWrapper, enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'

import ready from '../api/samples/report-ready.json'
import type { ActivityData, FigureData, Mark, ProgrammePlace, ReportData } from '../api/types'
import { setLanguage } from '../i18n/messages'
import { allByRole, byRole, text } from '../testing/find'
import { botKey, newBot } from '../state/bot'
import { projectKey } from '../state/useProject'
import { useTree } from '../state/useTree'
import ResultsTree from './ResultsTree.vue'
import {
  columnsOf,
  type TargetCell,
  type TargetRow,
  type TreeActivity,
  type TreeRows,
  treeRowsOf
} from './targetRows'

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
    isEstimate: false,
    exact: null,
    underOthers: null
  }
}

const { report } = ready as unknown as { report: ReportData }

function activity(id: string, programme: string, figures: FigureData[]): TreeActivity {
  const data: ActivityData = { ...report.activities[0]!, id, name: id, programme, figures }
  return { id, name: id, data }
}

function row(id: string, cell?: TargetCell, activities = 1): TargetRow {
  return {
    programme: id,
    name: `${id} name`,
    cells: cell ? [cell] : [],
    activities: Array.from({ length: activities }, (_, at) =>
      activity(`${id} activity ${at}`, id, [figure('files', at)])
    )
  }
}

function place(id: string, direction: string, section: string | null = null): ProgrammePlace {
  return { id, name: `${id} name`, direction, directionName: `${direction} name`, section }
}

function shown(
  programmes: TargetRow[],
  places: ProgrammePlace[],
  more: Partial<TreeRows> = {},
  behindIn?: { name: string; label: string }
) {
  const ids = new Map(places.map((one) => [one.direction, one.directionName]))
  const directions = [...ids].map(([id, name]) => ({ id, name, cells: [] }))
  const rows: TreeRows = { directions, programmes, loose: [], ...more }
  return mount(ResultsTree, {
    props: {
      rows,
      places,
      columns: columnsOf(rows),
      tree: useTree(),
      report,
      reportKey: 'one',
      label: 'Everything',
      behindIn
    },
    global: { provide: { [botKey as symbol]: newBot(), [projectKey as symbol]: { project: ref(), year: ref(2025) } } },
    attachTo: document.body
  })
}

/** The rows below the headings, each as its cells. */
function rows(): string[][] {
  const table = byRole('region', 'Everything').querySelector('table')!
  return [...table.tBodies].flatMap((body) => [...body.rows]).map((one) => [...one.cells].map(text))
}

/** What stands in the first column. */
function names(): string[] {
  return rows().map(([name]) => name!)
}

async function press(name: string): Promise<void> {
  await new DOMWrapper(byRole('button', name)).trigger('click')
}

async function onlyBehind(is: boolean): Promise<void> {
  const box = byRole('checkbox', 'Only what is behind its target') as HTMLInputElement
  await new DOMWrapper(box).setValue(is)
}

describe('The tree', () => {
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

  it('has the whole year, then the directions, closed', async () => {
    shown(programmes, places, { whole })
    expect(rows()).toEqual([
      ['Whole year', '1,034 / 1,000 103%'],
      ['One name 3 programmes', ''],
      ['Two name 1 programme', '']
    ])
  })

  it('opens a direction to its programmes, with its sections as headings between them', async () => {
    shown(programmes, places, { whole })
    await press('One name 3 programmes')
    expect(rows().slice(1)).toEqual([
      ['One name 3 programmes', ''],
      ['Part'],
      ['a name 1 activity', '5 / 10 50%'],
      ['b name 1 activity', '10 / 10 100%'],
      ['c name 1 activity', '999 / 1,000 100%'],
      ['Two name 1 programme', '']
    ])
    expect(allByRole('button', 'Part')).toEqual([])
    await press('c name 1 activity')
    expect(rows().slice(-2)).toEqual([
      ['c activity 0 March 1 – 31, 2025', '0'],
      ['Two name 1 programme', '']
    ])
    expect(byRole('button', 'c name 1 activity').getAttribute('aria-expanded')).toBe('true')
  })

  it('tells the level of what opens', async () => {
    shown(programmes, places)
    await press('Open all')
    const levelOf = (name: string) => byRole('button', name).getAttribute('aria-description')
    expect(levelOf('One name 3 programmes')).toBe('Direction')
    expect(levelOf('c name 1 activity')).toBe('Programme')
    expect(levelOf('c activity 0')).toBe('Activity')
  })

  it('opens an activity to more about it', async () => {
    shown([row('a', cell(5, 10, 50))], [])
    await press('a name 1 activity')
    await press('a activity 0')
    expect(byRole('button', 'a activity 0').getAttribute('aria-expanded')).toBe('true')
    expect(names().at(-1)).toContain('Decisions applied: 2.')
    byRole('button', 'Show the people')
  })

  it('opens and closes everything at once, but no activity by itself', async () => {
    shown(programmes, places, { whole })
    await press('Open all')
    expect(names()).toHaveLength(12)
    await press('c activity 0')
    expect(names()).toHaveLength(13)
    await press('Close all')
    expect(names()).toHaveLength(3)
    await press('Open all')
    expect(names()).toHaveLength(12)
  })

  it('can show only what is behind its target, with nothing to open first', async () => {
    shown(programmes, places, { whole })
    await onlyBehind(true)
    // 999 of 1,000 is behind, whatever its share says.
    expect(rows()).toEqual([
      ['One name 2 programmes', ''],
      ['Part'],
      ['a name 1 activity', '5 / 10 50%'],
      ['c name 1 activity', '999 / 1,000 100%']
    ])
    await press('One name 2 programmes')
    expect(names()).toEqual(['One name 2 programmes'])
    await press('Open all')
    expect(names()).toHaveLength(6)
    await press('Close all')
    expect(names()).toEqual(['One name 2 programmes'])
    await onlyBehind(false)
    expect(rows()).toHaveLength(3)
  })

  it('says when nothing is behind its target', async () => {
    shown([row('d', cell(20, 10, 200))], places)
    await onlyBehind(true)
    expect(allByRole('table')).toEqual([])
    expect(text(document.body)).toContain('Every target that this tab shows is reached.')
    expect(allByRole('link')).toEqual([])
  })

  it('names another tab that has a target behind', async () => {
    const behindIn = { name: 'pages', label: 'Pages and files' }
    const tree = shown([row('d', cell(20, 10, 200))], places, {}, behindIn)
    await onlyBehind(true)
    expect(byRole('link', 'Pages and files').getAttribute('href')).toBe('#results/pages')
    await new DOMWrapper(byRole('link', 'Pages and files')).trigger('click')
    expect(tree.emitted('open')).toEqual([['pages']])
  })

  it('shows as behind a target too that is met only so far', async () => {
    shown(
      [
        row('a', { ...cell(12, 10, 120), isSoFar: true, isReached: false }),
        row('b', { ...cell(12, 10, 120), isSoFar: true, isReached: true })
      ],
      []
    )
    await onlyBehind(true)
    expect(names()).toEqual(['a name 1 activity'])
  })

  it('has no such choice without a target', () => {
    shown([row('d', { ...cell(20, 10), target: null })], places)
    expect(allByRole('checkbox')).toEqual([])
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
    expect(names()).toEqual(['a name 1 activity', 'b name 1 activity'])
  })

  it('tells a programme without activities from a number that is not known', () => {
    const failed = row('c', { ...cell(null, 10), figure: figure('files', null, 'incomplete') }, 0)
    shown([row('a', cell(null, 10), 0), row('b', cell(null, 10)), failed], [])
    expect(rows()).toEqual([
      ['a name', 'nothing counted in 2025 Target: 10'],
      ['b name 1 activity', 'not known Target: 10'],
      ['c name', 'not known, incomplete Target: 10']
    ])
    expect(allByRole('button', 'a name')).toEqual([])
  })

  it('folds the programmes without activities and figures at the end of their direction', async () => {
    const nothing = (id: string, value: number | null) =>
      row(id, { ...cell(value, 0), target: null }, 0)
    shown([nothing('a', null), row('b', cell(5, 10, 50)), nothing('c', 0), row('d')], places)
    await press('One name 3 programmes')
    expect(names()).toEqual([
      'One name 3 programmes',
      'Part',
      'b name 1 activity',
      '2 programmes without figures',
      'Two name 1 programme'
    ])
    await press('2 programmes without figures')
    expect(rows().slice(3, 6)).toEqual([
      ['2 programmes without figures'],
      ['a name', 'not known'],
      ['c name', '0']
    ])
  })

  it('has the heading of a section also when all its programmes are folded', async () => {
    const nothing = (id: string) => row(id, undefined, 0)
    shown([nothing('a'), nothing('b'), row('c', cell(5, 10, 50))], places)
    await press('One name 3 programmes')
    expect(names().slice(0, 4)).toEqual([
      'One name 3 programmes',
      'Part',
      'c name 1 activity',
      '2 programmes without figures'
    ])
  })

  it('tells once below how the people are counted, of the rows that are shown', async () => {
    const people = (metric: string, value: number | null, basis = 'method') => ({
      ...cell(value, 0),
      figure: figure(metric, value),
      target: basis === 'exact' ? 5 : null,
      basis,
      isEstimate: basis === 'method'
    })
    const contests = {
      ...row('a'),
      cells: [people('editors', 4), people('participants', 9, 'exact')],
      activities: [activity('photos', 'a', [figure('editors', 4)])]
    }
    const training = { ...row('c'), cells: [people('participants', 7, 'exact')] }
    const whole = { ...row('', undefined, 0), name: 'Whole year', cells: [people('editors', 4)] }
    const directions = [{ id: 'One', name: 'One name', cells: [people('organisers', 3)] }]
    shown([contests, training], places, { whole, directions })
    const below = () => [...document.querySelectorAll('.tree__room ~ p')].map(text)[0]
    expect(below()).toBe(
      'People by the affiliate’s method, an estimate: the whole year and the directions.'
    )
    await press('One name 2 programmes')
    const exact = 'People by the exact count: Participants (a name and c name).'
    const others =
      'The others by the affiliate’s method, an estimate: the whole year, the directions, and the programmes.'
    expect(below()).toBe(`${exact} ${others}`)
    await press('a name 1 activity')
    expect(below()).toBe(
      `${exact} ${others} In the activities: as counted or entered for each, without coefficients.`
    )
  })

  it('calls a plain sum of a programme no estimate, and partnerships no people', () => {
    const of = (metric: string, isEstimate: boolean) => ({
      ...cell(4, 0),
      figure: figure(metric, 4),
      target: null,
      basis: 'method',
      isEstimate
    })
    const contests = { ...row('a'), cells: [of('editors', true), of('organisers', false)] }
    const training = { ...row('b'), cells: [of('editors', false), of('organisers', false)] }
    const whole = { ...row('', undefined, 0), name: 'Whole year', cells: [of('partnerships', true)] }
    const sums =
      'In the programmes, added up from the activities without coefficients: Organisers and Editors (b name).'
    const below = () => [...document.querySelectorAll('.tree__room ~ p')].map(text)[0]
    const first = shown([contests, training], [])
    expect(below()).toBe(
      `${sums} The others by the affiliate’s method, an estimate: the programmes.`
    )
    first.unmount()
    shown([], [], { whole })
    expect(below()).toBe(
      'People and partnerships by the affiliate’s method, an estimate: the whole year.'
    )
  })

  it('tells two programmes with one name apart by their directions', async () => {
    const exact = { ...cell(4, 5), figure: figure('editors', 4), basis: 'exact' }
    const one = { ...row('a', exact), name: 'Contests' }
    const other = { ...row('d', exact), name: 'Contests' }
    shown([one, other], places)
    await press('Open all')
    expect(text(document.body)).toContain('Editors (One name: Contests and Two name: Contests)')
  })

  it('has no such line where no people are shown', () => {
    shown([row('a', cell(5, 10, 50))], [])
    expect(text(document.body)).not.toContain('People')
  })

  it('has an info at a figure only when there is more to tell than how it was counted', () => {
    const of = (id: string, more: Partial<TargetCell>) => ({
      ...row(id, undefined, 0),
      cells: [{ ...cell(5, 0), figure: figure('organisers', 5), target: null, basis: 'method', ...more }]
    })
    const underOthers = { n: 2, programmes: ['Contests'], isRough: false }
    shown(
      [
        of('plain', {}),
        of('same', { exact: figure('organisers', 5) }),
        of('other', { exact: figure('organisers', 6) }),
        of('target', { target: 9 }),
        of('part', { underOthers })
      ],
      []
    )
    expect(allByRole('button', /^About “Organisers”: /).map((one) =>
      one.getAttribute('aria-label')
    )).toEqual([
      'About “Organisers”: other name',
      'About “Organisers”: target name',
      'About “Organisers”: part name'
    ])
  })

  it('keeps the rows of a group when another comes to stand first in it', async () => {
    const loose = (...ids: string[]) => ({
      directions: [],
      programmes: [],
      loose: [{ key: 'all', activities: ids.map((id) => activity(id, '', [figure('files', 1)])) }]
    })
    const tree = shown([], [], loose('late'))
    const toggle = byRole('button', 'late')
    toggle.focus()
    await tree.setProps({ rows: loose('early', 'late') })
    expect(names()).toHaveLength(2)
    expect(byRole('button', 'late')).toBe(toggle)
    expect(document.activeElement).toBe(toggle)
  })

  it('has in their programme the activities that wait and those not counted', async () => {
    const one = row('a', cell(5, 10, 50))
    one.activities.push(
      { id: 'late', name: 'Late', far: 'reading: Edits' },
      { id: 'lost', name: 'Lost', lost: { id: 'lost', name: 'Lost', why: 'E', failure: 'wiki' } },
      { id: 'next', name: 'Next', lost: { id: 'next', name: 'Next', why: null, failure: null } }
    )
    shown([one], [])
    await press('a name 4 activities')
    expect(rows().slice(2)).toEqual([
      ['Late', 'reading: Edits'],
      ['Lost', 'not counted: a wiki could not be read or did not answer (E)'],
      ['Next', 'has not begun']
    ])
  })

  it('has the share of a bound as one', () => {
    const bound = { ...cell(8, 10, 80), figure: figure('files', 8, 'at-least', 'see-notes') }
    shown([row('a', bound, 0)], [])
    expect(rows()).toEqual([['a name', 'at least 8 / 10 at least 80% see the notes']])
  })

  it('does not take a target as reached by a figure that may be smaller', async () => {
    const atMost = (id: string, value: number, target: number, percent?: number) =>
      row(id, { ...cell(value, target, percent), figure: figure('files', value, 'at-most') }, 0)
    shown([atMost('a', 160, 150, 107), atMost('b', 8, 10, 80), atMost('c', 5, 0)], [])
    await onlyBehind(true)
    expect(rows()).toEqual([
      ['a name', 'at most 160 / 150 at most 107% not known whether the target is reached'],
      ['b name', 'at most 8 / 10 at most 80%']
    ])
  })

  it('says what an empty cell means, and once why a direction has no files', () => {
    shown(programmes, places)
    expect(text(document.body)).toContain('An empty cell means that')
    expect(text(document.body).split('but not for a direction')).toHaveLength(2)
  })

  it('has the roles of a table also where a narrow window shows it as a list', async () => {
    shown(programmes, places, { whole })
    await press('Open all')
    const table = byRole('region', 'Everything').querySelector('table')!
    expect(table.getAttribute('role')).toBe('table')
    const roles = (selector: string) =>
      new Set([...table.querySelectorAll(selector)].map((one) => one.getAttribute('role')))
    expect(roles('thead, tbody')).toEqual(new Set(['rowgroup']))
    expect(roles('tr')).toEqual(new Set(['row']))
    expect(roles('thead th')).toEqual(new Set(['columnheader']))
    expect(roles('tbody th')).toEqual(new Set(['rowheader']))
    expect(roles('td')).toEqual(new Set(['cell']))
  })

  it('names the measure in each cell, for a window that has no room for the columns', () => {
    shown([row('a', cell(5, 10, 50))], [])
    expect(document.querySelector('td')!.dataset.measure).toBe('Files')
  })

  it('has a heading over the columns of each kind, only where there are several', () => {
    const headings = () =>
      [...document.querySelectorAll('thead tr')].map((one) =>
        [...one.querySelectorAll('th')].map((cell) => [text(cell), cell.colSpan])
      )
    shown([row('a', cell(5, 10, 50))], [])
    expect(headings()).toEqual([
      [
        ['Direction, programme, activity', 1],
        ['Files', 1]
      ]
    ])
    document.body.innerHTML = ''
    const both = row('a', cell(5, 10, 50))
    both.cells.push({ ...cell(3, 0), target: null, figure: figure('editors', 3) })
    both.cells.push({ ...cell(3, 0), target: null, figure: figure('new_editors', 3) })
    shown([both], [])
    expect(headings()).toEqual([
      [
        ['Direction, programme, activity', 1],
        ['People', 2],
        ['Pages and files', 1]
      ],
      [
        ['Editors', 1],
        ['New editors', 1],
        ['Files', 1]
      ]
    ])
  })
})

/** The cells of a row, each as its metric, its number and its target. */
function numbers(cells: TargetCell[]): unknown[][] {
  return cells.map(({ figure, target }) => [figure.metric, figure.value, target])
}

describe('The rows of a report', () => {
  const programme = (id: string, of = report): TargetRow =>
    treeRowsOf(of).programmes.find((one) => one.programme === id)!
  const cellOf = (row: TargetRow, metric: string): TargetCell =>
    row.cells.find(({ figure }) => figure.metric === metric)!

  it('have of the year every figure, by the method where there is one', () => {
    const { whole } = treeRowsOf(report)
    expect(numbers(whole!.cells)).toEqual([
      ['participants', 104, 200],
      ['new_editors', null, null],
      ['returning_editors', null, null],
      ['organisers', 3, null],
      ['pages_created:wikipedia', 50, null],
      ['pages:wikipedia', 1100, 1000],
      ['files', 400, 500],
      ['objects', 61, null],
      ['objects_first', null, null]
    ])
    expect(cellOf(whole!, 'returning_editors').exact?.value).toBe(70)
  })

  it('have a target of a measure that this page does not know, by its id', () => {
    const target = { ...report.whole!.targets[2]!, metric: 'later:wikipedia' }
    const of = { ...target, reached: figure('later:wikipedia', 400) }
    const rows = treeRowsOf({ ...report, whole: { ...report.whole!, targets: [of] } })
    expect(numbers([cellOf(rows.whole!, 'later:wikipedia')])).toEqual([
      ['later:wikipedia', 400, 500]
    ])
    expect(columnsOf(rows).at(-1)!.metrics).toContain('later:wikipedia')
  })

  it('have of a direction its own figures', () => {
    const [content] = treeRowsOf(report).directions
    expect(numbers(content!.cells)).toEqual([
      ['participants', 104, null],
      ['files', 400, null]
    ])
    expect(content!.cells.map(({ basis }) => basis)).toEqual(['method', 'count'])
  })

  it('have every programme, with a target or without, and the activities of each', () => {
    const { programmes } = treeRowsOf(report)
    expect(programmes.map((one) => [one.programme, one.activities.map(({ id }) => id)])).toEqual([
      ['contests', ['photos', 'monuments']],
      ['training', ['марафон']]
    ])
  })

  it('have what a programme with a target has in all, and beside it what the year has of it', () => {
    const participants = cellOf(programme('training'), 'participants')
    expect(participants.figure.value).toBe(30)
    expect(participants.beside).toEqual({
      figure: figure('participants', 15, 'so-far'),
      isInAll: false
    })
  })

  it('have what the year has of a programme without a target, and beside it all', () => {
    const targets = report.whole!.targets.filter(({ programme }) => programme === null)
    const of = { ...report, whole: { ...report.whole!, targets } }
    const participants = cellOf(programme('training', of), 'participants')
    expect(participants.figure.value).toBe(15)
    expect(participants.beside).toEqual({
      figure: figure('participants', 30, 'so-far'),
      isInAll: true
    })
    expect(cellOf(programme('contests', of), 'files').beside).toBeUndefined()
  })

  it('leave empty what no activity of a programme is asked for', () => {
    // It has no activity with files.
    expect(programme('training').cells.map(({ figure }) => figure.metric)).toEqual([
      'participants',
      'new_editors'
    ])
    const asked = structuredClone(report)
    asked.activities[1]!.figures.push(figure('files', null))
    expect(cellOf(programme('training', asked), 'files').figure.value).toBeNull()
  })

  it('leave empty a figure that only is not final when every activity is known', () => {
    const of = structuredClone(report)
    const { figures, inAll } = of.whole!.programmes[1]!
    for (const one of [figures[1]!, inAll![1]!.figure]) one.marks = ['so-far']
    // The report does not tell the programme of an activity that has not begun.
    expect(cellOf(programme('training', of), 'files').figure.marks).toEqual(['so-far'])
    of.notCounted = []
    expect(cellOf(programme('training', of), 'files')).toBeUndefined()
  })

  it('have last the activities whose programme is not in the list, or not told', () => {
    const of = structuredClone(report)
    of.activities[0]!.programme = 'other'
    expect(
      treeRowsOf(of).loose.map(({ name, activities }) => [name, activities.map(({ id }) => id)])
    ).toEqual([
      ['Not in the list of programmes', ['photos']],
      ['Activities whose programme this report does not tell', ['lost', 'autumn']]
    ])
  })

  it('are the activities alone without the year', () => {
    const rows = treeRowsOf({ ...report, whole: null })
    expect(rows.whole).toBeUndefined()
    expect(rows).toMatchObject({ directions: [], programmes: [] })
    expect(rows.loose).toHaveLength(1)
    expect(rows.loose[0]!.name).toBeUndefined()
    expect(rows.loose[0]!.activities).toHaveLength(5)
  })

  it('have columns only for what some row has, by their kinds', () => {
    expect(columnsOf(treeRowsOf(report))).toEqual([
      {
        kind: 'people',
        metrics: ['participants', 'editors', 'new_editors', 'returning_editors', 'organisers']
      },
      {
        kind: 'pages',
        metrics: ['pages_created:wikipedia', 'pages:wikipedia', 'files', 'objects', 'objects_first']
      },
      { kind: 'other', metrics: ['course_completed'] }
    ])
  })

  it('have all that a programme has, in an older report what its row has', () => {
    const files = { ...report.whole!.targets[2]!, programme: 'contests' }
    const targets = [files, report.whole!.targets[3]!]
    const of = (inAll: boolean) => {
      const programmes = report.whole!.programmes.map((one) => ({
        ...one,
        inAll: inAll ? one.inAll : null
      }))
      const [contests] = treeRowsOf({
        ...report,
        whole: { ...report.whole!, targets, programmes }
      }).programmes
      return contests!.cells[0]!
    }
    expect(of(true).exact?.value).toBe(100)
    expect(of(false).figure.value).toBe(80)
    expect(of(false).exact).toBeNull()
  })

  it('take what counts under others as an estimate only where the bot calls the figure one', () => {
    const people = report.whole!.targets[0]!
    const under = { n: 99, programmes: ['Contests'] }
    const roughOf = (metric: string, basis: string, ...estimated: string[]) => {
      const reached = { ...people.reached, metric }
      const of = { metric, programme: 'contests', basis, underOthers: under }
      const target = { ...people, ...of, reached }
      const whole = { ...report.whole!, targets: [target] }
      const [contests] = treeRowsOf({ ...report, whole }, undefined, { contests: estimated }).programmes
      return cellOf(contests!, metric).underOthers?.isRough
    }
    expect(roughOf('editors', 'method', 'editors')).toBe(true)
    expect(roughOf('editors', 'method')).toBe(false)
    expect(roughOf('new_editors', 'method', 'editors')).toBe(false)
    expect(roughOf('editors', 'exact', 'editors')).toBe(false)
  })
})
