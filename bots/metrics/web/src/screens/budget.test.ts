import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from '../App.vue'
import offeredSample from '../api/samples/budget-offered.json'
import problemsSample from '../api/samples/budget-problems.json'
import readNewSample from '../api/samples/budget-read-new.json'
import refusedSample from '../api/samples/budget-read-refused.json'
import readSample from '../api/samples/budget-read.json'
import sample from '../api/samples/budget.json'
import project from '../api/samples/project.json'
import ready from '../api/samples/report-ready.json'
import counting from '../api/samples/run-counting.json'
import type {
  BudgetAnswer,
  BudgetFindingView,
  BudgetKeepRequest,
  BudgetLineRequest,
  BudgetLineView,
  BudgetPreviewAnswer,
  BudgetReadRequest,
  BudgetSumView,
  FundInYearView,
  PreviewLineView,
  ReportView
} from '../api/types'
import { setLanguage } from '../i18n/messages'
import { FakeBot, held } from '../testing/bot'
import { allByRole, byRole, describedBy, text } from '../testing/find'

const get = 'GET api/budget/2026'
const offer = 'POST api/budget/offered'
const read = 'POST api/budget/read'
const keep = 'POST api/budget/keep'
const setLine = 'PUT api/budget/lines/main/example-lessons'
const setFunds = 'PUT api/budget/funds'
const explained = 'PUT api/budget/explained'

const budget = sample as unknown as BudgetAnswer
const preview = readSample as unknown as BudgetPreviewAnswer
const previewNew = readNewSample as unknown as BudgetPreviewAnswer
const refused = refusedSample as unknown as BudgetPreviewAnswer
const main = budget.shown[0]!
const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
const none: Partial<BudgetAnswer> = { funds: [], shown: [], sources: [], page: null }

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#budget')
  setLanguage('en')
  bot = new FakeBot()
  const links = {
    grant: 'https://meta.wikimedia.org/wiki/Example_grant',
    reports: { 2026: 'https://meta.wikimedia.org/wiki/Example_report' }
  }
  const settings = { ...project.settings, links }
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025, 2026], reports: [2026], settings }]
  bot.replies['GET api/reports/2026'] = () => [404, { why: 'none' }]
  has({})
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

/** What the bot has of the budget from now on: the sample, but for `of`. */
function has(of: Partial<BudgetAnswer>): void {
  bot.replies[get] = () => [200, { ...budget, ...of }]
}

function hasFund(of: Partial<FundInYearView>): void {
  has({ shown: [{ ...main, ...of }] })
}

async function opened(): Promise<void> {
  mount(App, { attachTo: document.body })
  await flushPromises()
}

async function click(element: HTMLElement): Promise<void> {
  element.focus()
  await new DOMWrapper(element).trigger('click')
  await flushPromises()
}

async function press(name: string | RegExp): Promise<void> {
  await click(byRole('button', name))
}

async function pick(role: 'radio' | 'checkbox', name: string | RegExp): Promise<void> {
  await new DOMWrapper(byRole(role, name)).setValue(true)
  await flushPromises()
}

async function type(name: string | RegExp, words: string): Promise<void> {
  await new DOMWrapper(byRole('textbox', name)).setValue(words)
}

function panel(): HTMLElement {
  return document.querySelector<HTMLElement>('[role=tabpanel]:not([aria-hidden=true])')!
}

function shown(): string {
  return text(panel())
}

function focused(): string {
  return text(document.activeElement!)
}

function status(): string {
  return allByRole('status').map(text).join(' ').trim()
}

function table(name: string | RegExp = /^Budget of the fund/): HTMLTableElement {
  return byRole('region', name).querySelector('table')!
}

function rows(of = table()): string[][] {
  return [...of.tBodies].flatMap((body) => [...body.rows]).map((row) => [...row.cells].map(text))
}

function sum(amount: string, of: Partial<BudgetSumView> = {}): BudgetSumView {
  return { amount, sources: ['granted-2026-02-03'], published: false, atLeast: false, ...of }
}

function line(at: number, of: Partial<PreviewLineView> = {}): PreviewLineView {
  return {
    ...previewNew.added[0]!,
    key: `line-${at}`,
    number: String(at),
    name: `Example line ${at}`,
    granted: `${at}`,
    ...of
  }
}

/** Reads the file `plan.xlsx` as what was granted, into the fund that is there. */
async function readPlan(answer: BudgetPreviewAnswer, code = 200): Promise<void> {
  bot.replies[read] = () => [code, answer]
  await opened()
  await press('Read a spreadsheet')
  await choosePlan()
  await press('Read the spreadsheet')
}

async function choosePlan(): Promise<void> {
  await pick('radio', /In a file/)
  await click(byRole('combobox', 'File'))
  await click(byRole('option', 'plan.xlsx'))
  await pick('radio', 'What was granted')
}

describe('The tab', () => {
  it('stands after the results', async () => {
    await opened()
    const tabs = [...document.querySelectorAll('[role=tab]')].map(text)
    expect(tabs.slice(0, 4)).toEqual(['Check and count', 'Results', 'Budget', 'Decisions'])
  })

  it.each([
    ['with lines', {}],
    ['without any', none],
    ['with a file that does not read', problemsSample as unknown as BudgetAnswer]
  ])('always says that it is not for publishing: %s', async (_, of) => {
    has(of)
    await opened()
    expect(shown()).toContain('Internal: not for publishing')
  })

  it('asks for nothing of the budget on the first tab', async () => {
    history.replaceState(null, '', '#check')
    bot.replies['GET api/documents/activities'] = () => [404, { why: 'none' }]
    await opened()
    expect(bot.asked.filter(({ route }) => route.includes('budget'))).toEqual([])
  })

  it('tells why it has nothing when the bot says so', async () => {
    bot.replies[get] = () => [422, { why: 'the reason' }]
    await opened()
    expect(shown()).toContain('could not be opened: the reason')
  })

  it('shows the lines of a file that do not read, and offers no reading', async () => {
    has(problemsSample as unknown as BudgetAnswer)
    await opened()
    expect(shown()).toContain('lines.tsv')
    expect(shown()).toContain('granted is a sum, as in 1234.50')
    expect(allByRole('button', /Read/)).toEqual([])
  })

  it('keeps no sum in the storage of the browser', async () => {
    const kept = vi.spyOn(Storage.prototype, 'setItem')
    await opened()
    expect(kept).not.toHaveBeenCalled()
  })
})

