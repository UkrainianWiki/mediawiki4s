import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'

import App from '../App.vue'
import checkNone from '../api/samples/check-none.json'
import checkProblems from '../api/samples/check-problems.json'
import register from '../api/samples/document-register.json'
import names from '../api/samples/names.json'
import projectEmpty from '../api/samples/project-empty.json'
import project from '../api/samples/project.json'
import runCounting from '../api/samples/run-counting.json'
import runEnded from '../api/samples/run-ended-incomplete.json'
import runIdle from '../api/samples/run-idle.json'
import { setLanguage } from '../i18n/messages'
import { FakeBot, type Reply } from '../testing/bot'
import { allByRole, byRole, describedBy, text } from '../testing/find'

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#check')
  setLanguage('en')
  bot = new FakeBot()
  // Codex scrolls to the chosen tab and to what a dialog gives the focus, which jsdom cannot.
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
  // As a browser does before the click.
  element.focus()
  await new DOMWrapper(element).trigger('click')
  await flushPromises()
}

async function choose(list: string, option: string): Promise<void> {
  await click(byRole('combobox', list))
  await new DOMWrapper(byRole('option', option)).trigger('mousedown')
  await click(byRole('option', option))
}

/** The browser's tab is left, or returned to. */
async function visibility(state: DocumentVisibilityState): Promise<void> {
  vi.spyOn(document, 'visibilityState', 'get').mockReturnValue(state)
  document.dispatchEvent(new Event('visibilitychange'))
  await flushPromises()
}

function shown(): string {
  return text(document.body)
}

function told(): string {
  return text(byRole('status'))
}

function isDisabled(element: HTMLElement): boolean {
  return (element as HTMLButtonElement).disabled
}

function problem(line: number | null, column: string | null, message: string, role = 'register') {
  const file = project.files.find((one) => one.role === role)?.file ?? 'elsewhere.txt'
  return { role, file, line, column, message }
}

const wrongDate = problem(4, 'start', 'start is not a date, as in 2025-01-31')

function withProblems(...problems: object[]): void {
  bot.replies['POST api/check'] = () => [200, { problems, keptAside: false }]
  bot.replies['GET api/documents/register'] = () => [200, register]
}

describe('The files', () => {
  it('are each told as there or not in words', async () => {
    await opened()
    const files = [...byRole('list', 'Files').children].map(text)
    expect(files[0]).toBe('Register activities.tsv is there')
    expect(files[3]).toBe('Targets targets.tsv is not there')
  })

  it('without a register say which to make, and where its columns are told', async () => {
    bot.replies['GET api/project'] = () => [200, { ...projectEmpty, settingsProblem: null }]
    await opened()
    expect(shown()).toContain('save it as activities.tsv in the folder example-project')
    expect(byRole('link', 'Which columns the register has').getAttribute('href')).toMatch(
      /README\.md#the-register$/
    )
    expect(bot.count('POST api/check')).toBe(0)
    expect(allByRole('combobox', 'Year')).toEqual([])
    expect(allByRole('button', /^Count/)).toEqual([])
  })

  it('with an empty register say that it has no activities', async () => {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [] }]
    await opened()
    expect(shown()).toContain('The register has no activities yet')
    byRole('link', 'Which columns the register has')
  })
})

describe('The year', () => {
  async function yearOf(years: number[], reports: number[]): Promise<string> {
    bot.replies['GET api/project'] = () => [200, { ...project, years, reports }]
    await opened()
    return text(byRole('combobox', 'Year'))
  }

  it('is the newest without a report', async () => {
    expect(await yearOf([2023, 2024, 2025], [2025])).toBe('2024')
    expect(bot.bodies('POST api/check')).toEqual([{ year: 2024 }])
  })

  it('is the newest when each has a report', async () => {
    expect(await yearOf([2023, 2024], [2023, 2024])).toBe('2024')
  })

  it('that was picked stays when the project is read again, also after it was not offered', async () => {
    await opened()
    await choose('Year', '2024')
    expect(text(byRole('combobox', 'Year'))).toBe('2024')
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2026] }]
    await click(byRole('button', 'Check again'))
    expect(text(byRole('combobox', 'Year'))).toBe('2026')
    bot.replies['GET api/project'] = () => [200, project]
    await click(byRole('button', 'Check again'))
    expect(text(byRole('combobox', 'Year'))).toBe('2024')
  })

  it('stays the one shown when its report is made', async () => {
    await opened()
    bot.replies['GET api/project'] = () => [200, { ...project, reports: [2025] }]
    await click(byRole('button', 'Check again'))
    expect(text(byRole('combobox', 'Year'))).toBe('2025')
  })
})

