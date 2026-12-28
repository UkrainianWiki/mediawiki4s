import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from '../App.vue'
import headingsSample from '../api/samples/budget-headings.json'
import missingSample from '../api/samples/budget-missing.json'
import triedSample from '../api/samples/budget-move-tried.json'
import spentSample from '../api/samples/budget-spent.json'
import statementSample from '../api/samples/budget-statement.json'
import project from '../api/samples/project.json'
import counting from '../api/samples/run-counting.json'
import type {
  BudgetAnswer,
  BudgetLineView,
  ExpenseHeadingsAnswer,
  ExpenseHeadingView,
  ExpenseNoteView,
  ExpenseProblemView,
  ExpenseTableView,
  ExpenseTablesRequest,
  FundInYearView,
  LinePairsRequest,
  MoveRemoval,
  MoveRequest,
  RatesRequest,
  TallyView,
  UnusedReason,
  WrittenWayView
} from '../api/types'
import { setLanguage } from '../i18n/messages'
import { noColumns } from '../state/spending'
import { FakeBot, held } from '../testing/bot'
import { allByRole, byRole, describedBy, text } from '../testing/find'

const get = 'GET api/budget/2026'
const headings = 'POST api/budget/expenses/headings'
const choose = 'PUT api/budget/expenses'
const pair = 'PUT api/budget/expense-lines'
const rates = 'PUT api/budget/rates'
const move = 'POST api/budget/moves'
const tried = 'POST api/budget/moves/tried'
const remove = 'POST api/budget/moves/remove'

const spent = spentSample as unknown as BudgetAnswer
const statement = statementSample as unknown as BudgetAnswer
const asked = headingsSample as unknown as ExpenseHeadingsAnswer
const main = spent.shown[0]!
const [table, undated] = spent.tables.chosen as [ExpenseTableView, ExpenseTableView]
const [number, price] = spent.ways as [WrittenWayView, WrittenWayView]
const nothing: TallyView = { rows: 0, sums: [], unsummed: 0 }

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#budget')
  setLanguage('en')
  bot = new FakeBot()
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025, 2026], reports: [] }]
  bot.replies['GET api/reports/2026'] = () => [404, { why: 'none' }]
  bot.replies[headings] = () => [200, asked]
  bot.replies[tried] = () => [200, triedSample]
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

/** What the bot has from now on: the sample of what was spent, but for `of`. */
function has(of: Partial<BudgetAnswer>): BudgetAnswer {
  const answer = { ...spent, ...of }
  bot.replies[get] = () => [200, answer]
  return answer
}

function hasFund(of: Partial<FundInYearView>): BudgetAnswer {
  return has({ shown: [{ ...main, ...of }] })
}

function hasTable(of: Partial<ExpenseTableView>): void {
  has({ tables: { ...spent.tables, chosen: [{ ...table, ...of }] } })
}

/** Without any table yet. */
function hasNone(): void {
  has({
    tables: { ...spent.tables, chosen: [] },
    unused: [],
    uncounted: { paid: nothing, received: nothing },
    ways: [],
    allSpent: null
  })
}

function column(name: string, of: Partial<ExpenseHeadingView> = {}): ExpenseHeadingView {
  return { name, proposal: null, examples: [], questions: [], ...of }
}

function hasColumns(columns: ExpenseHeadingView[], notes: ExpenseNoteView[] = []): void {
  bot.replies[headings] = () => [200, { ...asked, columns, notes }]
}