describe('Reading a spreadsheet', () => {
  beforeEach(() => {
    has(none)
    bot.replies[offer] = () => [200, offeredSample]
  })

  it('comes first when there is no line, the offered ones before an address and a file', async () => {
    await opened()
    expect(shown()).toContain('no budget of 2026 yet')
    const ways = allByRole('radio').map((one) => text((one as HTMLInputElement).labels![0]!))
    expect(ways.slice(0, 3)).toEqual([
      'In a spreadsheet that the grant request or the report links to',
      'At another public address',
      'In a file of the project’s folder'
    ])
    expect(bot.count(offer)).toBe(0)
  })

  it('shows that it looks for them, and each with its title, sheets and pages', async () => {
    const { reply, answer } = held()
    bot.replies[offer] = () => reply
    await opened()
    await press('Look for spreadsheets')
    expect(status()).toContain('is opening the pages')
    await answer(offeredSample)
    const [first, second] = allByRole('radio', /^(Example 2026 budget|https:)/)
    expect(describedBy(first!)).toContain('linked from the grant request and from the report of 2026')
    expect(describedBy(first!)).toContain('Budget 2026 and Report 2026')
    expect((second as HTMLInputElement).disabled).toBe(true)
    expect(describedBy(second!)).toContain('it is not public')
    expect(shown()).toContain('a site that the bot does not open')
  })

  it('reads nothing while it looks for them, and says why', async () => {
    const { reply, answer } = held()
    bot.replies[offer] = () => reply
    await opened()
    await press('Look for spreadsheets')
    await choosePlan()
    expect(isReady('Read the spreadsheet')).toBe(false)
    expect(shown()).toContain('You can read one when the bot has finished looking for spreadsheets.')
    await answer(offeredSample)
    expect(isReady('Read the spreadsheet')).toBe(true)
    expect(shown()).not.toContain('has finished looking')
  })

  it('reads nothing in place of what waits while it looks for them', async () => {
    const { reply, answer } = held()
    has({})
    await readPlan({ ...previewNew, otherFunds: ['Another grant'] })
    await chooseYear(2025)
    bot.replies[offer] = () => reply
    await press('Look for spreadsheets')
    await press('Go to 2026')
    expect(isReady('Read “Another grant”')).toBe(false)
    expect(isReady('Keep')).toBe(true)
    expect(shown()).toContain('has finished looking')
    await answer(offeredSample)
    expect(isReady('Read “Another grant”')).toBe(true)
  })

  it('says where to give the addresses when the project has none', async () => {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2026], reports: [2026], settings: { ...project.settings, links: { grant: null, reports: {} } } }]
    await opened()
    expect(allByRole('button', 'Look for spreadsheets')).toEqual([])
    expect(shown()).toContain('does not know the address of the grant request')
  })

  it('proposes what it is and the year by the names, which a person can change', async () => {
    await opened()
    await press('Look for spreadsheets')
    await pick('radio', 'Example 2026 budget')
    expect((byRole('radio', 'What was granted') as HTMLInputElement).checked).toBe(false)
    await click(byRole('combobox', 'Sheet'))
    await click(byRole('option', 'Report 2026'))
    const reported = byRole('radio', /^What was spent/) as HTMLInputElement
    expect(reported.checked).toBe(true)
    expect(shown()).toContain('Proposed by the name “Report 2026”')
    await pick('radio', 'What was granted')
    expect(shown()).not.toContain('Proposed by the name “Report 2026”')
    bot.replies[read] = () => [200, previewNew]
    await press('Read the spreadsheet')
    expect(bot.bodies(read)).toEqual([
      {
        address: offeredSample.sheets[0]!.address,
        sheet: 'Report 2026',
        year: 2026,
        fund: null,
        fills: 'granted'
      } satisfies BudgetReadRequest
    ])
  })

  it('asks for what is missing before it reads', async () => {
    await opened()
    expect((byRole('button', 'Read the spreadsheet') as HTMLButtonElement).disabled).toBe(true)
    await pick('radio', 'At another public address')
    await type('Address of the spreadsheet', 'https://example.org/sheet')
    await pick('radio', 'What was asked for')
    expect((byRole('button', 'Read the spreadsheet') as HTMLButtonElement).disabled).toBe(false)
  })

  it('offers the sheets when several have a budget', async () => {
    bot.replies[read] = () => [200, refused]
    await opened()
    await choosePlan()
    await press('Read the spreadsheet')
    expect(shown()).toContain('Several sheets have a budget')
    expect(allByRole('button', 'Keep')).toEqual([])
    bot.replies[read] = () => [200, previewNew]
    await press('Read “Budget 2026 (2)”')
    expect(bot.bodies(read).at(-1)).toMatchObject({ file: 'plan.xlsx', sheet: 'Budget 2026 (2)' })
  })

  it.each([
    ['other-currency', ['EUR', 'USD'], 'is in EUR, and the fund in USD'],
    ['other-year', ['2024-01-01', '2024-12-31'], 'from January 1, 2024 to December 31, 2024'],
    ['no-such-fund', ['Example grant'], 'Read “Example grant”'],
    ['not-public', [], 'it is not public']
  ] as const)('tells what to do about %s', async (reason, values, words) => {
    bot.replies[read] = () => [200, { ...refused, problem: { reason, values, text: 'x' } }]
    await opened()
    await choosePlan()
    await press('Read the spreadsheet')
    expect(shown()).toContain(words)
    expect(allByRole('button', 'Keep')).toEqual([])
  })

  it('tells why nothing was read, and keeps what was chosen', async () => {
    bot.replies[read] = () => [409, { why: 'a workbook is being read already' }]
    await opened()
    await choosePlan()
    await press('Read the spreadsheet')
    expect(shown()).toContain('was not read: a workbook is being read already')
    expect((byRole('radio', 'What was granted') as HTMLInputElement).checked).toBe(true)
  })

  it('asks what a new fund is, filled in as proposed, and keeps it so', async () => {
    bot.replies[read] = () => [200, previewNew]
    bot.replies[keep] = () => [200, budget]
    await opened()
    await choosePlan()
    await press('Read the spreadsheet')
    expect(focused()).toBe('What was read')
    expect(shown()).toContain('A grant for three years is one fund')
    expect((byRole('textbox', 'Name of the fund') as HTMLInputElement).value).toBe('Example grant')
    await type('Name of the fund', 'Main')
    await new DOMWrapper(
      document.querySelector<HTMLInputElement>('input[type=date][name=last]')!
    ).setValue('2028-12-31')
    expect(bot.count(keep)).toBe(0)
    await press('Keep')
    expect(bot.bodies(keep)).toEqual([
      {
        read: previewNew.read!,
        fund: {
          name: 'Main',
          currency: 'USD',
          first: '2026-01-01',
          last: '2028-12-31',
          byYear: true
        }
      } satisfies BudgetKeepRequest
    ])
    expect(status()).toContain('Kept')
    expect(rows()[0]![0]).toContain('Example contests')
  })
})

