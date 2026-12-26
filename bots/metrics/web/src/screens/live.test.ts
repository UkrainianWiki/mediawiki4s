import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from '../App.vue'
import people from '../api/samples/people.json'
import project from '../api/samples/project.json'
import live from '../api/samples/report-live.json'
import ready from '../api/samples/report-ready.json'
import runCounting from '../api/samples/run-counting.json'
import runIdle from '../api/samples/run-idle.json'
import { setLanguage } from '../i18n/messages'
import { FakeBot, type Reply } from '../testing/bot'
import { allByRole, byRole, text } from '../testing/find'

const current = 'GET api/runs/current'
const liveReport = 'GET api/runs/current/live'
const report = 'GET api/reports/2025'
const livePeople = 'GET api/runs/current/people/photos'
const savedPeople = 'GET api/reports/2025/people/photos'
const aSecond = 1000

type Live = typeof live
/** The count of the sample, with whatever a test says of it. */
type Run = Omit<typeof runCounting, 'ended' | 'messages'> & { ended: string | null; messages: string[] }

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  setLanguage('en')
  bot = new FakeBot()
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025] }]
  bot.replies[current] = () => [200, runCounting]
  bot.replies[liveReport] = () => [200, live]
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

async function opened(tab: 'check' | 'results' = 'results'): Promise<void> {
  history.replaceState(null, '', `#${tab}`)
  mount(App, { attachTo: document.body })
  await flushPromises()
}

async function openTab(tab: 'check' | 'results'): Promise<void> {
  location.hash = `#${tab}`
  window.dispatchEvent(new Event('hashchange'))
  await flushPromises()
}

/** The page asks for the count once more. */
async function aSecondLater(): Promise<void> {
  await vi.advanceTimersByTimeAsync(aSecond)
  await flushPromises()
}

async function click(element: HTMLElement): Promise<void> {
  element.focus()
  await new DOMWrapper(element).trigger('click')
  await flushPromises()
}

function shown(): string {
  return text(document.querySelector('[role=tabpanel]:not([aria-hidden=true])')!)
}

function runWith(change: Partial<Omit<Run, 'live'>> & { live: number | null }): void {
  bot.replies[current] = () => [200, { ...runCounting, ...change }]
}

function liveWith(change: (view: Live) => void): void {
  const view = structuredClone(live)
  change(view)
  bot.replies[liveReport] = () => [200, view]
}

/** The live report before anything is counted. */
function nothingCounted(view: Live): void {
  const { report, certain } = view.report
  const { activities, notCounted, whole } = report
  view.number = 1
  notCounted.unshift({ id: 'photos', name: 'Example photos', why: 'not counted yet', failure: 'waiting', programme: 'contests' })
  activities.length = 0
  certain.length = 0
  for (const target of whole.targets) {
    const none = { metric: target.metric, value: null, marks: ['incomplete', 'waiting'] }
    Object.assign(target, { reached: none, exact: null, percent: null })
  }
  for (const programme of whole.programmes) {
    for (const { figure } of programme.inAll) Object.assign(figure, { value: null, marks: ['incomplete', 'waiting'] })
  }
}

/** The live report with a target of the programme of contests too. */
function ofContests({ report }: Live): void {
  const { targets } = report.report.whole
  targets.push({ ...structuredClone(targets[1]!), programme: 'contests' } as unknown as (typeof targets)[number])
}

/** The part of the screen that tells how far the count is. */
function progress(): HTMLElement {
  return byRole('progressbar').closest('section')!
}

/** The rows of the table `name`, each as its cells. */
function rows(name: string): string[][] {
  const table = byRole('region', name).querySelector('table')!
  return [...table.rows].map((row) => [...row.cells].map(text))
}

function rowOf(name: string, first: string): string[] {
  const found = rows(name).filter(([cell]) => cell?.startsWith(first))
  expect(found, first).toHaveLength(1)
  return found[0]!
}

function inRegion(name: string, button: string): HTMLElement {
  const found = [...byRole('region', name).querySelectorAll('button')].filter(
    (one) => text(one) === button
  )
  expect(found, button).toHaveLength(1)
  return found[0]!
}

