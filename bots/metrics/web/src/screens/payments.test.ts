import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from '../App.vue'
import paymentsSample from '../api/samples/budget-payments.json'
import statementSample from '../api/samples/budget-statement.json'
import project from '../api/samples/project.json'
import counting from '../api/samples/run-counting.json'
import type {
  BudgetAnswer,
  CategoriesRequest,
  ChosenPart,
  PaymentsAnswer,
  PaymentsRequest,
  PaymentView
} from '../api/types'
import { setLanguage } from '../i18n/messages'
import { FakeBot, held } from '../testing/bot'
import { allByRole, byRole, text } from '../testing/find'

const budget = 'GET api/budget/2026'
const list = 'GET api/budget/payments/2026'
const put = 'PUT api/budget/payments'
const categories = 'PUT api/budget/categories'

const statement = statementSample as unknown as BudgetAnswer
const sample = paymentsSample as unknown as PaymentsAnswer
const [fee, parcel, before, prizes] = sample.payments as [
  PaymentView,
  PaymentView,
  PaymentView,
  PaymentView
]

const postage: ChosenPart = {
  fund: 'main',
  year: 2026,
  key: 'example-postage',
  noGrant: false,
  category: 'postage',
  part: null
}

const parcelName = 'January 20, 2026, 60.00 USD, Example courier'
const beforeName = 'January 12, 2026, 90.00 USD, Example courier'
const prizesName = 'January 10, 2026, 400.00 USD, Example shop'

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#budget')
  setLanguage('en')
  bot = new FakeBot()
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025, 2026], reports: [] }]
  bot.replies['GET api/reports/2026'] = () => [404, { why: 'none' }]
  has()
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

/** What the bot has from now on. */
function has(of: Partial<PaymentsAnswer> = {}, view: Partial<BudgetAnswer> = {}): BudgetAnswer {
  const version = of.version ?? sample.version
  const answer = { ...statement, payments: { ...statement.payments, version }, ...view }
  bot.replies[budget] = () => [200, answer]
  bot.replies[list] = () => [200, { ...sample, ...of }]
  return answer
}

/** Takes what is saved, and has it from then on. */
function saves(): void {
  let now = sample
  bot.replies[put] = (body) => {
    const { payments } = body as PaymentsRequest
    const version = `${now.version}+`
    const changed = now.payments.map((one) => {
      const own = payments.find(({ document }) => document === one.document)
      return own ? chosen(one, own.parts) : one
    })
    now = { ...now, version, payments: changed }
    return [200, has(now)]
  }
}

function chosen(of: PaymentView, parts: ChosenPart[]): PaymentView {
  const [first] = parts
  return {
    ...of,
    choice: parts.length ? parts : null,
    parts: parts.length
      ? parts.map(({ fund, year, key, noGrant, category, part }) => ({
          amount: part ?? of.amount,
          category,
          line: fund === null ? null : { fund, year, key: key! },
          noGrant,
          reason: fund === null && !noGrant ? 'no-line' : null
        }))
      : [{ amount: of.amount, category: null, line: null, noGrant: false, reason: 'no-line' }],
    suggested: first ? [] : of.suggested
  }
}

/** As many payments as `count`, each to another payee, none on a line. */
function many(count: number, of: (at: number) => Partial<PaymentView> = () => ({})): PaymentView[] {
  return Array.from({ length: count }, (_, at) => ({
    ...parcel,
    document: `m${at}`,
    payee: `Example payee ${at}`,
    others: [],
    suggested: [],
    suggestedCategories: [],
    ...of(at)
  }))
}

async function opened(): Promise<void> {
  mount(App, { attachTo: document.body })
  await flushPromises()
}

/** Opens the list as a person does who sees that a payment is not counted yet. */
async function openedList(): Promise<void> {
  await opened()
  await press('Put 1 payment on budget lines')
}

async function click(element: HTMLElement): Promise<void> {
  element.focus()
  await new DOMWrapper(element).trigger('click')
  await flushPromises()
}

async function press(name: string | RegExp): Promise<void> {
  await click(byRole('button', name))
}

async function tick(name: string | RegExp, on = true): Promise<void> {
  await new DOMWrapper(byRole('checkbox', name)).setValue(on)
  await flushPromises()
}

async function type(name: string | RegExp, words: string): Promise<void> {
  await new DOMWrapper(byRole('textbox', name)).setValue(words)
  await flushPromises()
}