describe('Problems', () => {
  it('are shown by file, at their rows alone', async () => {
    withProblems(wrongDate, problem(null, 'id', 'the header has no id column', 'programmes'))
    await opened()
    byRole('heading', '2 problems in the files')
    byRole('heading', '1 problem in activities.tsv')
    byRole('heading', '1 problem in programmes.tsv')
    expect(allByRole('table')).toHaveLength(1)
    const cells = allByRole('row').map((row) => [...row.children].map(text))
    expect(cells).toEqual([
      ['Line', 'activity', 'name', 'start', 'source', 'value'],
      ['4', 'contest', 'Example contest', '2025-04-01', 'accounts', 'signed-up.txt'],
      ['start is not a date, as in 2025-01-31', '']
    ])
    expect(allByRole('alert')).toEqual([])
  })

  it('stand below their cells, which they describe', async () => {
    withProblems(
      wrongDate,
      problem(4, 'activity', 'an activity has one name'),
      problem(4, null, 'the row is wrong')
    )
    await opened()
    const [, row, ...messages] = allByRole('row')
    const [line, activity, name, start] = row!.children
    expect(describedBy(line!)).toBe('the row is wrong')
    expect(describedBy(activity!)).toBe('an activity has one name')
    expect(name!.hasAttribute('aria-describedby')).toBe(false)
    expect(describedBy(start!)).toBe('start is not a date, as in 2025-01-31')
    expect(messages).toHaveLength(3)
    for (const message of messages) {
      const spans = [...message.children].map((cell) => (cell as HTMLTableCellElement).colSpan)
      expect(spans.reduce((sum, span) => sum + span, 0)).toBe(6)
    }
  })

  it('are in English for a screen reader, whatever the language of the page', async () => {
    withProblems(wrongDate, problem(null, null, 'the file cannot be read', 'targets'))
    setLanguage('uk')
    await opened()
    const english = [...document.querySelectorAll('main [lang=en]')].map(text)
    expect(english).toEqual([wrongDate.message, 'the file cannot be read'])
  })

  it('open to the whole table and back', async () => {
    withProblems(wrongDate)
    await opened()
    await click(byRole('button', 'Show the whole table'))
    expect(shown()).toContain('Example photos')
    await click(byRole('button', 'Show only the rows with problems'))
    expect(shown()).not.toContain('Example photos')
  })

  it('of a whole file, or of a line that its table lacks, stand above the table', async () => {
    withProblems(
      problem(null, 'end', 'no end column'),
      problem(1, null, 'the header has two columns of one name'),
      wrongDate
    )
    await opened()
    const list = byRole('list', '3 problems in activities.tsv')
    expect([...list.children].map(text)).toEqual([
      'Column end: no end column',
      'Line 1: the header has two columns of one name'
    ])
    expect(list.compareDocumentPosition(byRole('table'))).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
  })

  it('are told with their lines when the table cannot be had', async () => {
    withProblems(wrongDate)
    bot.replies['GET api/documents/register'] = () => [404, { why: 'there is no such table' }]
    await opened()
    expect(text(byRole('list', '1 problem in activities.tsv'))).toBe(
      `Line 4, column start: ${wrongDate.message}`
    )
    expect(allByRole('table')).toEqual([])
  })

  it('of the sample are shown for every role', async () => {
    withProblems(...checkProblems.problems, problem(null, null, 'it is odd', 'other'))
    await opened()
    byRole('heading', '1 problem in differences-before-20250601-120000.tsv')
    expect(shown()).toContain('This file is in the folder report-2025.')
    byRole('heading', '1 problem in списки/учасники.txt')
    byRole('heading', '1 problem in elsewhere.txt')
  })

  it('turn the count off, which says why', async () => {
    withProblems(wrongDate)
    await opened()
    const count = byRole('button', 'Count 2025')
    expect(isDisabled(count)).toBe(true)
    expect(describedBy(count)).toBe('The count can start once the problems are corrected.')
  })
})

