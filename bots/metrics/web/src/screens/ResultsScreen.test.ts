import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from 'vitest'

import App from '../App.vue'
import checkNone from '../api/samples/check-none.json'
import people from '../api/samples/people.json'
import project from '../api/samples/project.json'
import activitiesOnly from '../api/samples/report-activities-only.json'
import gaps from '../api/samples/report-gaps.json'
import old from '../api/samples/report-old.json'
import ready from '../api/samples/report-ready.json'
import runCounting from '../api/samples/run-counting.json'
import runEnded from '../api/samples/run-ended-incomplete.json'
import { inputs } from '../api/types'
import { setLanguage } from '../i18n/messages'
import { FakeBot, type Reply } from '../testing/bot'
import { allByRole, byRole, text } from '../testing/find'

const report = 'GET api/reports/2025'
const peopleOf = 'GET api/reports/2025/people/марафон'
const wikitext = 'GET api/reports/2025/files/report.wiki'

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#results')
  setLanguage('en')
  bot = new FakeBot()
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025] }]
  bot.replies[report] = () => [200, ready]
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe(): void {}
      unobserve(): void {}
      disconnect(): void {}
    }
  )
  Element.prototype.scrollBy = () => undefined
  Element.prototype.scrollIntoView = () => undefined
})

afterEach(() => {
  vi.useRealTimers()
})

/** Opens the results, at `tab` of theirs when one is given. */
async function opened(tab?: string): Promise<void> {
  if (tab !== undefined) history.replaceState(null, '', `#results/${tab}`)
  mount(App, { attachTo: document.body })
  await flushPromises()
}

async function click(element: HTMLElement): Promise<void> {
  element.focus()
  await new DOMWrapper(element).trigger('click')
  await flushPromises()
}

async function visibility(state: DocumentVisibilityState): Promise<void> {
  vi.spyOn(document, 'visibilityState', 'get').mockReturnValue(state)
  document.dispatchEvent(new Event('visibilitychange'))
  await flushPromises()
}

function panel(): HTMLElement {
  return document.querySelector<HTMLElement>('[role=tabpanel]:not([aria-hidden=true])')!
}

/** The tabs in the results, and the one that is chosen. */
function tabs(): string[] {
  return [...panel().querySelectorAll('[role=tab]')].map(text)
}

function chosen(): string {
  return text(panel().querySelector('[role=tab][aria-selected=true]')!)
}

/** Whether the figures of a report are there. */
function hasFigures(): boolean {
  return tabs().includes('Everything')
}

function shown(): string {
  return text(panel())
}

function headings(): string[] {
  return allByRole('heading').map(text)
}

/** The rows of the table `name`, each as its cells. */
function rows(name: string | RegExp): string[][] {
  const table = byRole('region', name).querySelector('table')!
  return [...table.rows].map((row) => [...row.cells].map(text))
}

/** The row of the table `name` whose first cell begins with `first`, by the names of its columns. */
function rowOf(name: string, first: string): Record<string, string> {
  const table = byRole('region', name).querySelector('table')!
  const found = [...table.tBodies]
    .flatMap((body) => [...body.rows])
    .filter((row) => text(row.cells[0]!).startsWith(first))
  expect(found, first).toHaveLength(1)
  const cells = [...found[0]!.cells].slice(1).filter((cell) => text(cell))
  return Object.fromEntries(cells.map((cell) => [cell.dataset.measure ?? '', text(cell)]))
}

async function openAll(): Promise<void> {
  await click(byRole('button', 'Open all'))
}

function messages(): HTMLElement[] {
  return [...panel().querySelectorAll<HTMLElement>('.cdx-message')]
}

function message(words: string): HTMLElement {
  const found = messages().filter((one) => text(one).includes(words))
  expect(found, words).toHaveLength(1)
  return found[0]!
}

function changedReport(change: (view: typeof ready) => void): void {
  const view = structuredClone(ready)
  change(view)
  bot.replies[report] = () => [200, view]
}

/** The report with nothing to say above it but what a test adds. */
function calmReport(change: (view: typeof ready) => void): void {
  changedReport((view) => {
    view.changed = []
    view.newer = []
    view.report.completeness = 'complete'
    view.report.oldAnswers = false
    view.report.notCounted = []
    view.report.notFollowed = []
    view.report.whole.marks = []
    for (const activity of view.report.activities) activity.marks = []
    change(view)
  })
}

describe('The report', () => {
  it('is that of the year of the page, which can be chosen here too', async () => {
    bot.replies['GET api/project'] = () => [200, { ...project, reports: [2024, 2025] }]
    bot.replies['GET api/reports/2024'] = () => [200, old]
    await opened()
    expect(headings()).toContain('Results of 2025')
    await click(byRole('combobox', 'Year'))
    await new DOMWrapper(byRole('option', '2024')).trigger('mousedown')
    await click(byRole('option', '2024'))
    expect(headings()).toContain('Results of 2024')
    expect(shown()).toContain('There are no figures to show here')
    location.hash = '#check'
    await vi.waitFor(() => byRole('button', 'Count 2024'))
  })

  it('that is not there says so and leads to the count', async () => {
    bot = new FakeBot()
    bot.replies['GET api/project'] = () => [200, { ...project, reports: [] }]
    await opened()
    expect(shown()).toContain('There is no report of 2025 yet.')
    expect(byRole('link', 'Open “Check and count”').getAttribute('href')).toBe('#check')
    expect(messages().filter((one) => one.getAttribute('role') === 'alert')).toEqual([])
  })

  it('of a project without activities says what is needed first', async () => {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [] }]
    await opened()
    expect(shown()).toContain('the bot first needs a register with activities')
    byRole('link', 'Open “Check and count”')
    expect(bot.count(report)).toBe(0)
  })

  it('that was refused says why', async () => {
    bot.replies[report] = () => [500, { why: 'the bot could not answer this request' }]
    await opened()
    const told = message('The report could not be read: the bot could not answer this request')
    expect(text(told.querySelector('[lang=en]')!)).toBe('the bot could not answer this request')
  })

  it('of the year chosen last is shown, whichever answer comes last', async () => {
    let answer: (reply: [number, object]) => void = () => undefined
    bot.replies['GET api/project'] = () => [200, { ...project, reports: [2024, 2025] }]
    bot.replies[report] = () => new Promise((resolve) => (answer = resolve))
    bot.replies['GET api/reports/2024'] = () => [200, old]
    await opened()
    expect(shown()).toContain('The report is being read.')
    await click(byRole('combobox', 'Year'))
    await new DOMWrapper(byRole('option', '2024')).trigger('mousedown')
    await click(byRole('option', '2024'))
    answer([200, ready])
    await flushPromises()
    expect(shown()).toContain('There are no figures to show here')
    expect(hasFigures()).toBe(false)
  })

  it('is read again when the person comes back to the tab, and not by a timer', async () => {
    vi.useFakeTimers()
    await opened()
    await vi.advanceTimersByTimeAsync(600_000)
    expect(bot.count(report)).toBe(1)
    await visibility('hidden')
    expect(bot.count(report)).toBe(1)
    await visibility('visible')
    expect(bot.count(report)).toBe(2)
  })

  it('stays when the bot is gone', async () => {
    await opened()
    bot.running = false
    await visibility('visible')
    expect(hasFigures()).toBe(true)
  })

  it('is read when the bot is back if there was none', async () => {
    history.replaceState(null, '', '#check')
    await opened()
    const again = byRole('button', 'Check again')
    bot.running = false
    location.hash = '#results'
    await vi.waitFor(() => expect(bot.count(report)).toBe(1))
    await flushPromises()
    expect(hasFigures()).toBe(false)
    bot.running = true
    // Any answer tells that it is back.
    await click(again)
    expect(hasFigures()).toBe(true)
  })

  it('has the times of its count in the time zone of the project', async () => {
    await opened()
    expect(shown()).toContain('Counted: June 1, 2025 at 2:00 PM (time zone Europe/Paris)')
    await click(byRole('tab', 'How it is counted'))
    expect(shown()).toContain('Oldest answer of a wiki: May 31, 2025 at 2:00 PM')
    expect(shown()).toContain('Edit history files: version 2025-05')
  })

  it('has its times in UTC when the browser does not know the zone', async () => {
    const settings = { ...project.settings, zone: 'Nowhere/Example' }
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2025], settings }]
    await opened()
    expect(shown()).toContain('Counted: June 1, 2025 at 12:00 PM (time zone UTC)')
  })
})