describe('What was read', () => {
  it('begins with what it is, and says that nothing is saved', async () => {
    await readPlan(preview)
    expect(shown()).toContain('sheet “Report 2026”')
    expect(shown()).toContain('Nothing is saved yet')
    expect(bot.count(keep)).toBe(0)
  })

  it('shows a changed sum as it was and as it is, and those that had none apart', async () => {
    const [first, second] = preview.changed
    const before = { ...first!.before, reported: '450' }
    await readPlan({ ...preview, changed: [{ ...first!, before }, second!] })
    expect(rows(table('Sums that change'))).toEqual([
      ['1 Example contests', 'Spent (reported)', '450.00', '500.00']
    ])
    expect(shown()).toContain('2 lines change')
    expect(rows(table('Sums where there was none'))).toEqual([
      ['1.1 Example prizes', 'Spent (reported)', '350.25']
    ])
  })

  it('has 84 of them behind a heading that opens', async () => {
    const changed = Array.from({ length: 84 }, (_, at) => ({
      before: line(at),
      now: line(at, { reported: '7' })
    }))
    await readPlan({ ...preview, changed })
    expect(allByRole('region', 'Sums where there was none')).toEqual([])
    await press(/^Sums where there was none/)
    expect(rows(table('Sums where there was none'))).toHaveLength(84)
  })

  it('lists the top ones of 120 new lines, and all on opening', async () => {
    const added = Array.from({ length: 120 }, (_, at) =>
      line(at, { under: at < 5 ? null : `line-${at % 5}` })
    )
    await readPlan({ ...preview, changed: [], added })
    expect(shown()).toContain('120 new lines')
    expect(rows(table('New lines'))).toHaveLength(5)
    await press('Show all 120')
    expect(rows(table('New lines'))).toHaveLength(120)
  })

  it('has the reworded lines side by side, with what to do when they are not one', async () => {
    await readPlan({ ...preview, reworded: [{ line: line(1), name: 'Another name' }] })
    const pairs = table('Lines with another name')
    expect([...pairs.tHead!.rows[0]!.cells].map(text)).toEqual(['In your budget', 'In this spreadsheet'])
    expect(rows(pairs)).toEqual([['1 Example line 1', 'Another name']])
    expect(shown()).toContain('If two are not one and the same line')
  })

  it('tells what goes with the lines that go', async () => {
    const pays = { programmes: ['photos'], direction: null, inherited: false }
    await readPlan({ ...preview, gone: [line(9, { pays, activity: 'week' })] })
    const gone = byRole('list', 'Lines that go')
    expect(text(gone)).toContain('9 Example line 9')
    expect(text(gone)).toContain('Example photos')
    expect(text(gone)).toContain('Example week')
  })

  it('says of a line that goes why it stays all the same', async () => {
    const staying = [{ key: line(9).key, moves: 1, pairs: 0, payments: 2 }]
    await readPlan({ ...preview, gone: [line(9), line(8)], staying })
    const [first, second] = [...byRole('list', 'Lines that go').children].map((one) => text(one as HTMLElement))
    expect(first).toContain('It stays in your budget all the same: you put 2 payments on it')
    expect(first).toContain('1 move of money names it')
    expect(second).not.toContain('stays')
  })

  it('tells what was left out', async () => {
    await readPlan({ ...preview, revenues: 3, otherFunds: ['Another grant'] })
    expect(rows(table('Granted otherwise in the report'))[0]).toEqual([
      '1.1 Example prizes',
      '400.50',
      '390.50'
    ])
    expect(shown()).toContain('3 lines of income')
    await press('Read “Another grant”')
    await press('Read the other')
    expect(bot.bodies(read).at(-1)).toMatchObject({ fundInSheet: 'Another grant' })
  })

  it('has the notes in English marked so', async () => {
    await readPlan({ ...preview, notes: ['an odd thing'] })
    const note = [...panel().querySelectorAll('[lang=en]')].find((one) => text(one) === 'an odd thing')
    expect(note).toBeDefined()
  })

  it('offers nothing to keep when nothing changes', async () => {
    await readPlan({ ...preview, changed: [], leavesGranted: false, grantedDiffers: [] })
    expect(shown()).toContain('has the same as your budget')
    expect(allByRole('button', 'Keep')).toEqual([])
    await press('Close')
    expect(allByRole('heading', 'What was read')).toEqual([])
  })

  it('offers to keep what is public now', async () => {
    await readPlan({ ...preview, changed: [], sourcesOnly: 120 })
    expect(shown()).toContain('The sums of 120 lines are the same')
    byRole('button', 'Keep')
  })

  it('keeps nothing when a person says so', async () => {
    await readPlan(preview)
    await press('Do not keep')
    expect(bot.count(keep)).toBe(0)
    expect(status()).toContain('the budget is as it was')
    expect(document.activeElement).not.toBe(document.body)
  })

  it('waits for the person while a count runs', async () => {
    bot.replies[keep] = () => {
      bot.replies['GET api/runs/current'] = () => [200, counting]
      return [409, { why: 'a count runs' }]
    }
    await readPlan(preview)
    await press('Keep')
    expect(shown()).toContain('a count is running')
    expect(shown()).toContain('sheet “Report 2026”')
    bot.replies[keep] = () => [200, budget]
    await press('Keep')
    expect(status()).toContain('Kept')
  })

  it('has to be read again when the files changed meanwhile', async () => {
    await readPlan(preview)
    bot.replies[keep] = () => [412, { why: 'changed' }]
    await press('Keep')
    expect(shown()).toContain('the budget was changed since the spreadsheet was read')
    expect(allByRole('button', 'Keep')).toEqual([])
    byRole('button', 'Read the spreadsheet')
  })

  it('is not known to be kept when the bot does not answer, unless the budget changed', async () => {
    await readPlan(preview)
    bot.replies[keep] = () => Promise.reject(new TypeError('no connection'))
    await press('Keep')
    expect(shown()).toContain('Not saved: the bot did not answer')
    has({ version: 'another' })
    await press('Keep')
    expect(shown()).toContain('not known whether this was kept')
    expect(allByRole('button', 'Keep')).toEqual([])
  })
})