async function select(name: string | RegExp, option: string): Promise<void> {
  const box = byRole('combobox', name)
  await click(box)
  const own = document.getElementById(box.getAttribute('aria-controls')!)!
  const found = [...own.querySelectorAll<HTMLElement>('[role=option]')].filter(
    (one) => text(one) === option
  )
  expect(found, `${String(name)}: ${option}`).toHaveLength(1)
  await click(found[0]!)
}

async function chooseLine(name: string | RegExp, words: string): Promise<void> {
  const box = byRole('combobox', name)
  box.focus()
  await flushPromises()
  await new DOMWrapper(box).setValue(words)
  await flushPromises()
  const own = document.getElementById(box.getAttribute('aria-controls')!)!
  await click(own.querySelector<HTMLElement>('[role=option]')!)
}

async function show(which: string): Promise<void> {
  await select('Show', which)
}

/** The payments that are shown, by their names. */
function names(): string[] {
  return allByRole('listitem')
    .filter((one) => one.dataset.payment !== undefined)
    .map((one) => one.getAttribute('aria-label')!)
}

function row(name: string): string {
  return text(rowOf(name))
}

function rowOf(name: string): HTMLElement {
  return byRole('listitem', name)
}

function said(): PaymentsRequest | undefined {
  return bot.bodies(put).at(-1) as PaymentsRequest | undefined
}

/** The section of the list, when it is open. */
function lists(): HTMLElement[] {
  return [...document.querySelectorAll<HTMLElement>('section')].filter((one) =>
    text(one).startsWith('Payments of ')
  )
}

function screen(): string {
  const [own] = lists()
  return text(own!)
}

function focused(): string {
  const now = document.activeElement!
  if (now instanceof HTMLInputElement) return [...(now.labels ?? [])].map(text).join(' ')
  return now.getAttribute('aria-label') ?? text(now)
}

function status(): string {
  return allByRole('status').map(text).join(' ').trim()
}

function alerts(): string {
  return allByRole('alert').map(text).join(' ').trim()
}

describe('The way to the list', () => {
  it('leads from the payments that are not counted yet to those without a line, and back', async () => {
    await opened()
    expect(bot.count(list)).toBe(0)
    await press('Put 1 payment on budget lines')
    expect(bot.count(list)).toBe(1)
    expect(focused()).toMatch(/^Payments of 2026/)
    expect(screen()).toContain('Not on a line yet: 1 payment (60.00 USD).')
    expect(names()).toEqual([parcelName])
    await press('Back to the budget')
    expect(focused()).toBe('Put 1 payment on budget lines')
    expect(lists()).toHaveLength(0)
  })

  it('tells what has a line and waits for a rate', async () => {
    const nothing = { rows: 0, sums: [], unsummed: 0 }
    const paid = { rows: 2, sums: [{ currency: 'XTS', amount: '80.00' }], unsummed: 0 }
    has({}, { unused: [{ fund: null, year: null, reason: 'no-rate', paid, received: nothing }] })
    await opened()
    await press('Look at the payments')
    expect(screen()).toContain(
      'On lines, but not counted until you give a rate among the spending of the budget: 2 payments (80.00 XTS).'
    )
  })

  it('leads from the sentence at a fund too', async () => {
    await opened()
    await press('Put them on lines')
    expect(names()).toEqual([parcelName])
    await press('Back to the budget')
    expect(focused()).toBe('Put them on lines')
  })

  it('is there when every payment is on a line, to look at them all', async () => {
    const nothing = { rows: 0, sums: [], unsummed: 0 }
    has({}, { unused: [], uncounted: { paid: nothing, received: nothing } })
    await opened()
    await press('Look at the payments')
    expect(names()).toHaveLength(4)
    expect(screen()).toContain('No payment waits for a line.')
  })

  it('has nothing of a payment in the address, the title or the storage, nor after it is closed', async () => {
    await openedList()
    const words = /courier|parcels/i
    expect(document.body.textContent).toMatch(words)
    expect(location.href + document.title + document.cookie).not.toMatch(words)
    expect(JSON.stringify({ ...localStorage, ...sessionStorage, state: history.state })).not.toMatch(words)
    await press('Back to the budget')
    expect(document.documentElement.outerHTML).not.toMatch(words)
    // It is asked for anew.
    await press('Put 1 payment on budget lines')
    expect(bot.count(list)).toBe(2)
  })
})