describe('The report of a count that runs', () => {
  it('is shown with how many activities it has, and nothing is said to have failed', async () => {
    await opened()
    expect(shown()).toContain('Counting: 1 of 4 activities so far')
    expect(rows('Activities').flat().join()).toContain('Example photos')
    expect(shown()).not.toContain('could not be counted')
    expect(shown()).not.toContain('not counted yet')
    expect(shown()).not.toContain('Activities that were not counted')
    expect(shown()).not.toContain('The report is incomplete')
    expect(shown()).toContain('are known only when the count ends')
  })

  it('has the targets and waits before anything is counted, never 0', async () => {
    runWith({ live: 1 })
    liveWith(nothingCounted)
    await opened()
    expect(shown()).toContain('Counting: 0 of 4 activities so far')
    const [, participants, , files] = rowOf('Targets', 'Whole year')
    for (const cell of [participants, files]) expect(cell).toMatch(/^waiting/)
    expect(participants).toContain('Target: 200')
    expect(rowOf('Targets', 'Whole year').join()).not.toMatch(/%|not known/)
    expect(allByRole('heading').map(text)).not.toContain('People, counted in three ways')
  })

  it('says of a figure that it is so far, and of a target that it is reached', async () => {
    await opened()
    const whole = rowOf('Targets', 'Whole year').join(' | ')
    expect(whole).toContain('100 / 200')
    expect(whole).toContain('50% so far')
    expect(whole).toContain('400 / 300')
    expect(whole).toContain('133% so far')
    expect(whole.split('Target reached')).toHaveLength(2)
  })

  it('has no choice of what is behind its target', async () => {
    await opened()
    expect(allByRole('checkbox', 'Only what is behind its target')).toEqual([])
  })

  it('has under a programme what waits and what is read, with what was found', async () => {
    liveWith(ofContests)
    await opened()
    await click(inRegion('Targets', 'Content 2 programmes'))
    expect(rowOf('Targets', 'Training').join()).toContain('waiting')
    await click(inRegion('Targets', 'Contests'))
    expect(rowOf('Targets', 'Example monuments')[1]).toBe(
      'reading: Photos and their authors: 31,500 of about 82,000, about 40 minutes left'
    )
    expect(rowOf('Targets', 'Example contest')[1]).toContain('1,240 articles')
  })

  it('lists what is still to be counted, with how far each is', async () => {
    await opened()
    const list = text(byRole('list', 'Still to be counted'))
    expect(list).toContain('Example training: waiting')
    expect(list).toContain('Example monuments: reading: Photos and their authors: 31,500')
    expect(list).toContain('Example contest: to be counted')
  })

  it('lists what was skipped and what failed apart from what waits', async () => {
    liveWith(({ report }) => {
      Object.assign(report.report.notCounted[0]!, { why: 'skipped', failure: 'skipped' })
    })
    await opened()
    expect(text(byRole('list', 'Activities that were not counted'))).toBe(
      'Example contest: skipped during the count'
    )
    expect(text(byRole('list', 'Still to be counted'))).not.toContain('Example contest')
  })

  it('says of the word incomplete that something is still to come', async () => {
    await opened()
    const words = [...byRole('region', 'Targets').querySelectorAll('button')]
    await click(words.find((one) => text(one) === 'incomplete')!)
    expect(text(byRole('dialog', 'incomplete'))).toContain('not counted yet')
  })

  it('says so too of a figure that nothing still to be counted is asked for', async () => {
    await opened()
    const row = [...byRole('region', 'Other totals of the year').querySelectorAll('tr')].find((one) =>
      text(one).startsWith('Organisers')
    )!
    await click([...row.querySelectorAll('button')].find((one) => text(one) === 'incomplete')!)
    expect(text(byRole('dialog', 'incomplete'))).toContain('not counted yet')
  })

  it('tells what waits from what failed, by the figure and not by the report', async () => {
    liveWith((view) => {
      ofContests(view)
      nothingCounted(view)
      const { notCounted, whole } = view.report.report
      for (const one of notCounted) {
        if (one.id !== 'training') Object.assign(one, { why: 'HttpError(503)', failure: 'wiki' })
      }
      const failed = { value: null, marks: ['incomplete'] }
      Object.assign(whole.targets.find((one) => one.programme === 'contests')!.reached, failed)
      const contests = whole.programmes.find((one) => one.id === 'contests')!
      for (const { figure } of contests.inAll) Object.assign(figure, failed)
      for (const figure of contests.figures) Object.assign(figure, failed)
      // Something is counted, so that the tables are there.
      view.report.report.activities.push(structuredClone(live.report.report.activities[0]!))
    })
    await opened()
    await click(inRegion('Targets', 'Content 2 programmes'))
    const rowIn = (table: string, name: string): string =>
      rows(table).find(([cell]) => cell === name)!.join()
    expect(rowIn('Targets', 'Contests')).toContain('not known, incomplete')
    expect(rowIn('Targets', 'Contests')).not.toContain('waiting')
    expect(rowIn('Targets', 'Training')).toContain('waiting')
    expect(rowIn('Programmes', 'Contests')).toContain('not known, incomplete')
    expect(rowIn('Programmes', 'Contests')).not.toContain('waiting')
    expect(rowIn('Programmes', 'Training')).toContain('waiting')
    const row = [...byRole('region', 'Programmes').querySelectorAll('tr')].find((one) =>
      [...one.cells].map(text)[0] === 'Contests'
    )!
    await click([...row.querySelectorAll('button')].find((one) => text(one) === 'incomplete')!)
    expect(text(byRole('dialog', 'incomplete'))).toContain('could not be counted')
  })

  it('says of an activity that was counted that it lacks something for good', async () => {
    liveWith(({ report }) => {
      report.report.activities[0]!.marks = ['incomplete'] as never[]
    })
    await opened()
    const words = [...byRole('region', 'Activities').querySelectorAll('button')]
    await click(words.find((one) => text(one) === 'incomplete')!)
    expect(text(byRole('dialog', 'incomplete'))).toContain('could not be counted')
  })

  it('says why a target that is met so far is not told as reached', async () => {
    liveWith(({ report }) => (report.certain.length = 0))
    await opened()
    expect(rowOf('Targets', 'Whole year').join()).not.toContain('Target reached')
    const table = byRole('region', 'Targets')
    await click(table.querySelector<HTMLElement>('button[aria-label*="Files"][aria-label*="Whole year"]')!)
    expect(text(byRole('dialog', 'Files'))).toContain('may still fall')
  })

  it('offers nothing that a saved report has', async () => {
    await opened()
    expect(allByRole('button', /Recount|Copy the wikitext|missing/)).toEqual([])
    expect(allByRole('link', /\.tsv|\.wiki/)).toEqual([])
    expect(shown()).not.toContain('Counted: ')
  })

  it('gives way to the plain page when it cannot be read', async () => {
    bot.replies[liveReport] = () => [404, { why: 'there is no report of a count that runs' }]
    bot.replies[report] = () => [200, ready]
    await opened()
    expect(shown()).not.toContain('Counting: ')
    byRole('region', 'Targets')
  })
})