describe('A check', () => {
  it('is made anew by the button, with the project read again', async () => {
    withProblems(wrongDate)
    await opened()
    bot.replies['POST api/check'] = () => [200, checkNone]
    await click(byRole('button', 'Check again'))
    expect(bot.count('POST api/check')).toBe(2)
    expect(bot.count('GET api/project')).toBe(2)
    expect(shown()).toContain('No problems in the files.')
    expect(isDisabled(byRole('button', 'Count 2025'))).toBe(false)
    expect(told()).toBe('No problems in the files.')
    expect(document.activeElement).toBe(byRole('button', 'Check again'))
  })

  it('is made anew for another year', async () => {
    await opened()
    await choose('Year', '2024')
    expect(bot.bodies('POST api/check')).toEqual([{ year: 2025 }, { year: 2024 }])
    byRole('button', 'Count 2024')
  })

  it('is made anew when the page is looked at again, and not when it is left', async () => {
    await opened()
    await visibility('hidden')
    expect(bot.count('POST api/check')).toBe(1)
    await visibility('visible')
    expect(bot.count('POST api/check')).toBe(2)
  })

  it('that ends after a newer one is dropped', async () => {
    const ends: ((reply: Awaited<Reply>) => void)[] = []
    bot.replies['POST api/check'] = () => new Promise((end) => ends.push(end))
    await opened()
    expect(describedBy(byRole('button', 'Count 2025'))).toBe(
      'The count can start once the files are checked.'
    )
    await choose('Year', '2024')
    ends[1]!([200, checkNone])
    await flushPromises()
    ends[0]!([200, checkProblems])
    await flushPromises()
    expect(shown()).toContain('No problems in the files.')
    expect(isDisabled(byRole('button', 'Count 2024'))).toBe(false)
  })

  it('that was asked for moves to the problems it found, one made by itself does not', async () => {
    withProblems(wrongDate)
    await opened()
    expect(document.activeElement).toBe(document.body)
    expect(told()).toBe('1 problem in the files')
    await click(byRole('button', 'Check again'))
    expect(document.activeElement).toBe(byRole('heading', '1 problem in the files'))
  })

  it('that was refused says why and turns the count off', async () => {
    bot.replies['POST api/check'] = () => [422, { why: 'the time zone is not one' }]
    await opened()
    expect(text(byRole('alert'))).toBe('The files could not be checked: the time zone is not one')
    expect(isDisabled(byRole('button', 'Count 2025'))).toBe(true)
  })

  it('says how to use a table that was kept aside, and not what it holds', async () => {
    bot.replies['POST api/check'] = () => [200, { problems: [], keptAside: true }]
    await opened()
    expect(shown()).toContain('rename the newest such file to differences.tsv')
    expect(shown()).toContain('report-2025/local')
    expect(shown()).not.toContain('decision')
  })
})

describe('The names of a list', () => {
  it('are asked for when the list is opened, and forgotten when it is closed', async () => {
    withProblems(wrongDate)
    bot.replies['GET api/names/signed-up.txt'] = () => [200, names]
    await opened()
    expect(bot.count('GET api/names/signed-up.txt')).toBe(0)
    const opener = byRole('button', 'signed-up.txt: show the names')
    await click(opener)
    const dialog = byRole('dialog', 'Names in signed-up.txt')
    expect(text(dialog)).toContain('ExampleUser')
    await click(byRole('button', 'Close'))
    expect(allByRole('dialog')).toEqual([])
    expect(document.body.innerHTML).not.toContain('ExampleUser')
    expect(document.activeElement).toBe(opener)
    await click(opener)
    expect(bot.count('GET api/names/signed-up.txt')).toBe(2)
  })

  it('open from a problem of the list, by the name that it has there', async () => {
    withProblems(...checkProblems.problems)
    bot.replies['GET api/names/списки/учасники.txt'] = () => [403, { why: 'it is elsewhere' }]
    await opened()
    await click(byRole('button', 'Show the names'))
    expect(text(byRole('dialog', 'Names in списки/учасники.txt'))).toContain(
      'The list could not be opened: it is elsewhere'
    )
  })
})