describe('The tabs of the results', () => {
  it('are everything, its two halves, the other rules, how it is counted, and the files', async () => {
    await opened()
    expect(tabs()).toEqual([
      'Everything',
      'People',
      'Pages and files',
      'Compared with the report',
      'Other rules (1)',
      'How it is counted',
      'Files'
    ])
    expect(chosen()).toBe('Everything')
  })

  it.each([
    ['everything', 'Everything'],
    ['people', 'People'],
    ['pages', 'Pages and files'],
    ['rules', 'Other rules (1)'],
    ['counted', 'How it is counted'],
    ['files', 'Files'],
    ['nothing', 'Everything']
  ])('are in the address: %s', async (part, name) => {
    await opened(part)
    expect(chosen()).toBe(name)
  })

  it('have the one that is open in the middle where they are wider than the window', async () => {
    /** Where a tab stands from the beginning of the list, in English and in Ukrainian. */
    const places: Record<string, number> = { Files: 700, People: 150, Люди: 100 }
    const box = vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (
      this: Element
    ) {
      const scrolled = this.closest('[role=tablist]')?.scrollLeft ?? 0
      const place = places[text(this)]
      const isTab = this.getAttribute('role') === 'tab' && place !== undefined
      return isTab ? new DOMRect(place - scrolled, 0, 80, 32) : new DOMRect(0, 0, 200, 32)
    })
    onTestFinished(() => box.mockRestore())
    const list = () => panel().querySelector('[role=tablist]')!
    await opened('files')
    expect(list().scrollLeft).toBe(640)
    await click(byRole('tab', 'People'))
    expect(list().scrollLeft).toBe(90)
    setLanguage('uk')
    await flushPromises()
    expect(list().scrollLeft).toBe(40)
  })

  it('lead to what they show with the arrow down, also when their number changed', async () => {
    await opened()
    changedReport((view) => (view.report.comparisons = []))
    await visibility('visible')
    const tab = byRole('tab', 'Everything')
    tab.focus()
    await new DOMWrapper(tab).trigger('keydown', { key: 'ArrowDown' })
    expect(document.activeElement).toBe(document.getElementById(tab.getAttribute('aria-controls')!))
    expect(document.activeElement!.getAttribute('role')).toBe('tabpanel')
  })

  it('leave the arrow down to what is open in them', async () => {
    await opened()
    await click(byRole('button', 'Content 2 programmes'))
    const toggle = byRole('button', 'Content 2 programmes')
    expect(toggle.getAttribute('aria-controls')).not.toBeNull()
    const down = new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true })
    toggle.dispatchEvent(down)
    expect(down.defaultPrevented).toBe(false)
    expect(document.activeElement).toBe(toggle)
  })

  it('are kept in the address, and follow it', async () => {
    await opened()
    await click(byRole('tab', 'People'))
    expect(location.hash).toBe('#results/people')
    expect(chosen()).toBe('People')
    location.hash = '#results/pages'
    await vi.waitFor(() => expect(chosen()).toBe('Pages and files'))
    // The tab of the page that is open already leads nowhere.
    await click(byRole('tab', 'Results'))
    expect(location.hash).toBe('#results/pages')
  })

  it('show one at a time, the tree with the columns of each', async () => {
    await opened()
    const columns = () => [...panel().querySelectorAll('thead tr')].map((row) => [...row.children].map(text))
    const people = ['Participants', 'Editors', 'New editors', 'Returning editors', 'Organisers']
    const pages = [
      'Pages created, Wikipedia',
      'Pages created and improved, Wikipedia',
      'Files',
      'Objects pictured',
      'Objects pictured for the first time'
    ]
    const name = 'Direction, programme, activity'
    expect(columns()).toEqual([
      [name, 'People', 'Pages and files', 'Other measures'],
      // What the person named has no text of its own.
      [...people, ...pages, 'course_completed']
    ])
    await click(byRole('tab', 'People'))
    expect(columns()).toEqual([[name, ...people]])
    await click(byRole('tab', 'Pages and files'))
    expect(columns()).toEqual([[name, ...pages]])
    expect(panel().querySelectorAll('table')).toHaveLength(1)
  })

  it('share what is open in the tree, and what is left out of it', async () => {
    await opened()
    await click(byRole('button', 'Content 2 programmes'))
    await click(byRole('tab', 'People'))
    byRole('button', 'Contests 2 activities')
    await new DOMWrapper(byRole('checkbox', 'Only what is behind its target')).setValue(true)
    await click(byRole('tab', 'Everything'))
    expect((byRole('checkbox', 'Only what is behind its target') as HTMLInputElement).checked).toBe(true)
    expect(allByRole('button', 'Contests 2 activities')).toEqual([])
  })

  it('say where a target is behind when they have none of these', async () => {
    calmReport((view) => {
      const { targets } = view.report.whole
      // The participants reach theirs, and the files of the whole year do not.
      view.report.whole.targets = targets.filter((one) => one.programme === null)
      view.report.whole.targets[0]!.reached.value = 250
    })
    await opened('people')
    await new DOMWrapper(byRole('checkbox', 'Only what is behind its target')).setValue(true)
    expect(shown()).toContain('Every target that this tab shows is reached.')
    await click(byRole('link', 'Pages and files'))
    expect(chosen()).toBe('Pages and files')
    expect(text(byRole('region', 'Pages and files'))).toContain('400 / 500')
  })

  it('are only those with something to show', async () => {
    calmReport((view) => {
      view.files = []
      view.report.comparisons = []
      for (const one of view.report.activities) {
        one.figures = one.figures.filter(({ metric }) => metric === 'editors')
      }
      view.report.whole = null as never
    })
    await opened()
    expect(tabs()).toEqual([
      'Everything',
      'People',
      'Compared with the report',
      'How it is counted'
    ])
  })

  it('have names that lead to what they show also when their number changes', async () => {
    await opened()
    changedReport((view) => (view.report.comparisons = []))
    await visibility('visible')
    expect(tabs()).not.toContain('Other rules (1)')
    const buttons = [...panel().querySelectorAll('[role=tab]')]
    const panels = [...panel().querySelectorAll('[role=tabpanel]')]
    expect(panels.map((one) => one.getAttribute('aria-labelledby'))).toEqual(
      buttons.map((one) => one.id)
    )
    expect(panels.map((one) => one.id)).toEqual(
      buttons.map((one) => one.getAttribute('aria-controls'))
    )
  })
})