describe('The tree of a fund', () => {
  it('has its currency, and only the columns that some line has', async () => {
    await opened()
    expect([...table().tHead!.rows[0]!.cells].map(text)).toEqual([
      'Line',
      'Granted, USD',
      'Spent (reported), USD',
      'Pays for',
      'Details'
    ])
    byRole('region', 'Budget of the fund “Main”, in USD')
  })

  it('has only the top lines open at first, with the total at the end', async () => {
    await opened()
    expect(rows().map((row) => row.slice(0, 3))).toEqual([
      ['1 Example contests', '600.00', '500.00'],
      ['2 Example lessons', '400.00', '410.00'],
      ['Total', '1,000.00', '800.00']
    ])
    const toggle = byRole('button', '1 Example contests')
    expect(toggle.getAttribute('aria-expanded')).toBe('false')
    await click(toggle)
    expect(toggle.getAttribute('aria-expanded')).toBe('true')
    expect(document.getElementById(toggle.getAttribute('aria-controls')!)).not.toBeNull()
    expect(rows()[1]!.slice(0, 2)).toEqual(['1.1 Example prizes', '400.50'])
    expect(focused()).toBe('1 Example contests')
    await press('Close all')
    expect(rows()).toHaveLength(3)
    await press('Open all')
    expect(rows()).toHaveLength(5)
  })

  it('tells what is not known, 0 and the least that it can be apart', async () => {
    hasFund({
      lines: [
        { ...lessons, granted: null },
        { ...lessons, key: 'b', granted: sum('0'), note: 'Paid by a partner' },
        { ...lessons, key: 'c', granted: sum('1234.5', { atLeast: true }), note: 'Not to be seen' }
      ]
    })
    await opened()
    expect(rows().map((row) => row[1]).slice(0, 3)).toEqual(['not known', '0.00', 'at least 1,234.50'])
    expect(rows()[1]![0]).toContain('Paid by a partner')
    expect(shown()).not.toContain('Not to be seen')
  })

  it('names what a line pays for, and the line above that says it', async () => {
    await opened()
    await press('Open all')
    expect(rows()[0]![3]).toBe('Example photos activity “Example week”')
    expect(rows()[1]![3]).toBe('Example photos as “1 Example contests”')
    expect(rows()[3]![3]).toBe('')
  })

  it('tells of an open line where each sum came from', async () => {
    const address = 'https://docs.google.com/spreadsheets/d/Example/edit'
    const [first, second] = budget.sources
    has({ sources: [{ ...first!, kind: 'address', where: address, published: true }, second!] })
    await opened()
    await press('Example lessons: Details')
    const details = text(byRole('list', 'Where the sums are from'))
    expect(details).toContain('Published: sheet “Budget 2026”, read on February 3, 2026')
    expect(details).toContain('From your file report.xlsx, sheet “Report 2026”, read on February 3, 2026')
    expect(byRole('link', /Open the spreadsheet/).getAttribute('href')).toBe(address)
    expect(byRole('button', 'Example lessons: Details').getAttribute('aria-expanded')).toBe('true')
  })

  it('has the results of its programmes and of its activity', async () => {
    const report = structuredClone(ready) as unknown as ReportView
    const { whole, activities } = report.report!
    const [programme] = whole!.programmes
    programme!.id = 'photos'
    programme!.name = 'Example photos'
    activities[0]!.id = 'week'
    activities[0]!.name = 'Example week'
    bot.replies['GET api/reports/2026'] = () => [200, report]
    await opened()
    await press('Example contests: Details')
    const results = text(byRole('list', 'Results of 2026'))
    expect(results).toContain('Example photos')
    expect(results).toContain('Example week')
    expect(results).toMatch(/\d/)
  })

  it('says so when the year has no report', async () => {
    await opened()
    await press('Example contests: Details')
    expect(allByRole('list', 'Results of 2026')).toEqual([])
    expect(shown()).toContain('There is no report of 2026 yet')
  })

})

describe('Saying what a line pays for', () => {
  async function pairing(name = 'Example lessons'): Promise<void> {
    await opened()
    await press(`${name}: Details`)
    await press(new RegExp(`^${name}: (Say|Change) what it pays for`))
  }

  it('takes programmes, an activity and a note of a person', async () => {
    bot.replies[setLine] = () => [200, budget]
    await pairing()
    expect(document.activeElement).toBe(byRole('radio', 'Not said'))
    await pick('radio', 'Programmes')
    await pick('checkbox', 'Example talks')
    await click(byRole('combobox', 'Activity'))
    await click(byRole('option', 'Example week'))
    await type('Note', 'By hand')
    await press('Save')
    expect(bot.bodies(setLine)).toEqual([
      {
        version: budget.version,
        year: 2026,
        programmes: ['talks'],
        activity: 'week',
        note: 'By hand'
      } satisfies BudgetLineRequest
    ])
    expect(allByRole('radio', 'Not said')).toEqual([])
    expect(focused()).toContain('what it pays for')
  })

  it('takes a whole direction', async () => {
    bot.replies[setLine] = () => [200, budget]
    await pairing()
    await pick('radio', 'A whole direction')
    await pick('radio', 'Example contests')
    await press('Save')
    expect(bot.bodies(setLine)[0]).toMatchObject({ direction: 'contests' })
  })

  it('proposes the one of the same name but for small marks, and chooses nothing by itself', async () => {
    hasFund({ lines: [{ ...lessons, name: 'Example “talks”:' }] })
    await opened()
    await press('Example “talks”:: Details')
    await press(/Say what it pays for$/)
    expect((byRole('radio', 'Not said') as HTMLInputElement).checked).toBe(true)
    await press('Choose the programme “Example talks”, which has the same name')
    expect((byRole('checkbox', 'Example talks') as HTMLInputElement).checked).toBe(true)
    expect(bot.count(setLine)).toBe(0)
  })

  it.each([
    [409, 'a count was running'],
    [412, 'the budget was changed elsewhere meanwhile'],
    [422, 'Not saved: the reason']
  ])('keeps what was typed after a refusal with %i', async (code, words) => {
    bot.replies[setLine] = () => {
      if (code === 409) bot.replies['GET api/runs/current'] = () => [200, counting]
      return [code, { why: 'the reason' }]
    }
    await pairing()
    await type('Note', 'By hand')
    await press('Save')
    expect(text(byRole('alert', new RegExp(words)))).toContain(words)
    expect((byRole('textbox', 'Note') as HTMLInputElement).value).toBe('By hand')
  })

  it('has it saved when the answer alone was lost', async () => {
    bot.replies[setLine] = () => Promise.reject(new TypeError('no connection'))
    await pairing()
    await type('Note', 'By hand')
    has({ version: 'n', shown: [{ ...main, lines: [contests, { ...lessons, note: 'By hand' }] }] })
    await press('Save')
    expect(allByRole('textbox', 'Note')).toEqual([])
    expect(shown()).toContain('By hand')
  })

  it('takes only a note of the total', async () => {
    bot.replies['PUT api/budget/lines/main/total'] = () => [200, budget]
    await opened()
    await press('Total: Details')
    await press('Total: Write a note')
    expect(allByRole('radio', 'Programmes')).toEqual([])
    await type('Note', 'By hand')
    await press('Save')
    expect(bot.bodies('PUT api/budget/lines/main/total')[0]).toMatchObject({
      programmes: [],
      activity: null,
      note: 'By hand'
    })
  })

  it('takes no note of a total that is made of the lines, and says why', async () => {
    hasFund({ total: { ...main.total, own: false } })
    await opened()
    await press('Total of the lines: Details')
    expect(allByRole('button', /Write a note$/)).toEqual([])
    expect(shown()).toContain('The spreadsheet gave no total')
  })

  it('closes with Escape, back on its button', async () => {
    await pairing()
    await new DOMWrapper(byRole('textbox', 'Note')).trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(allByRole('textbox', 'Note')).toEqual([])
    expect(focused()).toContain('what it pays for')
  })
})