describe('A payment', () => {
  it('tells whom and what for, in which files it is, and where it is', async () => {
    await openedList()
    expect(row(parcelName)).toContain('Parcels')
    expect(row(parcelName)).toContain('In “statement.csv” and “later.csv”')
    expect(row(parcelName)).toContain('Not on a line yet')
    await show('Everything')
    expect(names()).toHaveLength(4)
    expect(row(beforeName)).toContain('1.2 Example postage')
    expect(row(beforeName)).toContain('Postage')
    expect(row(prizesName)).toContain('350.00 USD: On the line 1.1 Example prizes, Prizes')
    expect(row(prizesName)).toContain('50.00 USD: On the line 1.2 Example postage, no category')
    expect(row('January 21, 2026, 5.00 USD, Example bank')).toContain('Not from a grant')
  })

  it('is put on a line and gets a category with one press', async () => {
    saves()
    await openedList()
    await press(`${parcelName}: Choose`)
    await chooseLine('Budget line', '1.1')
    await select('Category', 'Prizes')
    await press('Save')
    expect(said()).toEqual({
      version: sample.version,
      year: 2026,
      offered: null,
      payments: [
        {
          day: '2026-01-20',
          amount: '60',
          currency: 'USD',
          document: '13',
          nth: 1,
          of: 1,
          parts: [{ ...postage, key: 'example-prizes', category: 'prizes' }]
        }
      ]
    })
    expect(status()).toContain('Saved for 1 payment.')
    expect(status()).toContain('Left on “1.1 Example prizes”: at most 50.50 USD.')
    expect(status()).not.toMatch(/courier|parcels/i)
    // Nothing is left under this filter, so the focus is not lost with the row.
    expect(names()).toEqual([])
    expect(focused()).toMatch(/^Payments of 2026/)
  })

  it('gets a line alone, or a category alone, and is said not to be from a grant', async () => {
    saves()
    await openedList()
    await press(`${parcelName}: Choose`)
    expect(byRole('button', 'Save')).toHaveProperty('disabled', true)
    await chooseLine('Budget line', '1.1')
    await press('Save')
    expect(said()!.payments[0]!.parts).toEqual([{ ...postage, key: 'example-prizes', category: null }])
    await show('Everything')
    await press(`${parcelName}: Change`)
    await tick('Not from a grant')
    await press('Save')
    expect(said()!.payments[0]!.parts).toEqual([
      { fund: null, year: null, key: null, noGrant: true, category: null, part: null }
    ])
    await press(`${parcelName}: Change`)
    await tick('Not from a grant', false)
    await select('Category', 'Travel')
    await press('Save')
    expect(said()!.payments[0]!.parts).toEqual([
      { fund: null, year: null, key: null, noGrant: false, category: 'travel', part: null }
    ])
  })

  it('has its form closed by Escape only while nothing is typed there', async () => {
    await openedList()
    await press(`${parcelName}: Choose`)
    await chooseLine('Budget line', '1.1')
    // In the field of lines it closes their list alone.
    const escapes = async () => {
      await new DOMWrapper(byRole('checkbox', 'Not from a grant')).trigger('keydown', { key: 'Escape' })
      await flushPromises()
    }
    await escapes()
    expect(byRole('combobox', 'Budget line')).toHaveProperty('value', '1.1 Example prizes')
    await press('Cancel')
    await press(`${parcelName}: Choose`)
    await escapes()
    expect(allByRole('combobox', 'Budget line')).toHaveLength(0)
  })

  it('has what was chosen taken back when all is emptied', async () => {
    saves()
    await openedList()
    await show('Chosen by hand')
    expect(names()).toHaveLength(3)
    await press(`${beforeName}: Change`)
    await press('Take back what was chosen')
    expect(said()!.payments[0]!.parts).toEqual([])
  })

  it('of which the day or the sum is not known can only be mended in its file', async () => {
    const parts = [{ amount: null, category: null, line: null, noGrant: false, reason: 'no-amount' }]
    const bare = { ...parcel, amount: null, currency: null, nth: null, of: null, parts, suggested: [] }
    has({ payments: [bare as unknown as PaymentView] })
    await openedList()
    await show('Everything')
    const [name] = names()
    expect(row(name!)).toContain('the sum is missing or cannot be read')
    expect(row(name!)).toContain('Mend it in the file')
    expect(allByRole('checkbox', name!)).toHaveLength(0)
  })

  it('that has a line and is not counted for another reason tells both', async () => {
    const choice = [{ ...postage }]
    const parts = [{ ...parcel.parts[0]!, reason: 'no-rate' }]
    has({ payments: [{ ...parcel, choice, parts } as PaymentView] })
    await openedList()
    expect(names()).toEqual([])
    await show('Everything')
    expect(row(parcelName)).toContain('1.2 Example postage')
    expect(row(parcelName)).toContain('Not counted: there is no rate for its currency yet')
  })
})