describe('The figures', () => {
  it('of the year, the directions, the programmes and the activities are one tree', async () => {
    changedReport((view) => (view.report.whole.targets[0]!.percent = 51))
    await opened()
    expect(byRole('region', 'Everything').querySelectorAll('tbody tr')).toHaveLength(3)
    await openAll()
    expect(rows('Everything').slice(2).map(([name]) => name)).toEqual([
      'Whole year',
      'Content 2 programmes',
      'Contests and campaigns',
      'Contests 2 activities',
      'Example photos March 1 – 31, 2025',
      'Example monuments incomplete April 1 – 30, 2025',
      'Training 1 activity',
      'Example marathon incomplete, so far May 25 – June 5, 2025',
      'Activities whose programme this report does not tell 2 activities',
      'Example lost contest',
      'Example autumn contest'
    ])
    expect(rowOf('Everything', 'Whole year')).toEqual({
      Participants: '104 / 200 51% incomplete, so far',
      'New editors': 'not known',
      'Returning editors': 'not known',
      Organisers: '3',
      'Pages created, Wikipedia': '50',
      'Pages created and improved, Wikipedia': '1,100 / 1,000 110% incomplete, so far',
      Files: '400 / 500 80%',
      'Objects pictured': '61',
      'Objects pictured for the first time': 'not known, incomplete'
    })
    expect(rowOf('Everything', 'Content')).toEqual({
      Participants: '104 incomplete, so far',
      Files: '400'
    })
    expect(rowOf('Everything', 'Contests 2')).toEqual({ Participants: '80 incomplete', Files: '400' })
    expect(rowOf('Everything', 'Training')).toEqual({
      Participants: '30 / 40 75% so far',
      'New editors': 'not known, so far Target: 20'
    })
    expect(rowOf('Everything', 'Example photos')).toEqual({
      Editors: '100',
      'New editors': '40',
      Files: '400'
    })
    expect(rowOf('Everything', 'Example marathon')).toEqual({
      Editors: '15',
      'New editors': 'not known',
      Organisers: '3',
      'Pages created, Wikipedia': '50',
      course_completed: '18'
    })
    expect(shown()).toContain('Counted on day 152 of 365. The targets are for the whole year.')
  })

  it('of the targets after their year have no day', async () => {
    changedReport((view) => {
      const { whole } = view.report as { whole: { day: number | null } }
      whole.day = null
    })
    await opened()
    expect(shown()).not.toContain('Counted on day')
  })

  it('of a programme tell how they were counted, and what counts under another', async () => {
    await opened()
    await openAll()
    await click(byRole('button', 'About “Participants”: Training'))
    const info = text(byRole('dialog', 'Participants'))
    expect(info).not.toContain('estimate')
    expect(info).toContain('Exact count: 28 (so far)')
    expect(info).toContain('15 of them count in the year’s totals under the programme Contests.')
    expect(info).toContain('Everybody who took part')
    await new DOMWrapper(document.activeElement!).trigger('keydown', { key: 'Escape' })
    await flushPromises()
    await click(byRole('button', 'About “New editors”: Training'))
    const exact = text(byRole('dialog', 'New editors'))
    expect(exact).not.toContain('Exact count:')
    expect(exact).not.toContain('of them count')
    expect(shown()).toContain('People by the exact count: New editors (Training).')
  })

  it('tell how many count under another programme as an estimate, by a coefficient', async () => {
    changedReport((view) => {
      view.estimated.training = ['participants'] as never
    })
    await opened()
    await openAll()
    await click(byRole('button', 'About “Participants”: Training'))
    expect(text(byRole('dialog', 'Participants'))).toContain(
      'About 15 of them count in the year’s totals under the programme Contests.'
    )
  })

  it('of an older report are shown as they are, and a new count gives those of all', async () => {
    calmReport((view) => {
      for (const programme of view.report.whole.programmes as { inAll: unknown }[]) {
        programme.inAll = null
      }
      for (const target of view.report.whole.targets as { underOthers: unknown }[]) {
        target.underOthers = null
      }
      view.report.whole.targets[3]!.reached.value = 15
      view.report.whole.targets[3]!.percent = 38
    })
    await opened()
    const told = message('may lack people, pages or files that count under another programme')
    expect(text(told)).toContain('Recount')
    await openAll()
    expect(rowOf('Everything', 'Training').Participants).toBe('15 / 40 38% so far')
    // Without a target of a programme there is nothing to say.
    calmReport((view) => {
      for (const programme of view.report.whole.programmes as { inAll: unknown }[]) {
        programme.inAll = null
      }
      view.report.whole.targets = view.report.whole.targets.filter((one) => one.programme === null)
    })
    await visibility('visible')
    expect(shown()).not.toContain('that count under another programme')
  })

  it('tell beside those of a programme what the totals of the year have of them', async () => {
    await opened()
    await openAll()
    await click(byRole('button', 'About “Participants”: Training'))
    expect(text(byRole('dialog', 'Participants'))).toContain(
      'Counted for the year’s totals under this programme: 15 (so far)'
    )
    changedReport((view) => {
      view.report.whole.targets = view.report.whole.targets.filter((one) => one.programme === null)
    })
    await visibility('visible')
    await openAll()
    expect(rowOf('Everything', 'Training').Participants).toBe('15 so far')
    await click(byRole('button', 'About “Participants”: Training'))
    expect(text(byRole('dialog', 'Participants'))).toContain(
      'With those that count in the year’s totals under other programmes: 30 (so far)'
    )
  })

  it('without targets say so once', async () => {
    changedReport((view) => (view.report.whole.targets = []))
    await opened()
    expect(shown().split('There are no targets for 2025.')).toHaveLength(2)
  })

  it('of targets of another year say of which, above the tabs and in the info of each', async () => {
    changedReport((view) => {
      for (const target of view.report.whole.targets) target.year = 2024
    })
    await opened()
    expect(shown()).toContain('Targets of 2024, not of 2025')
    // The days are of the year of the report.
    expect(shown()).toContain('Counted on day 152 of 365.')
    await click(byRole('button', 'About “Files”: Whole year'))
    expect(text(byRole('dialog', 'Files'))).toContain('Target of 2024: 500')
  })

  it('of targets that do not tell their year are shown as before', async () => {
    changedReport((view) => {
      for (const target of view.report.whole.targets as { year: number | null }[]) target.year = null
    })
    await opened()
    expect(rowOf('Everything', 'Whole year').Participants).toContain('104 / 200')
    await click(byRole('button', 'About “Files”: Whole year'))
    expect(text(byRole('dialog', 'Files'))).not.toContain('Target of')
  })

  it('of people are counted in three ways, which stand apart', async () => {
    await opened('counted')
    expect(rows('People, counted in three ways')).toEqual([
      ['Figure', 'Sum of the activities', 'Affiliate’s method (estimate)', 'Exact count'],
      [
        'Participants',
        '115 incomplete, so far',
        '104 incomplete, so far',
        '110 incomplete, so far, see the notes'
      ],
      ['New editors', 'at least 40', 'not known', 'at least 40'],
      ['Returning editors', 'at most 75', 'not known', 'at most 70']
    ])
  })

  it('of the coefficients stand by direction, each with its programmes', async () => {
    setLanguage('uk')
    await opened('counted')
    expect(rows('Коефіцієнти')).toEqual([
      [
        'Напрям, програма',
        'Коефіцієнт',
        'Коефіцієнт для людей',
        'Коефіцієнт для тих, хто організовував',
        'Коефіцієнт для партнерств',
        'Партнерства заокруглено до'
      ],
      ['Content 2 програми', '', '0,9', '0,5', '0,5', '10']
    ])
    await click(byRole('button', 'Content 2 програми'))
    expect(rows('Коефіцієнти').slice(2)).toEqual([
      ['Contests', '0,8', '', '', '', ''],
      ['Training', '1', '', '', '', '']
    ])
  })

  it('by another rule stand beside those by the rule used, in their programme', async () => {
    await opened('rules')
    const [, direction, programme, first] = rows('What another rule would give')
    expect([direction, programme]).toEqual([['Content 1 comparison'], ['Contests']])
    expect(first).toEqual([
      'Example photos',
      'Whose a photo is',
      'Editors',
      '101: the account that uploaded the file first',
      '99: the account named as the author on the file’s page, or else the one that uploaded it'
    ])
  })
})