describe('The count that runs stands above its report', () => {
  it('in short: how far it is, a button to stop it, and where its activities are', async () => {
    await opened()
    const run = progress()
    expect(text(run)).toMatch(/\d+%/)
    byRole('progressbar')
    expect([...run.querySelectorAll('button')].map(text)).toEqual(['Stop'])
    expect(text(run)).not.toMatch(/Later|Skip|Finish|Example/)
    await click(byRole('link', 'Activities and details'))
    await openTab('check')
    expect(allByRole('button', /^Skip/).length).toBeGreaterThan(0)
  })

  it('and says that it waits for a person', async () => {
    runWith({ live: 3, waits: true })
    await opened()
    expect(text(progress())).toContain('put off')
  })

  it('and why there is no report of it, instead of that one is loading', async () => {
    const why = 'the report of what is counted so far cannot be made: OutOfMemoryError'
    runWith({ live: null, liveFailed: true, messages: [why] })
    await opened()
    expect(shown()).toContain(why)
    expect(shown()).not.toContain('is being read')
    runWith({ live: null })
    await aSecondLater()
    expect(shown()).toContain('is being read')
  })
})

describe('The live report is asked for', () => {
  it('only when its number changes, and only while the results are open', async () => {
    await opened('check')
    expect(bot.count(liveReport)).toBe(0)
    await openTab('results')
    expect(bot.count(liveReport)).toBe(1)
    await aSecondLater()
    expect(bot.count(current)).toBe(2)
    expect(bot.count(liveReport)).toBe(1)
    runWith({ live: 4 })
    await aSecondLater()
    expect(bot.count(liveReport)).toBe(2)
    await openTab('check')
    runWith({ live: 5 })
    await aSecondLater()
    expect(bot.count(liveReport)).toBe(2)
  })

  it('only while the results are of the year of the count', async () => {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2024, 2025] }]
    bot.replies['GET api/reports/2024'] = () => [200, ready]
    await opened()
    await click(byRole('combobox', 'Year'))
    await new DOMWrapper(byRole('option', '2024')).trigger('mousedown')
    await click(byRole('option', '2024'))
    expect(shown()).not.toContain('Counting: 1')
    runWith({ live: 4 })
    await aSecondLater()
    expect(bot.count(liveReport)).toBe(1)
  })

  it('and an answer that comes after the count was stopped is dropped', async () => {
    let answer: (reply: [number, object]) => void = () => undefined
    bot.replies[liveReport] = () => new Promise<[number, object]>((done) => (answer = done)) as Reply
    await opened()
    runWith({ state: 'stopping', live: null })
    await aSecondLater()
    answer([200, live])
    await flushPromises()
    expect(shown()).not.toContain('Counting: 1')
  })

  it('and an older answer never takes the place of a newer one', async () => {
    const answers: ((reply: [number, object]) => void)[] = []
    bot.replies[liveReport] = () => new Promise<[number, object]>((done) => answers.push(done)) as Reply
    await opened()
    runWith({ live: 4 })
    await aSecondLater()
    const newer = structuredClone(live)
    newer.number = 4
    newer.report.report.notCounted.pop()
    answers.at(-1)!([200, newer])
    await flushPromises()
    if (answers.length > 1) answers[0]!([200, live])
    await flushPromises()
    expect(shown()).toContain('Counting: 1 of 3 activities so far')
  })
})

