import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from 'vitest'

import App from '../App.vue'
import checkNone from '../api/samples/check-none.json'
import sample from '../api/samples/decisions.json'
import none from '../api/samples/decisions-none.json'
import withProblems from '../api/samples/decisions-problems.json'
import project from '../api/samples/project.json'
import ready from '../api/samples/report-ready.json'
import runCounting from '../api/samples/run-counting.json'
import runHeld from '../api/samples/run-held.json'
import runIdle from '../api/samples/run-idle.json'
import type { CardView, DecisionRequest, DecisionsView } from '../api/types'
import { setLanguage } from '../i18n/messages'
import { FakeBot, type Reply } from '../testing/bot'
import { allByRole, byRole, text } from '../testing/find'

const read = 'GET api/reports/2025/decisions'
const save = 'PUT api/reports/2025/decisions'
const current = 'GET api/runs/current'
const elsewhere = 'the file was changed elsewhere'

const cards = sample.cards as CardView[]
const waiting = cards[0]!

let bot: FakeBot
/** The table as the bot has it. */
let table: DecisionsView

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#decisions')
  setLanguage('en')
  bot = new FakeBot()
  table = structuredClone(sample) as DecisionsView
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025] }]
  bot.replies['GET api/reports/2025'] = () => [200, ready]
  bot.replies[read] = () => [200, table]
  bot.replies[save] = (body) => saves(body as DecisionRequest)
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

afterEach(() => vi.restoreAllMocks())

/** Saves as the bot does: only on the version it has. */
function saves({ version, activity, rule, account, verdict, reason }: DecisionRequest): Reply {
  if (version !== table.version) return [412, { why: elsewhere }]
  table = changed(({ cards }) => {
    const card = cards.find(
      (one) => one.activity === activity && one.rule === rule && one.account === account
    )!
    card.verdict = verdict
    card.reason = reason
  })
  table.cards = table.cards.filter((card) => card.compared.length || card.verdict || card.reason)
  return [200, table]
}

/** The table with something else in it, and so with another version. */
function changed(change: (table: DecisionsView) => void): DecisionsView {
  const next = structuredClone(table)
  change(next)
  next.version = `${table.version}+`
  next.undecided = next.cards.filter(
    (card) => card.compared.length && card.canDecide && card.verdict === null
  ).length
  return next
}