describe('By another rule', () => {
  function comparisons(...figures: [activity: string, byValue: number, byCompare: number][]): void {
    changedReport((view) => {
      const [first] = view.report.comparisons
      view.report.comparisons = figures.map(([activity, byValue, byCompare]) => ({
        ...first!,
        activity,
        byValue,
        byCompare
      }))
    })
  }

  it('only what differs is shown, and how many do not is told', async () => {
    comparisons(['photos', 100, 99], ['photos', 100, 100], ['марафон', 15, 15])
    await opened('rules')
    expect(chosen()).toBe('Other rules (1)')
    expect(rows('What another rule would give').map(([name]) => name)).toEqual([
      'Activity',
      'Content 1 comparison',
      'Contests',
      'Example photos'
    ])
    expect(shown()).toContain('2 other comparisons gave the same number by both rules.')
  })

  it('the tab stays when nothing differs, with that line alone', async () => {
    comparisons(['photos', 100, 100])
    await opened('rules')
    expect(chosen()).toBe('Other rules (0)')
    expect(allByRole('table')).toEqual([])
    expect(shown()).toContain('1 other comparison gave the same number by both rules.')
  })

  it('many are closed at first', async () => {
    comparisons(...Array.from({ length: 13 }, (_, at) => ['photos', at, 99] as [string, number, number]))
    await opened('rules')
    expect(rows('What another rule would give')).toHaveLength(2)
    await click(byRole('button', 'Content 13 comparisons'))
    expect(rows('What another rule would give')).toHaveLength(16)
  })
})

describe('The groups of the activities', () => {
  /** The first cell of each row of the tree. */
  function outline(): string[] {
    const table = byRole('region', 'Everything').querySelector('table')!
    return [...table.tBodies].flatMap((body) => [...body.rows]).map((row) => text(row.cells[0]!))
  }

  it('go by the programmes in a report written before there were sections', async () => {
    changedReport((view) => {
      for (const one of view.report.whole.programmes) {
        Object.assign(one, { direction: null, section: null })
      }
    })
    await opened()
    await openAll()
    expect(outline().slice(1, 3)).toEqual(['Content 2 programmes', 'Contests 2 activities'])
  })

  it('have last the activities whose programme is not in the list', async () => {
    calmReport((view) => (view.report.activities[0]!.programme = 'other'))
    await opened()
    await openAll()
    expect(outline().slice(-2)).toEqual([
      'Not in the list of programmes 1 activity',
      'Example photos March 1 – 31, 2025'
    ])
  })

  it('have the directions apart when nothing tells of which a programme is', async () => {
    changedReport((view) => {
      const { whole } = view.report
      for (const one of whole.programmes) Object.assign(one, { direction: null, section: null })
      whole.directions.push({ ...whole.directions[0]!, id: 'other', name: 'Other' })
    })
    await opened()
    expect(outline().slice(1, 6)).toEqual([
      'Content',
      'Other',
      'Programmes whose direction this report does not tell',
      'Contests 2 activities',
      'Training 1 activity'
    ])
  })

  it('are not there in a report without programmes', async () => {
    bot.replies[report] = () => [200, activitiesOnly]
    await opened()
    const { activities, notCounted } = activitiesOnly.report
    expect(outline()).toHaveLength(activities.length + notCounted.length)
  })
})

describe('An activity', () => {
  it('opens to its notes and its typed numbers', async () => {
    await opened()
    await openAll()
    const button = byRole('button', 'Example marathon')
    expect(button.getAttribute('aria-expanded')).toBe('false')
    expect(shown()).not.toContain('Of these, entered by hand')
    await click(button)
    expect(button.getAttribute('aria-expanded')).toBe('true')
    expect(shown()).toContain('Part of: Example photos')
    // The tree says it already.
    expect(shown()).not.toContain('Programme: Training')
    const typed = byRole('list', 'Of these, entered by hand:')
    expect([...typed.children].map(text)).toEqual([
      'Editors: 15',
      'Organisers: 3',
      'course_completed: 18'
    ])
    await click(button)
    expect(shown()).not.toContain('Part of')
  })

  it('tells its programme where the tree does not', async () => {
    bot.replies[report] = () => [200, activitiesOnly]
    await opened()
    await click(byRole('button', activitiesOnly.report.activities[0]!.name))
    expect(shown()).toContain(`Programme: ${activitiesOnly.report.activities[0]!.programme}`)
  })

  it('has no typed number that only JavaScript knows by its name', async () => {
    changedReport((view) => (view.report.activities[1]!.figures[4]!.metric = 'constructor'))
    await opened()
    await openAll()
    await click(byRole('button', 'Example marathon'))
    const typed = byRole('list', 'Of these, entered by hand:')
    expect([...typed.children].map(text)).toEqual(['Editors: 15', 'Organisers: 3'])
  })

  it('is asked about its people by the year of the page', async () => {
    bot.replies[peopleOf] = () => [200, people]
    changedReport((view) => (view.report.year = 2024))
    await opened()
    await openAll()
    await click(byRole('button', 'Example marathon'))
    await click(byRole('button', 'Show the people'))
    expect(bot.count(peopleOf)).toBe(1)
  })

  it('has its notes in English, with their addresses as links', async () => {
    setLanguage('uk')
    await opened()
    await click(byRole('button', 'Розгорнути все'))
    await click(byRole('button', 'Example monuments'))
    const notes = byRole('list', 'Примітки')
    expect(notes.lang).toBe('en')
    expect(notes.children).toHaveLength(2)
    expect(notes.querySelector('a')!.getAttribute('href')).toBe(
      'https://commons.wikimedia.org/w/index.php?oldid=7001'
    )
  })

  it('shows its people only when asked, and forgets them when it is closed', async () => {
    bot.replies[peopleOf] = () => [200, people]
    await opened()
    await openAll()
    await click(byRole('button', 'Example marathon'))
    expect(bot.count(peopleOf)).toBe(0)
    await click(byRole('button', 'Show the people'))
    expect(rows('People of Example marathon')).toEqual([
      ['Account', 'Group'],
      ['ExampleEditor', 'Returning editors'],
      ['ExampleSigner', 'Came or signed up, no edits'],
      ['ExampleUser', 'New editors']
    ])
    expect(document.activeElement).not.toBe(document.body)
    await click(byRole('button', 'Example marathon'))
    await click(byRole('button', 'Example marathon'))
    expect(document.body.textContent).not.toContain('ExampleSigner')
    expect(bot.count(peopleOf)).toBe(1)
  })

  it('keeps its people while the same report is read again, and not with another', async () => {
    bot.replies[peopleOf] = () => [200, people]
    await opened()
    await openAll()
    await click(byRole('button', 'Example marathon'))
    await click(byRole('button', 'Show the people'))
    await visibility('visible')
    expect(shown()).toContain('ExampleSigner')
    changedReport((view) => (view.report.countedOn = '2025-06-02T12:00:00Z'))
    await visibility('visible')
    expect(shown()).not.toContain('ExampleSigner')
  })

  it.each([
    [404, 'gone', 'The list of the people is not in the report’s folder'],
    [500, 'no luck', 'The list of the people could not be opened: no luck'],
    [200, '', 'The count has no accounts for this activity.']
  ])('whose people are answered with %i says so', async (status, why, words) => {
    const view = status === 200 ? { activity: 'марафон', people: [] } : { why }
    bot.replies[peopleOf] = () => [status, view]
    await opened()
    await openAll()
    await click(byRole('button', 'Example marathon'))
    await click(byRole('button', 'Show the people'))
    expect(shown()).toContain(words)
  })
})