describe('The settings', () => {
  it('are changed in a dialog, after which the files are checked again', async () => {
    const changed = { ...project, settings: { zone: 'UTC', language: 'en' } }
    bot.replies['PUT api/project/settings'] = () => [200, changed]
    await opened()
    await click(byRole('button', 'Settings'))
    const zone = byRole('textbox', "Time zone of the register's days") as HTMLInputElement
    expect(zone.value).toBe('Europe/Paris')
    expect(text(byRole('combobox', 'Language of the report'))).toBe('Ukrainian')
    await new DOMWrapper(zone).setValue('UTC')
    await choose('Language of the report', 'English')
    await click(byRole('button', 'Save'))
    expect(bot.bodies('PUT api/project/settings')).toEqual([{ zone: 'UTC', language: 'en' }])
    expect(allByRole('dialog')).toEqual([])
    expect(bot.count('POST api/check')).toBe(2)
    expect(document.activeElement).toBe(byRole('button', 'Settings'))
  })

  it('that are refused stay in the dialog, with the reason', async () => {
    bot.replies['PUT api/project/settings'] = () => [422, { why: 'the time zone is not one' }]
    await opened()
    await click(byRole('button', 'Settings'))
    await click(byRole('button', 'Save'))
    expect(text(byRole('alert'))).toBe('The settings were not saved: the time zone is not one')
    byRole('dialog')
  })

  it('that the file does not hold are told once, with the way to mend it', async () => {
    const { settingsProblem } = projectEmpty
    bot.replies['GET api/project'] = () => [200, { ...project, settingsProblem }]
    bot.replies['POST api/check'] = () => [422, { why: settingsProblem }]
    await opened()
    expect(text(byRole('alert'))).toContain('Correct the file or remove it')
    await click(byRole('button', 'Open the settings'))
    byRole('dialog', 'Settings of the project')
  })
})

describe('Without a contact', () => {
  it('the page says how to set one in the place of the button', async () => {
    const { cannotCount } = projectEmpty
    bot.replies['GET api/project'] = () => [200, { ...project, cannotCount }]
    await opened()
    expect(shown()).toContain('export MEDIAWIKI4S_USER_AGENT="')
    expect(allByRole('button', /^Count/)).toEqual([])
    expect(allByRole('checkbox')).toEqual([])
    expect(bot.count('POST api/check')).toBe(1)
  })
})