describe('A payment that is divided', () => {
  async function divide(): Promise<void> {
    saves()
    await openedList()
    await press(`${parcelName}: Choose`)
    await press('Divide this payment')
  }

  it('tells the rest while it is typed, and is saved only when the parts make it', async () => {
    await divide()
    expect(status()).toContain('Still to be divided: 60.00 USD.')
    await chooseLine('Part 1: Budget line', '1.1')
    await type('Part 1: How much, in USD?', '40,5')
    expect(status()).toContain('Still to be divided: 19.50 USD.')
    expect(byRole('button', 'Save')).toHaveProperty('disabled', true)
    await tick('Part 2: Not from a grant')
    await type('Part 2: How much, in USD?', '20')
    expect(status()).toContain('The parts are 0.50 USD too much.')
    await type('Part 2: How much, in USD?', '')
    await press('Put the rest, 19.50 USD, in part 2')
    expect(status()).toContain('The parts make the whole payment.')
    await press('Save')
    expect(said()!.payments[0]!.parts).toEqual([
      { ...postage, key: 'example-prizes', category: null, part: '40.5' },
      { fund: null, year: null, key: null, noGrant: true, category: null, part: '19.50' }
    ])
  })

  it('is one again when its other parts are taken away', async () => {
    await divide()
    await chooseLine('Part 1: Budget line', '1.1')
    await press('Take away part 2')
    await press('Save')
    expect(said()!.payments[0]!.parts).toEqual([{ ...postage, key: 'example-prizes', category: null }])
  })
})

describe('Suggestions', () => {
  it('are told at the payment, and count only once they are taken', async () => {
    saves()
    await openedList()
    expect(row(parcelName)).toContain(
      'As for the last payments to the same payee: 1.2 Example postage, Postage'
    )
    expect(bot.count(put)).toBe(0)
    await press(`${parcelName}: Take this`)
    expect(said()!.payments[0]!.parts).toEqual([postage])
  })

  it('are looked at before many are taken', async () => {
    const all = many(12, () => ({
      suggested: parcel.suggested,
      suggestedCategories: parcel.suggestedCategories
    }))
    has({ payments: [...all, prizes] })
    bot.replies[put] = () => [200, statement]
    await openedList()
    await show('Everything')
    await press('Tick all 13')
    await press('Take the suggestions of the ticked (12)')
    expect(bot.count(put)).toBe(0)
    const preview = text(byRole('group', 'What will be saved'))
    expect(preview).toContain('1.2 Example postage, Postage: 12 payments')
    expect(preview).toContain('1 ticked payment has no suggestion, or several, and stays as it is.')
    await press('Save for 12 payments')
    expect(said()!.payments).toHaveLength(12)
    expect(said()!.payments.every(({ parts }) => parts[0]!.key === 'example-postage')).toBe(true)
  })

  it('of two lines are told, and none of them is taken by itself', async () => {
    const suggested = [...parcel.suggested, { fund: 'main', year: 2026, key: 'example-prizes' }]
    has({ payments: [{ ...parcel, suggested, suggestedCategories: [] }] })
    await openedList()
    expect(row(parcelName)).toContain('1.2 Example postage or 1.1 Example prizes')
    expect(allByRole('button', /Take this/)).toHaveLength(0)
  })
})