describe('Above the figures', () => {
  it('one message names all that was changed since the count, with a button', async () => {
    changedReport((view) => (view.changed = [...inputs] as never[]))
    await opened()
    const told = message('Changed since this count')
    expect(text(told)).toContain(
      'Changed since this count: the register, the lists of accounts that the register names, ' +
        'the rules, the list of accounts that are not people, the programmes, the directions, ' +
        'the targets, the decisions, the time zone, and the language of the report.'
    )
    expect(told.contains(byRole('button', 'Recount'))).toBe(true)
  })

  it('files that may have been changed are told calmly, apart', async () => {
    await opened()
    const told = message('may have been changed after')
    expect(text(told)).toContain('notes.txt and the list of the people counted (people.tsv)')
    expect(told.classList).toContain('cdx-message--notice')
  })

  it('a report without anything to say has no message and no button to count', async () => {
    calmReport(() => undefined)
    await opened()
    expect(messages()).toEqual([])
    expect(allByRole('button', 'Recount')).toEqual([])
  })

  it('a report for which something failed is incomplete, at the top and at the copying', async () => {
    calmReport((view) => (view.report.completeness = 'count-again'))
    await opened()
    const told = message('This report is incomplete')
    expect(told.classList).toContain('cdx-message--warning')
    expect(told.contains(byRole('button', 'Recount'))).toBe(true)
    await click(byRole('tab', 'Files'))
    const files = byRole('region', 'Files of the report')
    expect(text(files)).toContain('The report is incomplete.')
  })

  it('a report whose figures lack data that no count may give says so calmly', async () => {
    bot.replies[report] = () => [200, gaps]
    await opened()
    const told = message('Some figures lack data')
    expect(text(told)).toContain('A new count may not fill the gaps.')
    expect(told.classList).toContain('cdx-message--notice')
    expect(allByRole('button', 'Recount')).toEqual([])
    expect(shown()).not.toContain('Do not publish')
    await click(byRole('tab', 'Files'))
    const files = byRole('region', 'Files of the report')
    expect(text(files)).toContain('Some figures are incomplete.')
    expect(text(files)).not.toContain('The report is incomplete.')
    expect(shown()).not.toContain('history files were off')
  })

  it('gaps of a count without the edit history files bring the advice to count with them', async () => {
    const without = { ...gaps, report: { ...gaps.report, historyAllowed: false } }
    bot.replies[report] = () => [200, without]
    await opened()
    const told = text(message('Some figures lack data'))
    expect(told).toContain('The edit history files were off for this count')
    expect(told).toContain('“Check and count”')
    expect(allByRole('button', 'Recount')).toEqual([])

    // A report that must be counted again says that, and one without gaps nothing.
    for (const completeness of ['count-again', 'complete']) {
      bot.replies[report] = () => [200, { ...without, report: { ...without.report, completeness } }]
      await visibility('visible')
      expect(shown()).not.toContain('history files were off')
    }
  })

  it('an activity that has not begun does not make the report incomplete', async () => {
    calmReport((view) => {
      view.report.notCounted = [{ id: 'autumn', name: 'Autumn', why: null, failure: null }]
    })
    await opened()
    await click(byRole('link', 'Show in the table'))
    expect(rows('Everything').at(-1)).toEqual(['Autumn', 'has not begun'])
    expect(shown()).not.toContain('is incomplete')
  })

  it('answers that the bot calls old bring the advice to count without them', async () => {
    await opened()
    expect(shown()).not.toContain('count once more without them')
    changedReport((view) => (view.report.oldAnswers = true))
    await visibility('visible')
    message('count once more without them')
  })

  it('a report of activities alone names the files that a year needs', async () => {
    const lacking = (...roles: string[]) => {
      const files = project.files.map((one) =>
        roles.includes(one.role) ? { ...one, there: false } : one
      )
      bot.replies['GET api/project'] = () => [200, { ...project, years: [2025], files }]
    }
    bot.replies[report] = () => [200, activitiesOnly]
    lacking('directions')
    await opened()
    message('because the folder has no directions.tsv.')
    expect(allByRole('button', /programme/)).toEqual([])
    expect(hasFigures()).toBe(true)
    lacking('programmes', 'directions')
    await visibility('visible')
    message('because the folder has no programmes.tsv and directions.tsv.')
    expect(allByRole('button', 'Recount')).toEqual([])
    lacking()
    await visibility('visible')
    expect(message('Both files are there now').contains(byRole('button', 'Recount'))).toBe(true)
  })

  it('a report without figures offers a count, and its files but nothing to copy', async () => {
    bot.replies[report] = () => [200, { ...old, files: ['report.wiki', ...old.files] }]
    await opened()
    const told = message('There are no figures to show here')
    expect(text(told)).toContain('or its data cannot be read')
    expect(told.contains(byRole('button', 'Recount'))).toBe(true)
    byRole('link', 'report.wiki')
    expect(allByRole('button', 'Copy the wikitext')).toEqual([])
    byRole('link', 'notes.txt')
    expect(allByRole('table')).toEqual([])
  })
})