function note(of: Partial<ExpenseNoteView>): ExpenseNoteView {
  return { note: 'aside', heading: null, rows: 0, first: [], marks: [], values: 0, ...of }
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

/** Chooses `option` in the list called `name`, whose options alone are looked at. */
async function select(name: string, option: string | RegExp): Promise<void> {
  const box = byRole('combobox', name)
  await click(box)
  const own = document.getElementById(box.getAttribute('aria-controls')!)!
  const found = [...own.querySelectorAll<HTMLElement>('[role=option]')].filter((one) =>
    typeof option === 'string' ? text(one) === option : option.test(text(one))
  )
  expect(found, `${name}: ${String(option)}`).toHaveLength(1)
  await click(found[0]!)
}

/** Types in the field for a line called `name`, and gives what the list has then. */
async function search(name: string | RegExp, words: string): Promise<HTMLElement[]> {
  const box = byRole('combobox', name)
  box.focus()
  await flushPromises()
  await new DOMWrapper(box).setValue(words)
  await flushPromises()
  const own = document.getElementById(box.getAttribute('aria-controls')!)!
  return [...own.querySelectorAll<HTMLElement>('[role=option]')]
}

async function chooseLine(name: string | RegExp, words: string): Promise<void> {
  const [first] = await search(name, words)
  await click(first!)
}

/** Types a line, chooses nothing in the list, and leaves the field. */
async function typeLine(name: string | RegExp, words: string): Promise<void> {
  await search(name, words)
  ;(document.activeElement as HTMLElement).blur()
  await flushPromises()
}

/** Waits for what is asked a moment after a person stopped typing. */
async function settled(): Promise<void> {
  await new Promise((done) => setTimeout(done, 350))
  await flushPromises()
}

function isReady(name: string): boolean {
  return !(byRole('button', name) as HTMLButtonElement).disabled
}

function shown(): string {
  return text(document.querySelector<HTMLElement>('[role=tabpanel]:not([aria-hidden=true])')!)
}

function focused(): string {
  const now = document.activeElement!
  return now.getAttribute('aria-label') ?? text(now)
}

function status(): string {
  return allByRole('status').map(text).join(' ').trim()
}

function tree(): HTMLTableElement {
  return byRole('region', /^Budget of the fund/).querySelector('table')!
}

/** The headings of the tree without what stands below them. */
function columns(): string[] {
  return [...tree().tHead!.rows[0]!.cells].map(text)
}

function cells(line: string): string[] {
  const row = tree().querySelector<HTMLTableRowElement>(`[data-line="${line}"]`)!
  return [...row.cells].map(text)
}

async function openLine(name: string): Promise<void> {
  await press(`${name}: Details`)
}

async function addTable(file = 'plan.xlsx'): Promise<void> {
  await press('Add a table of expenses')
  await select('File', file)
}

describe('Tables of expenses', () => {
  it('are asked for in words that need no program known, when there are none', async () => {
    hasNone()
    await opened()
    expect(shown()).toContain('What was spent in 2026')
    expect(shown()).toContain('a bank’s statement')
    expect(allByRole('button', 'Add a table of expenses')).toHaveLength(1)
  })

  it('that are not in the folder yet are told where to be put, and of what kinds', async () => {
    has({ tables: { ...spent.tables, chosen: [], files: [], toSaveAgain: ['old.xls'] } })
    await opened()
    expect(shown()).toContain('to the project’s folder as .xlsx, .csv or .tsv')
    expect(shown()).toContain('does not read the file old.xls. Open it in a spreadsheet program and save it as')
    expect(allByRole('button', 'Add a table of expenses')).toEqual([])
  })

  it('are not offered while the register does not read, with the reason', async () => {
    has({
      tables: { ...spent.tables, chosen: [], files: [], filesProblem: 'register-not-read' }
    })
    await opened()
    expect(shown()).toContain('the register has mistakes')
  })

  it('each tell how far they reach and how many payments are on lines', async () => {
    await opened()
    expect(shown()).toContain('Payments of January 10 – 23, 2026.')
    expect(shown()).toContain('Counted on budget lines: 4. Not counted yet: 3.')
  })

  it('that could not be read tell why, and no number', async () => {
    hasTable({ ...undated })
    await opened()
    expect(shown()).toContain('can be read in two ways')
    expect(shown()).not.toContain('Counted on budget lines')
  })

  it.each([
    [{ note: 'maybe-lost-zero', heading: 'Item', rows: 2, first: [3, 9] }, 'a line 2.10 too'],
    [{ note: 'no-payments' }, 'Look whether they are the right ones'],
    [{ note: 'aside', rows: 14, first: [1, 2, 3] }, 'Rows: 1, 2, and 3 and others.']
  ] as [Partial<ExpenseNoteView>, string][])('tell the note %o', async (of, words) => {
    hasTable({ notes: [note(of)] })
    await opened()
    expect(shown()).toContain(words)
  })

  it('without a payment are never said to be empty', async () => {
    hasTable({ notes: [note({ note: 'no-payments' })] })
    await opened()
    expect(shown()).not.toMatch(/is empty|has no payments/)
  })

  it('in which nothing is a payment say so as a warning, with the question of the minus', async () => {
    hasTable({ notes: [note({ note: 'only-received' })] })
    await opened()
    const warning = [...document.querySelectorAll<HTMLElement>('.cdx-message--warning')].map(text).join()
    expect(warning).toContain('No row of this table was read as a payment')
    expect(warning).toContain('Change the columns')
    expect(warning).toContain('How does the table tell payments from money received?')
  })

  it('in which more is received than paid say so as a warning, only as what may be', async () => {
    hasTable({ notes: [note({ note: 'mostly-received' })] })
    await opened()
    const warning = [...document.querySelectorAll<HTMLElement>('.cdx-message--warning')].map(text).join()
    expect(warning).toContain('More of the rows were read as money received than as payments. If that is not so')
    expect(warning).toContain('Change the columns')
    expect(warning).toContain('How does the table tell payments from money received?')
  })

  it('are taken away after a question, the others staying', async () => {
    bot.replies[choose] = () => [200, { ...spent, tables: { ...spent.tables, chosen: [table] } }]
    await opened()
    await press('undated.csv: Take away')
    expect(bot.count(choose)).toBe(0)
    expect(text(byRole('dialog'))).toContain('The file stays in the folder')
    await press('Take away')
    expect(bot.bodies(choose)).toEqual([
      {
        version: spent.tables.version,
        year: 2026,
        tables: [table.asked]
      } satisfies ExpenseTablesRequest
    ])
    expect(status()).toContain('“undated.csv” is not counted any more')
    expect(focused()).toBe('What was spent in 2026')
  })

  it('that have the same payments offer the likeliest exchange first, and make none', async () => {
    const older = { ...table, name: 'older.tsv', asked: { ...table.asked, file: 'older.tsv' }, last: '2026-01-12', rows: 40 }
    const newer = {
      ...table,
      overlaps: [
        { table: 'older.tsv', rows: 5 },
        { table: 'small.tsv', rows: 1 }
      ]
    }
    const chosen = [{ ...older, overlaps: [{ table: table.name, rows: 5 }] }, newer]
    has({
      tables: { ...spent.tables, chosen },
      repeated: [{ fund: 'main', table: 'older.tsv', other: table.name, counted: true, rows: 5 }]
    })
    bot.replies[choose] = () => [200, spent]
    await opened()
    expect(shown()).toContain('5 of the 40 payments of “older.tsv” are here too.')
    expect(shown()).toContain('35 other payments of “older.tsv” will not be counted any more then')
    const offers = allByRole('button', /takes the place of/).map(text)
    expect(offers).toEqual([
      'This statement takes the place of “older.tsv”',
      'This statement takes the place of “small.tsv”'
    ])
    expect(bot.count(choose)).toBe(0)
    await press(offers[0]!)
    const [body] = bot.bodies(choose) as ExpenseTablesRequest[]
    expect(body!.tables.map(({ file, replaces }) => [file, replaces])).toEqual([
      ['older.tsv', []],
      ['expenses.tsv', ['older.tsv']]
    ])
  })
})

describe('Tables that have the same payments', () => {
  const older = { ...table, name: 'older.tsv', asked: { ...table.asked, file: 'older.tsv' }, last: '2026-01-12', rows: 5 }
  const newer = { ...table, overlaps: [{ table: 'older.tsv', rows: 5 }] }
  const chosen = [{ ...older, overlaps: [{ table: table.name, rows: 5 }] }, newer]
  const same = { fund: 'main', table: 'older.tsv', other: table.name, rows: 5 }

  it('say that those not counted yet stand twice in that number too', async () => {
    has({ tables: { ...spent.tables, chosen }, repeated: [{ ...same, counted: false }] })
    await opened()
    expect(shown()).toContain('Every payment of “older.tsv” is here too: 5.')
    expect(shown()).toContain('5 payments that are on no budget line stand twice in the numbers below too')
    expect(shown()).not.toContain('counted twice')
    expect(shown()).not.toContain('other payments of')
  })

  it('say that those known for certain are counted once, and make no offer for them', async () => {
    const alone = chosen.map((one) => ({ ...one, overlaps: [] }))
    const joined = [{ table: 'older.tsv', other: table.name, payments: 3 }]
    has({ tables: { ...spent.tables, chosen: alone }, joined })
    await opened()
    const words = '3 payments are in both statements, this one and “older.tsv”. The bot takes such a payment as one, not two.'
    expect(shown().split(words)).toHaveLength(2)
    expect(shown()).not.toContain('twice')
    expect(allByRole('button', /takes the place of/)).toEqual([])
  })

  it('tell apart those that may be counted twice, with what would tell', async () => {
    const some = [{ ...chosen[0]!, rows: 10 }, chosen[1]!]
    const joined = [{ table: 'older.tsv', other: table.name, payments: 3 }]
    has({
      tables: { ...spent.tables, chosen: some },
      joined,
      repeated: [{ ...same, counted: true }]
    })
    await opened()
    expect(shown()).toContain('3 payments are in both statements')
    expect(shown()).toContain('5 more payments look the same in both')
    const warning = [...document.querySelectorAll<HTMLElement>('.cdx-message--warning')].map(text)
    expect(warning).toContain('5 payments may be counted twice.')
    expect(shown()).toContain('If both tables have the document’s number and both accounts')
    expect(shown()).toContain('2 other payments of “older.tsv” will not be counted any more then')
    expect(allByRole('button', /takes the place of/)).toHaveLength(1)
  })

  it('ask for no columns that both have', async () => {
    const all = { document: 'No', ownAccount: 'Own', otherAccount: 'Other' }
    const full = chosen.map((one) => ({
      ...one,
      asked: { ...one.asked, columns: { ...one.asked.columns, ...all } }
    }))
    has({ tables: { ...spent.tables, chosen: full }, repeated: [{ ...same, counted: true }] })
    await opened()
    expect(shown()).toContain('counted twice')
    expect(shown()).not.toContain('choose these columns for both')
  })

  it.each([
    ['lines-differ', 'name different budget lines. Write the same line in both files, or let one'],
    ['sums-differ', 'different sums in the fund’s currency. Let one table take the place']
  ] as [UnusedReason, string][])('say of %s what to do, and offer it', async (reason, words) => {
    const paid: TallyView = { rows: 1, sums: [], unsummed: 1 }
    has({
      tables: { ...spent.tables, chosen: chosen.map((one) => ({ ...one, overlaps: [] })) },
      joined: [{ table: 'older.tsv', other: table.name, payments: 3 }],
      unused: [{ fund: 'main', year: 2026, reason, needsLine: reason === 'lines-differ', paid, received: nothing }]
    })
    await opened()
    expect(shown()).toContain(words)
    expect(allByRole('button', /takes the place of/)).toHaveLength(1)
  })

  describe('and tell different things of one', () => {
    const paid: TallyView = { rows: 1, sums: [], unsummed: 1 }
    /** The older table and the newer one, each with a column for the line or without. */
    const differing = (olderHas: boolean, newerHas: boolean) => {
      const lines = [olderHas, newerHas]
      has({
        tables: {
          ...spent.tables,
          chosen: chosen.map((one, at) => ({
            ...one,
            overlaps: [],
            asked: { ...one.asked, columns: { ...one.asked.columns, line: lines[at] ? 'Item' : null } }
          }))
        },
        joined: [{ table: 'older.tsv', other: table.name, payments: 3 }],
        unused: [{ fund: 'main', year: 2026, reason: 'sums-differ', needsLine: false, paid, received: nothing }]
      })
    }
    const place = (name: string) => `This statement takes the place of “${name}”`

    it.each([
      [true, false, [place('expenses.tsv')]],
      [false, true, [place('older.tsv')]],
      [false, false, [place('expenses.tsv'), place('older.tsv')]],
      [true, true, [place('older.tsv')]]
    ])('older with lines: %s, newer: %s, are offered %j', async (olderHas, newerHas, offers) => {
      differing(olderHas, newerHas)
      bot.replies[choose] = () => [200, spent]
      await opened()
      expect(allByRole('button', /takes the place of/).map(text)).toEqual(offers)
      expect(shown().split('are in both statements')).toHaveLength(2)
      await press(offers[0]!)
      const [body] = bot.bodies(choose) as ExpenseTablesRequest[]
      const [of, other] =
        offers[0] === place('older.tsv') ? ['expenses.tsv', 'older.tsv'] : ['older.tsv', 'expenses.tsv']
      expect(body!.tables.find(({ file }) => file === of)!.replaces).toEqual([other])
    })
  })

  it('never offer the place of one with lines to one without, where they only look the same', async () => {
    const without = { ...newer.asked, columns: { ...newer.asked.columns, line: null } }
    has({
      tables: { ...spent.tables, chosen: [chosen[0]!, { ...newer, asked: without }] },
      repeated: [{ ...same, counted: false }]
    })
    await opened()
    expect(allByRole('button', /takes the place of/).map(text)).toEqual([
      'This statement takes the place of “expenses.tsv”'
    ])
    expect(shown()).not.toContain('If this is a newer statement')
  })

  it('name, before one is taken away, those that count again then', async () => {
    // The bot tells them, by the chain of all that take the place of others.
    const asked = { ...table.asked, replaces: ['newer.tsv'] }
    const replacing = { ...table, asked, countAgain: ['older.tsv'] }
    has({ tables: { ...spent.tables, chosen: [{ ...older, replaced: true }, replacing] } })
    await opened()
    await press('expenses.tsv: Take away')
    expect(text(byRole('dialog'))).toContain('“older.tsv” will be counted again')
  })
})

describe('The columns of a table', () => {
  it('are asked for once a file is chosen, and shown as proposed with examples', async () => {
    await opened()
    await addTable()
    expect(bot.bodies(headings)).toEqual([
      { file: 'plan.xlsx', sheet: null, head: null, separator: null }
    ])
    expect(text(byRole('combobox', 'Day of the payment'))).toBe('Date')
    expect(text(byRole('combobox', 'Sum'))).toBe('Sum')
    expect(shown()).toContain('For example: 01/02/2026 and 03/02/2026')
  })

  it('for money show what is in them, also when nothing is asked: a code is no sum', async () => {
    hasColumns([
      column('Date', { proposal: 'date', examples: ['2026-01-10'] }),
      column('Debit', { proposal: 'amount', examples: ['311'] }),
      column('Credit', { proposal: 'received', examples: ['631'] }),
      column('Total', { examples: ['1500.00'] }),
      column('Words')
    ])
    await opened()
    await addTable()
    for (const [name, example] of [
      ['Sum', '311'],
      ['Money received', '631']
    ] as const) {
      const field = byRole('combobox', name).closest<HTMLElement>('.cdx-field')!
      expect(text(field)).toContain(`For example: ${example}`)
      expect(text(field)).toContain('A code of an account, such as 311, is not one')
    }
    await select('Sum', 'Total')
    expect(shown()).toContain('For example: 1500.00')
  })

  it('for money warn of a code also under a heading that the bot does not know', async () => {
    hasColumns([
      column('Date', { proposal: 'date', examples: ['2026-01-10'] }),
      column('Дт', { examples: ['311', '631'] }),
      // As the bot has a column with other values than short numbers.
      column('Оплачено')
    ])
    await opened()
    await addTable()
    await select('Sum', 'Дт')
    const field = (): string => text(byRole('combobox', 'Sum').closest<HTMLElement>('.cdx-field')!)
    expect(field()).toContain('For example: 311 and 631')
    expect(field()).toContain('A code of an account, such as 311, is not one')
    await select('Sum', 'Оплачено')
    expect(field()).toContain('A code of an account, such as 311, is not one')
    expect(field()).toContain('does not show what is in this column, since it may name people')
    expect(field()).not.toContain('sees no sums')
  })

  it('show what is proposed as the sum in the fund’s currency and as the year', async () => {
    hasColumns([
      column('Date', { proposal: 'date', examples: ['2026-01-10'] }),
      column('Sum', { proposal: 'amount', examples: ['10.00'] }),
      column('In USD', { proposal: 'inFund', examples: ['311'] }),
      column('Budget year', { proposal: 'year', examples: ['2026'] })
    ])
    await opened()
    await addTable()
    expect(byRole('button', 'More columns').getAttribute('aria-expanded')).toBe('false')
    const inFund = byRole('combobox', 'Sum in the fund’s currency')
    expect(text(inFund)).toBe('In USD')
    expect(text(inFund.closest<HTMLElement>('.cdx-field')!)).toContain('A code of an account')
    expect(text(byRole('combobox', 'Year of the budget'))).toBe('Budget year')
    await press('More columns')
    expect(allByRole('combobox', 'Sum in the fund’s currency')).toHaveLength(1)
    expect(allByRole('combobox', 'Year of the budget')).toHaveLength(1)
  })

  it('show what was chosen under “More columns” also once these are closed', async () => {
    hasColumns([
      column('Date', { proposal: 'date' }),
      column('Sum', { proposal: 'amount' }),
      column('Other', { examples: ['7.00'] })
    ])
    await opened()
    await addTable()
    await press('More columns')
    await select('Sum in the fund’s currency', 'Other')
    expect(focused()).toBe('Sum in the fund’s currency')
    await press('More columns')
    expect(text(byRole('combobox', 'Sum in the fund’s currency'))).toBe('Other')
  })

  it('of accounts are proposed under “More columns”, and only compared', async () => {
    hasColumns([
      column('Date', { proposal: 'date' }),
      column('Sum', { proposal: 'amount' }),
      column('Account', { proposal: 'ownAccount' }),
      column('Payee account', { proposal: 'otherAccount' })
    ])
    bot.replies[choose] = () => [200, spent]
    await opened()
    await addTable()
    await press('More columns')
    expect(text(byRole('combobox', 'Account that paid'))).toBe('Account')
    expect(text(byRole('combobox', 'Account of who was paid'))).toBe('Payee account')
    expect(shown()).toContain('are only compared here, and never shown nor kept')
    await press('Count these payments')
    const [body] = bot.bodies(choose) as ExpenseTablesRequest[]
    expect(body!.tables.at(-1)!.columns).toMatchObject({
      ownAccount: 'Account',
      otherAccount: 'Payee account'
    })
  })

  it('ask with a made-up example where the bot does not show what is in them', async () => {
    // What the bot answers for such columns: ExpenseTableSpec has the like.
    hasColumns([
      column('Date', { proposal: 'date' }),
      column('When', { questions: [{ question: 'day-or-month', heading: 'When', examples: [] }] }),
      column('Moved', { questions: [{ question: 'turned-dates', heading: 'Moved', examples: [] }] }),
      column('Sum', { proposal: 'amount' }),
      column('Paid', { questions: [{ question: 'thousands', heading: 'Paid', examples: [] }] })
    ])
    bot.replies[choose] = () => [200, spent]
    await opened()
    await addTable()
    expect(shown()).not.toContain('made up')
    await select('Sum', 'Paid')
    expect(shown()).toContain('What stands before the cents in “Paid”?')
    expect(shown()).toContain('such as 1.234. That is made up: the bot does not show')
    expect(isReady('Count these payments')).toBe(false)
    await pick('radio', 'A comma, as in 1234,50')
    await select('Day of the payment', 'Moved')
    expect(shown()).toContain('such as 2026-04-03. That is made up')
    await select('Day of the payment', 'When')
    expect(shown()).toContain('such as 03/04/2026. That is made up')
    await pick('radio', 'The day, then the month')
    await press('Count these payments')
    const [body] = bot.bodies(choose) as ExpenseTablesRequest[]
    expect(body!.tables.at(-1)!.columns).toMatchObject({
      date: 'When',
      dates: 'day-first',
      amount: 'Paid',
      decimal: 'comma'
    })
  })

  describe('that are exchanged for others', () => {
    const dates = [{ question: 'day-or-month' as const, heading: 'Date', examples: ['01/02/2026'] }]
    const turned = [
      { question: 'turned-dates' as const, heading: 'Paid on', examples: ['2026-02-01', '25/02/2026'] }
    ]
    const points = (heading: string, point = '1.234', minus = '-5') => [
      { question: 'thousands' as const, heading, examples: [point] },
      { question: 'negative' as const, heading, examples: [minus] }
    ]

    async function saved(): Promise<ExpenseTableView['asked']['columns']> {
      bot.replies[choose] = () => [200, spent]
      await press('Count these payments')
      return (bot.bodies(choose) as ExpenseTablesRequest[]).at(-1)!.tables.at(-1)!.columns
    }

    it('have the days asked about anew', async () => {
      hasColumns([
        column('Date', { proposal: 'date', questions: dates }),
        column('Paid on', { questions: turned }),
        column('Booked', { questions: [{ ...dates[0]!, heading: 'Booked' }] }),
        column('Sum', { proposal: 'amount' })
      ])
      await opened()
      await addTable()
      await pick('radio', 'The day, then the month')
      expect(isReady('Count these payments')).toBe(true)
      await select('Day of the payment', 'Booked')
      expect(isReady('Count these payments')).toBe(false)
      await pick('radio', 'The month, then the day')
      await select('Day of the payment', 'Paid on')
      await pick('radio', /right/)
      await select('Day of the payment', 'Date')
      await pick('radio', 'The day, then the month')
      expect(await saved()).toMatchObject({ date: 'Date', dates: 'day-first', trueDates: null })
    })

    it('have the sums asked about anew', async () => {
      hasColumns([
        // What the bot answers for such a table: ExpenseTableSpec has the same one.
        column('Date', { proposal: 'date', examples: ['2026-03-31', '2026-04-01'] }),
        column('Sum', { proposal: 'amount', examples: ['1.234', '-5'], questions: points('Sum') }),
        column('Total', { examples: ['6.543', '-6'], questions: points('Total', '6.543', '-6') }),
        column('Plain', { examples: ['7.00', '8.50'] })
      ])
      await opened()
      await addTable()
      await pick('radio', 'A point, as in 1234.50')
      await pick('radio', /^Payments have a minus/)
      expect(isReady('Count these payments')).toBe(true)
      await select('Sum', 'Total')
      expect(isReady('Count these payments')).toBe(false)
      expect(shown()).toContain('What stands before the cents in “Total”?')
      await pick('radio', 'A point, as in 1234.50')
      expect(isReady('Count these payments')).toBe(false)
      await pick('radio', /^Payments have no minus/)
      expect(isReady('Count these payments')).toBe(true)
      await select('Sum', 'Plain')
      expect(await saved()).toMatchObject({ amount: 'Plain', decimal: null, payments: null })
    })

    it('have the sums asked about anew for the fund’s currency and what was received', async () => {
      hasColumns([
        column('Date', { proposal: 'date' }),
        column('Debit', { proposal: 'amount', questions: points('Debit').slice(0, 1) }),
        column('Credit', { proposal: 'received' }),
        column('In USD', { proposal: 'inFund' }),
        column('Other')
      ])
      await opened()
      await addTable()
      const point = 'A point, as in 1234.50'
      for (const name of ['Money received', 'Sum in the fund’s currency']) {
        await pick('radio', point)
        expect(isReady('Count these payments')).toBe(true)
        await select(name, 'Other')
        expect(isReady('Count these payments')).toBe(false)
      }
      await pick('radio', point)
      expect(await saved()).toMatchObject({ received: 'Other', payments: 'own-column', decimal: 'point' })
    })
  })

  it('of a file that is added already are changed, with what was chosen for it', async () => {
    const [first] = spent.tables.chosen
    const kept = { ...first!.asked, replaces: ['undated.csv'] }
    hasTable({ asked: kept })
    hasColumns([
      column('Date', { proposal: 'date' }),
      column('Sum', { proposal: 'amount' }),
      column('Item'),
      column('Other')
    ])
    bot.replies[choose] = () => [200, spent]
    await opened()
    await addTable('expenses.tsv')
    expect(shown()).toContain('expenses.tsv: Change the columns')
    expect(shown()).toContain('This table is added already')
    expect(focused()).toBe('expenses.tsv: Change the columns')
    expect(text(byRole('combobox', 'Budget line'))).toBe('Item')
    await select('Budget line', 'Other')
    await press('Count these payments')
    const [body] = bot.bodies(choose) as ExpenseTablesRequest[]
    const { head, separator } = asked
    expect(body!.tables).toEqual([
      { ...kept, columns: { ...kept.columns, head, separator, line: 'Other' } }
    ])
  })

  it('of a sheet that is added already are changed too', async () => {
    const problem = { problem: 'which-sheet', values: ['One', 'Two'], text: 'x', questions: [] }
    hasTable({ name: 'plan.xlsx / Two', asked: { ...table.asked, file: 'plan.xlsx', sheet: 'Two' } })
    bot.replies[headings] = () => [200, { problem, head: null, separator: null, columns: [], notes: [] }]
    await opened()
    await addTable('plan.xlsx')
    bot.replies[headings] = () => [200, asked]
    await select('Sheet', 'Two')
    expect(focused()).toBe('plan.xlsx / Two: Change the columns')
    expect(text(byRole('combobox', 'Budget line'))).toBe('Item')
  })

  it('that were added elsewhere meanwhile are not taken away by adding them', async () => {
    hasColumns([column('Date', { proposal: 'date' }), column('Sum', { proposal: 'amount' })])
    await opened()
    await addTable('plan.xlsx')
    const added = { ...table, name: 'plan.xlsx', asked: { ...table.asked, file: 'plan.xlsx', replaces: ['expenses.tsv'] } }
    const chosen = [...spent.tables.chosen, added]
    bot.replies[choose] = () => {
      has({ tables: { ...spent.tables, chosen } })
      return [412, { why: 'other version' }]
    }
    await press('Count these payments')
    expect(shown()).toContain('Not saved')
    bot.replies[choose] = () => [200, spent]
    await press('Count these payments')
    const body = (bot.bodies(choose) as ExpenseTablesRequest[]).at(-1)!
    expect(body.tables.map(({ file, replaces }) => [file, replaces])).toEqual([
      ['expenses.tsv', []],
      ['undated.csv', []],
      ['plan.xlsx', ['expenses.tsv']]
    ])
  })

  it('ask what can be read in two ways beside the example, and are saved once told', async () => {
    bot.replies[choose] = () => [200, spent]
    await opened()
    await addTable('plan.xlsx')
    expect(shown()).toContain('In what order are days written in “Date”?')
    expect(shown()).toContain('What stands before the cents in “Sum”?')
    expect(isReady('Count these payments')).toBe(false)
    await pick('radio', 'The day, then the month')
    await pick('radio', 'A point, as in 1234.50')
    await select('Budget line', 'Item')
    expect(isReady('Count these payments')).toBe(true)
    await press('Count these payments')
    const [body] = bot.bodies(choose) as ExpenseTablesRequest[]
    expect(body!.version).toBe(spent.tables.version)
    expect(body!.tables.slice(0, 2)).toEqual([table.asked, undated.asked])
    expect(body!.tables[2]).toEqual({
      file: 'plan.xlsx',
      sheet: null,
      fund: 'main',
      currency: 'XXX',
      replaces: [],
      columns: {
        ...table.asked.columns,
        head: 1,
        separator: 'semicolon',
        dates: 'day-first',
        decimal: 'point'
      }
    })
    expect(allByRole('button', 'Count these payments')).toEqual([])
  })

  it('ask nothing that is clear', async () => {
    hasColumns([
      column('Date', { proposal: 'date', examples: ['2026-01-10'] }),
      column('Sum', { proposal: 'amount', examples: ['10.00'] })
    ])
    await opened()
    await addTable()
    expect(shown()).not.toContain('In what order')
    expect(shown()).not.toContain('Which row has the headings')
    expect(shown()).not.toContain('How does the table tell payments')
    expect(shown()).not.toContain('Who was paid')
  })

  it('of a bank’s export need the fund alone, with a column of its own for what came in', async () => {
    const two = [...spent.funds, { ...spent.funds[0]!, id: 'other', name: 'Other' }]
    has({ funds: two })
    hasColumns([
      column('Date', { proposal: 'date', examples: ['2026-01-10'] }),
      column('Debit', { proposal: 'amount', examples: ['10.00'] }),
      column('Credit', { proposal: 'received', examples: ['20.00'] }),
      column('Currency', { proposal: 'currency', examples: ['XXX'] }),
      column('Payee', { proposal: 'payee' })
    ])
    bot.replies[choose] = () => [200, spent]
    await opened()
    await addTable('plan.xlsx')
    expect(shown()).toContain('type the line’s number beside each payment, such as 1.3.2')
    expect(shown()).toContain('Still to be chosen: Fund of these payments.')
    await select('Fund of these payments', 'Other (USD)')
    await press('Count these payments')
    const [body] = bot.bodies(choose) as ExpenseTablesRequest[]
    expect(body!.tables.at(-1)).toMatchObject({
      fund: 'other',
      currency: null,
      columns: {
        amount: 'Debit',
        received: 'Credit',
        payments: 'own-column',
        line: null,
        currency: 'Currency',
        payee: 'Payee'
      }
    })
  })

  it('warn of several grants only while no column is chosen as the fund, without a number', async () => {
    const [date, sum] = asked.columns
    hasColumns(
      [
        { ...date!, questions: [] },
        { ...sum!, questions: [] },
        column('Grant', { proposal: 'fund', examples: ['Main'] })
      ],
      [note({ note: 'several-funds', heading: 'Grant', values: 3 })]
    )
    await opened()
    await addTable()
    expect(shown()).not.toContain('more than one grant')
    await select('Fund of these payments', 'Main (USD)')
    expect(shown()).toContain('payments of more than one grant, or of none')
    expect(shown()).toContain('all rows count on the one fund')
    expect(shown()).not.toMatch(/\b3 (funds|grants)/)
  })

  it('ask for the sheet and for the row of the headings when these are not clear', async () => {
    const problem = { problem: 'which-sheet', values: ['One', 'Two'], text: 'x', questions: [] }
    bot.replies[headings] = () => [
      200,
      { problem, head: null, separator: null, columns: [], notes: [] }
    ]
    await opened()
    await addTable('plan.xlsx')
    expect(shown()).toContain('Which one has the payments?')
    bot.replies[headings] = () => [200, { ...asked, head: null }]
    await select('Sheet', 'Two')
    expect(bot.bodies(headings).at(-1)).toMatchObject({ file: 'plan.xlsx', sheet: 'Two' })
    bot.replies[headings] = () => [200, { ...asked, head: 4 }]
    await type('Which row has the headings?', '4')
    await press('Look at this row')
    expect(bot.bodies(headings).at(-1)).toMatchObject({ sheet: 'Two', head: 4 })
  })

  it('keep the focus where it was asked to look at a row', async () => {
    hasColumns([column('Date')])
    bot.replies[headings] = () => [200, { ...asked, head: null }]
    await opened()
    await addTable('plan.xlsx')
    await type('Which row has the headings?', '4')
    const { reply, answer } = held()
    bot.replies[headings] = () => reply
    await press('Look at this row')
    expect(focused()).toBe('Look at this row')
    await answer({ ...asked, head: 4 })
    expect(focused()).toBe('Look at this row')
  })

  it('are never a payment that is said to be the headings, and are asked for again', async () => {
    const problem = (of: ExpenseProblemView['problem'], values: string[] = []) => ({
      problem: of,
      values,
      text: 'x',
      questions: []
    })
    hasTable({
      problem: problem('columns-again'),
      asked: { ...table.asked, columns: { ...noColumns, head: 1 } }
    })
    bot.replies[headings] = () => [
      200,
      { problem: problem('payment-row', ['1']), head: null, separator: null, columns: [], notes: [] }
    ]
    await opened()
    expect(shown()).toContain('its columns have to be chosen again')
    await press('expenses.tsv: Change the columns')
    expect(shown()).toContain('Row 1 has a day or a sum, so it is a payment, not headings.')
    expect(allByRole('button', 'Count these payments')).toEqual([])
    bot.replies[headings] = () => [200, { ...asked, head: 0 }]
    await type('Which row has the headings?', '0')
    await press('Look at this row')
    expect(bot.bodies(headings).at(-1)).toMatchObject({ head: 0 })
    // They are proposed as for a new table.
    const date = asked.columns.find(({ proposal }) => proposal === 'date')!
    expect(text(byRole('combobox', 'Day of the payment'))).toBe(date.name)
  })

  it('are changed from what they are', async () => {
    bot.replies[choose] = () => [200, spent]
    hasColumns([column('Date', { proposal: 'date' }), column('Sum', { proposal: 'amount' }), column('Item'), column('Other')])
    await opened()
    await press('expenses.tsv: Change the columns')
    expect(text(byRole('combobox', 'Budget line'))).toBe('Item')
    await select('Budget line', 'Other')
    await press('Count these payments')
    const [body] = bot.bodies(choose) as ExpenseTablesRequest[]
    expect(body!.tables.map(({ columns }) => columns.line)).toEqual(['Other', 'Item'])
    expect(focused()).toBe('expenses.tsv: Change the columns')
  })

  it('stay as they were chosen when a count runs', async () => {
    hasColumns([column('Date', { proposal: 'date' }), column('Sum', { proposal: 'amount' })])
    bot.replies[choose] = () => [409, { why: 'a count is running' }]
    await opened()
    await addTable()
    bot.replies['GET api/runs/current'] = () => [200, counting]
    await press('Count these payments')
    expect(shown()).toContain('Save it again once the count has ended')
    expect(text(byRole('combobox', 'Day of the payment'))).toBe('Date')
    expect(focused()).toBe('Count these payments')
  })
})

describe('Names of lines that the budget does not have', () => {
  const ofPrice = 'Which line is “Example price”?'

  it('stand behind a heading that opens, each with its payments, sum and days', async () => {
    await opened()
    await press('Line names that the budget does not have (2)')
    expect(shown()).toContain('1 payment (200.00 XXX), January 22, 2026')
    expect((byRole('combobox', ofPrice) as HTMLInputElement).value).toBe('')
  })

  it('offer the likely lines first, and choose none', async () => {
    await opened()
    await press(/^Line names/)
    const found = await search(ofPrice, '')
    expect(found.slice(0, 3).map(text)).toEqual([
      '1 Example contests',
      '1.1 Example prizes',
      '1.2 Example postage'
    ])
    expect(found.map(text)).toContain('2 Example lessons')
    expect(allByRole('button', /^Example price: Save/)).toEqual([])
  })

  it('find a line by its number or by a word of its name', async () => {
    await opened()
    await press(/^Line names/)
    expect((await search(ofPrice, '1.')).map(text)).toEqual(['1.1 Example prizes', '1.2 Example postage'])
    expect((await search(ofPrice, 'LESS')).map(text)).toEqual(['2 Example lessons'])
    expect((await search(ofPrice, 'no such')).map(text)).toEqual(['The budget has no such line.'])
  })

  it('are saved one by one', async () => {
    bot.replies[pair] = () => [200, { ...spent, ways: [number] }]
    await opened()
    await press(/^Line names/)
    await chooseLine(ofPrice, 'prizes')
    await press('Example price: Save')
    expect(bot.bodies(pair)).toEqual([
      {
        version: spent.version,
        year: 2026,
        fund: 'main',
        pairs: [{ written: 'Example price', key: 'example-prizes' }]
      } satisfies LinePairsRequest
    ])
    expect(shown()).not.toContain('“Example price”?')
    expect(focused()).toBe('Line names that the budget does not have (1)')
  })

  it('take a number that is typed in full, and tell of other text at the field', async () => {
    bot.replies[pair] = () => [200, spent]
    await opened()
    await press(/^Line names/)
    await typeLine(ofPrice, 'posters')
    expect(shown()).toContain('Choose a line from the list, or empty the field.')
    // The open list lies over the message of the field, so it tells it too.
    expect(text(document.querySelector('.cdx-menu__no-results')!)).toContain(
      'Choose a line from the list, or empty the field.'
    )
    expect(allByRole('button', 'Example price: Save')).toHaveLength(0)
    await typeLine(ofPrice, '1.1')
    expect(shown()).not.toContain('Choose a line from the list, or empty the field.')
    await press('Example price: Save')
    expect((bot.bodies(pair) as LinePairsRequest[])[0]!.pairs[0]!.key).toBe('example-prizes')
  })

  it('are saved together', async () => {
    bot.replies[pair] = () => [200, { ...spent, ways: [] }]
    await opened()
    await press(/^Line names/)
    await chooseLine(ofPrice, 'prizes')
    await chooseLine('Which line is “2.1”?', 'lessons')
    await press('Save all that are chosen (2)')
    const [body] = bot.bodies(pair) as LinePairsRequest[]
    expect(body!.pairs.map(({ key }) => key)).toEqual(['example-lessons', 'example-prizes'])
  })

  it('that lost a zero have no choice, but what helps', async () => {
    const changed = { kind: 'lost-zero' as const, numbers: ['2.1', '2.10'], text: 'x' }
    has({ ways: [{ ...number, changed, likely: null }] })
    await opened()
    await press(/^Line names/)
    expect(shown()).toContain('This may be line 2.1 or 2.10')
    expect(shown()).toContain('Format the column as text')
    expect(allByRole('combobox', /^Which line is/)).toEqual([])
  })

  it('are shown ten first of sixty', async () => {
    has({ ways: Array.from({ length: 60 }, (_, at) => ({ ...price, written: `Name ${at}` })) })
    await opened()
    await press(/^Line names/)
    expect(allByRole('combobox', /^Which line is/)).toHaveLength(10)
    await press('Show all 60')
    expect(allByRole('combobox', /^Which line is/)).toHaveLength(60)
  })

  it('keep what is chosen while they are closed, and when it cannot be saved', async () => {
    bot.replies[pair] = () => [422, { why: 'the reason' }]
    await opened()
    await press(/^Line names/)
    await chooseLine(ofPrice, 'prizes')
    await press(/^Line names/)
    await press(/^Line names/)
    expect((byRole('combobox', ofPrice) as HTMLInputElement).value).toBe('1.1 Example prizes')
    await press('Example price: Save')
    expect(shown()).toContain('Not saved: the reason')
    expect((byRole('combobox', ofPrice) as HTMLInputElement).value).toBe('1.1 Example prizes')
  })

  it('that were said can be taken back', async () => {
    bot.replies[pair] = () => [200, { ...spent, pairs: [] }]
    await opened()
    await press('What you said of line names (1)')
    expect(shown()).toContain('“Example parcels” is line “1.2 Example postage”')
    await press('Example parcels: Take back')
    const [body] = bot.bodies(pair) as LinePairsRequest[]
    expect(body!.pairs).toEqual([{ written: 'Example parcels', key: null }])
  })
})

describe('Payments that are not counted', () => {
  it('are told by reason with their number and sum', async () => {
    await opened()
    expect(shown()).toContain('Not counted yet: 3 payments (600.00 XXX).')
    expect(shown()).toContain('2 payments (500.00 XXX): the budget has no such line')
    expect(shown()).toContain('1 payment (100.00 XXX): the day is missing')
  })

  it('without a line are told as usual, and money received with what to do', async () => {
    const received: TallyView = { rows: 1, sums: [{ currency: 'USD', amount: '9000' }], unsummed: 0 }
    const [noLine] = statement.unused
    has({
      ...statement,
      unused: [{ ...noLine!, received }],
      uncounted: { ...statement.uncounted, received }
    })
    await opened()
    expect(shown()).toContain('In a bank’s statement that is usual')
    expect(shown()).toContain('Money received and put on no line: 1 payment (9,000.00 USD).')
    expect(shown()).toContain('put it on the line of its payment')
    expect(shown()).toContain('Mark the rest “Not from a grant”')
    expect(shown().split(/usual/)).toHaveLength(2)
    expect(shown().split(/received/)).toHaveLength(3)
    expect(shown()).toContain('Not from a grant, as was chosen for them: 1 payment (5.00 USD).')
  })

  it.each([
    'no-fund',
    'in-future',
    'outside-fund',
    'no-year',
    'lost-zero',
    'line-gone',
    'no-amount',
    'no-currency',
    'no-rate'
  ] as UnusedReason[])('have words for %s', async (reason) => {
    has({ unused: [{ ...spent.unused[0]!, reason }] })
    await opened()
    expect(shown()).toMatch(/2 payments \(500\.00 XXX\): [a-z]/)
    expect(shown()).not.toContain(reason)
  })
})

describe('Rates', () => {
  const needed = [
    { currency: 'USD', local: 'XXX', rows: 3, months: [{ month: '2026-01', rows: 2 }, { month: '2026-02', rows: 1 }] }
  ]

  it('are not asked for while no payment needs one', async () => {
    await opened()
    expect(shown()).not.toContain('Rates that payments need')
  })

  it('are asked for the year, or for each month, and saved with those that are there', async () => {
    const kept = { currency: 'EUR', local: 'XXX', period: '2025', rate: '45' }
    has({ rates: [kept], ratesNeeded: needed })
    bot.replies[rates] = () => [200, spent]
    await opened()
    expect(shown()).toContain('3 payments are not counted until you give a rate. How much XXX is 1 USD?')
    await type('All of 2026', '41,5')
    await pick('checkbox', 'A rate for each month')
    await type('February 2026', '42')
    await click(allByRole('button', 'USD / XXX: Save')[0]!)
    expect(bot.bodies(rates)).toEqual([
      {
        version: spent.version,
        year: 2026,
        rates: [
          kept,
          { currency: 'USD', local: 'XXX', period: '2026', rate: '41,5' },
          { currency: 'USD', local: 'XXX', period: '2026-02', rate: '42' }
        ]
      } satisfies RatesRequest
    ])
    expect(focused()).toBe('USD / XXX: Change the rates')
  })

  it('of a budget are offered with where they were found, and taken by a person alone', async () => {
    const rate = { currency: 'USD', local: 'XXX', period: '2026', rate: '41.25' }
    has({ rates: [], ratesNeeded: needed, proposedRates: [{ rate, where: 'plan.xlsx', sheet: 'Budget' }] })
    await opened()
    expect(shown()).toContain('In plan.xlsx, sheet “Budget”: 41.25.')
    expect((byRole('textbox', 'All of 2026') as HTMLInputElement).value).toBe('')
    await press('Take this rate')
    expect((byRole('textbox', 'All of 2026') as HTMLInputElement).value).toBe('41.25')
    expect(bot.count(rates)).toBe(0)
  })
})

describe('Rates that are changed', () => {
  const [kept] = spent.rates

  it('stay open with what is typed when a person looks at another year meanwhile', async () => {
    bot.replies['GET api/budget/2025'] = () => [200, { ...spent, year: 2025, shown: [], rates: [] }]
    await opened()
    await press('USD / XXX: Change the rates')
    await type('All of 2026', '43')
    await select('Year', '2025')
    await select('Year', '2026')
    expect((byRole('textbox', 'All of 2026') as HTMLInputElement).value).toBe('43')
    expect(shown()).not.toContain('What you typed')
  })

  it('are saved whatever the order in which the bot has them', async () => {
    const months = ['2026-02', '2026-01'].map((period) => ({ ...kept!, period, rate: '41' }))
    has({ rates: [kept!, ...months] })
    bot.replies[rates] = () => {
      // Saved, but the answer is lost; the bot has the rates in an order of its own.
      has({ rates: [...months.toReversed(), { ...kept!, rate: '43' }] })
      throw new TypeError('no answer')
    }
    await opened()
    await press('USD / XXX: Change the rates')
    await type('All of 2026', '43')
    await press('USD / XXX: Save')
    expect(shown()).not.toContain('Not saved')
    expect(shown()).not.toContain('did not answer')
    expect(focused()).toBe('USD / XXX: Change the rates')
  })
})

describe('The budget of a running year', () => {
  beforeEach(() => {
    hasFund({ spentNotCompared: 'year-not-over' })
  })

  it('has what was moved, spent and is left, all three as sure as they are', async () => {
    await opened()
    expect(columns().slice(1, 5)).toEqual([
      'Granted, USD',
      'Moved, USD',
      'Spent, at least, USD known up to January 23, 2026',
      'Left, at most, USD'
    ])
    await press('1 Example contests')
    expect(cells('example-prizes').slice(1, 5)).toEqual(['400.50', '+50.50', '100.00', '351.00'])
    expect(cells('example-lessons').slice(1, 5)).toEqual(['400.00', '-50.50', '0.00', '349.50'])
  })

  it('says in the cells what is less sure than the rest', async () => {
    const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
    const sure = { ...lessons, spent: { amount: '0', atLeast: false }, left: { amount: '5', atMost: false } }
    hasFund({ lines: [contests, sure] })
    await opened()
    expect(columns()).toContain('Left, USD')
    expect(cells('example-contests')).toContain('at least 562.50')
    expect(cells('example-contests')).toContain('at most 88.00')
    expect(cells('example-lessons')).toContain('5.00')
  })

  it('says always up to which day, and once why it is at least that, with the way there', async () => {
    await opened()
    expect(shown()).toContain('The payments of this fund are known up to January 23, 2026.')
    expect(shown()).toContain('3 payments of this fund are not counted yet')
    expect(shown().match(/are not counted yet\./g)).toHaveLength(1)
    await press('See why')
    expect(focused()).toBe('Why payments are not counted')
  })

  it('counts there the payments and tables of this fund alone, and says which may be of any', async () => {
    const [ofMain] = spent.unused
    const paid = { ...ofMain!.paid, rows: 7 }
    const ofOther = { ...undated, name: 'theirs.csv', asked: { ...undated.asked, fund: 'other' } }
    const byColumn = {
      ...undated,
      name: 'both.csv',
      asked: { ...undated.asked, fund: null, columns: { ...undated.asked.columns, fund: 'Grant' } }
    }
    hasFund({ spentNotCompared: 'year-not-over' })
    has({
      shown: [{ ...main, spentNotCompared: 'year-not-over' }],
      tables: { ...spent.tables, chosen: [table, undated, ofOther, byColumn] },
      unused: [
        ofMain!,
        { ...ofMain!, fund: 'other', paid: { ...paid, rows: 11 } },
        { ...ofMain!, fund: null, reason: 'no-fund', paid }
      ]
    })
    await opened()
    const reach = text(byRole('list', /^What was spent is at least this/))
    expect(reach).toContain('2 payments of this fund are not counted yet.')
    expect(reach).toContain('7 payments that may be of any fund are not counted yet.')
    expect(reach).not.toContain('11')
    expect(reach).toContain('“undated.csv” could not be read.')
    expect(reach).toContain('“both.csv” could not be read. It may have payments of any fund.')
    expect(reach).not.toContain('theirs.csv')
  })

  it('says that it may be too high where payments may be counted twice, and nothing there of money received', async () => {
    const [ofMain] = spent.unused
    const received: TallyView = { rows: 2, sums: [{ currency: 'USD', amount: '30' }], unsummed: 0 }
    const refund = { ...ofMain!, reason: 'no-line' as const, needsLine: true, paid: nothing, received }
    // Nothing is lacking, so that the sums would be told as they are.
    const sure = (line: BudgetLineView): BudgetLineView => ({
      ...line,
      spent: line.spent && { ...line.spent, atLeast: false },
      left: line.left && { ...line.left, atMost: false },
      under: line.under.map(sure)
    })
    const total = {
      ...main.total,
      spent: main.total.spent && { ...main.total.spent, atLeast: false },
      left: main.total.left && { ...main.total.left, atMost: false }
    }
    const exact = { ...main, maybeTwice: 3, lines: main.lines.map(sure), total }
    has({ shown: [exact], unused: [refund, { ...refund, fund: 'other', received: { ...received, rows: 9 } }] })
    await opened()
    expect(shown()).not.toContain('What was spent is at least this')
    expect(shown()).toContain('3 payments may be counted twice: the sum may be too high.')
    expect(shown()).not.toMatch(/received|refund/)
  })

  it('says a day after the year with its year, and none that is not known', async () => {
    hasFund({ until: '2027-01-15', since: null })
    await opened()
    expect(shown()).toContain('The payments of this fund are known up to January 15, 2027.')
  })

  it('tells of tables that begin late', async () => {
    hasFund({ since: '2026-03-04', until: '2026-05-06', beginLate: true })
    await opened()
    expect(shown()).toContain('The payments of this fund are known for March 4 – May 6, 2026.')
    expect(shown()).toContain('The tables have no payments before March 4, 2026')
  })

  it('does not break where tables begin after the last payment', async () => {
    hasFund({ since: '2027-02-01', until: '2027-01-15', beginLate: true })
    await opened()
    expect(shown()).toContain('The payments of this fund are known up to January 15, 2027.')
  })

  it('never has 0 for what is not known', async () => {
    const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
    hasFund({ lines: [contests, { ...lessons, spent: null, left: null }] })
    await opened()
    expect(cells('example-lessons').slice(3, 5)).toEqual(['not known', 'not known'])
  })

  it('says of a fund without a payment that nothing is known', async () => {
    const bare = (line: BudgetLineView): BudgetLineView => ({ ...line, spent: null, left: null, under: line.under.map(bare) })
    hasFund({ until: null, since: null, lines: main.lines.map(bare), total: { ...main.total, spent: null, left: null } })
    await opened()
    expect(shown()).toContain('no payment of this fund in 2026, so it is not known what was spent')
    expect(columns().join()).not.toContain('Spent')
  })

  it('marks a line over its budget in words and by an icon', async () => {
    await opened()
    await press('1 Example contests')
    const row = tree().querySelector('[data-line="example-postage"]')!
    expect(text(row)).toContain('over the budget')
    expect(row.querySelector('.budget-tree__exceeds .cdx-icon')).not.toBeNull()
    expect(text(tree().querySelector('[data-line="example-prizes"]')!)).not.toContain('over the budget')
  })

  it('has the table first, and tells above it how many lines are over, with the way to them', async () => {
    await opened()
    expect(shown()).toContain('1 line is over its budget.')
    expect(tree().querySelector('[data-line="example-postage"]')).toBeNull()
    await press('Show it')
    expect(tree().querySelector('[data-line="example-postage"]')).not.toBeNull()
    expect(focused()).toBe('1.2 Example postage')
    const checks = [...document.querySelectorAll<HTMLElement>('.checks')][0]!
    expect(tree().compareDocumentPosition(checks) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(text(checks)).not.toContain('Example postage')
  })

  it('has a line over its budget explained in its details, and says so in the table', async () => {
    const [finding] = main.findings
    await opened()
    await press('Show it')
    await openLine('Example postage')
    expect(shown()).toContain('199.50 was granted with what was moved, and at least 462.50 was spent')
    await press(/^“1.2 Example postage”.*: explain$/)
    await type(/^Reason/, 'Dearer stamps')
    bot.replies['PUT api/budget/explained'] = () => [
      200,
      hasFund({
        spentNotCompared: 'year-not-over',
        findings: [],
        explained: [{ finding: finding!, reason: 'Dearer stamps' }]
      })
    ]
    await press('Save')
    expect(shown()).toContain('Your explanation: Dearer stamps')
    expect(text(tree().querySelector('[data-line="example-postage"]')!)).toContain('over the budget, explained')
    expect(shown()).not.toContain('1 line is over its budget.')
    expect(shown()).toContain('Every line over its budget is explained.')
    expect(shown()).not.toContain('Explained (1)')
    expect(focused()).toMatch(/Change the reason$/)
  })

  it('keeps an explanation that is typed while its line is closed, and tells one that is refused', async () => {
    bot.replies['PUT api/budget/explained'] = () => [422, { why: 'the reason' }]
    await opened()
    await press('Show it')
    await openLine('Example postage')
    await press(/^“1.2 Example postage”.*: explain$/)
    await type(/^Reason/, 'Dearer stamps')
    await openLine('Example postage')
    expect(shown()).not.toContain('What you typed')
    await openLine('Example postage')
    expect((byRole('textbox', /^Reason/) as HTMLInputElement).value).toBe('Dearer stamps')
    await press('Save')
    await openLine('Example postage')
    expect(shown()).toContain('What you typed: “Dearer stamps”')
  })

  it('says of a line that is over by those under it that it is', async () => {
    const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
    hasFund({ lines: [{ ...contests, over: true }, lessons] })
    await opened()
    // The line above is over by the same money, and counts for none.
    expect(shown()).toContain('1 line is over its budget.')
    expect(text(tree().querySelector('[data-line="example-contests"]')!)).toContain(
      'over the budget because of lines under it'
    )
  })

  it('goes by all lines under a line, however deep, for what is explained', async () => {
    const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
    const [finding] = main.findings
    const [prizes, postage] = contests.under as [BudgetLineView, BudgetLineView]
    const middle = { ...prizes, key: 'middle', name: 'Example middle', over: false, under: [postage] }
    const markOf = (line: string) => text(tree().querySelector(`[data-line="${line}"] .budget-tree__exceeds`)!)
    hasFund({
      lines: [{ ...contests, over: true, under: [middle] }, lessons],
      findings: [],
      explained: [{ finding: finding!, reason: 'Dearer stamps' }]
    })
    await opened()
    expect(shown()).toContain('Every line over its budget is explained.')
    expect(markOf('example-contests')).toBe('over the budget, explained')
  })

  it('says of no line that it is explained while one deep under it is not', async () => {
    const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
    const [finding] = main.findings
    const [prizes, postage] = contests.under as [BudgetLineView, BudgetLineView]
    const middle = { ...prizes, key: 'middle', name: 'Example middle', over: false, under: [postage] }
    hasFund({
      lines: [{ ...contests, over: true, under: [{ ...prizes, over: true }, middle] }, lessons],
      explained: [{ finding: { ...finding!, key: 'other', line: prizes.key }, reason: 'Dearer prizes' }]
    })
    await opened()
    expect(text(tree().querySelector('[data-line="example-contests"] .budget-tree__exceeds')!)).toBe(
      'over the budget because of lines under it'
    )
    // Those that are explained can be found too.
    expect(shown()).toContain('1 line is over its budget.')
    expect(shown()).toContain('1 more is explained.')
    await press('Show the explained one')
    expect(focused()).toBe('1.1 Example prizes')
    await press('Show it')
    expect(focused()).toBe('1.2 Example postage')
  })

  it('has a way to the lines when all of them are explained', async () => {
    hasFund({ findings: [], explained: [{ finding: main.findings[0]!, reason: 'Dearer stamps' }] })
    await opened()
    expect(shown()).toContain('Every line over its budget is explained.')
    await press('Show it')
    expect(focused()).toBe('1.2 Example postage')
  })

  it('tells of the whole fund at its total', async () => {
    const [finding] = main.findings
    hasFund({ findings: [finding!, { ...finding!, key: 'all', line: null }] })
    await opened()
    expect(shown()).toContain('The whole fund is over its budget.')
    expect(text(tree().querySelector('[data-line=""], .budget-tree__row--total')!)).toContain('over the budget')
    await press('Total: Details')
    expect(shown()).toContain('The whole fund: 199.50 was granted, and at least 462.50 was spent.')
  })

  it('ends with all that was spent of all funds', async () => {
    const others: TallyView = { rows: 2, sums: [{ currency: 'EUR', amount: '30' }], unsummed: 0 }
    has({ allSpent: { ...spent.allSpent!, others } })
    await opened()
    expect(shown()).toContain('All that was spent in 2026, of all funds: at least 22,500.00 XXX.')
    expect(shown()).toContain('in other currencies: 2 payments (30.00 EUR)')
  })

  it('names each fund of whose spending nothing is known, with the way to add a table', async () => {
    const missing = missingSample as unknown as BudgetAnswer
    bot.replies[get] = () => [200, missing]
    await opened()
    expect(shown()).toContain('of all funds: at least 490.00 USD.')
    expect(shown()).toContain('Nothing is known of the spending of “Camp”, so there may be more.')
    await press('Camp: Add a table of its payments')
    expect(focused()).toBe('File')
    hasColumns([column('Date', { proposal: 'date' }), column('Sum', { proposal: 'amount' })])
    await select('File', 'plan.xlsx')
    expect(text(byRole('combobox', 'Fund of these payments'))).toContain('Camp')
  })

  it('names the table of such a fund that did not read, which is not to be added again', async () => {
    const missing = missingSample as unknown as BudgetAnswer
    const unread = { ...undated, name: 'camp.csv', asked: { ...undated.asked, file: 'camp.csv', fund: 'camp' } }
    const tables = { ...missing.tables, chosen: [...missing.tables.chosen, unread] }
    bot.replies[get] = () => [200, { ...missing, tables }]
    await opened()
    expect(shown()).toContain('The table “camp.csv” of “Camp” could not be read, so there may be more.')
    expect(shown()).not.toContain('Nothing is known of the spending of')
    expect(allByRole('button', /Add a table of its payments/)).toEqual([])
    // One that another stands for is not to be mended.
    const replaced = { ...missing.tables, chosen: [{ ...unread, replaced: true }] }
    bot.replies[get] = () => [200, { ...missing, tables: replaced }]
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    expect(shown()).toContain('Nothing is known of the spending of “Camp”')
  })

  it('names it also where nothing is known of any sum', async () => {
    has({
      tables: { ...spent.tables, chosen: [table] },
      allSpent: { currency: null, sum: null, rows: 0, others: nothing, missingFunds: ['main'], atLeast: true }
    })
    await opened()
    expect(shown()).toContain('Nothing is known of the spending of “')
    expect(shown()).not.toContain('All that was spent')
  })

  it('names none where all are known', async () => {
    await opened()
    expect(shown()).not.toContain('there may be more')
  })
})

describe('The budget of a year that is over', () => {
  const reported = { amount: '500', sources: [], published: false, atLeast: false }

  it('has what was reported, and what the payments make by a switch', async () => {
    const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
    hasFund({ lines: [{ ...contests, reported }, lessons], spentNotCompared: 'unused' })
    await opened()
    expect(columns().slice(1, 4)).toEqual(['Granted, USD', 'Moved, USD', 'Spent (reported), USD'])
    expect(columns().join()).not.toContain('Left')
    expect(shown()).toContain('The report was not compared with the payments: some of them are not counted yet')
    await pick('checkbox', 'Show what the payments make')
    expect(columns().join()).toContain('Spent, at least, USD')
    expect(columns().join()).toContain('Left, at most, USD')
  })

  it('has its moves, and takes others, without a table of payments', async () => {
    const bare = (line: BudgetLineView): BudgetLineView => ({
      ...line, reported, spent: null, left: null, months: [], over: false, under: line.under.map(bare)
    })
    const total = { ...main.total, reported, spent: null, left: null }
    has({
      tables: { ...spent.tables, chosen: [] },
      shown: [{ ...main, lines: main.lines.map(bare), total, findings: [], spentNotCompared: null }]
    })
    bot.replies[move] = () => [422, { why: 'the reason' }]
    await opened()
    expect(columns().slice(1, 4)).toEqual(['Granted, USD', 'Moved, USD', 'Spent (reported), USD'])
    expect(allByRole('checkbox', 'Show what the payments make')).toEqual([])
    await openLine('Example lessons')
    expect(shown()).toContain('January 31, 2026: 50.50 to “1.1 Example prizes”. More prizes')
    await press('Example lessons: Move money from this line')
    expect(allByRole('textbox', 'Why?')).toHaveLength(1)
  })

  it('has its moves beside a switch that hides the payments alone', async () => {
    const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
    hasFund({ lines: [{ ...contests, reported }, lessons], spentNotCompared: 'unused' })
    await opened()
    expect(columns().join()).toContain('Moved, USD')
    await press('1 Example contests')
    await openLine('Example prizes')
    expect(shown()).toContain('More prizes')
    expect(shown()).not.toContain('Spent by month')
    await pick('checkbox', 'Show what the payments make')
    expect(shown()).toContain('Spent by month')
  })

  it('says that a line is over by the payments while these are hidden', async () => {
    const [contests, lessons] = main.lines as [BudgetLineView, BudgetLineView]
    hasFund({ lines: [{ ...contests, over: true, reported }, lessons], spentNotCompared: 'unused' })
    await opened()
    const markOf = (line: string) => text(tree().querySelector(`[data-line="${line}"] .budget-tree__exceeds`)!)
    expect(shown()).toContain('By the payments: 1 line is over its budget.')
    expect(markOf('example-contests')).toBe('over the budget by the payments, because of lines under it')
    await press('Show it')
    expect(markOf('example-postage')).toBe('over the budget by the payments')
    await pick('checkbox', 'Show what the payments make')
    expect(shown()).not.toContain('By the payments:')
    expect(markOf('example-postage')).toBe('over the budget')
  })

  it('has the payments at once when nothing was reported', async () => {
    hasFund({ spentNotCompared: 'not-to-the-end' })
    await opened()
    expect(columns().join()).toContain('Spent, at least, USD')
    expect(allByRole('checkbox', 'Show what the payments make')).toEqual([])
  })
})

describe('An open line', () => {
  it('has its months and its moves', async () => {
    await opened()
    await press('1 Example contests')
    await openLine('Example prizes')
    const months = byRole('region', '1.1 Example prizes: Spent by month').querySelector('table')!
    expect([...months.tBodies[0]!.rows].map((row) => [...row.cells].map(text))).toEqual([
      ['January 2026', '100.00']
    ])
    expect(shown()).toContain('January 31, 2026: 50.50 from “2 Example lessons”. More prizes')
  })

  it('offers no move from the total', async () => {
    await opened()
    await openLine('Total')
    expect(allByRole('button', /Move money/)).toEqual([])
  })

  async function openMove(): Promise<void> {
    await openLine('Example lessons')
    await press('Example lessons: Move money from this line')
  }

  it('goes to a line whose number is typed, and not out while other text stands there', async () => {
    bot.replies[move] = () => [200, spent]
    await opened()
    await openMove()
    await fillMove()
    await typeLine('To which line?', 'posters')
    expect(shown()).toContain('Choose a line from the list, or empty the field.')
    await press('Move')
    expect(bot.count(move)).toBe(0)
    expect(document.activeElement).toBe(byRole('combobox', 'To which line?'))
    await typeLine('To which line?', '1.1')
    await press('Move')
    expect(bot.bodies(move)).toHaveLength(1)
    expect((bot.bodies(move)[0] as { to: string }).to).toBe('example-prizes')
  })

  async function fillMove(amount = '50'): Promise<void> {
    await chooseLine('To which line?', 'prizes')
    await type('How much, in USD?', amount)
    await new DOMWrapper(document.querySelector<HTMLInputElement>('form input[type=date]')!).setValue('2026-02-01')
    await type('Why?', 'More of them')
    await settled()
  }

  it('moves money, with what both lines have after it as the bot reckons it', async () => {
    bot.replies[move] = () => [200, spent]
    await opened()
    await openMove()
    expect((await search('To which line?', '')).map(text)).not.toContain('2 Example lessons')
    await fillMove()
    expect(shown()).toContain('“2 Example lessons” will have 350.00; left: at most 0.00.')
    expect(shown()).toContain('“1.1 Example prizes” will have 450.50; left: at most 450.50.')
    await press('Move')
    expect(bot.bodies(move)).toEqual([
      {
        version: spent.version,
        year: 2026,
        fund: 'main',
        date: '2026-02-01',
        from: 'example-lessons',
        to: 'example-prizes',
        amount: '50',
        reason: 'More of them'
      } satisfies MoveRequest
    ])
    expect(focused()).toBe('Example lessons: Move money from this line')
  })

  it('tells nothing above the button while a mouse is pressed on it', async () => {
    bot.replies[move] = () => [200, spent]
    await opened()
    await openMove()
    await fillMove()
    await type('How much, in USD?', '60')
    const button = byRole('button', 'Move')
    await new DOMWrapper(button).trigger('mousedown')
    await settled()
    expect(shown()).not.toContain('will have')
    await new DOMWrapper(button).trigger('mouseup')
    await flushPromises()
    expect(shown()).toContain('will have')
  })

  it('warns when less than nothing is left, and moves all the same', async () => {
    const over = { ...triedSample.from, left: { amount: '-100', atMost: true }, over: true }
    bot.replies[tried] = () => [200, { ...triedSample, from: over }]
    await opened()
    await openMove()
    await fillMove('450')
    expect(shown()).toContain('“2 Example lessons” will be over its budget. You can save this all the same.')
    expect(isReady('Move')).toBe(true)
  })

  it('says beside the day when it cannot be that one', async () => {
    bot.replies[tried] = () => [422, { why: 'date: the day is after today' }]
    await opened()
    await openMove()
    await fillMove()
    const words = 'Choose a day of the fund that is not after today.'
    expect(shown()).toContain(words)
    expect(isReady('Move')).toBe(false)
    // While no day is chosen, the page asks by one of its own.
    await new DOMWrapper(document.querySelector<HTMLInputElement>('form input[type=date]')!).setValue('')
    await settled()
    expect(shown()).not.toContain(words)
  })

  it('says beside the sum when it is none', async () => {
    bot.replies[tried] = () => [422, { why: 'amount: the amount that is moved is a sum above 0' }]
    await opened()
    await openMove()
    await fillMove('much')
    expect(shown()).toContain('Write a sum above 0')
    expect(describedBy(byRole('textbox', 'How much, in USD?'))).toContain('Write a sum above 0')
  })

  it('keeps a move that is typed while the line is closed, and tells it when the line is gone', async () => {
    await opened()
    await openMove()
    await fillMove()
    await openLine('Example lessons')
    await openLine('Example lessons')
    expect((byRole('textbox', 'Why?') as HTMLInputElement).value).toBe('More of them')
    bot.replies[move] = () => [409, { why: 'gone' }]
    hasFund({ lines: [main.lines[0]!] })
    await press('Move')
    expect(shown()).toContain('does not have this any more')
    expect(shown()).toContain('More of them')
  })

  it('closes the form by Escape, but not from the day', async () => {
    await opened()
    await openMove()
    const date = document.querySelector<HTMLInputElement>('form input[type=date]')!
    await new DOMWrapper(date).trigger('keydown', { key: 'Escape' })
    expect(allByRole('textbox', 'Why?')).toHaveLength(1)
    await new DOMWrapper(byRole('textbox', 'Why?')).trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(allByRole('textbox', 'Why?')).toEqual([])
    expect(focused()).toBe('Example lessons: Move money from this line')
  })

  it('takes a move back after a question, by all that it has', async () => {
    bot.replies[remove] = () => [200, hasFund({ lines: main.lines.map((line) => ({ ...line, moves: [] })) })]
    await opened()
    await openLine('Example lessons')
    await press(/Take back$/)
    expect(bot.count(remove)).toBe(0)
    expect(text(byRole('dialog'))).toContain('More prizes')
    await press('Take back')
    const { outsideFund: _, ...has } = main.lines[1]!.moves[0]!
    expect(bot.bodies(remove)).toEqual([
      { version: spent.version, year: 2026, fund: 'main', ...has } satisfies MoveRemoval
    ])
    expect(focused()).toBe('Example lessons: Move money from this line')
  })
})

describe('What is long', () => {
  const differences = (count: number) =>
    Array.from({ length: count }, (_, at) => ({
      ...main.findings[0]!,
      check: 'parts-differ' as const,
      line: 'example-contests',
      key: `key-${at}`
    }))

  it('has more than three differences closed, and all of them once it is opened', async () => {
    hasFund({ findings: differences(31) })
    await opened()
    expect(allByRole('button', /: explain$/)).toEqual([])
    await press('What does not add up (31)')
    expect(allByRole('button', /: explain$/)).toHaveLength(31)
  })

  it('has three differences open', async () => {
    hasFund({ findings: differences(3) })
    await opened()
    expect(allByRole('button', /: explain$/)).toHaveLength(3)
    expect(allByRole('button', 'What does not add up (3)')).toEqual([])
  })

  it('keeps a difference in sight that a person explains, also once the list is closed', async () => {
    hasFund({ findings: differences(4) })
    await opened()
    await press('What does not add up (4)')
    await click(allByRole('button', /: explain$/)[2]!)
    await type(/^Reason/, 'Rounded')
    await press('What does not add up (4)')
    expect((byRole('textbox', /^Reason/) as HTMLInputElement).value).toBe('Rounded')
    expect(shown()).not.toContain('What you typed')
    await click(allByRole('button', 'Cancel').at(-1)!)
    expect(allByRole('textbox', /^Reason/)).toEqual([])
    expect(focused()).toBe('What does not add up (4)')
  })

  it('offers the lines as soon as a person comes to an empty field', async () => {
    await opened()
    await press(/^Line names/)
    byRole('combobox', 'Which line is “Example price”?').focus()
    await flushPromises()
    expect(byRole('combobox', 'Which line is “Example price”?').getAttribute('aria-expanded')).toBe('true')
  })
})

describe('What was typed and is not there to be saved any more', () => {
  async function seen(): Promise<void> {
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
  }

  it('is told: a line that was chosen for a name', async () => {
    await opened()
    await press(/^Line names/)
    await chooseLine('Which line is “Example price”?', 'prizes')
    has({ ways: [number] })
    await seen()
    expect(shown()).toContain('does not have this any more')
    expect(shown()).toContain('What you typed: “1.1 Example prizes”')
    await press('Example price: Dismiss')
    expect(shown()).not.toContain('does not have this any more')
  })

  it('is told: a rate that no payment needs any more', async () => {
    const needed = [{ currency: 'EUR', local: 'XXX', rows: 1, months: [{ month: '2026-01', rows: 1 }] }]
    has({ ratesNeeded: needed })
    await opened()
    await type('All of 2026', '45')
    has({ ratesNeeded: [] })
    await seen()
    expect(shown()).toContain('What you typed: “1 EUR is 45 XXX, for 2026”')
  })

  it('stays when the page is left for another tab', async () => {
    await opened()
    await openLine('Example lessons')
    await press('Example lessons: Move money from this line')
    await type('Why?', 'More of them')
    const event = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(event)
    expect(event.defaultPrevented).toBe(true)
  })
})

describe('What is private', () => {
  it('stays out of the address, the storage, and the request for single payments is never made', async () => {
    const kept = vi.spyOn(Storage.prototype, 'setItem')
    await opened()
    await press(/^Line names/)
    await chooseLine('Which line is “Example price”?', 'prizes')
    await openLine('Example lessons')
    expect(kept).not.toHaveBeenCalled()
    expect(location.hash).toBe('#budget')
    expect(bot.asked.filter(({ route }) => route.includes('payments'))).toEqual([])
  })

  it('is told in Ukrainian without a word left in English', async () => {
    setLanguage('uk')
    await opened()
    expect(shown()).toContain('Що витрачено у 2026 році')
    expect(shown()).toContain('Платежі цього фонду відомі до 23 січня 2026')
    expect(shown()).toContain('3 платежі цього фонду ще не враховано')
  })
})
