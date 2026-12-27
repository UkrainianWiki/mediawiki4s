import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'

import App from '../App.vue'
import checkNone from '../api/samples/check-none.json'
import checkNotUsed from '../api/samples/check-not-used.json'
import checkProblems from '../api/samples/check-problems.json'
import decisions from '../api/samples/decisions.json'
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

/** What watches the size of each element, which jsdom does not lay out. */
const sizes = new Map<Element, () => void>()

class Sizes implements ResizeObserver {
  constructor(private readonly changed: () => void) {}

  observe(element: Element): void {
    sizes.set(element, this.changed)
  }

  unobserve(element: Element): void {
    sizes.delete(element)
  }

  disconnect(): void {}
}

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#check')
  setLanguage('en')
  bot = new FakeBot()
  sizes.clear()
  vi.stubGlobal('ResizeObserver', Sizes)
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

/** What stands in `element` as English, in the page of another language. */
function english(element: Element): string[] {
  return [...element.querySelectorAll('[lang=en]')].map(text)
}

function isDisabled(element: HTMLElement): boolean {
  return (element as HTMLButtonElement).disabled
}

function problem(line: number | null, column: string | null, message: string, role = 'register') {
  const file = project.files.find((one) => one.role === role)?.file ?? 'elsewhere.txt'
  return { role, file, folder: null, line, column, message }
}

const wrongDate = problem(4, 'start', 'start is not a date, as in 2025-01-31')

function withProblems(...problems: object[]): void {
  bot.replies['POST api/check'] = () => [200, { ...checkNone, problems }]
  bot.replies['GET api/documents/register'] = () => [200, register]
}