describe('Many payments', () => {
  it('are drawn fifty at a time, and found by month and words', async () => {
    has({
      payments: many(1500, (at) => ({ day: at < 700 ? '2026-03-05' : '2026-02-05' }))
    })
    await openedList()
    expect(names()).toHaveLength(50)
    expect(screen()).toContain('1500 payments are shown.')
    await press('Show 50 more')
    expect(names()).toHaveLength(100)
    expect(focused()).toContain('Example payee 50')
    await select('Month', 'March 2026')
    expect(screen()).toContain('700 payments')
    await new DOMWrapper(byRole('searchbox', 'Words')).setValue('payee 69')
    await flushPromises()
    expect(names()).toHaveLength(17)
  })

  it('are put on a line together, each with the category that it has', async () => {
    const all = many(3)
    has({ payments: [...all, before] })
    bot.replies[put] = () => [200, statement]
    await openedList()
    await show('Everything')
    await press('Tick all 4')
    await press('Choose for the 4 ticked')
    expect(byRole('button', 'Save')).toHaveProperty('disabled', true)
    await chooseLine('Budget line', '1.1')
    expect(screen()).toContain('One of them has another line now: it is put on this one.')
    await press('Save for 4 payments')
    const parts = said()!.payments.map((one) => one.parts[0]!)
    expect(parts.map(({ key }) => key)).toEqual(Array(4).fill('example-prizes'))
    expect(parts.map(({ category }) => category)).toEqual([null, null, null, 'postage'])
    expect(status()).toContain('Saved for 4 payments.')
  })

  it('get a category without losing their lines, and one that is divided stays', async () => {
    has({ payments: [before, prizes] })
    bot.replies[put] = () => [200, statement]
    await openedList()
    await show('Everything')
    await press('Tick all 2')
    await press('Choose for the 2 ticked')
    await select('Category', 'Travel')
    expect(screen()).toContain('One of them is divided and stays as it is')
    await press('Save for 1 payment')
    expect(said()!.payments.map((one) => one.parts)).toEqual([[{ ...postage, category: 'travel' }]])
  })

  it('stay ticked when the filter changes, which is told', async () => {
    await openedList()
    await tick(parcelName)
    await show('Chosen by hand')
    expect(screen()).toContain('1 ticked. It is not shown by this filter.')
    await press('Untick it')
    expect(screen()).not.toContain('ticked.')
  })
})

describe('After a save', () => {
  it('it is undone for all of them, back to what each had', async () => {
    saves()
    await openedList()
    await show('Everything')
    await tick(parcelName)
    await tick(beforeName)
    await press('Choose for the 2 ticked')
    await chooseLine('Budget line', '1.1')
    await press('Save for 2 payments')
    await press('Undo')
    expect(said()!.payments.map((one) => one.parts)).toEqual([[], [postage]])
    expect(status()).toContain('Undone for 2 payments.')
    expect(allByRole('button', 'Undo')).toHaveLength(0)
  })

  it('that comes too late for a payment, what was typed stays and the change is told', async () => {
    await openedList()
    await press(`${parcelName}: Choose`)
    await chooseLine('Budget line', '1.1')
    const other = chosen(parcel, [postage])
    bot.replies[put] = () => {
      has({ version: 'other', payments: [fee, other, before, prizes] })
      return [412, { why: 'other' }]
    }
    await press('Save')
    expect(alerts()).toContain('Not saved: what is chosen was changed elsewhere meanwhile')
    // It stays in sight though the filter would leave it out now.
    expect(row(parcelName)).toContain('On the line 1.2 Example postage')
    expect(byRole('combobox', 'Budget line')).toHaveProperty('value', '1.1 Example prizes')
    saves()
    has({ version: 'other', payments: [fee, other, before, prizes] })
    await press('Save')
    expect(said()!.version).toBe('other')
  })

  it('that comes too late for one of many tells which, and what was ticked stays', async () => {
    await openedList()
    await show('Everything')
    await tick(parcelName)
    await tick(beforeName)
    await press('Choose for the 2 ticked')
    await chooseLine('Budget line', '1.1')
    const other = chosen(parcel, [postage])
    bot.replies[put] = () => {
      has({ version: 'other', payments: [fee, other, before, prizes] })
      return [412, { why: 'other' }]
    }
    await press('Save for 2 payments')
    expect(alerts()).toContain('Not saved')
    expect(alerts()).not.toMatch(/courier/)
    expect(screen()).toContain('Changed: January 20, 2026, 60.00 USD: 1.2 Example postage, Postage')
    expect(byRole('checkbox', parcelName)).toHaveProperty('checked', true)
    expect(byRole('combobox', 'Budget line')).toHaveProperty('value', '1.1 Example prizes')
    saves()
    has({ version: 'other', payments: [fee, other, before, prizes] })
    await press('Save for 2 payments')
    expect(said()!.payments).toHaveLength(2)
    expect(status()).toContain('Saved for 2 payments.')
  })

  it('goes out again by itself when only other payments were changed meanwhile', async () => {
    await openedList()
    await press(`${parcelName}: Choose`)
    await chooseLine('Budget line', '1.1')
    bot.replies[put] = (body) => {
      if ((body as PaymentsRequest).version === 'other') return [200, statement]
      has({ version: 'other', payments: [fee, parcel, chosen(before, []), prizes] })
      return [412, { why: 'other' }]
    }
    await press('Save')
    expect(bot.count(put)).toBe(2)
    expect(status()).toContain('Saved for 1 payment.')
  })

  it('during a count is refused where it was asked for', async () => {
    await openedList()
    await press(`${parcelName}: Choose`)
    await chooseLine('Budget line', '1.1')
    bot.replies[put] = () => [409, { why: 'a count runs' }]
    bot.replies['GET api/runs/current'] = () => [200, counting]
    await press('Save')
    expect(alerts()).toContain('Not saved: a count was running')
    expect(byRole('combobox', 'Budget line')).toHaveProperty('value', '1.1 Example prizes')
  })

  it('without an answer the list tells whether it was saved', async () => {
    await openedList()
    await press(`${parcelName}: Take this`.replace('Take this', 'Choose'))
    await chooseLine('Budget line', '1.2')
    bot.replies[put] = () => {
      throw new TypeError('no connection')
    }
    await press('Save')
    expect(alerts()).toContain('Not saved: the bot did not answer.')
  })

  it('of a payment that went from its file, what was typed is told', async () => {
    await openedList()
    await press(`${parcelName}: Choose`)
    await chooseLine('Budget line', '1.1')
    bot.replies[put] = () => {
      has({ version: 'other', payments: [before] })
      return [409, { why: 'a payment is in no table' }]
    }
    await press('Save')
    expect(alerts()).toContain('is in no table any more')
    expect(alerts()).toContain('1.1 Example prizes')
    await press('Dismiss')
    expect(alerts()).toBe('')
  })
})