describe('When the live report is made again', () => {
  it('what was opened and the focus stay', async () => {
    bot.replies[livePeople] = () => [200, people]
    liveWith(ofContests)
    await opened()
    await click(inRegion('Targets', 'Content 2 programmes'))
    await click(inRegion('Activities', 'Example photos'))
    await click(byRole('button', 'Show the people'))
    const toggle = inRegion('Targets', 'Contests')
    toggle.focus()
    liveWith((view) => {
      ofContests(view)
      view.number = 4
      view.report.report.whole.targets[0]!.reached.value = 120
      view.report.report.whole.targets[0]!.percent = 60
    })
    runWith({ live: 4 })
    await aSecondLater()
    expect(shown()).toContain('60% so far')
    expect(document.activeElement).toBe(toggle)
    expect(shown()).toContain('ExampleUser')
    expect(bot.count(livePeople)).toBe(1)
  })

  it('the last one stays when the bot cannot give it', async () => {
    await opened()
    bot.replies[liveReport] = () => [500, { why: 'example' }]
    runWith({ live: 4 })
    await aSecondLater()
    expect(shown()).toContain('Counting: 1 of 4 activities so far')
  })
})

describe('Beside the live report', () => {
  beforeEach(() => {
    bot.replies[report] = () => [200, ready]
  })

  it('each has its own people', async () => {
    const saved = structuredClone(people)
    saved.people = [{ account: 'ExampleEarlier', countsAs: 'editors' }]
    bot.replies[savedPeople] = () => [200, saved]
    bot.replies[livePeople] = () => [200, people]
    await opened()
    await click(inRegion('Activities', 'Example photos'))
    await click(byRole('button', 'Show the people'))
    expect(shown()).toContain('ExampleUser')
    await click(byRole('button', 'Show the saved report'))
    expect(shown()).not.toContain('ExampleUser')
    await click(inRegion('Activities', 'Example photos'))
    await click(byRole('button', 'Show the people'))
    expect(shown()).toContain('ExampleEarlier')
    expect(shown()).not.toContain('ExampleUser')
  })

  it('the saved one can be shown', async () => {
    await opened()
    await click(byRole('button', 'Show the saved report'))
    expect(shown()).toContain('Counted: ')
    byRole('checkbox', 'Only what is behind its target')
    await click(byRole('button', 'Show the count so far'))
    expect(shown()).toContain('50% so far')
  })

  it('the one chosen stays when the live one is made again', async () => {
    await opened()
    await click(byRole('button', 'Show the saved report'))
    runWith({ live: 4 })
    await aSecondLater()
    byRole('button', 'Show the count so far')
  })

  it('nothing is offered when the year has no saved one', async () => {
    bot.replies[report] = () => [404, { why: 'there is no report of this year' }]
    await opened()
    expect(allByRole('button', 'Show the saved report')).toEqual([])
    expect(shown()).not.toContain('There is no report')
  })

  it('the new report takes its place when the count has ended', async () => {
    await opened()
    runWith({ state: 'ended', ended: 'done', written: true, live: null })
    await aSecondLater()
    expect(shown()).not.toContain('Counting: ')
    expect(shown()).not.toContain('so far%')
    expect(shown()).toContain('Counted: ')
  })
})