describe('The files', () => {
  it('are each told as there or not in words', async () => {
    await opened()
    const files = [...byRole('list', 'Files').children].map(text)
    expect(files[0]).toBe('Register activities.tsv is there')
    expect(files[3]).toBe('Targets targets.tsv is not there')
  })

  it('without a register ask first whether the folder is the right one, then say what to make', async () => {
    bot.replies['GET api/project'] = () => [200, { ...projectEmpty, settingsProblem: null }]
    await opened()
    const words = shown()
    expect(words).toContain('Is “example-project” the folder of your project?')
    expect(words).toContain('with the right folder: java -jar mediawiki4s-metrics.jar ui {folder}')
    expect(words).toContain('save it there as activities.tsv')
    expect(words.indexOf('the right folder')).toBeLessThan(words.indexOf('save it there'))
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
    expect(english(byRole('main'))).toEqual([wrongDate.message, 'the file cannot be read'])
  })

  it('that a narrow table would hide name their columns at its left edge', async () => {
    const table = vi.spyOn(Element.prototype, 'scrollWidth', 'get').mockReturnValue(900)
    vi.spyOn(Element.prototype, 'clientWidth', 'get').mockReturnValue(360)
    withProblems(wrongDate, problem(4, null, 'the row is wrong'))
    await opened()
    const spans = () =>
      allByRole('row')
        .slice(2)
        .map((row) => [...row.children].map((cell) => (cell as HTMLTableCellElement).colSpan))
    const messages = () => allByRole('row').slice(2).map(text)
    expect(spans()).toEqual([[6], [6]])
    expect(messages()).toEqual(['the row is wrong', `Column start: ${wrongDate.message}`])
    expect(describedBy(allByRole('row')[1]!.children[3]!)).toBe(wrongDate.message)
    table.mockReturnValue(1200)
    vi.spyOn(Element.prototype, 'clientWidth', 'get').mockReturnValue(1200)
    sizes.get(byRole('region', '2 problems in activities.tsv'))!()
    await flushPromises()
    expect(messages()).toEqual(['the row is wrong', wrongDate.message])
    expect(spans()[1]).toEqual([4, 2])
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
    expect(shown()).toContain('This file is in the folder report-2025/local.')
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

  it('that a newer one overtook is not told and moves nothing', async () => {
    withProblems(wrongDate)
    await opened()
    const ends: ((reply: Awaited<Reply>) => void)[] = []
    bot.replies['POST api/check'] = () => new Promise((end) => ends.push(end))
    const again = byRole('button', 'Check again')
    await click(again)
    await visibility('visible')
    ends[0]!([200, checkProblems])
    await flushPromises()
    expect(told()).toBe('')
    expect(document.activeElement).toBe(again)
    ends[1]!([200, checkNone])
    await flushPromises()
    expect(told()).toBe('No problems in the files.')
    expect(document.activeElement).toBe(again)
  })

  it('that no bot answers neither tells nor shows what an earlier one found', async () => {
    withProblems(wrongDate)
    await opened()
    bot.running = false
    const again = byRole('button', 'Check again')
    await click(again)
    expect(text(byRole('alert'))).toContain('The bot is not running')
    expect(told()).toBe('')
    expect(shown()).not.toContain('1 problem')
    expect(document.activeElement).toBe(again)
    bot.running = true
    await click(again)
    expect(told()).toBe('1 problem in the files')
    expect(document.activeElement).toBe(byRole('heading', '1 problem in the files'))
  })

  it('of a year picked while the bot was gone is made once it answers', async () => {
    bot.replies['PUT api/project/settings'] = () => [422, { why: 'the time zone is not one' }]
    await opened()
    bot.running = false
    await choose('Year', '2024')
    bot.running = true
    await click(byRole('button', 'Settings'))
    await click(byRole('button', 'Save'))
    expect(bot.bodies('POST api/check')).toEqual([{ year: 2025 }, { year: 2024 }, { year: 2024 }])
    await click(byRole('button', 'Cancel'))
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

  it('offers to take back a table that was kept aside, and does not claim to know what it holds', async () => {
    bot.replies['POST api/check'] = () => [200, { ...checkNone, keptAside: true }]
    bot.replies['POST api/reports/2025/decisions/restore'] = () => {
      bot.replies['POST api/check'] = () => [200, checkNone]
      return [200, decisions]
    }
    await opened()
    expect(shown()).toContain('the file with your decisions, if you made any')
    expect(shown()).toContain('report-2025/local')
    await click(byRole('button', 'Take the decisions back'))
    expect(allByRole('button', 'Take the decisions back')).toEqual([])
    expect(told()).toBe('The decisions are back. No problems in the files.')
    expect(document.activeElement).not.toBe(document.body)
  })

  it('says nothing of a table that is back once another year is chosen', async () => {
    bot.replies['POST api/check'] = () => [200, { ...checkNone, keptAside: true }]
    let end = (): void => undefined
    bot.replies['POST api/reports/2025/decisions/restore'] = () =>
      new Promise((resolve) => (end = () => resolve([200, decisions])))
    await opened()
    await click(byRole('button', 'Take the decisions back'))
    await choose('Year', '2024')
    end()
    await flushPromises()
    expect(told()).not.toContain('The decisions are back')
  })

  it('says why a table that was kept aside could not be taken back', async () => {
    bot.replies['POST api/check'] = () => [200, { ...checkNone, keptAside: true }]
    bot.replies['POST api/reports/2025/decisions/restore'] = () => [409, { why: 'a count runs' }]
    await opened()
    await click(byRole('button', 'Take the decisions back'))
    expect(text(byRole('alert'))).toBe('The decisions could not be taken back: a count runs')
    byRole('button', 'Take the decisions back')
  })

  it('warns of files that are not used until another is there, and lets a count start', async () => {
    bot.replies['POST api/check'] = () => [200, checkNotUsed]
    await opened()
    expect(shown()).toContain('No problems in the files.')
    expect(shown()).toContain(
      'programmes.tsv and targets.tsv are neither used nor checked until the folder also has ' +
        'directions.tsv. Until then the bot counts the activities alone and writes no report of the ' +
        'year.'
    )
    expect(isDisabled(byRole('button', 'Count 2025'))).toBe(false)
  })

  it('warns of targets alone, which need both other files', async () => {
    const notUsed = { files: ['targets.tsv'], missing: ['programmes.tsv', 'directions.tsv'] }
    bot.replies['POST api/check'] = () => [200, { ...checkNone, notUsed }]
    setLanguage('uk')
    await opened()
    expect(shown()).toContain(
      'targets.tsv не використовується й не перевіряється, доки в теці немає також ' +
        'programmes.tsv і directions.tsv.'
    )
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

  it('that no bot gives say so, and the focus goes where the next step is', async () => {
    withProblems(wrongDate)
    await opened()
    bot.running = false
    await click(byRole('button', 'signed-up.txt: show the names'))
    expect(text(byRole('dialog', 'Names in signed-up.txt'))).toContain('The bot is not running')
    await click(byRole('button', 'Close'))
    expect(document.activeElement).toBe(byRole('button', 'Check again'))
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
    const changed = { ...project, settings: { ...project.settings, zone: 'UTC', language: 'en' } }
    bot.replies['PUT api/project/settings'] = () => [200, changed]
    await opened()
    await click(byRole('button', 'Settings'))
    const zone = byRole('textbox', "Time zone of the register's days") as HTMLInputElement
    expect(zone.value).toBe('Europe/Paris')
    expect(text(byRole('combobox', 'Language of the report'))).toBe('Ukrainian')
    await new DOMWrapper(zone).setValue('UTC')
    await choose('Language of the report', 'English')
    await click(byRole('button', 'Save'))
    expect(bot.bodies('PUT api/project/settings')).toEqual([
      { zone: 'UTC', language: 'en', links: project.settings.links }
    ])
    expect(allByRole('dialog')).toEqual([])
    expect(bot.count('POST api/check')).toBe(2)
    expect(document.activeElement).toBe(byRole('button', 'Settings'))
  })

  describe('take addresses', () => {
    const grant = 'Address of the grant request'
    const wrong = 'This is not an address of a page. It begins with https://'

    function field(name: string): HTMLInputElement {
      return byRole('textbox', name) as HTMLInputElement
    }

    async function type(name: string, value: string): Promise<void> {
      await new DOMWrapper(field(name)).setValue(value)
    }

    function sent(): unknown[] {
      return bot
        .bodies('PUT api/project/settings')
        .map((body) => (body as typeof project.settings).links)
    }

    beforeEach(() => {
      bot.replies['PUT api/project/settings'] = () => [200, project]
    })

    it('of the grant request, and of the report of each year', async () => {
      const links = { ...project.settings.links, reports: { 2019: 'https://example.org/2019' } }
      const settings = { ...project.settings, links }
      bot.replies['GET api/project'] = () => [
        200,
        { ...project, years: [2025, 2026], reports: [2024], settings }
      ]
      await opened()
      await click(byRole('button', 'Settings'))
      expect(field(grant).value).toBe('https://example.org/grant')
      const years = allByRole('textbox', /^Address of the report of/).map(
        (one) => (one as HTMLInputElement).labels![0]!.textContent!.match(/\d+/)![0]
      )
      expect(years).toEqual(['2026', '2025', '2024', '2019'])
      expect(field('Address of the report of 2019').value).toBe('https://example.org/2019')
      await type(grant, ' https://example.org/new ')
      await type('Address of the report of 2019', '')
      await type('Address of the report of 2025', 'https://example.org/2025')
      await click(byRole('button', 'Save'))
      expect(sent()).toEqual([
        { grant: 'https://example.org/new', reports: { 2025: 'https://example.org/2025' } }
      ])
    })

    it('and none of them is needed', async () => {
      await opened()
      await click(byRole('button', 'Settings'))
      await type(grant, ' ')
      await type('Address of the report of 2025', '')
      await click(byRole('button', 'Save'))
      expect(sent()).toEqual([{ grant: null, reports: {} }])
    })

    it('but nothing else, which is told beside its field', async () => {
      await opened()
      await click(byRole('button', 'Settings'))
      const report = 'Address of the report of 2025'
      await type(report, 'http://example.org/report')
      expect(text(byRole('dialog'))).not.toContain(wrong)
      await click(byRole('button', 'Save'))
      expect(sent()).toEqual([])
      expect(document.activeElement).toBe(field(report))
      expect(field(report).getAttribute('aria-invalid')).toBe('true')
      expect(describedBy(field(report))).toContain(wrong)
      expect(field(grant).getAttribute('aria-invalid')).not.toBe('true')
      expect(describedBy(field(grant))).not.toContain(wrong)
      await type(report, 'https://example.org/report')
      expect(text(byRole('dialog'))).not.toContain(wrong)
      await click(byRole('button', 'Save'))
      expect(sent()).toHaveLength(1)
    })

    it('and show at once one in the file that is wrong', async () => {
      const links = { grant: 'http://example.org', reports: {} }
      const settings = { ...project.settings, links }
      bot.replies['GET api/project'] = () => [200, { ...project, settings }]
      await opened()
      await click(byRole('button', 'Settings'))
      expect(field(grant).value).toBe('http://example.org')
      expect(describedBy(field(grant))).toContain(wrong)
    })
  })

  it('that are refused stay in the dialog, with the reason', async () => {
    bot.replies['PUT api/project/settings'] = () => [422, { why: 'the time zone is not one' }]
    await opened()
    await click(byRole('button', 'Settings'))
    await click(byRole('button', 'Save'))
    expect(text(byRole('alert'))).toBe('The settings were not saved: the time zone is not one')
    byRole('dialog')
  })

  it('that the file does not hold are told once, with what to do', async () => {
    const { settingsProblem } = projectEmpty
    bot.replies['GET api/project'] = () => [200, { ...project, settingsProblem }]
    bot.replies['POST api/check'] = () => [422, { why: settingsProblem }]
    await opened()
    expect(text(byRole('alert'))).toContain('Correct the file or remove it')
    // They cannot be saved before that.
    expect([...byRole('alert').querySelectorAll('button')]).toEqual([])
  })
})

describe('A reason of the bot', () => {
  const why = 'the bot has its reasons'

  beforeEach(() => setLanguage('uk'))

  it('is in English for a screen reader where the project was not opened', async () => {
    bot.replies['GET api/project'] = () => [500, { why }]
    await opened()
    expect(text(byRole('alert'))).toBe(`Не вдалося відкрити проєкт: ${why}`)
    expect(english(byRole('alert'))).toEqual([why])
  })

  it('is so where the files were not checked and the count not started', async () => {
    await opened()
    bot.replies['POST api/runs'] = () => [422, { why }]
    await click(byRole('button', 'Підрахувати 2025 рік'))
    expect(text(byRole('alert'))).toBe(`Підрахунок не почався: ${why}`)
    expect(english(byRole('alert'))).toEqual([why])
    bot.replies['POST api/check'] = () => [422, { why }]
    await click(byRole('button', 'Перевірити ще раз'))
    expect(text(byRole('alert'))).toBe(`Не вдалося перевірити файли: ${why}`)
    expect(english(byRole('alert'))).toEqual([why])
  })

  it('is so in the dialogs', async () => {
    withProblems(wrongDate)
    bot.replies['GET api/names/signed-up.txt'] = () => [403, { why }]
    bot.replies['PUT api/project/settings'] = () => [422, { why }]
    await opened()
    await click(byRole('button', 'signed-up.txt: показати імена'))
    expect(text(byRole('alert'))).toBe(`Не вдалося відкрити список: ${why}`)
    expect(english(byRole('alert'))).toEqual([why])
    await click(byRole('button', 'Закрити'))
    await click(byRole('button', 'Налаштування'))
    await click(byRole('button', 'Зберегти'))
    expect(text(byRole('alert'))).toBe(`Налаштування не збережено: ${why}`)
    expect(english(byRole('alert'))).toEqual([why])
  })
})

describe('Without a contact', () => {
  it('the page says how to set one in the place of the button', async () => {
    const { cannotCount } = projectEmpty
    bot.replies['GET api/project'] = () => [200, { ...project, cannotCount }]
    await opened()
    const commands = [...document.querySelectorAll('pre')]
    const contact = '"{tool}/{version} ({contact page or address})"'
    expect(commands.map((one) => [text(one.previousElementSibling!), text(one)])).toEqual([
      ['On a Mac or Linux:', `export MEDIAWIKI4S_USER_AGENT=${contact}`],
      ['On Windows:', `$env:MEDIAWIKI4S_USER_AGENT = ${contact}`]
    ])
    expect(shown()).toContain('MEDIAWIKI4S_USER_AGENT is set')
    expect(shown()).toContain('remove it')
    expect(allByRole('button', /^Count/)).toEqual([])
    expect(allByRole('checkbox')).toEqual([])
    expect(bot.count('POST api/check')).toBe(1)
  })
})

describe('The targets of a count', () => {
  const start = 'POST api/runs'

  function withTargets(...targetYears: number[]): void {
    bot.replies['POST api/check'] = () => [200, { ...checkNone, targetYears }]
    bot.replies[start] = () => [202, runCounting]
  }

  /** What can be chosen in `list`, which is open. */
  function options(list: Element): string[] {
    const menu = document.getElementById(list.getAttribute('aria-controls')!)!
    return [...menu.querySelectorAll('[role="option"]')].map(text)
  }

  async function counted(): Promise<unknown> {
    await click(byRole('button', /^Count 20/))
    return bot.bodies(start).at(-1)
  }

  it('are those of the year, without a choice when there are no others', async () => {
    withTargets(2025)
    await opened()
    expect(shown()).toContain('Targets: of 2025')
    expect(allByRole('combobox', 'Targets')).toEqual([])
    expect(await counted()).toEqual({ year: 2025, keep: false, history: true })
  })

  it('are those of the year until others are chosen, with the years that have some', async () => {
    withTargets(2024, 2025, 2026)
    await opened()
    const list = byRole('combobox', 'Targets')
    expect(text(list)).toBe('of 2025')
    expect(shown()).toContain('Years with targets in targets.tsv: 2024, 2025, and 2026')
    await click(list)
    expect(options(list)).toEqual(['of 2024', 'of 2025', 'of 2026'])
    await click(list)
    expect(await counted()).toEqual({ year: 2025, keep: false, history: true })
  })

  it('are of another year only when a person chooses it', async () => {
    withTargets(2025, 2026)
    await opened()
    await choose('Targets', 'of 2026')
    expect(await counted()).toEqual({ year: 2025, keep: false, history: true, targetsOf: 2026 })
  })

  it('are none for a year without them, until those of another are chosen', async () => {
    withTargets(2026)
    await opened()
    const list = byRole('combobox', '2025 has no targets')
    expect(text(list)).toBe('Do not compare')
    await click(list)
    expect(options(list)).toEqual(['Do not compare', 'Compare with those of 2026'])
    await click(list)
    await choose('2025 has no targets', 'Compare with those of 2026')
    expect(await counted()).toEqual({ year: 2025, keep: false, history: true, targetsOf: 2026 })
  })

  it('are not compared when none are chosen', async () => {
    withTargets(2026)
    await opened()
    expect(await counted()).toEqual({ year: 2025, keep: false, history: true })
  })

  it('are not spoken of when no year has any', async () => {
    await opened()
    expect(shown()).not.toContain('Targets: of')
    expect(shown()).not.toContain('has no targets')
  })

  it('are chosen for each year by itself, and anew when the chosen ones are gone', async () => {
    withTargets(2023, 2026)
    await opened()
    const chosen = 'Compare with those of 2026'
    await choose('2025 has no targets', chosen)
    await choose('Year', '2024')
    expect(text(byRole('combobox', '2024 has no targets'))).toBe('Do not compare')
    await choose('2024 has no targets', chosen)
    await choose('Year', '2025')
    expect(text(byRole('combobox', '2025 has no targets'))).toBe(chosen)
    await choose('Year', '2024')
    expect(text(byRole('combobox', '2024 has no targets'))).toBe(chosen)
    withTargets(2023)
    await click(byRole('button', 'Check again'))
    expect(text(byRole('combobox', '2024 has no targets'))).toBe('Do not compare')
    expect(await counted()).toEqual({ year: 2024, keep: false, history: true })
  })

  it('are told in Ukrainian too', async () => {
    withTargets(2026)
    setLanguage('uk')
    await opened()
    await choose('На 2025 рік цілей немає', 'Порівняти з цілями 2026 року')
    withTargets(2025)
    await click(byRole('button', 'Перевірити ще раз'))
    expect(shown()).toContain('Цілі: 2025 року')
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

  /** Stops a count that has something counted, of which a person is asked. */
  async function stopAnyway(): Promise<void> {
    await click(byRole('button', 'Stop'))
    const buttons = [...byRole('dialog').querySelectorAll<HTMLElement>('button')]
    await click(buttons.find((one) => text(one) === 'Stop')!)
  }

  it.each([
    [false, 'hundreds of megabytes', 'MEDIAWIKI4S_DUMPS'],
    [true, 'MEDIAWIKI4S_DUMPS', 'hundreds of megabytes']
  ])('tells of its history files what is true with a folder: %s', async (fromFolder, told, not) => {
    bot.replies['GET api/project'] = () => [200, { ...project, fromFolder }]
    await openedAt()
    const help = describedBy(byRole('checkbox', 'Use the edit history files'))
    expect(help).toContain(told)
    expect(help).not.toContain(not)
  })

  it('is started with the choices, each explained', async () => {
    bot.replies['POST api/runs'] = () => [202, runCounting]
    await openedAt()
    const keep = byRole('checkbox', 'Use saved answers, however old') as HTMLInputElement
    const history = byRole('checkbox', 'Use the edit history files') as HTMLInputElement
    expect([keep.checked, history.checked]).toEqual([false, true])
    expect(describedBy(keep)).toContain('answers older than a day are asked for again')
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

  it('is started once by two clicks', async () => {
    const starts: ((reply: Awaited<Reply>) => void)[] = []
    bot.replies['POST api/runs'] = () => new Promise((start) => starts.push(start))
    await openedAt()
    const button = byRole('button', 'Count 2025')
    await click(button)
    await click(button)
    runs(runCounting)
    for (const start of starts) start([202, runCounting])
    await flushPromises()
    expect(bot.count('POST api/runs')).toBe(1)
    expect(allByRole('alert')).toEqual([])
    byRole('progressbar', 'Counting 2025')
  })

  it('that another tab runs is shown in the place of why this one did not start', async () => {
    await openedAt()
    runs(runCounting)
    bot.replies['POST api/runs'] = () => [409, { why: 'a count is running' }]
    await click(byRole('button', 'Count 2025'))
    expect(allByRole('alert')).toEqual([])
    byRole('progressbar', 'Counting 2025')
  })

  it('that did not start is told of until the next step', async () => {
    const refused: Reply = [409, { why: 'something is being saved' }]
    bot.replies['POST api/runs'] = () => refused
    await openedAt()
    const failed = async () => {
      await click(byRole('button', /^Count/))
      expect(text(byRole('alert'))).toContain('something is being saved')
    }
    await failed()
    await click(byRole('button', 'Check again'))
    expect(allByRole('alert')).toEqual([])
    await failed()
    await choose('Year', '2024')
    expect(allByRole('alert')).toEqual([])
    await failed()
    bot.replies['POST api/runs'] = () => new Promise(() => undefined)
    await click(byRole('button', 'Count 2024'))
    expect(allByRole('alert')).toEqual([])
  })

  it('that no bot starts leaves the focus where the next step is', async () => {
    await openedAt()
    bot.running = false
    await click(byRole('button', 'Count 2025'))
    expect(allByRole('button', /^Count/)).toEqual([])
    expect(document.activeElement).toBe(byRole('button', 'Check again'))
  })

  it('that no bot stops leaves the focus where the next step is', async () => {
    runs(runCounting)
    await openedAt()
    bot.running = false
    await stopAnyway()
    expect(allByRole('button', 'Stop')).toEqual([])
    expect(document.activeElement).toBe(byRole('button', 'Check again'))
  })

  it('keeps the focus on what a person uses, unless that goes', async () => {
    runs(runCounting)
    await openedAt()
    const settings = byRole('button', 'Settings')
    settings.focus()
    runs({ ...runCounting, state: 'writing', step: null })
    await aSecond()
    runs({ ...runEnded, ended: 'done', written: true })
    await aSecond()
    expect(document.activeElement).toBe(settings)
  })

  it('that ends while its button to stop has the focus gives it to the heading', async () => {
    runs(runCounting)
    await openedAt()
    byRole('button', 'Stop').focus()
    await aSecond()
    expect(document.activeElement).toBe(byRole('button', 'Stop'))
    runs({ ...runEnded, ended: 'done', written: true })
    await aSecond()
    expect(document.activeElement).toBe(byRole('heading', 'Count of 2025'))
  })

  it('that ended as it was to be stopped gives the focus to the heading', async () => {
    runs(runCounting)
    await openedAt()
    bot.replies['POST api/runs/current/stop'] = () => [409, { why: 'no count is running' }]
    runs({ ...runEnded, ended: 'done', written: true })
    await stopAnyway()
    expect(document.activeElement).toBe(byRole('heading', 'Count of 2025'))
  })

  it.each([
    ['failed', false],
    ['refused', false],
    ['no-history', false],
    ['no-replicas', false],
    ['incomplete', false],
    ['incomplete', true],
    ['stopped', false]
  ])('that ends as %s, its report written: %s, is told once', async (ended, written) => {
    runs(runCounting)
    await openedAt()
    runs({ ...runEnded, ended, written })
    await aSecond()
    const alerts = allByRole('alert').length
    expect(alerts + (told().includes('of 2025') ? 1 : 0)).toBe(1)
  })

  function items(list: string): string[] {
    return [...byRole('list', list).children].map(text)
  }

  it('shows what it does, for how long, and each activity', async () => {
    runs(runCounting)
    await openedAt()
    byRole('progressbar', 'Counting 2025')
    expect(shown()).toContain('3 minutes so far')
    expect(allByRole('heading').map(text).slice(-3)).toEqual([
      'Content 1 of 4 counted',
      'Contests and campaigns 1 of 3 counted',
      'Training 0 of 1 counted'
    ])
    expect(items('Contests and campaigns 1 of 3 counted')).toEqual([
      'Example photos counted incomplete, so far Editors: 100 · New editors: not known · Files: 400',
      'Example contest to be counted Waiting for the edit history of uk.wikipedia, 60% read. ' +
        'Found: 1,240 articles, 35 people signed up. ' +
        'Still to be looked for: edits with #ExampleWeek, proofread pages of uk.wikisource',
      'Example monuments counting Later Skip Photos and their authors: 31,500 of about 82,000, about 40 minutes left ' +
        'Finding its articles, photos and people: 82,000 done ' +
        'Photos and their authors: 31,500 of about 82,000, about 40 minutes left Checking the participants'
    ])
    expect(items('Training 0 of 1 counted')).toEqual([
      'Example training waiting Later Skip Waiting for Example monuments (the same wiki)'
    ])
  })

  it('shows its step, its percentage and about how long is left', async () => {
    runs(runCounting)
    await openedAt()
    const bar = byRole('progressbar', 'Counting 2025')
    expect([bar.getAttribute('aria-valuenow'), bar.getAttribute('aria-valuemax')]).toEqual([
      '45',
      '100'
    ])
    expect(shown()).toContain('3 minutes so far, about 15 minutes left')
    expect(shown()).toContain('about 45%')
    expect(shown()).toContain('Step 2 of 4: reading and counting the activities, 1 of 4 done')
    expect(document.title).toBe('45% · example-project')
    const progress = { ...runCounting.progress, stage: 'later', unit: 'percent', done: 60, of: 100 }
    runs({ ...runCounting, progress })
    await aSecond()
    expect(shown()).toContain("Step 3 of 4: checking who kept editing, 60%")
    runs({ ...runEnded, activities: [], messages: [] })
    await aSecond()
    expect(document.title).toBe('example-project')
  })

  it.each([
    [59, 'less than a minute left'],
    [60, 'about 1 minute left'],
    [440, 'about 7 minutes left'],
    [620, 'about 10 minutes left'],
    [800, 'about 15 minutes left'],
    [4400, 'about 75 minutes left']
  ])('with %d seconds left rounds them', async (secondsLeft, words) => {
    runs({ ...runCounting, progress: { ...runCounting.progress, secondsLeft } })
    await openedAt()
    expect(shown()).toContain(`3 minutes so far, ${words}`)
  })

  it('says at least how long is left while only a long list tells it', async () => {
    runs({ ...runCounting, progress: { ...runCounting.progress, secondsLeft: 2400, atLeast: true } })
    await openedAt()
    expect(shown()).toContain('3 minutes so far, at least about 40 minutes left')
  })

  it('says nothing of the time left while it is not known, nor of steps before there are any', async () => {
    const progress = { ...runCounting.progress, secondsLeft: null }
    runs({ ...runCounting, activities: [], progress })
    await openedAt()
    expect(shown()).toContain('3 minutes so far')
    expect(shown()).not.toContain('left')
    runs({ ...runCounting, progress: null })
    await aSecond()
    expect(shown()).not.toContain('Step ')
    expect(byRole('progressbar', 'Counting 2025').hasAttribute('aria-valuenow')).toBe(false)
    expect(document.title).toBe('example-project')
  })

  it('says what is waited for before there are any steps, without the details', async () => {
    const step = { kind: 'user-pages', file: null, size: null }
    runs({ ...runCounting, activities: [], programmes: [], progress: null, step })
    await openedAt()
    expect(shown()).toContain('Asking the wikis what they call their user pages')
    expect(allByRole('button', 'Details')).toEqual([])
    byRole('button', 'Stop')
    setLanguage('uk')
    await nextTick()
    expect(shown()).toContain('З’ясовується, як вікі називають сторінки користувачів')
  })

  it('refused for decisions that the check cannot find says what to do', async () => {
    const why = 'decisions.tsv: two rows on photos and new decide differently'
    const messages = [why]
    runs({ ...runCounting, state: 'ended', step: null, progress: null, ended: 'decisions-differ', messages })
    await opened()
    expect(shown()).toContain('some of your decisions contradict each other')
    expect(shown()).toContain(why)
    expect(shown()).not.toContain('shows the problems')
    setLanguage('uk')
    await nextTick()
    expect(shown()).toContain('деякі ваші рішення суперечать одне одному')
  })

  it('tells a screen reader of another step, and of no percentage', async () => {
    runs(runCounting)
    await openedAt()
    const before = told()
    runs({ ...runCounting, progress: { ...runCounting.progress, percent: 46, done: 3 } })
    await aSecond()
    expect(told()).toBe(before)
    runs({ ...runCounting, progress: { ...runCounting.progress, stage: 'later' } })
    await aSecond()
    expect(told()).toBe('Step 3 of 4: checking who kept editing')
  })

  it('tells of files, versions and sizes only in the details, which are closed at first', async () => {
    const step = { kind: 'download', file: 'example.tsv.bz2', size: 240_000_000 }
    runs({ ...runCounting, step, progress: { ...runCounting.progress, pass: null } })
    await openedAt()
    expect(shown()).not.toContain('example.tsv.bz2')
    expect(shown()).not.toContain('MB')
    await click(byRole('button', 'Details'))
    expect(shown()).toContain('Downloading the edit history file example.tsv.bz2, 240 MB')
  })

  it('tells of the edit history that is being read in the details', async () => {
    runs(runCounting)
    await openedAt()
    await click(byRole('button', 'Details'))
    expect(shown()).toContain('Reading the edit history of uk.wikipedia: 60%')
    runs({ ...runCounting, progress: { ...runCounting.progress, pass: null } })
    await aSecond()
    expect(shown()).toContain('Reading and counting the activities')
    expect(shown()).not.toContain('Reading the edit history of')
  })

  it('tells what each activity is at: its lists, the edit history or the counting', async () => {
    const [, contest, monuments] = runCounting.activities
    const row = () => text(document.querySelector('.activity')!)
    const shows = async (activity: object) => {
      runs({ ...runCounting, programmes: [], activities: [activity] })
      await aSecond()
      return row()
    }
    runs(runCounting)
    await openedAt()
    expect(await shows({ ...monuments!, state: 'reading' })).toMatch(
      /^Example monuments reading its lists Later Skip Photos and their authors: 31,500/
    )
    const waiting = { ...contest!, history: { wikis: ['uk.wikipedia', 'uk.wikiquote'], percent: null } }
    expect(await shows(waiting)).toMatch(
      /^Example contest to be counted Waiting for the edit history of uk.wikipedia, uk.wikiquote. Found: /
    )
    expect(await shows({ ...contest!, history: null })).toMatch(
      /^Example contest to be counted Found: /
    )
    const blocked = { ...contest!, history: null, waitsFor: 'monuments' }
    expect(await shows(blocked)).toMatch(/^Example contest to be counted Found: /)
    runs({ ...runCounting, activities: [blocked, monuments!], programmes: [] })
    await aSecond()
    expect(row()).toMatch(
      /^Example contest to be counted Waiting for “?Example monuments”? \(the same wiki\)\.? Found: /
    )
    const nothingYet = { ...contest!.listed!, articles: 0, signedUp: 0, hashtags: [], proofread: [] }
    expect(await shows({ ...contest!, listed: nothingYet })).toBe(
      'Example contest to be counted Waiting for the edit history of uk.wikipedia, 60% read'
    )
    setLanguage('uk')
    await shows(contest!)
    expect(shown()).toContain('Чекає на історію редагувань uk.wikipedia, прочитано 60%')
  })

  it('opens an activity of many pages by itself, unless a person closed it', async () => {
    const [monuments] = runCounting.activities.filter((one) => one.id === 'monuments')
    const files = (of: number) => [
      { step: 'files', done: 10, of, state: 'doing', rows: null, secondsLeft: null }
    ]
    const view = (of: number) => ({
      ...runCounting,
      activities: [{ ...monuments!, steps: files(of) }]
    })
    const isOpen = () =>
      byRole('button', 'Example monuments').getAttribute('aria-expanded') === 'true'
    runs(view(5000))
    await openedAt()
    expect(isOpen()).toBe(false)
    runs(view(5001))
    await aSecond()
    expect(isOpen()).toBe(true)
    await click(byRole('button', 'Example monuments'))
    await aSecond()
    expect(isOpen()).toBe(false)
  })

  it('tells what an activity does whose number of things is not known, without a bar', async () => {
    const [monuments] = runCounting.activities.filter((one) => one.id === 'monuments')
    const steps = (done: number) => [
      { step: 'lists', done, of: null, state: 'doing', rows: null, secondsLeft: null }
    ]
    const row = () => byRole('list', 'Activities').children[0]!
    runs({ ...runCounting, programmes: [], activities: [{ ...monuments!, steps: steps(0) }] })
    await openedAt()
    expect(text(row())).toBe('Example monuments counting Later Skip Finding its articles, photos and people')
    expect(row().querySelector('[role=progressbar]')).toBeNull()
    runs({ ...runCounting, programmes: [], activities: [{ ...monuments!, steps: steps(1500) }] })
    await aSecond()
    expect(text(row())).toContain('Finding its articles, photos and people: 1,500 so far')
  })

  it('tells of a group how many of its activities failed', async () => {
    const [counted, contest] = runCounting.activities
    const failed = { ...contest!, state: 'failed', why: 'HttpError(503)', failure: 'wiki' }
    runs({ ...runCounting, activities: [counted, failed] })
    await openedAt()
    byRole('heading', 'Contests and campaigns 1 of 2 counted, 1 failed')
  })

  it('shows all the figures of an activity that is opened, whatever its state is then', async () => {
    const contest = runCounting.activities[1]!
    runs(runCounting)
    await openedAt()
    const name = byRole('button', 'Example contest')
    await click(name)
    expect(items('Example contest')).toEqual([
      '1,240 articles',
      '35 people signed up',
      'Still to be looked for: edits with #ExampleWeek, proofread pages of uk.wikisource'
    ])
    const figures = [
      { metric: 'organisers', value: 3, marks: [] },
      { metric: 'pages_created:wikipedia', value: 1200, marks: [] },
      { metric: 'editors', value: 20, marks: [] }
    ]
    const counted = { ...contest, state: 'counted', figures }
    runs({ ...runCounting, activities: [counted] })
    await aSecond()
    expect(name.isConnected).toBe(true)
    expect(items('Example contest')).toEqual([
      'Editors: 20',
      'Organisers: 3',
      'Pages created, Wikipedia: 1,200'
    ])
    expect(shown()).toContain('Editors: 20 · Pages created, Wikipedia: 1,200')
  })

  it.each([
    [{ articles: 1, files: 2, signedUp: 1, named: 1, objects: 61 }, 'Found: 1 article, 2 files, 1 person signed up, 1 person named, 61 objects'],
    [{ hashtags: ['#ExampleWeek'] }, 'Still to be looked for: edits with #ExampleWeek'],
    [{ nothing: true }, 'Nothing found'],
    [{}, '']
  ])('whose lists gave %o says so', async (sizes, words) => {
    const none = { articles: 0, files: 0, signedUp: 0, named: 0, objects: null }
    const listed = { ...none, hashtags: [], proofread: [], nothing: false, ...sizes }
    const activities = [{ ...runCounting.activities[1]!, listed, history: null }]
    runs({ ...runCounting, activities, programmes: [] })
    await openedAt()
    expect(items('Activities')).toEqual([`Example contest to be counted ${words}`.trim()])
  })

  it.each([
    ['stopped', false, true],
    ['failed', false, true],
    ['incomplete', false, true],
    ['incomplete', true, false]
  ])('that ends as %s, written: %s, keeps its figures: %s', async (ended, written, kept) => {
    runs({ ...runCounting, state: 'ended', step: null, progress: null, ended, written })
    await opened()
    expect(shown().includes('These figures are not saved')).toBe(kept)
    expect(shown().includes('Editors: 100')).toBe(kept)
    expect(shown()).not.toContain('Example training')
    if (kept) byRole('heading', 'Contests and campaigns 1 activity')
  })

  it('without the affiliate’s files shows its activities in one list', async () => {
    runs({ ...runCounting, programmes: [] })
    await openedAt()
    expect(items('Activities')).toHaveLength(4)
  })

  it('closes and opens a group of its activities, which stays so', async () => {
    runs(runCounting)
    await openedAt()
    const part = byRole('button', /^Contests and campaigns/)
    await click(part)
    expect(part.getAttribute('aria-expanded')).toBe('false')
    await aSecond()
    expect(shown()).not.toContain('Example contest')
    expect(shown()).toContain('Example training')
    await click(byRole('button', /^Content /))
    expect(shown()).not.toContain('Example training')
    await click(byRole('button', /^Content /))
    expect(shown()).toContain('Example training')
    expect(shown()).not.toContain('Example contest')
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

  it('that ended before its start was answered is told, also right after another', async () => {
    runs(runEnded)
    await openedAt()
    const checks = bot.count('POST api/check')
    const next = { ...runEnded, startedAt: '2025-06-01T12:03:11Z', ended: 'done', written: true }
    bot.replies['POST api/runs'] = () => [202, next]
    await click(byRole('button', 'Count 2025'))
    expect(told()).toBe('The count of 2025 is done.')
    // Before the count and after it.
    expect(bot.count('POST api/check')).toBe(checks + 2)
  })

  it('is stopped by the button, until its report is written', async () => {
    runs(runCounting)
    const stopping = { ...runCounting, state: 'stopping' }
    bot.replies['POST api/runs/current/stop'] = () => [200, stopping]
    await openedAt()
    await stopAnyway()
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
    runs({ ...runEnded, written: true })
    await opened()
    expect(shown()).toContain('The report of 2025 is written, but not everything was counted.')
    expect([...byRole('list', 'Activities that were not counted').children].map(text)).toEqual([
      'Example contest not counted a wiki could not be read or did not answer (HttpError(503))'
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

  it('whose report could not be written leads to no older one', async () => {
    runs(runEnded)
    await opened()
    expect(shown()).toContain('its report could not be written')
    // Some of its files may have been replaced.
    expect(shown()).toContain('some of its files may be new and others those of the last count')
    expect(allByRole('link', 'See the results')).toEqual([])
  })

  it.each([
    ['done', 'The count of 2025 is done.', true],
    ['refused', 'because the files had problems', false],
    ['no-history', 'the edit history files could not be had or read', false],
    ['no-replicas', 'the replicas of the wikis’ databases could not be read', false],
    ['stopped', 'The count of 2025 was stopped.', false],
    ['failed', 'broke off because of an error', false]
  ])('that ended as %s says so', async (ended, message, results) => {
    runs({ ...runEnded, ended, written: results, activities: [], messages: [] })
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

  it('is asked about again once the bot answers anything', async () => {
    runs(runCounting)
    await openedAt()
    bot.running = false
    await aSecond()
    bot.running = true
    await click(byRole('button', 'Check again'))
    byRole('progressbar', 'Counting 2025')
    const asked = bot.count('GET api/runs/current')
    await aSecond()
    await aSecond()
    expect(bot.count('GET api/runs/current')).toBe(asked + 2)
  })

  it('is asked about again after a check that was on its way as the bot was missed', async () => {
    runs(runCounting)
    await openedAt()
    let end = (_: Awaited<Reply>): void => undefined
    bot.replies['POST api/check'] = () => new Promise((ends) => (end = ends))
    await click(byRole('button', 'Check again'))
    bot.running = false
    await aSecond()
    bot.running = true
    end([200, checkNone])
    await flushPromises()
    byRole('progressbar', 'Counting 2025')
    const asked = bot.count('GET api/runs/current')
    await aSecond()
    await aSecond()
    expect(bot.count('GET api/runs/current')).toBe(asked + 2)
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
    expect(text(byRole('main'))).toMatch(/Триває підрахунок за 2025 рік ?минуло 5 хвилин/)
    expect(shown()).toContain('залишилося близько 15 хвилин')
    expect(shown()).toContain('Крок 2 з 4: читання й підрахунок заходів, опрацьовано 1 з 4')
    expect(shown()).toContain('Фотографії та їхні автори: 31 500 з приблизно 82 000')
  })
})

it('An idle bot shows no count', async () => {
  bot.replies['GET api/runs/current'] = () => [200, runIdle]
  await opened()
  expect(allByRole('heading', /count/i)).toEqual([])
})