describe('What does not add up', () => {
  it('stands below the tree, each with both sums', async () => {
    const parts: BudgetFindingView = {
      ...main.findings[0]!,
      key: 'k',
      check: 'parts-differ',
      line: 'example-contests',
      atLeast: true
    }
    hasFund({ findings: [...main.findings, parts] })
    await opened()
    const cards = text(byRole('list', /^What does not add up/))
    expect(cards).toContain('the total is 800.00, and the lines together make 910.00')
    expect(cards).toContain('the page of the published report has 812.30')
    expect(cards).toContain('at least 910.00')
    const heading = byRole('heading', /^What does not add up/)
    const before = heading.compareDocumentPosition(table())
    expect(before & Node.DOCUMENT_POSITION_PRECEDING).toBeTruthy()
  })

  it('is one sentence when all adds up', async () => {
    hasFund({ findings: [], explained: [] })
    await opened()
    expect(shown()).toContain('All adds up: each line with those under it, the total with the lines, and what was spent with the page of the published report.')
  })

  it.each([
    ['several-funds', 'several funds'],
    ['not-in-full', 'not known of every line'],
    ['nothing-reported', 'nothing is reported']
  ] as const)('tells why the page was not compared: %s', async (notCompared, words) => {
    hasFund({ findings: [], explained: [], notCompared })
    await opened()
    expect(shown()).toContain('All adds up: each line with those under it, and the total with the lines.')
    expect(shown()).toContain(words)
  })

  it('tells what of the page was not read', async () => {
    has({ shown: [{ ...main, findings: [] }], page: { ...budget.page!, total: null } })
    await opened()
    expect(shown()).toContain('it is not clear what sum this is')
  })

  it('is explained with a reason, with the version of the explanations', async () => {
    bot.replies[explained] = () => [200, { ...budget, shown: [{ ...main, findings: [] }] }]
    await opened()
    await click(allByRole('button', /: explain$/)[0]!)
    expect(document.activeElement).toBe(byRole('textbox', /^Reason/))
    await type(/^Reason/, 'Rounded')
    await press('Save')
    const { key, sum: own, other } = main.findings[0]!
    expect(bot.bodies(explained)).toEqual([
      { version: budget.explainedVersion, year: 2026, findings: [{ key, sum: own, other }], reason: 'Rounded' }
    ])
    expect(allByRole('textbox', /^Reason/)).toEqual([])
    expect(document.activeElement).not.toBe(document.body)
  })

  it('has the explained ones apart, whose explanation can be taken back', async () => {
    bot.replies[explained] = () => [200, budget]
    await opened()
    expect(shown()).not.toContain('A prize was returned')
    await press('Explained (1)')
    expect(shown()).toContain('A prize was returned')
    await press(/Take the explanation back$/)
    expect(bot.bodies(explained)[0]).toMatchObject({ reason: '' })
  })
})

describe('The fund', () => {
  it('can be corrected, with all others as they are', async () => {
    const other = { ...budget.funds[0]!, id: 'other', name: 'Other' }
    has({ funds: [budget.funds[0]!, other] })
    bot.replies[setFunds] = () => [200, budget]
    await opened()
    await press('Main: Change the fund')
    await type('Name of the fund', 'Example')
    await press('Save')
    expect(bot.bodies(setFunds)).toEqual([
      { version: budget.version, year: 2026, funds: [{ ...budget.funds[0]!, name: 'Example' }, other] }
    ])
  })
})

describe('The results', () => {
  beforeEach(() => {
    history.replaceState(null, '', '#results')
    const report = structuredClone(ready) as unknown as ReportView
    report.report!.year = 2026
    report.report!.whole!.programmes[0]!.id = 'photos'
    bot.replies['GET api/reports/2026'] = () => [200, report]
  })

  const [prizes, postage] = contests.under as [BudgetLineView, BudgetLineView]
  const own = { programmes: ['photos'], direction: null, inherited: false }

  it('link a programme to its lines, with no name, key or sum of one anywhere', async () => {
    hasFund({ lines: [{ ...contests, under: [{ ...prizes, pays: own }, postage] }, lessons] })
    await opened()
    await press('Open all')
    const link = byRole('link', /In the budget, line 1$/)
    expect(link.getAttribute('href')).toBe('#budget')
    expect(shown()).not.toContain('600')
    for (const { name, key } of [contests, prizes]) {
      expect(document.body.innerHTML).not.toContain(name)
      expect(document.body.innerHTML).not.toContain(key)
    }
  })

  it('lead to the line, of which the address tells nothing', async () => {
    hasFund({ lines: [{ ...contests, under: [{ ...prizes, pays: own }, postage] }, lessons] })
    await opened()
    await press('Open all')
    await follow(/In the budget, line 1.1$/)
    expect(location.hash).toBe('#budget')
    expect(focused()).toContain('Example prizes')
    expect(rows()[1]![0]).toBe('1.1 Example prizes')
    // Later a person is at something else.
    const other = byRole('button', 'Read a spreadsheet')
    other.focus()
    await comeBack()
    expect(document.activeElement).toBe(other)
  })

  it('leave this page as it is when a link is opened in another', async () => {
    await opened()
    await press('Open all')
    const link = byRole('link', /In the budget, line 1$/)
    link.addEventListener('click', (event) => event.preventDefault())
    await new DOMWrapper(link).trigger('click', { ctrlKey: true })
    await toTab('Budget')
    expect(focused()).not.toContain('Example contests')
  })

  it('have no link when the budget has no such line', async () => {
    has(none)
    await opened()
    await press('Open all')
    expect(allByRole('link', /In the budget/)).toEqual([])
  })
})

/** The person comes back to the page, which then looks at the files anew. */
async function comeBack(): Promise<void> {
  document.dispatchEvent(new Event('visibilitychange'))
  window.dispatchEvent(new Event('focus'))
  await flushPromises()
}