describe('Beside the figures', () => {
  it.each([
    ['wiki', 'NewFailure(7)', 'a wiki could not be read or did not answer'],
    ['other', 'IOException', 'counting failed because of an error']
  ])('the reason of the kind %s stands in brackets after what it means', async (failure, why, means) => {
    calmReport((view) => {
      view.report.notCounted = [{ id: 'lost', name: 'Lost', why, failure }]
    })
    await opened()
    await openAll()
    expect(rows('Everything').at(-1)).toEqual(['Lost', `not counted: ${means} (${why})`])
    const cells = byRole('region', 'Everything').querySelectorAll('td')
    expect(text([...cells].at(-1)!.querySelector('[lang=en]')!)).toBe(why)
  })

  it('a reason that is a sentence stands as it is', async () => {
    const why = 'the page is not there'
    calmReport((view) => {
      view.report.notCounted = [{ id: 'lost', name: 'Lost', why, failure: null as never }]
    })
    await opened()
    await openAll()
    expect(rows('Everything').at(-1)).toEqual(['Lost', `not counted: ${why}`])
  })

  it('the numbers of a rule are written as the page writes numbers', async () => {
    calmReport((view) => {
      view.report.rules = [
        { scope: '', rule: 'improved', value: 'added:1000', builtIn: true },
        { scope: '', rule: 'small-group', value: '1', builtIn: false }
      ]
    })
    await opened('counted')
    const cells = [...panel().querySelectorAll('details td')].map(text)
    expect(cells).toContain('whoever added at least 1,000 bytes of text to the article')
    expect(cells).toContain('1 person')
  })

  it('are told how many activities are not in them, with a link to their places', async () => {
    await opened('files')
    expect(shown()).toContain('2 activities were not counted.')
    await click(byRole('link', 'Show in the table'))
    expect(chosen()).toBe('Everything')
    expect(rows('Everything').slice(-2)).toEqual([
      [
        'Example lost contest',
        'not counted: a wiki could not be read or did not answer (HttpError(503))'
      ],
      ['Example autumn contest', 'has not begun']
    ])
    expect(text(document.activeElement!)).toBe('Example lost contest')
  })

  it('add nothing to go back through when the tab with their places is open', async () => {
    await opened()
    await click(byRole('link', 'Show in the table'))
    expect(location.hash).toBe('#results')
  })

  it('say of what was followed from another year only that its programme is not told', async () => {
    changedReport(({ report }) => {
      const followed = { why: 'HttpError(503)', failure: 'wiki' }
      const of = (id: string, name: string) => ({ ...followed, id, name })
      report.notFollowed.push(of('before', 'Example contest of 2024'))
      report.notFollowed.push({ ...of('gone', 'Example gone'), programme: 'gone' } as never)
    })
    await opened('counted')
    const why = 'a wiki could not be read or did not answer (HttpError(503))'
    expect(rows('Activities whose editors could not be followed').slice(4)).toEqual([
      ['Not in the list of programmes'],
      ['Example gone', why],
      ['Activities whose programme this report does not tell'],
      ['Example contest of 2024', why]
    ])
  })

  it('are told so also where only what is behind is shown, in the tab that is open', async () => {
    changedReport((view) => {
      Object.assign(view.report.notCounted[0]!, { programme: 'contests' })
    })
    await opened('people')
    await new DOMWrapper(byRole('checkbox', 'Only what is behind its target')).setValue(true)
    await click(byRole('link', 'Show in the table'))
    expect(chosen()).toBe('People')
    byRole('button', 'Contests 3 activities')
    expect(text(document.activeElement!)).toBe('Example lost contest')
  })

  it('stand the activities of other years, and those whose editors were not followed', async () => {
    await opened('counted')
    expect(rows('Counted in another year')).toEqual([
      ['Activity', 'Year'],
      ['Example winter contest', '2026']
    ])
    expect(rows('Activities whose editors could not be followed')).toEqual([
      ['Activity', 'Why'],
      ['Content 1 activity'],
      ['Contests'],
      ['Example photos', 'a wiki could not be read or did not answer (HttpError(503))']
    ])
  })

  it('stand the notes on the totals, in the language of the report', async () => {
    changedReport((view) => (view.report.from.language = 'uk'))
    await opened('counted')
    const notes = byRole('list', 'Notes on the totals')
    expect(notes.lang).toBe('uk')
    expect(notes.children).toHaveLength(1)
  })

  it('stands nothing that is empty', async () => {
    calmReport((view) => {
      view.report.elsewhere = []
      view.report.comparisons = []
      view.report.whole.notes = []
      view.report.oldestAnswer = null as never
      view.report.historyVersion = null as never
    })
    await opened('counted')
    expect(headings()).toEqual([
      'example-project',
      'Results of 2025',
      'People, counted in three ways',
      'Coefficients',
      'Rules used'
    ])
  })

  it('stand the rules used, folded shut', async () => {
    await opened('counted')
    const folded = [...panel().querySelectorAll('details')].find((part) =>
      text(part.querySelector('summary')!).startsWith('Rules used')
    )!
    expect(folded.open).toBe(false)
    expect([...folded.querySelectorAll('tr')].map((row) => [...row.cells].map(text))).toEqual([
      ['Applies to', 'Rule', 'Setting', 'Set by'],
      [
        'all activities',
        'Whose a photo is',
        'the account that uploaded the file first',
        'your rules file'
      ],
      [
        'Example marathon',
        'Who is a new editor',
        'registered on the activity’s wiki no earlier than 2 days before its first day',
        'your rules file'
      ],
      [
        'all activities',
        'Which year an activity over the new year counts in',
        'the year of its last day, with all its days',
        'built in'
      ]
    ])
  })

  it('stand the files that are there, to be downloaded', async () => {
    await opened('files')
    const files = byRole('region', 'Files of the report')
    const links = [...files.querySelectorAll('a')]
    expect(links.map((link) => link.getAttribute('href'))).toEqual(
      ready.files.map((name) => `api/reports/2025/files/${name}`)
    )
    expect(links.every((link) => link.hasAttribute('download'))).toBe(true)
    expect(text(files)).toContain('retention.tsv: who still edited 1, 3, 6 and 12 months after')
  })

  it('stands no file and no button to copy that is not there', async () => {
    bot.replies[report] = () => [200, activitiesOnly]
    await opened('files')
    expect(byRole('region', 'Files of the report').querySelectorAll('a')).toHaveLength(3)
    expect(allByRole('button', 'Copy the wikitext')).toEqual([])
  })
})

describe('Copying', () => {
  function clipboard(writeText?: (text: string) => Promise<void>): void {
    vi.stubGlobal('navigator', {
      ...navigator,
      language: 'en',
      clipboard: writeText && { writeText }
    })
  }

  /** A clipboard that takes a text to come, as a promise given while the click still counts. */
  function promised(write: (items: { text: Promise<Blob> }[]) => Promise<void>): {
    writeText: ReturnType<typeof vi.fn>
  } {
    const writeText = vi.fn(async () => undefined)
    vi.stubGlobal('navigator', { ...navigator, language: 'en', clipboard: { write, writeText } })
    vi.stubGlobal(
      'ClipboardItem',
      class {
        text: Promise<Blob>
        constructor(items: Record<string, Promise<Blob>>) {
          this.text = items['text/plain']!
        }
      }
    )
    return { writeText }
  }

  it('asks for the clipboard before the text is there, where the browser can wait', async () => {
    let answer: (reply: [number, string]) => void = () => undefined
    const written: string[] = []
    const write = vi.fn(async ([item]: { text: Promise<Blob> }[]) => {
      written.push(await (await item!.text).text())
    })
    const { writeText } = promised(write)
    bot.replies[wikitext] = () => new Promise((resolve) => (answer = resolve))
    await opened('files')
    await click(byRole('button', 'Copy the wikitext'))
    expect(write).toHaveBeenCalledOnce()
    expect(shown()).not.toContain('Copied.')
    answer([200, '== Звіт ==\n'])
    await vi.waitFor(() => expect(shown()).toContain('Copied.'))
    expect(written).toEqual(['== Звіт ==\n'])
    expect(writeText).not.toHaveBeenCalled()
  })

  it('takes the plain way when the browser refuses a text to come', async () => {
    const { writeText } = promised(async () => Promise.reject(new Error('not allowed')))
    bot.replies[wikitext] = () => [200, '== Report ==\n']
    await opened('files')
    await click(byRole('button', 'Copy the wikitext'))
    expect(writeText).toHaveBeenCalledExactlyOnceWith('== Report ==\n')
    expect(shown()).toContain('Copied.')
  })

  it('says why the text could not be had also where the browser waits for it', async () => {
    const { writeText } = promised(async ([item]) => void (await item!.text))
    bot.replies[wikitext] = () => [404, { why: 'the report has no such file' }]
    await opened('files')
    await click(byRole('button', 'Copy the wikitext'))
    expect(shown()).toContain('The report could not be read: the report has no such file')
    expect(shown()).not.toContain('Copied.')
    expect(writeText).not.toHaveBeenCalled()
  })

  it('is done once when the button is pressed again meanwhile', async () => {
    let answer: (reply: [number, string]) => void = () => undefined
    const write = vi.fn(async () => undefined)
    clipboard(write)
    bot.replies[wikitext] = () => new Promise((resolve) => (answer = resolve))
    await opened('files')
    const button = byRole('button', 'Copy the wikitext')
    await click(button)
    await click(button)
    expect(bot.count(wikitext)).toBe(1)
    answer([200, '== Report ==\n'])
    await flushPromises()
    expect(write).toHaveBeenCalledOnce()
    bot.replies[wikitext] = () => [200, '== Report ==\n']
    await click(button)
    expect(write).toHaveBeenCalledTimes(2)
  })

  it('puts the wikitext on the clipboard', async () => {
    const write = vi.fn(async () => undefined)
    clipboard(write)
    bot.replies[wikitext] = () => [200, '== Звіт ==\n']
    await opened('files')
    await click(byRole('button', 'Copy the wikitext'))
    expect(write).toHaveBeenCalledExactlyOnceWith('== Звіт ==\n')
    expect(shown()).toContain('Copied.')
    expect(allByRole('textbox')).toEqual([])
  })

  it.each([
    ['refused', async () => Promise.reject(new Error('not allowed'))],
    ['not there', undefined]
  ])('when the clipboard is %s shows the text, selected', async (_, write) => {
    clipboard(write)
    bot.replies[wikitext] = () => [200, '== Report ==\n']
    await opened('files')
    await click(byRole('button', 'Copy the wikitext'))
    const field = byRole('textbox', 'Wikitext of the report') as HTMLTextAreaElement
    expect(field.value).toBe('== Report ==\n')
    expect(document.activeElement).toBe(field)
    expect([field.selectionStart, field.selectionEnd]).toEqual([0, field.value.length])
    expect(shown()).toContain('It is selected below')
    expect(shown()).not.toContain('Copied.')
  })

  it.each([
    ['said to be done', async () => undefined, 'Copied.'],
    ['to be done by hand', undefined, 'It is selected below']
  ])('%s is of one report, and not of the next', async (_, write, words) => {
    clipboard(write)
    bot.replies[wikitext] = () => [200, '== Report ==\n']
    await opened('files')
    await click(byRole('button', 'Copy the wikitext'))
    expect(shown()).toContain(words)
    await visibility('visible')
    expect(shown()).toContain(words)
    changedReport((view) => (view.report.countedOn = '2025-06-02T12:00:00Z'))
    await visibility('visible')
    expect(shown()).not.toContain(words)
    expect(allByRole('textbox')).toEqual([])
  })

  it('that ends beside another report says nothing there', async () => {
    let answer: (reply: [number, string]) => void = () => undefined
    clipboard(async () => undefined)
    bot.replies[wikitext] = () => new Promise((resolve) => (answer = resolve))
    await opened('files')
    await click(byRole('button', 'Copy the wikitext'))
    changedReport((view) => (view.report.countedOn = '2025-06-02T12:00:00Z'))
    await visibility('visible')
    answer([200, '== Report ==\n'])
    await flushPromises()
    expect(shown()).not.toContain('Copied.')
  })

  it.each(['at once', 'when it is there'])(
    'that ends beside another report leaves the clipboard alone, given the text %s',
    async (way) => {
      let answer: (reply: [number, string]) => void = () => undefined
      const written: string[] = []
      let writeText = vi.fn(async () => undefined)
      if (way === 'when it is there') clipboard(writeText)
      else {
        const write = async ([item]: { text: Promise<Blob> }[]): Promise<void> => {
          written.push(await (await item!.text).text())
        }
        writeText = promised(write).writeText as typeof writeText
      }
      bot.replies[wikitext] = () => new Promise((resolve) => (answer = resolve))
      await opened('files')
      await click(byRole('button', 'Copy the wikitext'))
      changedReport((view) => (view.report.countedOn = '2025-06-02T12:00:00Z'))
      await visibility('visible')
      answer([200, '== Report ==\n'])
      await flushPromises()
      // A blob is read in its own time.
      await new Promise((resolve) => setTimeout(resolve, 20))
      expect(written).toEqual([])
      expect(writeText).not.toHaveBeenCalled()
    }
  )

  it('says why the text could not be had', async () => {
    clipboard(async () => undefined)
    bot.replies[wikitext] = () => [404, { why: 'the report has no such file' }]
    await opened('files')
    await click(byRole('button', 'Copy the wikitext'))
    expect(shown()).toContain('The report could not be read: the report has no such file')
  })
})