describe('The year on which the results open', () => {
  async function yearOf(reports: number[], run: object): Promise<string> {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2023, 2024, 2025, 2026], reports }]
    for (const year of [2023, 2024, 2026]) {
      bot.replies[`GET api/reports/${year}`] = () => [404, { why: 'there is no report of this year' }]
    }
    bot.replies[current] = () => [200, run]
    await opened()
    return text(byRole('combobox', 'Year'))
  }

  it('is the newest that has a report', async () => {
    expect(await yearOf([2023, 2024], runIdle)).toBe('2024')
  })

  it('is that of the count that runs when it is newer', async () => {
    expect(await yearOf([2023, 2024], runCounting)).toBe('2025')
  })

  it('is the newest of all without any', async () => {
    expect(await yearOf([], runIdle)).toBe('2026')
  })

  it('leaves the year of the first screen as it was', async () => {
    await yearOf([2023, 2024], runIdle)
    await openTab('check')
    expect(text(byRole('combobox', 'Year'))).toBe('2026')
  })

  it('goes with the link to the first screen', async () => {
    await yearOf([2024], runIdle)
    await click(byRole('link', 'Open “Check and count”'))
    await openTab('check')
    expect(text(byRole('combobox', 'Year'))).toBe('2024')
  })

  it('stays when a count of it ends without a report', async () => {
    await yearOf([2023], runCounting)
    runWith({ state: 'ended', ended: 'stopped', live: null })
    await aSecondLater()
    expect(text(byRole('combobox', 'Year'))).toBe('2025')
  })

  it('is looked for anew each time they are opened', async () => {
    expect(await yearOf([2023], runIdle)).toBe('2023')
    await openTab('check')
    bot.replies[current] = () => [200, runCounting]
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    await openTab('results')
    expect(text(byRole('combobox', 'Year'))).toBe('2025')
  })
})

describe('A partial report', () => {
  it('has its targets with what is so far and what is reached', async () => {
    // Nothing waits any more.
    const partial: Live['report'] = JSON.parse(
      JSON.stringify(live.report).replaceAll('"incomplete","waiting"', '"incomplete"')
    )
    for (const one of partial.report.notCounted) Object.assign(one, { why: 'skipped', failure: 'skipped' })
    Object.assign(partial, { files: ['notes.txt'] })
    bot.replies[current] = () => [200, runIdle]
    bot.replies[report] = () => [200, partial]
    await opened()
    const whole = rowOf('Targets', 'Whole year').join(' | ')
    expect(whole).toContain('50% so far')
    expect(whole).toContain('Target reached')
    byRole('checkbox', 'Only what is behind its target')
    expect(shown()).toContain('Partial: 1 of 4 activities')
  })

  it('and a finished one has no such words', async () => {
    bot.replies[current] = () => [200, runIdle]
    bot.replies[report] = () => [200, { ...ready, certain: [{ metric: 'files', programme: null }] }]
    await opened()
    expect(text(byRole('region', 'Targets'))).not.toMatch(/% so far|Target reached/)
  })
})

describe('In Ukrainian', () => {
  it('the live report has its own words', async () => {
    setLanguage('uk')
    runWith({ live: 1 })
    liveWith(nothingCounted)
    await opened()
    expect(shown()).toContain('Триває підрахунок: поки що 0 із 4 заходів')
    expect(shown()).toContain('очікує')
  })
})