/** So many cards that wait, in two activities. */
function many(count: number): CardView[] {
  return Array.from({ length: count }, (_, at) => ({
    ...waiting,
    activity: at % 2 ? 'photos' : 'марафон',
    activityName: at % 2 ? 'Example photos' : 'Example marathon',
    programme: at % 2 ? 'contests' : 'training',
    account: `ExampleUser${at + 1}`
  }))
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

/** Types without leaving the field. */
async function types(account: string, reason: string): Promise<HTMLInputElement> {
  const field = byRole('textbox', `Reason: ${account}`) as HTMLInputElement
  field.focus()
  await new DOMWrapper(field).setValue(reason)
  return field
}

async function leaves(field: HTMLElement): Promise<void> {
  field.blur()
  await flushPromises()
}

async function choose(list: string, option: string): Promise<void> {
  await click(byRole('combobox', list))
  const found = allByRole('option').filter((one) => text(one) === option)
  expect(found, option).toHaveLength(1)
  await new DOMWrapper(found[0]!).trigger('mousedown')
  await new DOMWrapper(found[0]!).trigger('click')
  await flushPromises()
}

async function seen(): Promise<void> {
  document.dispatchEvent(new Event('visibilitychange'))
  await flushPromises()
}

async function goTo(tab: string): Promise<void> {
  await click(byRole('tab', new RegExp(`^${tab}`)))
}

function card(account: string): HTMLElement {
  const found = [...document.querySelectorAll<HTMLElement>('.decision')].filter(
    (one) => text(one.querySelector('.decision__account')!) === account
  )
  expect(found, account).toHaveLength(1)
  return found[0]!
}

function accounts(): string[] {
  return [...document.querySelectorAll('.decision__account')].map(text)
}

/** A button of the card of `account`. */
function button(account: string, name: string): HTMLButtonElement {
  const found = [...card(account).querySelectorAll('button')].filter((one) => text(one) === name)
  expect(found, name).toHaveLength(1)
  return found[0]!
}

function isPressed(account: string, name: string): boolean {
  return button(account, name).getAttribute('aria-pressed') === 'true'
}

function shown(): string {
  return text(document.querySelector('[role=tabpanel]:not([aria-hidden=true])')!)
}

function asks(): boolean {
  const event = new Event('beforeunload', { cancelable: true })
  window.dispatchEvent(event)
  return event.defaultPrevented
}

describe('The decisions', () => {
  it('are opened with what waits, in words and under its activity', async () => {
    await opened()
    expect(accounts()).toEqual(['ExampleUser'])
    const words = text(card('ExampleUser'))
    expect(words).toContain('its owner had an account on another wiki before')
    expect(words).toContain('Counts as new until you decide.')
    expect(words).not.toContain('wiki:0')
    expect(shown()).toContain('1 account waits for your decision.')
    byRole('heading', /^Example marathon/)
    expect(allByRole('heading', /^Example photos/)).toEqual([])
    expect(allByRole('status')).toHaveLength(1)
  })

  it('have the number of those that wait in the name of the tab', async () => {
    await opened()
    byRole('tab', 'Decisions (1)')
    await click(button('ExampleUser', 'Count as new'))
    byRole('tab', 'Decisions')
    expect(shown()).toContain('Everything is decided.')
  })

  it('have no number before they are read, nor without a report', async () => {
    history.replaceState(null, '', '#check')
    bot.replies[read] = () => new Promise(() => undefined)
    await opened()
    byRole('tab', 'Decisions')
  })

  it('tell the ids of the rule in the details alone', async () => {
    await opened()
    await click(byRole('button', 'ExampleUser: details'))
    expect(text(card('ExampleUser'))).toContain('new wiki:0 global:0 no-edits-before:0')
  })

  it('link to what the account did on each wiki of the activity', async () => {
    table.cards[0]!.wikis = ['uk.wikipedia', 'commons.wikimedia']
    table.cards[0]!.account = 'Example User&1'
    await opened()
    const links = [...card('Example User&1').querySelectorAll('a')]
    expect(links.map((link) => link.href)).toEqual([
      'https://uk.wikipedia.org/wiki/Special:Contributions/Example_User%261',
      'https://commons.wikimedia.org/wiki/Special:Contributions/Example_User%261'
    ])
    for (const link of links) {
      expect(link.target).toBe('_blank')
      expect(link.rel).toBe('noreferrer noopener')
    }
  })

  it('stand in the order and under the names of the report', async () => {
    table.cards = many(4)
    table.undecided = 4
    await opened()
    const names = allByRole('heading').map((one) => one.tagName + text(one))
    expect(names.some((name) => name.startsWith('H3'))).toBe(true)
    expect(names.some((name) => name.startsWith('H4'))).toBe(true)
    expect(text(byRole('heading', /^Example marathon/))).toContain('to decide: 2 of 2')
  })

  it('show only the activities when there are many, and so many of one at a time', async () => {
    table.cards = many(240)
    table.undecided = 240
    await opened()
    expect(accounts()).toEqual([])
    await click(byRole('button', /^Example marathon/))
    expect(accounts()).toHaveLength(50)
    await click(byRole('button', 'Show 50 more'))
    expect(accounts()).toHaveLength(100)
    expect(card(accounts()[50]!).contains(document.activeElement)).toBe(true)
    await click(byRole('button', 'Show 20 more'))
    expect(accounts()).toHaveLength(120)
  })

  it('without a report lead to where one is counted', async () => {
    bot.replies[read] = () => [404, { why: 'there is no report' }]
    bot.replies['GET api/reports/2025'] = () => [404, { why: 'there is no report' }]
    await opened()
    expect(shown()).toContain('There is no report')
    expect(byRole('link', 'Open “Check and count”').getAttribute('href')).toBe('#check')
  })

  it('that cannot be read tell where the file is wrong', async () => {
    bot.replies[read] = () => [200, withProblems]
    await opened()
    expect(shown()).toContain('line 4 decides otherwise')
    expect(shown()).toContain('report-2025/local')
  })
})

describe('A choice', () => {
  it('is saved at once, and leaves the card and the focus where they are', async () => {
    await opened()
    await click(button('ExampleUser', 'Do not count as new'))
    expect(bot.bodies(save)).toEqual([
      {
        version: 'ab12',
        activity: 'марафон',
        rule: 'new',
        account: 'ExampleUser',
        verdict: 'leave-out',
        reason: ''
      }
    ])
    expect(isPressed('ExampleUser', 'Do not count as new')).toBe(true)
    expect(document.activeElement).toBe(button('ExampleUser', 'Do not count as new'))
    expect(text(byRole('status'))).toBe('ExampleUser: saved')
    expect(asks()).toBe(false)
  })

  it('goes after the one before, with the version of its answer', async () => {
    table.cards = many(4)
    table.undecided = 4
    await opened()
    const answers: (() => void)[] = []
    bot.replies[save] = (body) =>
      new Promise((resolve) =>
        answers.push(() => resolve(saves(body as DecisionRequest) as [number, object]))
      )
    await click(button('ExampleUser1', 'Count as new'))
    await click(button('ExampleUser3', 'Count as new'))
    expect(bot.count(save)).toBe(1)
    expect(isPressed('ExampleUser3', 'Count as new')).toBe(true)
    answers[0]!()
    await flushPromises()
    answers[1]!()
    await flushPromises()
    const versions = bot.bodies(save).map((body) => (body as DecisionRequest).version)
    expect(versions).toEqual(['ab12', 'ab12+'])
    expect(table.undecided).toBe(2)
  })

  it('and its reason can be cleared', async () => {
    await opened()
    await choose('Show', 'Everything')
    await click(byRole('button', 'ExampleEditor: clear the decision'))
    expect(bot.bodies(save)[0]).toMatchObject({ verdict: null, reason: '' })
    expect(card('ExampleEditor').contains(document.activeElement)).toBe(true)
  })

  it('stays in sight among those that wait until others are chosen to be seen', async () => {
    await opened()
    await click(button('ExampleUser', 'Count as new'))
    expect(accounts()).toEqual(['ExampleUser'])
    await choose('Show', 'Everything')
    expect(accounts()).toEqual(['ExampleEditor', 'ExampleUser'])
    await choose('Show', 'What waits for you')
    expect(accounts()).toEqual([])
  })

  it('that the bot refuses stands with why, and is saved when a person says so', async () => {
    await opened()
    bot.replies[save] = () => [422, { why: 'the disk is full' }]
    await click(button('ExampleUser', 'Count as new'))
    expect(text(card('ExampleUser'))).toContain('Not saved: the disk is full')
    expect(isPressed('ExampleUser', 'Count as new')).toBe(true)
    expect(asks()).toBe(true)
    bot.replies[save] = (body) => saves(body as DecisionRequest)
    await click(button('ExampleUser', 'Save again'))
    expect(table.cards[0]!.verdict).toBe('count')
    expect(asks()).toBe(false)
    expect(card('ExampleUser').contains(document.activeElement)).toBe(true)
  })
})

describe('A reason', () => {
  it('is saved when its field is left, and only if it is another', async () => {
    await opened()
    const field = await types('ExampleUser', 'met in person')
    await flushPromises()
    expect(bot.count(save)).toBe(0)
    expect(asks()).toBe(true)
    await leaves(field)
    expect(bot.bodies(save)).toHaveLength(1)
    expect(bot.bodies(save)[0]).toMatchObject({ verdict: null, reason: 'met in person' })
    field.focus()
    await leaves(field)
    expect(bot.count(save)).toBe(1)
  })

  it('that is typed back is not sent, nor asked about', async () => {
    await opened()
    await types('ExampleUser', 'met')
    const field = await types('ExampleUser', '')
    expect(asks()).toBe(false)
    await leaves(field)
    expect(bot.count(save)).toBe(0)
  })

  it('that was refused is not sent again by leaving its field', async () => {
    await opened()
    table = changed(({ cards }) => (cards[1]!.reason = 'theirs'))
    const field = await types('ExampleUser', 'mine')
    await leaves(field)
    expect(text(card('ExampleUser'))).toContain('the decisions were changed elsewhere meanwhile')
    await leaves(await types('ExampleUser', 'mine too'))
    expect(bot.count(save)).toBe(1)
    await click(button('ExampleUser', 'Save again'))
    expect(table.cards[0]!.reason).toBe('mine too')
  })

  it('that is typed goes with a choice made next', async () => {
    await opened()
    await types('ExampleUser', 'met in person')
    await click(button('ExampleUser', 'Count as new'))
    expect(table.cards[0]).toMatchObject({ verdict: 'count', reason: 'met in person' })
  })

  it('outlives the file being changed elsewhere, and is saved again on a word', async () => {
    await opened()
    const field = await types('ExampleUser', 'mine')
    table = changed(({ cards }) => (cards[0]!.reason = 'theirs'))
    await leaves(field)
    const words = text(card('ExampleUser'))
    expect(words).toContain('the decisions were changed elsewhere meanwhile')
    expect(words).toContain('Elsewhere it now says: theirs')
    expect(field.value).toBe('mine')
    expect(table.cards[0]!.reason).toBe('theirs')
    await click(button('ExampleUser', 'Save again'))
    expect(table.cards[0]!.reason).toBe('mine')
    expect(allByRole('button', 'Save again')).toEqual([])
  })

  it('can be given up for what is there', async () => {
    await opened()
    const field = await types('ExampleUser', 'mine')
    table = changed(({ cards }) => (cards[0]!.reason = 'theirs'))
    await leaves(field)
    await click(button('ExampleUser', 'Drop mine'))
    expect(field.value).toBe('theirs')
    expect(asks()).toBe(false)
  })

  it('outlives a poll, a look at other cards and at another tab', async () => {
    await opened()
    const field = await types('ExampleUser', 'mine')
    table = changed(({ cards }) => (cards[1]!.reason = 'theirs'))
    await seen()
    expect(field.value).toBe('mine')
    expect(document.activeElement).toBe(field)
    bot.replies[save] = () => [422, { why: 'the disk is full' }]
    await choose('Show', 'Everything')
    await goTo('Results')
    await goTo('Decisions')
    expect((byRole('textbox', 'Reason: ExampleUser') as HTMLInputElement).value).toBe('mine')
    expect(accounts()).toContain('ExampleEditor')
  })

  it('is not written over by a choice on another card while the file was changed', async () => {
    table.cards = many(2)
    await opened()
    await types('ExampleUser1', 'mine')
    table = changed(({ cards }) => (cards[0]!.reason = 'theirs'))
    await click(button('ExampleUser2', 'Count as new'))
    // The first was refused, and what waited behind it was said on a card that nobody changed.
    expect(table.cards[0]!.reason).toBe('theirs')
    expect(table.cards[1]!.verdict).toBe('count')
    expect(text(card('ExampleUser1'))).toContain('Elsewhere it now says: theirs')
  })

  it('whose card went is still told', async () => {
    await opened()
    const field = await types('ExampleUser', 'mine')
    table = changed((now) => now.cards.splice(0, 1))
    bot.replies[save] = () => [404, { why: 'there is no such card' }]
    await leaves(field)
    expect(shown()).toContain('What you typed on ExampleUser (Example marathon) is not saved')
    expect(shown()).toContain('mine')
    await click(byRole('button', 'Drop mine'))
    expect(asks()).toBe(false)
    expect(document.activeElement).not.toBe(document.body)
  })

  it('is kept when no bot answers', async () => {
    await opened()
    const field = await types('ExampleUser', 'mine')
    bot.running = false
    await leaves(field)
    expect(text(card('ExampleUser'))).toContain('Not saved: the bot did not answer.')
    expect(field.value).toBe('mine')
  })
})

describe('A name on a list', () => {
  it('has no choice but the list to take it off, and a reason', async () => {
    await opened()
    expect(accounts()).not.toContain('ExampleSigner')
    await click(byRole('button', 'Names on your lists to look at (1)'))
    const words = text(card('ExampleSigner'))
    expect(words).toContain('take the name off the file people.txt')
    expect(words).toContain('Example marathon · Named, but without an edit')
    expect(allByRole('group', 'Your decision on ExampleSigner')).toEqual([])
    await leaves(await types('ExampleSigner', 'asked'))
    expect(bot.bodies(save)[0]).toMatchObject({ rule: 'named', verdict: null, reason: 'asked' })
  })
})

describe('A decision that nothing needs', () => {
  it('stands apart and can be cleared', async () => {
    await opened()
    expect(accounts()).not.toContain('ExampleGone')
    await click(byRole('button', 'Decisions that nothing needs now (1)'))
    await click(byRole('button', 'ExampleGone: clear the decision'))
    expect(table.cards.map(({ account }) => account)).not.toContain('ExampleGone')
    expect(allByRole('button', /^Decisions that nothing needs/)).toEqual([])
    expect(document.activeElement).toBe(byRole('heading', 'Decisions for 2025'))
  })
})

describe('What is shown', () => {
  it('is chosen by the activity and by the question', async () => {
    table.cards = [waiting, { ...cards[1]!, verdict: null }]
    await opened()
    expect(accounts()).toEqual(['ExampleEditor', 'ExampleUser'])
    await choose('Activity', 'Example photos')
    expect(accounts()).toEqual(['ExampleEditor'])
    await choose('Activity', 'All activities')
    await choose('Question', 'Who is a new editor')
    expect(accounts()).toEqual(['ExampleUser'])
  })
})

describe('Counting again', () => {
  const start = 'POST api/runs'

  beforeEach(() => {
    bot.replies['POST api/check'] = () => [200, checkNone]
    bot.replies[start] = () => {
      bot.replies[current] = () => [200, runCounting]
      return [202, runCounting]
    }
  })

  it('uses the saved answers, and locks everything while it goes on', async () => {
    await opened()
    expect(shown()).toContain('counted with other decisions than these')
    await click(byRole('button', 'Recount'))
    expect(bot.bodies(start)[0]).toMatchObject({ year: 2025, keep: true })
    expect(shown()).toContain('You can decide again when it ends.')
    expect(button('ExampleUser', 'Count as new').disabled).toBe(true)
    expect((byRole('textbox', 'Reason: ExampleUser') as HTMLInputElement).readOnly).toBe(true)
  })

  it('is off while a save takes long', async () => {
    vi.useFakeTimers()
    onTestFinished(() => void vi.useRealTimers())
    await opened()
    bot.replies[save] = () => new Promise(() => undefined)
    await click(button('ExampleUser', 'Count as new'))
    await vi.advanceTimersByTimeAsync(600)
    expect((byRole('button', 'Recount') as HTMLButtonElement).disabled).toBe(true)
  })

  it('from a field takes the click that leaves the field, and waits for its reason', async () => {
    await opened()
    let answer = (): void => undefined
    bot.replies[save] = (body) =>
      new Promise((resolve) => {
        answer = () => resolve(saves(body as DecisionRequest) as [number, object])
      })
    await types('ExampleUser', 'met in person')
    await click(byRole('button', 'Recount'))
    expect(bot.count(save)).toBe(1)
    expect(bot.count(start)).toBe(0)
    answer()
    await flushPromises()
    expect(table.cards[0]!.reason).toBe('met in person')
    expect(bot.count(start)).toBe(1)
  })

  it('does not start without what was refused, and says so', async () => {
    await opened()
    bot.replies[save] = () => [422, { why: 'the disk is full' }]
    await types('ExampleUser', 'met in person')
    await click(byRole('button', 'Recount'))
    expect(bot.count(start)).toBe(0)
    expect((byRole('button', 'Recount') as HTMLButtonElement).disabled).toBe(true)
    expect(shown()).toContain('Something you said below is not saved.')
  })

  it('is not offered when the figures have the decisions', async () => {
    table.notInFigures = false
    await opened()
    expect(allByRole('button', 'Recount')).toEqual([])
  })

  it('asks first when a report is not saved', async () => {
    bot.replies[current] = () => [200, runHeld]
    await opened()
    expect(shown()).toContain('What you see here belongs to the saved report.')
    await click(byRole('button', 'Recount'))
    expect(bot.count(start)).toBe(0)
    byRole('dialog')
  })

  it('reads the decisions anew when it ends', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    bot.replies[current] = () => [200, runCounting]
    await opened()
    table = changed(({ cards }) => (cards[0]!.account = 'ExampleNew'))
    bot.replies[current] = () => [200, { ...runIdle, state: 'ended', written: true, year: 2025 }]
    await vi.advanceTimersByTimeAsync(5000)
    await flushPromises()
    expect(accounts()).toEqual(['ExampleNew'])
    expect(button('ExampleNew', 'Count as new').disabled).toBe(false)
    vi.useRealTimers()
  })
})