async function chooseYear(year: number): Promise<void> {
  await click(byRole('combobox', 'Year'))
  // The form for reading has a choice of a year too, after this one.
  await click(allByRole('option', String(year))[0]!)
}

async function follow(name: string | RegExp): Promise<void> {
  const changed = new Promise((done) => window.addEventListener('hashchange', done, { once: true }))
  await click(byRole('link', name))
  await changed
  await flushPromises()
}

async function toTab(name: string): Promise<void> {
  await click(byRole('tab', name))
}

function valueOf(name: string | RegExp): string {
  return (byRole('textbox', name) as HTMLInputElement).value
}

/** That the button with `name` can be pressed. */
function isReady(name: string): boolean {
  return !(byRole('button', name) as HTMLButtonElement).disabled
}

describe('A form that is open while the budget changes', () => {
  const paired: BudgetLineView = {
    ...lessons,
    pays: { programmes: ['talks'], direction: null, inherited: false },
    activity: 'week'
  }

  async function noted(): Promise<void> {
    bot.replies[setLine] = () => [200, budget]
    await opened()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    await type('Note', 'By hand')
    has({ version: 'newer', shown: [{ ...main, lines: [contests, paired] }] })
    await comeBack()
  }

  it('says what the line is now, and saves nothing before a person chose', async () => {
    await noted()
    expect(shown()).toContain('changed elsewhere since you opened this')
    expect(shown()).toContain('Example talks and activity “Example week”')
    expect(isReady('Save')).toBe(false)
    expect(valueOf('Note')).toBe('By hand')
  })

  it('leads to the choice when the bot refuses for that reason', async () => {
    await opened()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    await type('Note', 'By hand')
    bot.replies[setLine] = () => {
      // A browser takes the focus from a button that cannot be used, and jsdom does not.
      ;(document.activeElement as HTMLElement).blur()
      has({ version: 'newer', shown: [{ ...main, lines: [contests, paired] }] })
      return [412, { why: 'changed' }]
    }
    await press('Save')
    expect(focused()).toBe('Take what changed, keep what I typed')
  })

  it('takes what changed and leaves what was typed', async () => {
    await noted()
    await press('Take what changed, keep what I typed')
    expect(isReady('Save')).toBe(true)
    await press('Save')
    expect(bot.bodies(setLine)).toEqual([
      { version: 'newer', year: 2026, programmes: ['talks'], activity: 'week', note: 'By hand' }
    ])
  })

  it('stays as it is when a person wants that', async () => {
    await noted()
    await press('Leave my form as it is')
    await press('Save')
    expect(bot.bodies(setLine)[0]).toMatchObject({ programmes: [], activity: null, note: 'By hand' })
  })

  it('is not in the way when something else changed', async () => {
    bot.replies[setLine] = () => [200, budget]
    await opened()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    has({ version: 'newer' })
    await comeBack()
    expect(isReady('Save')).toBe(true)
  })

  it('sends nothing that was pressed as the newer budget was on its way', async () => {
    bot.replies[setLine] = () => [200, budget]
    await opened()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    await type('Note', 'By hand')
    const { reply, answer } = held()
    bot.replies[get] = () => reply
    await comeBack()
    await press('Save')
    await answer({ ...budget, version: 'newer', shown: [{ ...main, lines: [contests, paired] }] })
    expect(bot.count(setLine)).toBe(0)
    expect(shown()).toContain('changed elsewhere since you opened this')
    expect(valueOf('Note')).toBe('By hand')
  })

  it('says it of a fund too', async () => {
    bot.replies[setFunds] = () => [200, budget]
    await opened()
    await press('Main: Change the fund')
    await type('Name of the fund', 'Example')
    const longer = { ...budget.funds[0]!, last: '2028-12-31' }
    has({ version: 'newer', funds: [longer] })
    await comeBack()
    expect(shown()).toContain('changed elsewhere since you opened this')
    expect(isReady('Save')).toBe(false)
    await press('Take what changed, keep what I typed')
    await press('Save')
    expect(bot.bodies(setFunds)).toEqual([
      { version: 'newer', year: 2026, funds: [{ ...longer, name: 'Example' }] }
    ])
  })

  it('says it of an explanation too', async () => {
    bot.replies[explained] = () => [200, budget]
    await opened()
    await press('Explained (1)')
    await press(/: Change the reason$/)
    await type(/^Reason/, 'Mine')
    const [one] = main.explained
    hasFund({ explained: [{ ...one!, reason: 'Theirs' }] })
    await comeBack()
    expect(shown()).toContain('changed elsewhere since you opened this')
    expect(isReady('Save')).toBe(false)
    await press('Leave my form as it is')
    await press('Save')
    expect(bot.bodies(explained)[0]).toMatchObject({ reason: 'Mine' })
  })
})

describe('What has no place any more', () => {
  it.each([409, 412])('a line that went as it was saved is told with what was typed: %i', async (code) => {
    bot.replies[setLine] = () => {
      hasFund({ lines: [contests] })
      return [code, { why: 'the reason' }]
    }
    await opened()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    await pick('radio', 'Programmes')
    await pick('checkbox', 'Example talks')
    await type('Note', 'By hand')
    await press('Save')
    expect(shown()).toContain('2 Example lessons')
    expect(shown()).toContain('the budget does not have this any more')
    expect(shown()).toContain('What you typed: “It pays for: Example talks. Note: By hand”')
    await press('2 Example lessons: Dismiss')
    expect(shown()).not.toContain('By hand')
    expect(document.activeElement).not.toBe(document.body)
  })

  it('a line that went under an open form is told too', async () => {
    await opened()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    await type('Note', 'By hand')
    hasFund({ lines: [contests] })
    await comeBack()
    expect(shown()).toContain('Note: By hand')
  })

  it('a difference that went is told with the reason', async () => {
    bot.replies[explained] = () => {
      hasFund({ findings: [] })
      return [409, { why: 'the reason' }]
    }
    await opened()
    await click(allByRole('button', /: explain$/)[0]!)
    await type(/^Reason/, 'Rounded')
    await press('Save')
    expect(shown()).toContain('What you typed: “Rounded”')
    expect(shown()).toContain('Not saved')
  })

  it('a fund that went is told too', async () => {
    bot.replies[setFunds] = () => {
      has({ funds: [], shown: [] })
      return [412, { why: 'the reason' }]
    }
    await opened()
    await press('Main: Change the fund')
    await type('Name of the fund', 'Example')
    await press('Save')
    expect(shown()).toContain('What you typed: “Example')
  })

  it('a refusal of a line whose details were closed meanwhile is told', async () => {
    const { reply, answer } = held()
    bot.replies[setLine] = () => reply
    await opened()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    await type('Note', 'By hand')
    await press('Save')
    await press('Example lessons: Details')
    await answer({ why: 'the reason' }, 422)
    expect(shown()).toContain('Not saved: the reason')
    expect(shown()).toContain('Note: By hand')
  })
})

