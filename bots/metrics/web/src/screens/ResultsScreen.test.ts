import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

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

async function opened(): Promise<void> {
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

/** The button `name` in the tree of the targets. */
function inTargets(name: string): HTMLElement {
  const buttons = [...byRole('region', 'Targets').querySelectorAll('button')]
  const found = buttons.filter((one) => text(one) === name)
  expect(found, name).toHaveLength(1)
  return found[0]!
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
    expect(allByRole('heading', 'Activities')).toEqual([])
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
    expect(headings()).toContain('Activities')
  })

  it('is read when the bot is back if there was none', async () => {
    history.replaceState(null, '', '#check')
    await opened()
    const again = byRole('button', 'Check again')
    bot.running = false
    location.hash = '#results'
    await vi.waitFor(() => expect(bot.count(report)).toBe(1))
    await flushPromises()
    expect(headings()).not.toContain('Activities')
    bot.running = true
    // Any answer tells that it is back.
    await click(again)
    expect(headings()).toContain('Activities')
  })

  it('has the times of its count in the time zone of the project', async () => {
    await opened()
    expect(shown()).toContain('Counted: June 1, 2025 at 2:00 PM (time zone Europe/Paris)')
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

describe('The figures', () => {
  it('stand in the order targets, people, programmes, directions, activities, comparison', async () => {
    await opened()
    const order = [
      'Targets',
      'People, counted in three ways',
      'Programmes',
      'Directions',
      'Activities',
      'What another rule would give'
    ]
    expect(headings().filter((heading) => order.includes(heading))).toEqual(order)
  })

  it('of the targets are a tree, whose directions are closed at first', async () => {
    changedReport((view) => (view.report.whole.targets[0]!.percent = 51))
    await opened()
    expect(rows('Targets')).toEqual([
      ['Programme', 'Participants', 'New editors', 'Files'],
      ['Whole year', '104 / 200 51% incomplete, so far', 'not known', '400 / 500 80%'],
      ['Content 1 programme']
    ])
    await click(inTargets('Content 1 programme'))
    // The other programme has no target.
    expect(rows('Targets').slice(3)).toEqual([
      ['Training', '30 / 40 75% so far', 'not known, so far Target: 20', 'not known']
    ])
    await click(inTargets('Training'))
    expect(rows('Targets').slice(4)).toEqual([
      ['Example marathon incomplete, so far', '', 'not known', '']
    ])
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
    await click(inTargets('Content 1 programme'))
    await click(byRole('button', 'About “Participants”: Training'))
    const info = text(byRole('dialog', 'Participants'))
    expect(info).toContain('By the affiliate’s method, an estimate')
    expect(info).toContain('Exact count: 28 (so far)')
    expect(info).toContain('15 of them count in the year’s totals under the programme Contests.')
    expect(info).toContain('Everybody who took part')
    await new DOMWrapper(document.activeElement!).trigger('keydown', { key: 'Escape' })
    await flushPromises()
    await click(byRole('button', 'About “New editors”: Training'))
    const exact = text(byRole('dialog', 'New editors'))
    expect(exact).toContain('By the exact count')
    expect(exact).not.toContain('Exact count:')
    expect(exact).not.toContain('of them count')
  })

  it('tell how many count under another programme as an estimate, by a coefficient', async () => {
    changedReport((view) => {
      const { whole } = view.report as { whole: { programmes: { overlap: string }[] } }
      for (const programme of whole.programmes) programme.overlap = '0.8'
    })
    await opened()
    await click(inTargets('Content 1 programme'))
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
    await click(inTargets('Content 1 programme'))
    expect(rows('Targets')[3]!.slice(0, 2)).toEqual(['Training', '15 / 40 38% so far'])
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

  it('without targets have no heading for them, and say so once', async () => {
    changedReport((view) => (view.report.whole.targets = []))
    await opened()
    expect(headings()).not.toContain('Targets')
    expect(shown().split('There are no targets for 2025.')).toHaveLength(2)
  })

  it('of targets of another year say of which, at the heading and in the info of each', async () => {
    changedReport((view) => {
      for (const target of view.report.whole.targets) target.year = 2024
    })
    await opened()
    expect(headings()).not.toContain('Targets')
    byRole('region', 'Targets of 2024, not of 2025')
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
    expect(rows('Targets')[1]![1]).toContain('104 / 200')
    await click(byRole('button', 'About “Files”: Whole year'))
    expect(text(byRole('dialog', 'Files'))).not.toContain('Target of')
  })

  it('of people have three columns, and the other totals one', async () => {
    await opened()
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
    expect(rows('Other totals of the year')).toEqual([
      ['Figure', 'Total'],
      ['Organisers', '3'],
      ['Pages created, Wikipedia', '50'],
      ['Files', '400'],
      ['Objects pictured', '61'],
      ['Objects pictured for the first time', 'not known, incomplete']
    ])
  })

  it('of programmes and directions stand beside their coefficients', async () => {
    setLanguage('uk')
    await opened()
    expect(rows('Програми')).toEqual([
      ['Програма', 'Коефіцієнт', 'Взяли участь', 'Файли'],
      ['Contests', '0,8', '80 неповні дані', '400'],
      ['Training', '1', '15 ще не остаточно', 'невідомо']
    ])
    expect(rows('Напрями')[1]).toEqual([
      'Content',
      'Contests, Training',
      '0,9',
      '0,5',
      '0,5',
      '10',
      '104 неповні дані, ще не остаточно',
      '400'
    ])
  })

  it('of activities leave empty what an activity does not give', async () => {
    await opened()
    const [header, , , photos, , , marathon] = rows('Activities')
    expect(header).toEqual([
      'Activity',
      'Days',
      'Editors',
      'New editors',
      'Organisers',
      'Pages created, Wikipedia',
      'Files',
      'Objects pictured',
      'Objects pictured for the first time',
      // What the person named has no text of its own.
      'course_completed'
    ])
    expect(photos).toEqual(
      ['Example photos', 'March 1 – 31, 2025', '100', '40', '', '', '400', '', '', '']
    )
    expect(marathon!.slice(0, 4)).toEqual([
      'Example marathon incomplete, so far',
      'May 25 – June 5, 2025',
      '15',
      'not known'
    ])
  })

  it('by another rule stand beside those by the rule used', async () => {
    await opened()
    expect(rows('What another rule would give')[1]).toEqual([
      'Example photos',
      'Whose a photo is',
      'Editors',
      '101: the account that uploaded it first',
      '99: the account named as the author on the file’s page, or else the one that uploaded it'
    ])
  })
})

describe('The groups of the activities', () => {
  /** The first cell of each row of the activities that is not hidden. */
  function outline(): string[] {
    const table = byRole('region', 'Activities').querySelector('table')!
    return [...table.tBodies]
      .flatMap((body) => [...body.rows])
      .filter((row) => row.style.visibility !== 'collapse')
      .map((row) => text(row.cells[0]!))
  }

  const all = [
    'Content 3 activities',
    'Contests and campaigns 2 activities',
    'Example photos',
    'Example monuments incomplete',
    'Training 1 activity',
    'Example marathon incomplete, so far'
  ]

  it('are the direction and its sections or programmes, all open, without a sum', async () => {
    await opened()
    expect(outline()).toEqual(all)
    const table = byRole('region', 'Activities').querySelector('table')!
    const headings = [...table.querySelectorAll<HTMLTableCellElement>('th[scope=rowgroup]')]
    expect(headings).toHaveLength(3)
    const columns = table.tHead!.rows[0]!.cells.length
    expect(headings.every((cell) => cell.colSpan === columns)).toBe(true)
  })

  it('close and open, the rows closed keeping the width of their columns', async () => {
    await opened()
    await click(byRole('button', /^Contests and campaigns/))
    expect(outline()).toEqual(all.filter((row) => !/photos|monuments/.test(row)))
    await click(byRole('button', /^Content \d+ activities/))
    expect(outline()).toEqual([all[0]])
    expect(byRole('button', /^Content \d+ activities/).getAttribute('aria-expanded')).toBe('false')
    expect(rows('Activities')).toHaveLength(7)
    await click(byRole('button', /^Content \d+ activities/))
    await click(byRole('button', /^Contests and campaigns/))
    expect(outline()).toEqual(all)
  })

  it('go by the programmes in a report written before there were sections', async () => {
    changedReport((view) => {
      for (const one of view.report.whole.programmes) {
        Object.assign(one, { direction: null, section: null })
      }
    })
    await opened()
    expect(outline()[1]).toBe('Contests 2 activities')
  })

  it('have last the activities whose programme is not in the list', async () => {
    changedReport((view) => (view.report.activities[0]!.programme = 'other'))
    await opened()
    expect(outline().slice(-2)).toEqual(['Not in the list of programmes 1 activity', all[2]])
  })

  it('are not there in a report without programmes', async () => {
    bot.replies[report] = () => [200, activitiesOnly]
    await opened()
    expect(outline()).toHaveLength(activitiesOnly.report.activities.length)
  })
})

describe('An activity', () => {
  it('opens to its notes and its typed numbers', async () => {
    await opened()
    const button = byRole('button', 'Example marathon')
    expect(button.getAttribute('aria-expanded')).toBe('false')
    expect(shown()).not.toContain('Of these, typed in by hand')
    await click(button)
    expect(button.getAttribute('aria-expanded')).toBe('true')
    expect(shown()).toContain('Part of: Example photos')
    expect(shown()).toContain('Programme: Training')
    const typed = byRole('list', 'Of these, typed in by hand:')
    expect([...typed.children].map(text)).toEqual([
      'Editors: 15',
      'Organisers: 3',
      'course_completed: 18'
    ])
    await click(button)
    expect(shown()).not.toContain('Part of')
  })

  it('has no typed number that only JavaScript knows by its name', async () => {
    changedReport((view) => (view.report.activities[1]!.figures[4]!.metric = 'constructor'))
    await opened()
    await click(byRole('button', 'Example marathon'))
    const typed = byRole('list', 'Of these, typed in by hand:')
    expect([...typed.children].map(text)).toEqual(['Editors: 15', 'Organisers: 3'])
  })

  it('is asked about its people by the year of the page', async () => {
    bot.replies[peopleOf] = () => [200, people]
    changedReport((view) => (view.report.year = 2024))
    await opened()
    await click(byRole('button', 'Example marathon'))
    await click(byRole('button', 'Show the people'))
    expect(bot.count(peopleOf)).toBe(1)
  })

  it('has its notes in English, with their addresses as links', async () => {
    setLanguage('uk')
    await opened()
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
    expect(shown()).toContain('Autumn: has not begun')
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
    expect(headings()).not.toContain('Programmes')
    expect(headings()).toContain('Activities')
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

describe('Below the figures', () => {
  it.each([
    ['wiki', 'NewFailure(7)', 'a wiki could not be read or did not answer'],
    ['other', 'IOException', 'counting failed because of an error']
  ])('the reason of the kind %s stands in brackets after what it means', async (failure, why, means) => {
    calmReport((view) => {
      view.report.notCounted = [{ id: 'lost', name: 'Lost', why, failure }]
    })
    await opened()
    const [lost] = byRole('list', 'Activities that were not counted').children
    expect(text(lost!)).toBe(`Lost: ${means} (${why})`)
    expect(text(lost!.querySelector('[lang=en]')!)).toBe(why)
  })

  it('a reason that is a sentence stands as it is', async () => {
    const why = 'the page is not there'
    calmReport((view) => {
      view.report.notCounted = [{ id: 'lost', name: 'Lost', why, failure: null as never }]
    })
    await opened()
    expect(text(byRole('list', 'Activities that were not counted'))).toBe(`Lost: ${why}`)
  })

  it('the numbers of a rule are written as the page writes numbers', async () => {
    calmReport((view) => {
      view.report.rules = [
        { scope: '', rule: 'improved', value: 'added:1000', builtIn: true },
        { scope: '', rule: 'small-group', value: '1', builtIn: false }
      ]
    })
    await opened()
    const cells = [...panel().querySelectorAll('details td')].map(text)
    expect(cells).toContain('whoever added at least 1,000 bytes of text to it')
    expect(cells).toContain('1 person')
  })

  it('stand the activities that are not in them, with the reasons', async () => {
    await opened()
    const failed = [...byRole('list', 'Activities that were not counted').children].map(text)
    expect(failed).toEqual([
      'Example lost contest: a wiki could not be read or did not answer (HttpError(503))',
      'Example autumn contest: has not begun'
    ])
    expect(text(byRole('list', 'Counted in another year'))).toBe(
      'Example winter contest: counted whole in 2026'
    )
    expect(text(byRole('list', 'Activities whose editors could not be followed'))).toBe(
      'Example photos: a wiki could not be read or did not answer (HttpError(503))'
    )
  })

  it('stand the notes on the totals, in the language of the report', async () => {
    changedReport((view) => (view.report.from.language = 'uk'))
    await opened()
    const notes = byRole('list', 'Notes on the totals')
    expect(notes.lang).toBe('uk')
    expect(notes.children).toHaveLength(1)
  })

  it('stands nothing that is empty', async () => {
    calmReport((view) => {
      view.report.elsewhere = []
      view.report.comparisons = []
      view.report.whole.notes = []
    })
    await opened()
    expect(headings()).toEqual([
      'example-project',
      'Results of 2025',
      'Targets',
      'People, counted in three ways',
      'Other totals of the year',
      'Programmes',
      'Directions',
      'Activities',
      'Rules used',
      'Files of the report'
    ])
  })

  it('stand the rules used, folded shut', async () => {
    await opened()
    const folded = panel().querySelector('details')!
    expect(folded.open).toBe(false)
    expect([...folded.querySelectorAll('tr')].map((row) => [...row.cells].map(text))).toEqual([
      ['Applies to', 'Rule', 'Setting', 'Set by'],
      [
        'all activities',
        'Whose a photo is',
        'the account that uploaded it first',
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
    await opened()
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
    await opened()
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
    await opened()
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
    await opened()
    await click(byRole('button', 'Copy the wikitext'))
    expect(writeText).toHaveBeenCalledExactlyOnceWith('== Report ==\n')
    expect(shown()).toContain('Copied.')
  })

  it('says why the text could not be had also where the browser waits for it', async () => {
    const { writeText } = promised(async ([item]) => void (await item!.text))
    bot.replies[wikitext] = () => [404, { why: 'the report has no such file' }]
    await opened()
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
    await opened()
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
    await opened()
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
    await opened()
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
    await opened()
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
    await opened()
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
      await opened()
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
    await opened()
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
    expect(headings()).toContain('Activities')
    expect(allByRole('button', 'Recount')).toEqual([])

    bot.replies[current] = () => [200, { ...runEnded, ended: 'done', written: true }]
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
    expect(headings()).toContain('Activities')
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
    expect(headings()).toContain('Activities')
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
    for (const measure of ['Participants', 'New editors', 'Files']) infoIn('Targets', measure)
    infoIn(/^People/, 'Returning editors')
    infoIn(/^Other totals/, 'Pages created, Wikipedia')
    infoIn('Programmes', 'Files')
    infoIn('Directions', 'Participants')
    infoIn('Activities', 'Objects pictured for the first time')
  })

  it('is a dialog with the focus in it, which goes back to the button', async () => {
    await opened()
    const button = infoIn(/^People/, 'Participants')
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
    expect(rows('Activities')[0]).toContain('course_completed')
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
    await click(infoIn(/^People/, 'Participants'))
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
    await click(infoIn(/^People/, 'Participants'))
    expect(byRole('dialog', 'Participants').querySelectorAll('a, ul')).toHaveLength(0)
  })

  it('makes no link of what is no address with https', async () => {
    withLinks({ grant: 'javascript:alert(1)', reports: { 2025: 'http://example.org/report' } })
    await opened()
    expect(allByRole('link', /Grant request|Published report/)).toEqual([])
  })
})