describe('Recount', () => {
  const start = 'POST api/runs'
  const current = 'GET api/runs/current'
  const ofReport = (change: object) => ({ ...ready, report: { ...ready.report, ...change } })

  it('checks the files and counts without kept answers, the old report still there', async () => {
    vi.useFakeTimers()
    await opened()
    const checks = bot.count('POST api/check')
    bot.replies[start] = () => [200, runCounting]
    bot.replies[current] = () => [200, runCounting]
    await click(byRole('button', 'Recount'))
    expect(bot.count('POST api/check')).toBe(checks + 1)
    expect(bot.bodies(start)).toEqual([{ year: 2025, keep: false, history: true }])
    byRole('progressbar')
    expect(document.activeElement!.textContent).toContain('2025')
    expect(hasFigures()).toBe(true)
    expect(allByRole('button', 'Recount')).toEqual([])

    bot.replies[current] = () => [200, { ...runEnded, ended: 'done', written: true }]
    await openAll()
    changedReport((view) => (view.report.activities[0]!.name = 'Counted anew'))
    await vi.advanceTimersByTimeAsync(1000)
    expect(shown()).toContain('Counted anew')
    expect(allByRole('progressbar')).toEqual([])
    expect(allByRole('status').map(text)).toContain('The count of 2025 is done.')
  })

  it.each([
    ['without them when the report was', ofReport({ historyAllowed: false }), false],
    ['with them when they were allowed and none was needed', ofReport({ historyVersion: null }), true],
    ['with them when the report cannot be shown', old, true]
  ])('uses the history files as before: %s', async (_, view, history) => {
    bot.replies[report] = () => [200, view]
    bot.replies[start] = () => [200, runCounting]
    await opened()
    await click(byRole('button', 'Recount'))
    expect(bot.bodies(start)).toEqual([{ year: 2025, keep: false, history }])
  })

  it.each([
    ['those of another year, which are still there', 2024, [2024, 2026], 2024],
    ['those of another year, also when it has its own', 2024, [2024, 2025], 2024],
    ['its own, when those of the other year are gone', 2024, [2025, 2026], undefined],
    ['none, when those of the other year are gone', 2024, [2026], undefined],
    ['its own as before', 2025, [2024, 2025], undefined]
  ])('compares with %s', async (_, of, targetYears, targetsOf) => {
    changedReport((view) => {
      for (const target of view.report.whole.targets) target.year = of
    })
    bot.replies['POST api/check'] = () => [200, { ...checkNone, targetYears }]
    bot.replies[start] = () => [200, runCounting]
    await opened()
    await click(byRole('button', 'Recount'))
    expect(bot.bodies(start)).toEqual([{ year: 2025, keep: false, history: true, targetsOf }])
  })

  it('is asked for once however often it is pressed', async () => {
    let answer: (reply: [number, object]) => void = () => undefined
    await opened()
    bot.replies['POST api/check'] = () => new Promise((resolve) => (answer = resolve))
    bot.replies[start] = () => [200, runCounting]
    const button = byRole('button', 'Recount')
    await click(button)
    await click(button)
    answer([200, checkNone])
    await flushPromises()
    expect(bot.count(start)).toBe(1)
  })

  it.each<[string, () => Reply]>([
    [
      'problems',
      () => [
        200,
        {
          ...checkNone,
          problems: [
            {
              role: 'register',
              file: 'activities.tsv',
              folder: null,
              line: null,
              column: null,
              message: 'made up'
            }
          ]
        }
      ]
    ],
    ['a refused check', () => [422, { why: 'made up' }]]
  ])('with %s leads to them and does not count', async (_, reply) => {
    await opened()
    bot.replies['POST api/check'] = reply
    await click(byRole('button', 'Recount'))
    await vi.waitFor(() => expect(location.hash).toBe('#check'))
    await vi.waitFor(() => expect(shown()).toContain('made up'))
    expect(bot.count(start)).toBe(0)
  })

  it('when nothing can be counted leads to the reason', async () => {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2025], cannotCount: 'x' }]
    await opened()
    await click(byRole('button', 'Recount'))
    await vi.waitFor(() => expect(shown()).toContain('MEDIAWIKI4S_USER_AGENT'))
    expect(bot.count(start)).toBe(0)
  })

  it('that did not start says why', async () => {
    bot.replies[start] = () => [409, { why: 'something is being saved' }]
    await opened()
    await click(byRole('button', 'Recount'))
    message('The count did not start: something is being saved')
  })

  it('counts too when a newer check took the place of its own', async () => {
    const answers: ((reply: [number, object]) => void)[] = []
    await opened()
    bot.replies['POST api/check'] = () => new Promise((resolve) => answers.push(resolve))
    bot.replies[start] = () => [200, runCounting]
    await click(byRole('button', 'Recount'))
    await visibility('visible')
    expect(answers).toHaveLength(2)
    bot.replies['POST api/check'] = () => [200, checkNone]
    for (const answer of answers) answer([200, checkNone])
    await flushPromises()
    expect(bot.count(start)).toBe(1)
  })

  it('is given up when the bot is gone', async () => {
    await opened()
    bot.running = false
    await click(byRole('button', 'Recount'))
    bot.running = true
    await visibility('visible')
    expect(bot.count(start)).toBe(0)
    byRole('button', 'Recount')
  })

  it('that did not start is told of its own year alone', async () => {
    let answer: (reply: [number, object]) => void = () => undefined
    bot.replies['GET api/project'] = () => [200, { ...project, reports: [2024, 2025] }]
    bot.replies['GET api/reports/2024'] = () => [200, old]
    bot.replies[start] = () => new Promise((resolve) => (answer = resolve))
    await opened()
    await click(byRole('button', 'Recount'))
    await click(byRole('combobox', 'Year'))
    await new DOMWrapper(byRole('option', '2024')).trigger('mousedown')
    await click(byRole('option', '2024'))
    answer([409, { why: 'something is being saved' }])
    await flushPromises()
    expect(headings()).toContain('Results of 2024')
    expect(shown()).not.toContain('something is being saved')
  })

  it('that was started here leaves what the bot said in it, beside the new report', async () => {
    vi.useFakeTimers()
    const said = 'the differences held decisions: they are kept as differences-before-example.tsv'
    const done = { ...runCounting, state: 'ended', ended: 'done', written: true, messages: [said] }
    await opened()
    bot.replies[start] = () => [200, runCounting]
    bot.replies[current] = () => [200, done]
    await click(byRole('button', 'Recount'))
    await vi.advanceTimersByTimeAsync(1000)
    expect(allByRole('progressbar')).toEqual([])
    const list = byRole('list', 'What the bot said, in English')
    expect(list.lang).toBe('en')
    expect([...list.children].map(text)).toEqual([said])
  })

  it('that the bot did not answer shows nothing of an earlier count', async () => {
    const done = { ...runCounting, state: 'ended', ended: 'done', written: true, messages: ['x'] }
    bot.replies[current] = () => [200, done]
    bot.replies[start] = () => {
      throw new TypeError('no connection')
    }
    await opened()
    await click(byRole('button', 'Recount'))
    expect(bot.count(start)).toBe(1)
    expect(headings()).not.toContain('What the bot said, in English')
  })

  it.each([
    ['refused', 'The tab “Check and count” shows the problems.'],
    ['no-history', 'in the tab “Check and count” turn off “Use the edit history files”']
  ])('that ended as %s says in which tab to go on', async (ended, words) => {
    vi.useFakeTimers()
    bot.replies[current] = () => [200, runCounting]
    await opened()
    bot.replies[current] = () => [200, { ...runEnded, ended, activities: [], messages: [] }]
    await vi.advanceTimersByTimeAsync(1000)
    expect(shown()).toContain(words)
    expect(shown()).not.toContain('above')
  })

  it('of before leaves nothing of what the bot said', async () => {
    const done = { ...runCounting, state: 'ended', ended: 'done', written: true, messages: ['x'] }
    bot.replies[current] = () => [200, done]
    await opened()
    expect(hasFigures()).toBe(true)
    expect(headings()).not.toContain('What the bot said, in English')
  })

  it('that ended without a report says so, and the old one stays', async () => {
    vi.useFakeTimers()
    bot.replies[current] = () => [200, runCounting]
    await opened()
    bot.replies[current] = () => [200, { ...runEnded, ended: 'failed', messages: ['made up'] }]
    await vi.advanceTimersByTimeAsync(1000)
    expect(shown()).toContain('broke off because of an error')
    expect(shown()).toContain('made up')
    expect(hasFigures()).toBe(true)
  })
})