describe('A reading that waits', () => {
  const waiting: BudgetPreviewAnswer = { ...previewNew, otherFunds: ['Another grant'] }

  async function typed(): Promise<void> {
    await readPlan(waiting)
    await type('Name of the fund', 'Typed by hand')
  }

  it('is asked about before another one takes its place', async () => {
    await typed()
    await press('Read “Another grant”')
    expect(text(byRole('dialog'))).toContain('What was read is not kept yet')
    await press('Cancel')
    expect(bot.count(read)).toBe(1)
    expect(valueOf('Name of the fund')).toBe('Typed by hand')
    await press('Read “Another grant”')
    await press('Read the other')
    expect(bot.bodies(read).at(-1)).toMatchObject({ fundInSheet: 'Another grant' })
  })

  it('is still there when the other one fails', async () => {
    await typed()
    bot.replies[read] = () => [409, { why: 'a workbook is being read already' }]
    await press('Read “Another grant”')
    await press('Read the other')
    expect(shown()).toContain('was not read: a workbook is being read already')
    expect(valueOf('Name of the fund')).toBe('Typed by hand')
    expect(isReady('Keep')).toBe(true)
  })

  it('is asked about before a spreadsheet of another year is read', async () => {
    bot.replies['GET api/budget/2025'] = () => [200, { ...budget, ...none, year: 2025 }]
    await typed()
    await chooseYear(2025)
    expect(shown()).toContain('What was read for 2026 waits to be kept')
    await choosePlan()
    await press('Read the spreadsheet')
    expect(text(byRole('dialog'))).toContain('What was read is not kept yet')
    await press('Cancel')
    await press('Go to 2026')
    expect(valueOf('Name of the fund')).toBe('Typed by hand')
  })

  it('needs no question when there is nothing to keep', async () => {
    await readPlan({ ...preview, changed: [], leavesGranted: false, grantedDiffers: [], otherFunds: ['Another grant'] })
    await press('Read “Another grant”')
    expect(bot.count(read)).toBe(2)
  })

  it('has the fund as it was typed after another year and another tab', async () => {
    bot.replies[keep] = () => [200, budget]
    await typed()
    await chooseYear(2025)
    await toTab('Results')
    await toTab('Budget')
    await chooseYear(2026)
    expect(valueOf('Name of the fund')).toBe('Typed by hand')
    await press('Keep')
    expect(bot.bodies(keep)[0]).toMatchObject({ fund: { name: 'Typed by hand' } })
  })

  it('has the fund as it was typed when it is read again after a change of the files', async () => {
    await typed()
    bot.replies[keep] = () => [412, { why: 'changed' }]
    await press('Keep')
    expect(shown()).toContain('changed since the spreadsheet was read')
    await press('Read it again')
    expect(valueOf('Name of the fund')).toBe('Typed by hand')
  })

  it('leaves the form of each year as it was', async () => {
    has(none)
    await opened()
    await pick('radio', 'At another public address')
    await type('Address of the spreadsheet', 'https://example.org/sheet')
    await pick('radio', 'What was asked for')
    await chooseYear(2025)
    expect((byRole('radio', 'At another public address') as HTMLInputElement).checked).toBe(false)
    await chooseYear(2026)
    expect(valueOf('Address of the spreadsheet')).toBe('https://example.org/sheet')
    expect((byRole('radio', 'What was asked for') as HTMLInputElement).checked).toBe(true)
  })
})

describe('Before the page is closed or loaded anew', () => {
  function asks(): boolean {
    const event = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(event)
    return event.defaultPrevented
  }

  it('the browser asks while a note is typed and not saved, and only then', async () => {
    await opened()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    expect(asks()).toBe(false)
    await type('Note', 'By hand')
    expect(asks()).toBe(true)
    await type('Note', '')
    expect(asks()).toBe(false)
    await type('Note', 'By hand')
    await chooseYear(2025)
    await toTab('Results')
    expect(asks()).toBe(true)
    await toTab('Budget')
    await chooseYear(2026)
    bot.replies[setLine] = () => [200, budget]
    await press('Save')
    expect(asks()).toBe(false)
  })

  it('it asks while a reason or a fund is typed', async () => {
    await opened()
    await click(allByRole('button', /: explain$/)[0]!)
    expect(asks()).toBe(false)
    await type(/^Reason/, 'By hand')
    expect(asks()).toBe(true)
    await click(allByRole('button', 'Cancel').at(-1)!)
    expect(asks()).toBe(false)
    await press(/Change the fund$/)
    expect(asks()).toBe(false)
    await type('Name of the fund', 'Typed by hand')
    expect(asks()).toBe(true)
    await click(allByRole('button', 'Cancel').at(-1)!)
    expect(asks()).toBe(false)
  })

  it('it asks while a reading waits, until it is kept or dropped', async () => {
    await readPlan(preview)
    expect(asks()).toBe(true)
    await press('Do not keep')
    expect(asks()).toBe(false)
  })

  it('it does not ask for a reading that has nothing to keep', async () => {
    await readPlan({ ...preview, changed: [], leavesGranted: false, grantedDiffers: [] })
    expect(asks()).toBe(false)
  })

  it('it asks for the fund that was typed when the reading was not kept', async () => {
    bot.replies[keep] = () => [412, { why: 'changed' }]
    await readPlan(previewNew)
    await press('Keep')
    expect(asks()).toBe(false)
    await press('Read it again')
    await type('Name of the fund', 'Typed by hand')
    await press('Keep')
    expect(asks()).toBe(true)
  })
})

describe('An answer that comes late', () => {
  async function begun(): Promise<(view: object, status?: number) => Promise<void>> {
    const { reply, answer } = held()
    await opened()
    await press('Read a spreadsheet')
    await choosePlan()
    bot.replies[read] = () => reply
    await press('Read the spreadsheet')
    return answer
  }

  it('leaves a person in the year that they chose, and tells where it is', async () => {
    const answer = await begun()
    await chooseYear(2025)
    await answer(preview)
    byRole('heading', 'Budget of 2025')
    expect(shown()).toContain('What was read for 2026 waits to be kept')
    await press('Go to 2026')
    byRole('heading', 'Budget of 2026')
    expect(focused()).toBe('What was read')
  })

  it('leaves a person on another tab, and tells there', async () => {
    const answer = await begun()
    await chooseYear(2025)
    await toTab('Results')
    await answer(preview)
    expect(location.hash).toBe('#results')
    expect(text(byRole('combobox', 'Year'))).toBe('2025')
    expect(text(document.body)).toContain('The spreadsheet for the budget of 2026 was read')
    await follow('Open the budget')
    byRole('heading', 'Budget of 2026')
    expect(text(document.body)).not.toContain('The spreadsheet for the budget of 2026 was read')
  })

  it('that is a refusal is told on another tab too', async () => {
    const answer = await begun()
    await toTab('Results')
    await answer({ why: 'the reason' }, 422)
    expect(text(document.body)).toContain('The spreadsheet for the budget of 2026 was not read')
    await follow('Open the budget')
    expect(shown()).toContain('was not read: the reason')
  })

  it('takes no focus from what a person is typing', async () => {
    const answer = await begun()
    await press('Example lessons: Details')
    await press(/^Example lessons: Say what it pays for/)
    byRole('textbox', 'Note').focus()
    await answer(preview)
    expect(document.activeElement).toBe(byRole('textbox', 'Note'))
  })
})