describe('A count', () => {
  /** The page with a clock of the test's, so that a second passes when it says so. */
  async function openedAt(time = '2025-06-01T12:03:10Z'): Promise<void> {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'], now: new Date(time) })
    await opened()
  }

  async function aSecond(): Promise<void> {
    await vi.advanceTimersByTimeAsync(1000)
    await flushPromises()
  }

  function runs(view: object): void {
    bot.replies['GET api/runs/current'] = () => [200, view]
  }

  it('is started with the choices, each explained', async () => {
    bot.replies['POST api/runs'] = () => [202, runCounting]
    await openedAt()
    const keep = byRole('checkbox', 'Use kept answers') as HTMLInputElement
    const history = byRole('checkbox', 'Use the edit history files') as HTMLInputElement
    expect([keep.checked, history.checked]).toEqual([false, true])
    expect(describedBy(keep)).toContain('up to a day old are used anyway')
    runs(runCounting)
    await click(byRole('button', 'Count 2025'))
    expect(bot.bodies('POST api/runs')).toEqual([{ year: 2025, keep: false, history: true }])
    expect(document.activeElement).toBe(byRole('heading', 'Counting 2025'))
    expect(told()).toBe('Counting 2025')
    const count = byRole('button', 'Count 2025')
    expect(isDisabled(count)).toBe(true)
    expect(describedBy(count)).toContain('A count is running')
  })

  it('that did not start says why', async () => {
    bot.replies['POST api/runs'] = () => [409, { why: 'a count is running' }]
    await opened()
    await click(byRole('button', 'Count 2025'))
    expect(text(byRole('alert'))).toBe('The count did not start: a count is running')
  })

  it('shows what it does, for how long, and each activity', async () => {
    runs(runCounting)
    await openedAt()
    byRole('progressbar', 'Counting 2025')
    expect(shown()).toContain('3 minutes so far')
    expect(shown()).toContain('Downloading the edit history file example.tsv.bz2, 240 MB')
    expect([...byRole('list', 'Activities').children].map(text)).toEqual([
      'Example photos counted',
      'Example contest lists read',
      'Example training waiting'
    ])
  })

  it('is asked about each second only while it runs, and told only when its state changes', async () => {
    runs(runCounting)
    await openedAt()
    const before = told()
    await aSecond()
    await aSecond()
    expect(bot.count('GET api/runs/current')).toBe(3)
    expect(told()).toBe(before)
    runs({ ...runCounting, state: 'writing', step: null })
    await aSecond()
    expect(told()).toBe('Writing the report of 2025')
    runs({ ...runEnded, ended: 'done', activities: [], messages: [] })
    await aSecond()
    expect(told()).toBe('The count of 2025 is done.')
    await aSecond()
    await aSecond()
    expect(bot.count('GET api/runs/current')).toBe(5)
    // The reports there are have changed, and a refused count left problems to show.
    expect(bot.count('GET api/project')).toBe(2)
    expect(bot.count('POST api/check')).toBe(2)
  })

  it('is stopped by the button, until its report is written', async () => {
    runs(runCounting)
    const stopping = { ...runCounting, state: 'stopping' }
    bot.replies['POST api/runs/current/stop'] = () => [200, stopping]
    await openedAt()
    await click(byRole('button', 'Stop'))
    expect(bot.count('POST api/runs/current/stop')).toBe(1)
    expect(isDisabled(byRole('button', 'Stop'))).toBe(true)
    expect(document.activeElement).toBe(byRole('heading', 'Stopping the count of 2025'))
    runs({ ...runCounting, state: 'writing', step: null })
    await aSecond()
    const stop = byRole('button', 'Stop')
    expect(isDisabled(stop)).toBe(true)
    expect(describedBy(stop)).toContain('can no longer be stopped')
  })

  it('that ended incomplete says what failed, and leads to the results', async () => {
    runs(runEnded)
    await opened()
    expect(shown()).toContain('not everything was counted or written')
    expect([...byRole('list', 'Activities that were not counted').children].map(text)).toEqual([
      'Example contest not counted HttpError(503)'
    ])
    expect(allByRole('progressbar')).toEqual([])
    expect(allByRole('button', 'Stop')).toEqual([])
    const messages = byRole('list', 'What the bot said, in English')
    expect(messages.lang).toBe('en')
    expect(text(messages)).toBe(runEnded.messages[0])
    await click(byRole('link', 'See the results'))
    await vi.waitFor(() =>
      expect(byRole('tab', 'Results').getAttribute('aria-selected')).toBe('true')
    )
  })

  it.each([
    ['done', 'The count of 2025 is done.', true],
    ['refused', 'because the files had problems', false],
    ['no-history', 'the edit history files could not be had or read', false],
    ['stopped', 'The count of 2025 was stopped.', false],
    ['failed', 'broke off because of an error', false]
  ])('that ended as %s says so', async (ended, message, results) => {
    runs({ ...runEnded, ended, activities: [], messages: [] })
    await opened()
    expect(shown()).toContain(message)
    expect(allByRole('link', 'See the results')).toHaveLength(results ? 1 : 0)
    // It ended before the page was opened, so it is no news.
    expect(told()).not.toContain('2025')
  })

  it('whose bot is gone is asked about no more, and the page says what to do', async () => {
    runs(runCounting)
    await openedAt()
    bot.running = false
    await aSecond()
    const asked = bot.asked.length
    await aSecond()
    await aSecond()
    expect(bot.asked).toHaveLength(asked)
    expect(text(byRole('alert'))).toContain('The bot is not running. Start it again')
    expect(allByRole('progressbar')).toEqual([])
    bot.running = true
    await visibility('visible')
    expect(allByRole('alert')).toEqual([])
    byRole('progressbar', 'Counting 2025')
    await aSecond()
    expect(bot.asked.length).toBeGreaterThan(asked + 3)
  })

  it('is asked about no more once the page is closed', async () => {
    runs(runCounting)
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const page = mount(App, { attachTo: document.body })
    await flushPromises()
    page.unmount()
    await nextTick()
    await aSecond()
    expect(bot.count('GET api/runs/current')).toBe(1)
  })

  it('is told in Ukrainian with the forms of its numbers', async () => {
    runs(runCounting)
    setLanguage('uk')
    await openedAt('2025-06-01T12:05:00Z')
    expect(shown()).toContain('триває 5 хвилин')
    expect(shown()).toContain('240 МБ')
  })
})

it('An idle bot shows no count', async () => {
  bot.replies['GET api/runs/current'] = () => [200, runIdle]
  await opened()
  expect(allByRole('heading', /count/i)).toEqual([])
})