describe('Closing the list', () => {
  it('asks when something is ticked or typed', async () => {
    await openedList()
    await tick(parcelName)
    await press('Back to the budget')
    expect(text(byRole('dialog'))).toContain('What you ticked or typed here and did not save is lost')
    await press('Stay here')
    expect(names()).toEqual([parcelName])
    await press('Back to the budget')
    await press('Close without saving')
    expect(lists()).toHaveLength(0)
  })

  it('is no change of the year: what was typed is there again', async () => {
    await openedList()
    await tick(parcelName)
    await select('Year', '2025')
    expect(lists()).toHaveLength(0)
    await select('Year', '2026')
    expect(byRole('checkbox', parcelName)).toHaveProperty('checked', true)
  })
})

describe('Choices that count nowhere', () => {
  it('are told in the list, and taken back', async () => {
    const { day, amount, currency, nth, of } = before
    const unused = [{ day, amount, currency, nth, of, document: '12', choice: [postage] }]
    has({ payments: [parcel], unused } as Partial<PaymentsAnswer>)
    await openedList()
    expect(screen()).toContain('January 12, 2026, 90.00 USD, number 12: 1.2 Example postage, Postage')
    bot.replies[put] = () => [200, has({ payments: [parcel], unused: [] })]
    await press('January 12, 2026, 90.00 USD, number 12: Take back')
    expect(said()!.payments[0]).toMatchObject({ document: '12', parts: [] })
    expect(screen()).not.toContain('number 12')
  })

  it('since their line is gone are found by a press', async () => {
    const parts = [{ ...parcel.parts[0]!, reason: 'line-gone' as const }]
    const gone = { ...parcel, choice: [{ ...postage, key: 'example-old' }], parts }
    has({ payments: [gone, before] })
    await openedList()
    await show('Everything')
    await press('Show the payment whose line is gone')
    expect(names()).toEqual([parcelName])
    expect(row(parcelName)).toContain('its line is not in the budget any more')
  })
})