describe('What a measure means', () => {
  function infoIn(name: string | RegExp, measure: string): HTMLElement {
    const inside = [...byRole('region', name).querySelectorAll<HTMLElement>('button')]
    const found = inside.filter((one) => one.getAttribute('aria-label') === `About “${measure}”`)
    expect(found, measure).toHaveLength(1)
    return found[0]!
  }

  function withLinks(links: { grant: string | null; reports: Record<string, string> }): void {
    const settings = { ...project.settings, links }
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2025], settings }]
  }

  it('opens from a button by its name, wherever the measure heads figures', async () => {
    await opened()
    for (const measure of ['Participants', 'Files']) infoIn('Everything', measure)
    await click(byRole('tab', 'People'))
    infoIn('People', 'Returning editors')
    await click(byRole('tab', 'Pages and files'))
    infoIn('Pages and files', 'Objects pictured for the first time')
    await click(byRole('tab', 'How it is counted'))
    infoIn(/^People, counted/, 'New editors')
  })

  it('is a dialog with the focus in it, which goes back to the button', async () => {
    await opened()
    const button = infoIn('Everything', 'Participants')
    expect(button.getAttribute('aria-expanded')).toBe('false')
    await click(button)
    const dialog = byRole('dialog', 'Participants')
    expect(button.getAttribute('aria-expanded')).toBe('true')
    expect(text(dialog)).toContain('Everybody who took part')
    expect(text(dialog)).toContain('In a grant’s report form: Number of all participants')
    expect(text(dialog.querySelector('[lang=en]')!)).toBe('Number of all participants')
    expect(dialog.contains(document.activeElement)).toBe(true)
    await new DOMWrapper(document.activeElement!).trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(allByRole('dialog')).toEqual([])
    expect(document.activeElement).toBe(button)
  })

  it('is not offered for a measure of the register’s own', async () => {
    await opened()
    expect(rows('Everything')[1]).toContain('course_completed')
    expect(allByRole('button', /course_completed/)).toEqual([])
  })

  it('leads to the grant request and the report of the year, in a new tab', async () => {
    await opened()
    const links = (within: Element): string[][] =>
      [...within.querySelectorAll<HTMLElement>('a[target]')].map((one) => [
        text(one),
        one.getAttribute('href')!,
        one.getAttribute('target')!,
        one.getAttribute('rel')!
      ])
    const both = [
      ['Grant request', 'https://example.org/grant', '_blank', 'noopener noreferrer'],
      [
        'Published report of 2025',
        'https://example.org/report-2025',
        '_blank',
        'noopener noreferrer'
      ]
    ]
    expect(links(byRole('list', 'Links of 2025'))).toEqual(both)
    await click(infoIn('Everything', 'Participants'))
    expect(links(byRole('dialog', 'Participants'))).toEqual(both)
  })

  it('has the links where there is no report of the bot’s yet', async () => {
    bot = new FakeBot()
    bot.replies['GET api/project'] = () => [200, { ...project, reports: [] }]
    await opened()
    expect(shown()).toContain('There is no report of 2025 yet.')
    byRole('link', 'Grant request')
  })

  it('has no link, and no place for one, without an address', async () => {
    withLinks({ grant: null, reports: { 2024: 'https://example.org/report-2024' } })
    await opened()
    expect(allByRole('list', 'Links of 2025')).toEqual([])
    await click(infoIn('Everything', 'Participants'))
    expect(byRole('dialog', 'Participants').querySelectorAll('a, ul')).toHaveLength(0)
  })

  it('makes no link of what is no address with https', async () => {
    withLinks({ grant: 'javascript:alert(1)', reports: { 2025: 'http://example.org/report' } })
    await opened()
    expect(allByRole('link', /Grant request|Published report/)).toEqual([])
  })
})