describe('What the file needs', () => {
  it('is told before a save drops something of it', async () => {
    await opened()
    expect(shown()).toContain('comments, columns or rows of your own')
  })

  it('is taken back when a count kept it aside', async () => {
    bot.replies[read] = () => [200, { ...none, compares: true }]
    bot.replies['POST api/reports/2025/decisions/restore'] = () => {
      bot.replies[read] = () => [200, table]
      return [200, table]
    }
    await opened()
    await click(byRole('button', 'Take the decisions back'))
    expect(accounts()).toEqual(['ExampleUser'])
    expect(text(byRole('status'))).toBe('The decisions are back.')
    expect(document.activeElement).not.toBe(document.body)
  })

  it('is a value to compare, when there is none, with a line to copy', async () => {
    const copied: string[] = []
    vi.stubGlobal('navigator', {
      ...navigator,
      clipboard: { writeText: async (what: string) => void copied.push(what) }
    })
    bot.replies[read] = () => [200, { ...none, keptAside: false }]
    await opened()
    expect(shown()).toContain('only when a rule has two values to compare')
    await click(byRole('button', 'Copy'))
    expect(copied[0]).toMatch(/^rule\tscope\tvalue\tcompare\nnew\t\t\S+\t(global|wiki):0\n$/)
  })
})

describe('Names', () => {
  it('are in no address, title or stored setting', async () => {
    await opened()
    await click(button('ExampleUser', 'Count as new'))
    await click(byRole('button', 'ExampleUser: details'))
    const kept = [location.href, document.title, document.cookie, JSON.stringify(localStorage)]
    expect(kept.join(' ')).not.toContain('ExampleUser')
  })
})

it('The decisions are told in Ukrainian too', async () => {
  setLanguage('uk')
  await opened()
  expect(shown()).toContain('На ваше рішення чекає 1 обліковий запис.')
  byRole('button', 'Вважати новим')
})
