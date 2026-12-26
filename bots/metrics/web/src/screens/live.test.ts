import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from '../App.vue'
import people from '../api/samples/people.json'
import project from '../api/samples/project.json'
import held from '../api/samples/report-held.json'
import live from '../api/samples/report-live.json'
import ready from '../api/samples/report-ready.json'
import runCounting from '../api/samples/run-counting.json'
import runHeld from '../api/samples/run-held.json'
import runIdle from '../api/samples/run-idle.json'
import { setLanguage } from '../i18n/messages'
import ResultsTree from '../parts/ResultsTree.vue'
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

async function opened(tab: 'check' | 'results' | `results/${string}` = 'results'): Promise<void> {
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
  view.report.lacks.part.counted = 0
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

/** The cells of the row of the tree that begins with `first`, by the names of their columns. */
function rowOf(first: string): Record<string, string> {
  const table = byRole('region', 'Everything').querySelector('table')!
  const found = [...table.tBodies]
    .flatMap((body) => [...body.rows])
    .filter((row) => text(row.cells[0]!).startsWith(first))
  expect(found, first).toHaveLength(1)
  const cells = [...found[0]!.cells].slice(1).filter((cell) => text(cell))
  return Object.fromEntries(cells.map((cell) => [cell.dataset.measure ?? '', text(cell)]))
}

/** The one word `word` that opens what it means in the row that begins with `first`. */
function wordIn(first: string, measure: string, word: string): HTMLElement {
  const row = [...byRole('region', 'Everything').querySelectorAll('tr')].find((one) =>
    text(one.cells[0]!).startsWith(first)
  )!
  const cells = [...row.querySelectorAll<HTMLElement>(measure && `td[data-measure="${measure}"]`)]
  return [...cells[0]!.querySelectorAll('button')].find((one) => text(one) === word)!
}

async function openAll(): Promise<void> {
  await click(byRole('button', 'Open all'))
}

describe('The report of a count that runs', () => {
  it('is shown with how many activities it has, and nothing is said to have failed', async () => {
    await opened()
    expect(shown()).toContain('Counting: 1 of 4 activities so far')
    await openAll()
    expect(rowOf('Example photos').Files).toBe('400')
    expect(shown()).not.toContain('could not be counted')
    expect(shown()).not.toContain('not counted yet')
    expect(shown()).not.toContain('not counted.')
    expect(shown()).not.toContain('The report is incomplete')
    expect(shown()).toContain('are known only when the count ends')
    expect(shown()).not.toContain('could not be brought up to date')
  })

  it('says when it could not be made again', async () => {
    runWith({ live: 3, liveFailed: true, messages: ['the report cannot be made: OutOfMemoryError'] })
    await opened()
    expect(shown()).toContain('The figures could not be brought up to date the last time')
    expect(shown()).toContain('Counting: 1 of 4 activities so far')
  })

  it('has the targets and waits before anything is counted, never 0', async () => {
    runWith({ live: 1 })
    liveWith(nothingCounted)
    await opened()
    expect(shown()).toContain('Counting: 0 of 4 activities so far')
    const { Participants, Files } = rowOf('Whole year')
    for (const cell of [Participants, Files]) expect(cell).toMatch(/^waiting/)
    expect(Participants).toContain('Target: 200')
    expect(Object.values(rowOf('Whole year')).join()).not.toMatch(/%|not known/)
    await click(byRole('tab', 'How it is counted'))
    expect(allByRole('heading').map(text)).not.toContain('People, counted in three ways')
  })

  it('says of a figure that it is so far, and of a target that it is reached', async () => {
    await opened()
    const whole = Object.values(rowOf('Whole year')).join(' | ')
    expect(whole).toContain('100 / 200')
    expect(whole).toContain('50% so far')
    expect(whole).toContain('400 / 300')
    expect(whole).toContain('133% so far')
    expect(whole.split('Target reached')).toHaveLength(2)
  })

  it('keeps its rows, the focus and an open info when an earlier activity is counted later', async () => {
    const photos = live.report.report.activities[0]!
    const counted = (...ids: string[]) =>
      liveWith((view) => {
        const { report } = view.report
        view.number = 2 + ids.length
        const all = runCounting.activities.map(({ id, name }) => ({
          ...structuredClone(photos),
          id,
          name,
          marks: id === 'monuments' ? ['incomplete' as never] : []
        }))
        report.activities = all.filter(({ id }) => ids.includes(id))
        report.notCounted = all
          .filter(({ id }) => !ids.includes(id))
          .map(({ id, name }) => ({ id, name, why: 'not counted yet', failure: 'waiting', programme: 'contests' }))
        report.whole = null as never
      })
    counted('monuments')
    runWith({ live: 3 })
    await opened()
    const names = () =>
      [...byRole('region', 'Everything').querySelectorAll('tbody tr')].map((row) =>
        text(row.querySelector('.toggle, .tree__alone')!)
      )
    const inOrder = ['Example photos', 'Example contest', 'Example monuments', 'Example training']
    expect(names()).toEqual(inOrder)
    const toggle = byRole('button', 'Example monuments')
    const words = [...toggle.closest('th')!.querySelectorAll('button')]
    await click(words.find((one) => text(one) === 'incomplete')!)
    const dialog = byRole('dialog', 'incomplete')

    counted('contest', 'monuments')
    runWith({ live: 4 })
    await aSecondLater()
    byRole('button', 'Example contest')
    expect(byRole('dialog', 'incomplete')).toBe(dialog)

    toggle.focus()
    counted('photos', 'contest', 'monuments')
    runWith({ live: 5 })
    await aSecondLater()
    byRole('button', 'Example photos')
    expect(byRole('button', 'Example monuments')).toBe(toggle)
    expect(document.activeElement).toBe(toggle)
    expect(names()).toEqual(inOrder)
  })

  it('makes its rows anew only when something of them changed, not each time the page asks', async () => {
    bot.replies[current] = () => [200, structuredClone(runCounting)]
    history.replaceState(null, '', '#results')
    const page = mount(App, { attachTo: document.body })
    await flushPromises()
    const rows = () => page.getComponent(ResultsTree).props('rows')
    const before = rows()
    await aSecondLater()
    expect(bot.count(current)).toBe(2)
    expect(rows()).toBe(before)
    runWith({ live: 3, activities: runCounting.activities.map((one) => ({ ...one, state: 'waiting' })) })
    await aSecondLater()
    expect(rows()).not.toBe(before)
  })

  it('has no choice of what is behind its target', async () => {
    await opened()
    expect(allByRole('checkbox', 'Only what is behind its target')).toEqual([])
  })

  it('has under a programme what waits and what is read, with what was found', async () => {
    liveWith(ofContests)
    await opened()
    await openAll()
    expect(rowOf('Training')['New editors']).toContain('waiting')
    expect(rowOf('Example training')).toEqual({ '': 'waiting' })
    expect(rowOf('Example monuments')).toEqual({
      '': 'reading: Photos and their authors: 31,500 of about 82,000, about 40 minutes left'
    })
    expect(rowOf('Example contest')['']).toContain('to be counted')
    expect(rowOf('Example contest')['']).toContain('1,240 articles')
  })

  it('tells what was skipped and what failed apart from what waits', async () => {
    liveWith(({ report }) => {
      Object.assign(report.report.notCounted[0]!, { why: 'skipped', failure: 'skipped' })
    })
    await opened()
    expect(shown()).toContain('1 activity was not counted.')
    await click(byRole('link', 'Show in the table'))
    expect(rowOf('Example contest')).toEqual({ '': 'skipped during the count' })
    expect(text(document.activeElement!)).toBe('Example contest')
    expect(rowOf('Example monuments')['']).toContain('reading')
  })

  it('says of the word incomplete that something is still to come', async () => {
    await opened()
    await click(wordIn('Whole year', 'Participants', 'incomplete'))
    expect(text(byRole('dialog', 'incomplete'))).toContain('not counted yet')
  })

  it('says so too of a figure that nothing still to be counted is asked for', async () => {
    await opened()
    await click(wordIn('Whole year', 'Organisers', 'incomplete'))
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
      notCounted.shift()
    })
    await opened()
    await openAll()
    expect(rowOf('Contests 3').Files).toContain('not known, incomplete')
    expect(rowOf('Contests 3').Files).not.toContain('waiting')
    expect(rowOf('Training').Files).toBe('waiting')
    await click(wordIn('Contests 3', 'Files', 'incomplete'))
    expect(text(byRole('dialog', 'incomplete'))).toContain('could not be counted')
  })

  it('says of an activity that was counted that it lacks something for good', async () => {
    liveWith(({ report }) => {
      report.report.activities[0]!.marks = ['incomplete'] as never[]
    })
    await opened()
    await openAll()
    const row = byRole('button', 'Example photos').closest('th')!
    await click([...row.querySelectorAll('button')].find((one) => text(one) === 'incomplete')!)
    expect(text(byRole('dialog', 'incomplete'))).toContain('could not be counted')
  })

  it('says why a target that is met so far is not told as reached', async () => {
    liveWith(({ report }) => (report.certain.length = 0))
    await opened()
    expect(Object.values(rowOf('Whole year')).join()).not.toContain('Target reached')
    const table = byRole('region', 'Everything')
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
    byRole('region', 'Everything')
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
    newer.report.lacks.part.of = 3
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
    await click(byRole('button', 'Content 2 programmes'))
    await click(byRole('button', 'Contests 3 activities'))
    await click(byRole('button', 'Example photos'))
    await click(byRole('button', 'Show the people'))
    const toggle = byRole('button', 'Contests 3 activities')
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

  it('each has its own people, and what was opened stays open', async () => {
    const saved = structuredClone(people)
    saved.people = [{ account: 'ExampleEarlier', countsAs: 'editors' }]
    bot.replies[savedPeople] = () => [200, saved]
    bot.replies[livePeople] = () => [200, people]
    await opened()
    await openAll()
    await click(byRole('button', 'Example photos'))
    await click(byRole('button', 'Show the people'))
    expect(shown()).toContain('ExampleUser')
    await click(byRole('button', 'Show the saved report'))
    expect(shown()).not.toContain('ExampleUser')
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
  async function pickYear(year: string): Promise<void> {
    await click(byRole('combobox', 'Year'))
    await new DOMWrapper(byRole('option', year)).trigger('mousedown')
    await click(byRole('option', year))
  }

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

  it('is that of the count that runs also when a newer one has a report', async () => {
    expect(await yearOf([2024, 2026], runCounting)).toBe('2025')
  })

  it('is that of a report which is not saved, too', async () => {
    bot.replies['GET api/runs/current/report'] = () => [200, held]
    expect(await yearOf([2024, 2026], runHeld)).toBe('2025')
  })

  it('is the one that a person picked, whatever is counted', async () => {
    await yearOf([2024, 2026], runCounting)
    await pickYear('2024')
    await openTab('check')
    await openTab('results')
    expect(text(byRole('combobox', 'Year'))).toBe('2024')
  })

  it('is that of the count with its link to the results', async () => {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2025, 2026], reports: [2025, 2026] }]
    bot.replies['GET api/reports/2025'] = () => [200, ready]
    bot.replies['GET api/reports/2026'] = () => [200, ready]
    bot.replies[current] = () => [200, { ...runIdle, state: 'ended', ended: 'done', written: true, year: 2025, startedAt: runCounting.startedAt }]
    await opened('check')
    await pickYear('2026')
    await click(byRole('link', 'See the results'))
    await openTab('results')
    expect(text(byRole('combobox', 'Year'))).toBe('2025')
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
    partial.lacks.partial = true
    bot.replies[current] = () => [200, runIdle]
    bot.replies[report] = () => [200, partial]
    await opened()
    const whole = Object.values(rowOf('Whole year')).join(' | ')
    expect(whole).toContain('50% so far')
    expect(whole).toContain('Target reached')
    byRole('checkbox', 'Only what is behind its target')
    expect(shown()).toContain('Partial: 1 of 4 activities')
  })

  it('and a finished one has no such words', async () => {
    bot.replies[current] = () => [200, runIdle]
    bot.replies[report] = () => [200, { ...ready, certain: [{ metric: 'files', programme: null }] }]
    await opened()
    expect(text(byRole('region', 'Everything'))).not.toMatch(/% so far|Target reached/)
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