describe('What a preview tells', () => {
  it('has the new total among the new lines', async () => {
    const total = previewNew.added.find((one) => one.total)!
    await readPlan({ ...preview, changed: [], added: [{ ...total, granted: null, reported: '7' }] })
    expect(rows(table('New lines'))).toEqual([['Total', '7.00']])
    expect(shown()).toContain('the total is new')
  })

  it('shows the topmost of new lines that all stand under old ones', async () => {
    const added = [
      line(11, { under: 'example-lessons' }),
      line(12, { under: 'line-11' })
    ]
    await readPlan({ ...preview, changed: [], added })
    expect(rows(table('New lines')).map(([name]) => name)).toEqual(['11 Example line 11'])
    await press('Show all 2')
    expect(rows(table('New lines'))).toHaveLength(2)
  })

  it('names a line that only stands elsewhere, with both places', async () => {
    const before = preview.changed[1]!.before
    const changed = [
      { before, now: { ...before, under: 'example-lessons' } },
      { before: { ...before, key: 'b' }, now: { ...before, key: 'b', under: null } }
    ]
    await readPlan({ ...preview, changed })
    expect(rows(table(/^Names, numbers, places/)).map((row) => row[1])).toEqual([
      'under “2 Example lessons”, and before under “1 Example contests”',
      'among the top lines, and before under “1 Example contests”'
    ])
  })

  it('does not take one sum written in two ways for a change', async () => {
    const [first] = preview.changed
    const { before, now } = first!
    await readPlan({
      ...preview,
      changed: [{ before: { ...before, reported: '450' }, now: { ...now, reported: '450.00' } }]
    })
    expect(shown()).not.toContain('1 line changes')
    expect(allByRole('region', 'Sums that change')).toEqual([])
  })

  it('begins with the totals that the spreadsheet gives', async () => {
    const total = preview.changed.at(-1)!
    const was = { before: { ...total.before, granted: '900', reported: '750' }, now: total.now }
    const totals: BudgetPreviewAnswer['totals'] = [
      { of: 'granted', sum: '1000' },
      { of: 'reported', sum: '800' }
    ]
    await readPlan({ ...preview, totals, changed: [was] })
    expect(shown()).toContain(
      'The totals of the spreadsheet: granted 1,000.00 (until now 900.00) and spent 800.00 (until now 750.00).'
    )
  })

  it('tells only the totals that it fills, and no older one that is not another', async () => {
    await readPlan(preview)
    expect(shown()).toContain('The totals of the spreadsheet: spent 800.00.')
  })

  it('tells the total also when it stays as it is', async () => {
    await readPlan({ ...preview, changed: [], sourcesOnly: 3 })
    expect(shown()).toContain('The totals of the spreadsheet: spent 800.00.')
  })

  it('has the rate with four digits after the point at most', async () => {
    await readPlan({ ...preview, local: 'EUR', rate: '1.2345678901234' })
    expect(shown()).toContain('1 USD is 1.2346 EUR')
  })

  it('calls no note the person’s own', async () => {
    await readPlan({ ...preview, gone: [line(9, { note: 'By weight' })] })
    expect(shown()).toContain('Note: By weight')
    expect(shown()).not.toContain('Your note')
  })
})

describe('The spreadsheets offered', () => {
  it('are those of the year that they were looked for', async () => {
    has(none)
    bot.replies[offer] = () => [200, offeredSample]
    await opened()
    await press('Look for spreadsheets')
    byRole('button', 'Look again')
    await chooseYear(2025)
    expect(allByRole('radio', 'Example 2026 budget')).toEqual([])
    await press('Look for spreadsheets')
    expect(shown()).toContain('Found on the pages of 2025')
    await chooseYear(2026)
    expect(shown()).toContain('Found on the pages of 2026')
    byRole('radio', 'Example 2026 budget')
  })
})

describe('Small things of the budget', () => {
  it('has lines that are not broken down apart from those that are not known', async () => {
    const [prizes, postage] = contests.under
    hasFund({
      lines: [
        { ...contests, under: [{ ...prizes!, reported: null }, postage!] },
        { ...lessons, reported: null, under: [{ ...prizes!, key: 'x', reported: null }] },
        {
          ...lessons,
          key: 'least',
          reported: sum('5', { atLeast: true }),
          under: [{ ...prizes!, key: 'y', reported: null }]
        }
      ]
    })
    await opened()
    await press('Open all')
    const reported = rows().map((row) => row[2])
    expect(reported[1]).toBe('not broken down')
    expect(reported.slice(3, 7)).toEqual(['not known', 'not known', 'at least 5.00', 'not known'])
  })

  it('keeps the form of a fund when Escape closes a calendar', async () => {
    await opened()
    await press('Main: Change the fund')
    const day = document.querySelector<HTMLInputElement>('input[type=date]')!
    await new DOMWrapper(day).trigger('keydown', { key: 'Escape' })
    byRole('textbox', 'Name of the fund')
    await new DOMWrapper(byRole('textbox', 'Name of the fund')).trigger('keydown', { key: 'Escape' })
    expect(allByRole('textbox', 'Name of the fund')).toEqual([])
  })

  it('tells that the published page has no total', async () => {
    has({
      shown: [{ ...main, findings: [], notCompared: null }],
      page: { ...budget.page!, total: null, notRead: [] }
    })
    await opened()
    expect(shown()).toContain('the page gives no total of what was spent')
  })
})

it('is in Ukrainian too', async () => {
  setLanguage('uk')
  await opened()
  expect(shown()).toContain('Внутрішнє: не для публікації')
  expect(text(table(/^Бюджет/).tHead!)).toContain('Надано, USD')
  expect(rows(table(/^Бюджет/)).at(-1)![1]!.replace(/\s/g, ' ')).toBe('1 000,00')
})