describe('The categories', () => {
  const offered = [
    { language: 'en', categories: [{ key: 'prizes', name: 'Prizes' }, { key: 'travel', name: 'Travel' }] },
    { language: 'uk', categories: [{ key: 'prizes', name: 'Призи' }, { key: 'travel', name: 'Поїздки' }] }
  ]

  it('are renamed, put in order, added and removed, one in use only after its number is told', async () => {
    await openedList()
    await press('Categories')
    expect(screen()).toContain('Name nobody')
    await type('Name of category 2', 'Gifts')
    await press('Move “Gifts” up')
    await press('Add a category')
    await type('Name of category 10', 'Insurance')
    await press('Remove “Prizes”')
    expect(text(byRole('dialog'))).toContain('1 payment has this category')
    await press('Remove')
    const answer = { ...statement, categories: { ...statement.categories, version: 'next' } }
    bot.replies[categories] = () => [200, answer]
    await press('Save the categories')
    const asked = bot.bodies(categories)[0] as CategoriesRequest
    expect(asked.version).toBe(statement.categories.version)
    expect(asked.categories[0]).toEqual({ key: 'souvenirs', name: 'Gifts' })
    expect(asked.categories.at(-1)).toEqual({ key: null, name: 'Insurance' })
    expect(asked.removed).toEqual([{ key: 'prizes', payments: 1 }])
    expect(status()).toContain('The categories are saved.')
  })

  it('are offered in the language of the page before the project has any', async () => {
    has({}, { categories: { version: '', all: [], unknown: [], offered } })
    bot.replies[put] = () => [200, statement]
    setLanguage('uk')
    await opened()
    await press(/^Вибрати рядки для 1 платежу/)
    await press(/Вибрати$/)
    await select('Категорія', 'Поїздки')
    await press('Зберегти')
    expect(said()).toMatchObject({ offered: 'uk', payments: [{ parts: [{ category: 'travel' }] }] })
  })

  it('that payments have and the list lacks are told, and put back', async () => {
    const view = { ...statement.categories, unknown: [{ key: 'old-gifts', payments: 3 }] }
    has({}, { categories: view })
    await openedList()
    await press('Categories')
    expect(screen()).toContain('3 payments have the category “old-gifts”, which is not in the list')
    await press('Put “old-gifts” back')
    bot.replies[categories] = () => [200, statement]
    await press('Save the categories')
    const asked = bot.bodies(categories)[0] as CategoriesRequest
    expect(asked.categories.at(-1)).toEqual({ key: 'old-gifts', name: 'old-gifts' })
  })

  it('changed elsewhere meanwhile are joined with what was typed', async () => {
    await openedList()
    await press('Categories')
    await type('Name of category 2', 'Gifts')
    const all = [...statement.categories.all, { key: 'rent', name: 'Rent', payments: 0 }]
    bot.replies[categories] = () => {
      has({}, { categories: { ...statement.categories, version: 'other', all } })
      return [412, { why: 'other' }]
    }
    await press('Save the categories')
    expect(alerts()).toContain('Not saved')
    expect(byRole('textbox', 'Name of category 2')).toHaveProperty('value', 'Gifts')
    expect(byRole('textbox', 'Name of category 10')).toHaveProperty('value', 'Rent')
  })
})

describe('What was spent by category', () => {
  it('is told for the year, in the order of the list and without a category last', async () => {
    await opened()
    const rows = [...byRole('region', /^Spent by category in 2026/).querySelectorAll('tbody tr')]
    expect(rows.map((one) => text(one as HTMLElement))).toEqual([
      'Prizes350.00',
      'Postage90.00',
      'No category50.00'
    ])
  })

  it('is told in the details of a line', async () => {
    await opened()
    await press('Example contests: Details')
    const table = byRole('region', '1 Example contests: Spent by category')
    expect(text(table)).toContain('Postage90.00')
  })
})

it('A list that cannot be read says why, and is asked for again', async () => {
  await opened()
  bot.replies[list] = () => [500, { why: 'broken' }]
  await press('Put 1 payment on budget lines')
  expect(screen()).toContain('broken')
  has()
  await press('Try again')
  expect(names()).toEqual([parcelName])
})

it('A list that comes after it was closed is dropped', async () => {
  await opened()
  const { reply, answer } = held()
  bot.replies[list] = () => reply
  await press('Put 1 payment on budget lines')
  await press('Back to the budget')
  await answer(sample)
  expect(document.body.textContent).not.toMatch(/courier/)
})
