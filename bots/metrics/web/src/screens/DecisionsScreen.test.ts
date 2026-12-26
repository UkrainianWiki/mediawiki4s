import { DOMWrapper, enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from 'vitest'

import App from '../App.vue'
import checkNone from '../api/samples/check-none.json'
import sample from '../api/samples/decisions.json'
import none from '../api/samples/decisions-none.json'
import tagged from '../api/samples/decisions-tagged.json'
import withProblems from '../api/samples/decisions-problems.json'
import project from '../api/samples/project.json'
import ready from '../api/samples/report-ready.json'
import held2025 from '../api/samples/report-held.json'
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
const count = 'GET api/reports/2025/undecided'
const start = 'POST api/runs'
const elsewhere = 'the file was changed elsewhere'

const cards = sample.cards as CardView[]
const comparison = { activity: 'photos', rule: 'new', value: 'wiki:0', compare: 'global:0', byValue: 1 }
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
  bot.replies[count] = () => [200, { undecided: table.undecided }]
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
  page = mount(App, { attachTo: document.body })
  await flushPromises()
}

/** Takes the page away, so that it can be opened anew. */
let page: VueWrapper
function enough(): void {
  page.unmount()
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

/** Holds every save until the function that is given back is called, once for each. */
function held(): () => Promise<void> {
  const waiting: (() => void)[] = []
  bot.replies[save] = (body) =>
    new Promise((resolve) =>
      waiting.push(() => resolve(saves(body as DecisionRequest) as [number, object]))
    )
  return async () => {
    waiting.shift()?.()
    await flushPromises()
  }
}

function accounts(): string[] {
  return [...document.querySelectorAll('.decision__account')].map(text)
}

/** The accounts of the message above the filters. */
function above(): string[] {
  const message = document.querySelector('.decisions__refused')
  return message ? [...message.querySelectorAll('.decision__account')].map(text) : []
}

function chosenTab(): string {
  return text(document.querySelector('[role=tab][aria-selected=true]')!)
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
    expect(words).toContain('The ways of telling who is new disagree on this account.')
    expect(words).toContain('Counts as new until you decide.')
    expect(words).not.toContain('wiki:0')
    expect(shown()).toContain('1 question waits for your decision.')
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

  it('have no number while it is not known', async () => {
    history.replaceState(null, '', '#check')
    bot.replies[count] = () => [200, { undecided: null }]
    await opened()
    byRole('tab', 'Decisions')
  })

  it('are read, with the names in them, only once their tab is opened', async () => {
    history.replaceState(null, '', '#check')
    await opened()
    byRole('tab', 'Decisions (1)')
    await goTo('Results')
    byRole('tab', 'Decisions (1)')
    table = changed(({ cards }) => (cards[1]!.verdict = null))
    await seen()
    byRole('tab', 'Decisions (2)')
    expect(bot.count(read)).toBe(0)
    await goTo('Decisions')
    expect(bot.count(read)).toBe(1)
    expect(accounts()).toEqual(['ExampleEditor', 'ExampleUser'])
  })

  it('have the number of a count that ended while another tab was open', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    onTestFinished(() => void vi.useRealTimers())
    history.replaceState(null, '', '#check')
    bot.replies[current] = () => [200, runCounting]
    await opened()
    table = changed(({ cards }) => (cards[1]!.verdict = null))
    bot.replies[current] = () => [200, { ...runIdle, state: 'ended', written: true, year: 2025 }]
    await vi.advanceTimersByTimeAsync(5000)
    await flushPromises()
    byRole('tab', 'Decisions (2)')
    expect(bot.count(read)).toBe(0)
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

  it('have headings one under another, with and without the report’s directions', async () => {
    const levels = () => allByRole('heading').map((one) => Number(one.tagName.slice(1)))
    const skips = (of: number[]) => of.some((level, at) => at > 0 && level > of[at - 1]! + 1)
    table.cards = [...many(2), { ...waiting, programme: 'elsewhere', account: 'ExampleOther' }]
    await opened()
    expect(Math.max(...levels())).toBe(5)
    expect(skips(levels()), String(levels())).toBe(false)
    enough()
    bot.replies['GET api/reports/2025'] = () => [
      200,
      { ...ready, report: { ...ready.report, whole: null } }
    ]
    await opened()
    expect(Math.max(...levels())).toBe(3)
    expect(skips(levels()), String(levels())).toBe(false)
  })

  it('of an activity that nothing names tell its id as such', async () => {
    table.cards = [{ ...waiting, activity: 'lost-one', activityName: null, programme: '' }]
    await opened()
    byRole('heading', /^An activity whose name is not known now \(lost-one\)/)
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
    table = changed(({ cards }) => (cards[0]!.reason = 'theirs'))
    await leaves(await types('ExampleUser', 'mine'))
    await click(button('ExampleUser', 'Drop mine'))
    const field = byRole('textbox', 'Reason: ExampleUser') as HTMLInputElement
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

  it('typed back while it is being saved is saved as it was', async () => {
    await opened()
    const answer = held()
    await leaves(await types('ExampleUser', 'met in person'))
    const field = await types('ExampleUser', '')
    await leaves(field)
    await answer()
    await answer()
    expect(table.cards[0]!.reason).toBe('')
    expect(field.value).toBe('')
    expect(asks()).toBe(false)
  })

  it('typed back and not left yet while it is being saved is not lost', async () => {
    await opened()
    const answer = held()
    await leaves(await types('ExampleUser', 'met in person'))
    const field = await types('ExampleUser', '')
    await answer()
    expect(table.cards[0]!.reason).toBe('met in person')
    expect(field.value).toBe('')
    expect(asks()).toBe(true)
    await leaves(field)
    await answer()
    expect(table.cards[0]!.reason).toBe('')
  })

  it('chosen three times is told when the last choice, the same as the first, is refused', async () => {
    await opened()
    const answer = held()
    await click(button('ExampleUser', 'Count as new'))
    await click(button('ExampleUser', 'Do not count as new'))
    await click(button('ExampleUser', 'Count as new'))
    // The second is not sent, as the third took its place.
    bot.replies[save] = () => [422, { why: 'no space is left' }]
    await answer()
    expect(bot.bodies(save)).toMatchObject([{ verdict: 'count' }, { verdict: 'count' }])
    expect(above()).toEqual(['ExampleUser'])
    expect(shown()).toContain('no space is left')
    expect(isPressed('ExampleUser', 'Count as new')).toBe(true)
    button('ExampleUser', 'Save again')
    expect(asks()).toBe(true)
  })

  it('that was saved leaves the page where a person looks', async () => {
    await opened()
    await leaves(await types('ExampleUser', 'met in person'))
    expect(text(byRole('status'))).toBe('ExampleUser: saved')
    expect(document.activeElement).toBe(document.body)
  })

  it('whose card went when it was left leads to the heading', async () => {
    await opened()
    await click(byRole('button', /^Decisions without a question/))
    table.cards.find((card) => card.account === 'ExampleGone')!.verdict = null
    table.version = 'other'
    await seen()
    const field = await types('ExampleGone', '')
    field.focus()
    await new DOMWrapper(field).trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(accounts()).not.toContain('ExampleGone')
    expect(document.activeElement).toBe(byRole('heading', 'Decisions for 2025'))
  })

  it('stays told while the file cannot be read', async () => {
    await opened()
    const field = await types('ExampleUser', 'mine')
    bot.replies[read] = () => [200, withProblems]
    await seen()
    expect(shown()).toContain('mine')
    expect(shown()).toContain('as the file with the decisions cannot be read now')
    expect(shown()).not.toContain('there is no such question')
    expect(field.isConnected).toBe(false)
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

describe('A save that is refused', () => {
  const other = 'GET api/reports/2024/decisions'

  beforeEach(() => {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2024, 2025], reports: [2024, 2025] }]
    bot.replies['GET api/reports/2024'] = () => [200, ready]
    bot.replies['GET api/reports/2024/undecided'] = () => [200, { undecided: 0 }]
    bot.replies[other] = () => [200, { ...none, keptAside: false }]
  })

  it('is told to a screen reader', async () => {
    await opened()
    bot.replies[save] = () => [422, { why: 'the disk is full' }]
    await click(button('ExampleUser', 'Count as new'))
    expect(text(byRole('status'))).toBe('ExampleUser: not saved')
  })

  it('is told on another tab too, and leads back', async () => {
    await opened()
    let refuse = (): void => undefined
    bot.replies[save] = () => new Promise((resolve) => (refuse = () => resolve([422, { why: 'full' }])))
    await click(button('ExampleUser', 'Count as new'))
    await goTo('Results')
    refuse()
    await flushPromises()
    expect(text(document.querySelector('.page__unsaved')!)).toContain(
      'Some decisions for 2025 are not saved.'
    )
    await click(byRole('link', 'Open “Decisions”'))
    await vi.waitFor(() => expect(chosenTab()).toMatch(/^Decisions/))
    await flushPromises()
    expect(document.querySelector('.page__unsaved')).toBeNull()
    expect(text(card('ExampleUser'))).toContain('Not saved: full')
  })

  it('is told while another year is shown, and leads to its own', async () => {
    await opened()
    let refuse = (): void => undefined
    bot.replies[save] = () => new Promise((resolve) => (refuse = () => resolve([422, { why: 'full' }])))
    await click(button('ExampleUser', 'Count as new'))
    await choose('Year', '2024')
    refuse()
    await flushPromises()
    expect(shown()).toContain('Decisions for 2024')
    expect(text(byRole('status'))).not.toContain('ExampleUser')
    expect(text(document.querySelector('.page__unsaved')!)).toContain('Some decisions for 2025')
    await click(byRole('link', 'Open “Decisions”'))
    expect(shown()).toContain('Decisions for 2025')
    expect(text(card('ExampleUser'))).toContain('Not saved: full')
  })

  it('and one that is saved while another year is shown says nothing of its card there', async () => {
    const answer = held()
    await opened()
    await click(button('ExampleUser', 'Count as new'))
    const theirs = structuredClone(table)
    bot.replies[other] = () => [200, theirs]
    await choose('Year', '2024')
    await answer()
    expect(text(byRole('status'))).not.toContain('saved')
    expect(text(card('ExampleUser'))).not.toContain('Saved')
    byRole('tab', 'Decisions (1)')
  })

  it.each(['Results', 'Check and count'])('stops a count from “%s” and leads to it', async (tab) => {
    bot.replies['POST api/check'] = () => [200, checkNone]
    bot.replies[start] = () => [202, runCounting]
    await opened()
    let refuse = (): void => undefined
    bot.replies[save] = () => new Promise((resolve) => (refuse = () => resolve([422, { why: 'full' }])))
    await click(button('ExampleUser', 'Count as new'))
    bot.replies['GET api/reports/2025'] = () => [
      200,
      { ...ready, report: { ...ready.report, completeness: 'count-again' } }
    ]
    await goTo(tab)
    if (tab !== 'Results') await choose('Year', '2025')
    await click(byRole('button', tab === 'Results' ? /^Recount/ : 'Count 2025'))
    expect(bot.count(start)).toBe(0)
    refuse()
    await flushPromises()
    expect(bot.count(start)).toBe(0)
    await vi.waitFor(() => expect(chosenTab()).toMatch(/^Decisions/))
    await flushPromises()
    expect(text(card('ExampleUser'))).toContain('Not saved: full')
  })

  it('and a year picked meanwhile is not counted in the place of the other', async () => {
    bot.replies['POST api/check'] = () => [200, checkNone]
    bot.replies[start] = () => [202, runCounting]
    const answer = held()
    await opened()
    await types('ExampleUser', 'met')
    await click(byRole('button', 'Recount'))
    await choose('Year', '2024')
    await answer()
    expect(bot.count(start)).toBe(0)
  })
})

describe('A year that is changed', () => {
  const other = 'GET api/reports/2024/decisions'
  const restore = 'POST api/reports/2025/decisions/restore'
  const full: Reply = [422, { why: 'full' }]
  const both = { ...project, years: [2024, 2025], reports: [2024, 2025] }

  beforeEach(() => {
    bot.replies['GET api/project'] = () => [200, both]
    bot.replies['GET api/reports/2024'] = () => [200, ready]
    bot.replies['GET api/reports/2024/undecided'] = () => [200, { undecided: 0 }]
    bot.replies[other] = () => [200, { ...none, keptAside: false }]
    bot.replies['POST api/check'] = () => [200, checkNone]
    bot.replies[start] = () => [202, runCounting]
  })

  /** The register has only `years` from now on. */
  async function left(years: number[]): Promise<void> {
    bot.replies['GET api/project'] = () => [200, { ...both, years }]
    await seen()
  }

  it('takes away what was told of the year before', async () => {
    await opened()
    await click(button('ExampleUser', 'Count as new'))
    expect(text(byRole('status'))).toBe('ExampleUser: saved')
    await choose('Year', '2024')
    expect(text(byRole('status'))).toBe('')
  })

  it('is not told that the decisions of the other are back', async () => {
    bot.replies[read] = () => [200, { ...none, compares: true }]
    let end = (): void => undefined
    bot.replies[restore] = () => new Promise((resolve) => (end = () => resolve([200, table])))
    await opened()
    await click(byRole('button', 'Take the decisions back'))
    await choose('Year', '2024')
    end()
    await flushPromises()
    expect(text(byRole('status'))).toBe('')
  })

  it('leaves a reason that is being typed to the year of its card', async () => {
    await opened()
    await types('ExampleUser', 'met in person')
    await left([2024])
    expect(shown()).toContain('Decisions for 2024')
    expect(table.cards[0]!.reason).toBe('met in person')
    expect(asks()).toBe(false)
  })

  it('lets what was refused be dropped once the register has its year no more', async () => {
    await opened()
    bot.replies[save] = () => full
    await click(button('ExampleUser', 'Count as new'))
    await left([2024])
    const told = document.querySelector('.page__unsaved')!
    expect(text(told)).toContain('Some decisions for 2025 are not saved')
    expect(text(told)).toContain('the register has no activity of that year now')
    expect(allByRole('link', 'Open “Decisions”')).toEqual([])
    await click(byRole('button', 'Drop mine'))
    expect(document.querySelector('.page__unsaved')).toBeNull()
    expect(asks()).toBe(false)
    expect(document.activeElement).not.toBe(document.body)
  })

  it('leads to what was refused again once the register has its year again', async () => {
    await opened()
    bot.replies[save] = () => full
    await click(button('ExampleUser', 'Count as new'))
    await left([2024])
    await left([2024, 2025])
    await click(byRole('link', 'Open “Decisions”'))
    expect(text(card('ExampleUser'))).toContain('Not saved: full')
  })

  it.each([
    ['saved', undefined],
    ['refused', full]
  ])('on the first screen while a reason is still to be %s starts no count', async (_, reply) => {
    await opened()
    const answer = held()
    await click(button('ExampleUser', 'Count as new'))
    await goTo('Check and count')
    await choose('Year', '2025')
    await click(byRole('button', 'Count 2025'))
    await choose('Year', '2024')
    if (reply) table = { ...table, version: 'other' }
    await answer()
    expect(bot.count(start)).toBe(0)
    expect(chosenTab()).toBe('Check and count')
    byRole('button', 'Count 2024')
  })
})

describe('What was refused', () => {
  const full: Reply = [422, { why: 'full' }]

  /** Lets every save wait for the function that is given back, which refuses it. */
  function refusing(): () => Promise<void> {
    let refuse = (): void => undefined
    bot.replies[save] = () => new Promise((resolve) => (refuse = () => resolve(full)))
    return async () => {
      refuse()
      await flushPromises()
    }
  }

  beforeEach(() => {
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2024, 2025], reports: [2024, 2025] }]
    bot.replies['GET api/reports/2024'] = () => [200, ready]
    bot.replies['GET api/reports/2024/undecided'] = () => [200, { undecided: 0 }]
    bot.replies['GET api/reports/2024/decisions'] = () => [200, { ...none, keptAside: false }]
  })

  it('stands above the filters once, though the groups are closed again', async () => {
    table.cards = many(30)
    await opened()
    await click(byRole('button', /^Example marathon/))
    const refuse = refusing()
    await click(button('ExampleUser1', 'Count as new'))
    await choose('Year', '2024')
    await refuse()
    expect(above()).toEqual([])
    await click(byRole('link', 'Open “Decisions”'))
    expect(accounts()).toEqual(['ExampleUser1'])
    expect(above()).toEqual(['ExampleUser1'])
    expect(text(card('ExampleUser1'))).toContain('Not saved: full')
    expect(text(card('ExampleUser1'))).toContain('Example marathon')
    const message = document.querySelector('.decisions__refused')!
    const filter = byRole('combobox', 'Activity')
    expect(message.compareDocumentPosition(filter)).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
    // The link went with what it told.
    expect(document.activeElement).toBe(byRole('heading', 'Decisions for 2025'))
    await click(byRole('button', /^Example marathon/))
    expect(accounts().filter((one) => one === 'ExampleUser1')).toHaveLength(1)
  })

  it('stands there when a count is stopped from the first tab', async () => {
    bot.replies['POST api/check'] = () => [200, checkNone]
    bot.replies[start] = () => [202, runCounting]
    table.cards = many(30)
    await opened()
    await click(byRole('button', /^Example marathon/))
    const refuse = refusing()
    await click(button('ExampleUser1', 'Count as new'))
    await choose('Year', '2024')
    await refuse()
    await goTo('Check and count')
    await choose('Year', '2025')
    await click(byRole('button', 'Count 2025'))
    await vi.waitFor(() => expect(chosenTab()).toMatch(/^Decisions/))
    await flushPromises()
    expect(bot.count(start)).toBe(0)
    expect(above()).toEqual(['ExampleUser1'])
  })

  it.each([
    ['Activity', 'Example photos'],
    ['Question', 'Whose a photo is']
  ])('stands there though the filter “%s” hides its card', async (filter, option) => {
    table.cards = [...many(4), { ...cards[1]!, account: 'ExampleOther', verdict: null }]
    await opened()
    const refuse = refusing()
    await click(button('ExampleUser1', 'Count as new'))
    await choose(filter, option)
    expect(accounts()).not.toContain('ExampleUser1')
    await refuse()
    expect(above()).toEqual(['ExampleUser1'])
    card('ExampleUser1')
  })

  it('stands there though its card is past the first 50', async () => {
    table.cards = many(60).map((one) => ({ ...one, activity: 'photos', activityName: 'Example photos' }))
    await opened()
    await click(byRole('button', 'Show 10 more'))
    const refuse = refusing()
    await click(button('ExampleUser60', 'Count as new'))
    await goTo('Results')
    await choose('Year', '2024')
    await refuse()
    await choose('Year', '2025')
    await goTo('Decisions')
    expect(above()).toEqual(['ExampleUser60'])
    card('ExampleUser60')
  })

  it('keeps who types in the field also past the first 50 of them', async () => {
    table.cards = many(52).map((one) => ({ ...one, activity: 'photos', activityName: 'Example photos' }))
    await opened()
    await click(byRole('button', 'Show 2 more'))
    bot.replies[save] = () => full
    for (let at = 1; at <= 50; at += 1) await click(button(`ExampleUser${at}`, 'Count as new'))
    const field = await types('ExampleUser52', 'met')
    await new DOMWrapper(field).trigger('keydown', { key: 'Enter' })
    await flushPromises()
    const now = byRole('textbox', 'Reason: ExampleUser52') as HTMLInputElement
    expect(above()).toContain('ExampleUser52')
    expect(document.activeElement).toBe(now)
    expect(now.value).toBe('met')
  })

  it('is no more once another choice on its card waits, which is saved', async () => {
    await opened()
    const refuse = refusing()
    await click(button('ExampleUser', 'Count as new'))
    await click(button('ExampleUser', 'Do not count as new'))
    const first = refuse
    bot.replies[save] = (body) => saves(body as DecisionRequest)
    const answer = held()
    await first()
    expect(bot.count(save)).toBe(2)
    expect(above()).toEqual([])
    expect(text(byRole('status'))).not.toContain('not saved')
    await answer()
    expect(table.cards[0]!.verdict).toBe('leave-out')
    expect(asks()).toBe(false)
  })

  it('is not saved when it is given up while the choice after it still waits', async () => {
    await opened()
    const answer = held()
    await click(button('ExampleUser', 'Count as new'))
    await click(button('ExampleUser', 'Do not count as new'))
    // Somebody else decided on it, which is still being read.
    table = changed(({ cards }) => (cards[0]!.reason = 'theirs'))
    let end = (): void => undefined
    bot.replies[read] = () => new Promise((resolve) => (end = () => resolve([200, table])))
    await answer()
    await click(button('ExampleUser', 'Drop mine'))
    end()
    await flushPromises()
    await answer()
    expect(bot.count(save)).toBe(1)
    expect(table.cards[0]!).toMatchObject({ verdict: null, reason: 'theirs' })
    expect(asks()).toBe(false)
  })

  it('is told on another tab while it is being saved again', async () => {
    await opened()
    bot.replies[save] = () => full
    await click(button('ExampleUser', 'Count as new'))
    const answer = held()
    await click(button('ExampleUser', 'Save again'))
    await goTo('Results')
    expect(text(document.querySelector('.page__unsaved')!)).toContain('Some decisions for 2025')
    await answer()
    expect(document.querySelector('.page__unsaved')).toBeNull()
  })

  it.each([
    [/^Names on your lists/, 'ExampleSigner'],
    [/^Decisions without a question/, 'ExampleGone']
  ])('stands there though its list below is closed: %s', async (list, account) => {
    await opened()
    await click(byRole('button', list))
    const refuse = refusing()
    await leaves(await types(account, 'mine'))
    await click(byRole('button', list))
    expect(accounts()).not.toContain(account)
    await refuse()
    expect(above()).toEqual([account])
    card(account)
  })

  it('takes the focus along, and what is typed goes on', async () => {
    await opened()
    bot.replies[save] = () => full
    const field = await types('ExampleUser', 'met')
    await new DOMWrapper(field).trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(above()).toEqual(['ExampleUser'])
    const now = byRole('textbox', 'Reason: ExampleUser') as HTMLInputElement
    expect(document.activeElement).toBe(now)
    expect(now.value).toBe('met')
  })

  it('stays until it is saved, then leads to the next, and at last goes', async () => {
    table.cards = many(4)
    await opened()
    bot.replies[save] = () => full
    await click(button('ExampleUser1', 'Count as new'))
    await click(button('ExampleUser2', 'Count as new'))
    expect(above()).toEqual(['ExampleUser1', 'ExampleUser2'])
    const answer = held()
    await click(button('ExampleUser1', 'Save again'))
    expect(above()).toEqual(['ExampleUser1', 'ExampleUser2'])
    expect(document.activeElement).toBe(button('ExampleUser1', 'Count as new'))
    await answer()
    expect(above()).toEqual(['ExampleUser2'])
    expect(document.activeElement).toBe(button('ExampleUser2', 'Count as new'))
    await click(button('ExampleUser2', 'Drop mine'))
    expect(document.querySelector('.decisions__refused')).toBeNull()
    // Its card stands under its activity again.
    expect(document.activeElement).toBe(button('ExampleUser2', 'Count as new'))
    expect(asks()).toBe(false)
  })

  it('leads to the heading when its card is nowhere else in sight', async () => {
    await opened()
    await click(byRole('button', /^Names on your lists/))
    const refuse = refusing()
    await leaves(await types('ExampleSigner', 'mine'))
    await click(byRole('button', /^Names on your lists/))
    await refuse()
    await click(button('ExampleSigner', 'Drop mine'))
    expect(accounts()).not.toContain('ExampleSigner')
    expect(document.activeElement).toBe(byRole('heading', 'Decisions for 2025'))
  })

  /** Refuses what is said on each of them. */
  async function refuseOn(...accounts: string[]): Promise<void> {
    bot.replies[save] = () => full
    for (const account of accounts) await click(button(account, 'Count as new'))
  }

  /** Presses the space bar where the focus is, as a browser does. */
  async function pressSpace(): Promise<void> {
    const on = document.activeElement
    if (on instanceof HTMLButtonElement) await click(on)
    if (on instanceof HTMLInputElement) await new DOMWrapper(on).setValue(`${on.value} `)
  }

  function field(account: string): HTMLInputElement {
    return byRole('textbox', `Reason: ${account}`) as HTMLInputElement
  }

  it('never leads who types to the card of another', async () => {
    table.cards = many(4)
    await opened()
    await refuseOn('ExampleUser1', 'ExampleUser2')
    const answer = held()
    await click(button('ExampleUser1', 'Save again'))
    field('ExampleUser1').focus()
    await answer()
    expect(above()).toEqual(['ExampleUser2'])
    expect(document.activeElement).toBe(field('ExampleUser1'))
    const saves = bot.count(save)
    await pressSpace()
    expect(bot.count(save)).toBe(saves)
    expect(field('ExampleUser1').value).toBe(' ')
    expect(isPressed('ExampleUser2', 'Do not count as new')).toBe(false)
  })

  it('stays while more is typed than was saved, and then leads to its own card', async () => {
    table.cards = many(4)
    await opened()
    await refuseOn('ExampleUser1', 'ExampleUser2')
    const answer = held()
    await click(button('ExampleUser1', 'Save again'))
    const typed = await types('ExampleUser1', 'met')
    await answer()
    expect(above()).toEqual(['ExampleUser1', 'ExampleUser2'])
    expect(document.activeElement).toBe(typed)
    await new DOMWrapper(typed).trigger('keydown', { key: 'Enter' })
    await answer()
    expect(above()).toEqual(['ExampleUser2'])
    expect(document.activeElement).toBe(field('ExampleUser1'))
    expect(field('ExampleUser1').value).toBe('met')
  })

  it.each([
    ['its activity is closed', 30, 'ExampleUser29'],
    ['it is past the first 50', 120, 'ExampleUser119']
  ])('opens what hides the card of who types: %s', async (_, size, account) => {
    table.cards = many(size)
    await opened()
    const activity = /^Example marathon/
    await click(byRole('button', activity))
    if (size > 100) await click(byRole('button', 'Show 10 more'))
    const refuse = refusing()
    await click(button(account, 'Count as new'))
    // It is closed, and opened again with its first 50.
    await choose('Year', '2024')
    await refuse()
    await choose('Year', '2025')
    const answer = held()
    await click(button(account, 'Save again'))
    field(account).focus()
    await answer()
    expect(above()).toEqual([])
    expect(document.activeElement).toBe(field(account))
    expect(byRole('button', activity).getAttribute('aria-expanded')).toBe('true')
  })

  it.each([
    [/^Names on your lists/, 'ExampleSigner'],
    [/^Decisions without a question/, 'ExampleGone']
  ])('opens the list of who types: %s', async (list, account) => {
    await opened()
    await click(byRole('button', list))
    const refuse = refusing()
    await leaves(await types(account, 'mine'))
    await click(byRole('button', list))
    await refuse()
    const answer = held()
    await click(button(account, 'Save again'))
    field(account).focus()
    await answer()
    expect(above()).toEqual([])
    expect(document.activeElement).toBe(field(account))
  })

  it('opens the direction and the programme of who types', async () => {
    table.cards = many(4)
    await opened()
    await refuseOn('ExampleUser1')
    const isOpen = (toggle: HTMLElement): boolean => toggle.getAttribute('aria-expanded') === 'true'
    const toggles = [byRole('button', /^Content/), byRole('button', /^Training/)]
    for (const toggle of toggles.reverse()) await click(toggle)
    expect(toggles.map(isOpen)).toEqual([false, false])
    const answer = held()
    await click(button('ExampleUser1', 'Save again'))
    field('ExampleUser1').focus()
    await answer()
    expect(document.activeElement).toBe(field('ExampleUser1'))
  })

  it('leaves an activity closed that a person closes without its button getting the focus', async () => {
    await opened()
    const answer = held()
    const typed = await types('ExampleUser', 'met')
    const activity = byRole('button', /^Example marathon/)
    // As Safari does: the press takes the focus from the field and gives it to nothing.
    await new DOMWrapper(activity).trigger('pointerdown')
    typed.blur()
    await new DOMWrapper(activity).trigger('click')
    await answer()
    expect(activity.getAttribute('aria-expanded')).toBe('false')
    expect(document.activeElement).toBe(document.body)
  })

  it('leads who types to the heading when a filter hides the card', async () => {
    table.cards = many(4)
    await opened()
    await refuseOn('ExampleUser1', 'ExampleUser2')
    await choose('Activity', 'Example photos')
    const answer = held()
    await click(button('ExampleUser1', 'Save again'))
    field('ExampleUser1').focus()
    await answer()
    expect(above()).toEqual(['ExampleUser2'])
    expect(document.activeElement).toBe(byRole('heading', 'Decisions for 2025'))
  })

  it('keeps the caret and what is selected as a card moves', async () => {
    await opened()
    bot.replies[save] = () => full
    const typed = await types('ExampleUser', 'met in person')
    typed.setSelectionRange(4, 6)
    await new DOMWrapper(typed).trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(above()).toEqual(['ExampleUser'])
    const now = field('ExampleUser')
    expect(document.activeElement).toBe(now)
    expect([now.selectionStart, now.selectionEnd]).toEqual([4, 6])
  })

  it('takes the focus to the field while a count of another window turns the buttons off', async () => {
    await opened()
    bot.replies[save] = () => {
      bot.replies[current] = () => [200, runCounting]
      return [409, { why: 'counting' }]
    }
    await click(button('ExampleUser', 'Count as new'))
    expect(above()).toEqual(['ExampleUser'])
    expect(button('ExampleUser', 'Count as new').disabled).toBe(true)
    expect(document.activeElement).toBe(field('ExampleUser'))
  })

  it('leaves its activity and the numbers of the groups as they were', async () => {
    table.cards = many(3)
    await opened()
    const sizes = (): string[] => [...document.querySelectorAll('.group')].map(text)
    const before = sizes()
    await refuseOn('ExampleUser2')
    expect(above()).toEqual(['ExampleUser2'])
    expect(sizes()).toEqual(before)
    expect(shown()).toContain('What was here stands at the top, as it is not saved.')
  })

  it('finds its activity open again', async () => {
    table.cards = many(3)
    await opened()
    await refuseOn('ExampleUser2')
    await choose('Year', '2024')
    await choose('Year', '2025')
    await click(button('ExampleUser2', 'Drop mine'))
    expect(above()).toEqual([])
    expect(document.activeElement).toBe(button('ExampleUser2', 'Count as new'))
  })

  it('is told once, in the one status, and no filter is said to hide it', async () => {
    await opened()
    bot.replies[save] = () => full
    await click(button('ExampleUser', 'Count as new'))
    expect(text(byRole('status'))).toBe('ExampleUser: not saved')
    expect(document.querySelectorAll('.decisions [role=alert]')).toHaveLength(0)
    expect(shown()).not.toContain('Nothing here is as you chose')
  })
})

describe('A second window', () => {
  const busy = 'a count is running'

  it('learns that a count runs when it is seen', async () => {
    await opened()
    bot.replies[current] = () => [200, runCounting]
    await seen()
    expect(button('ExampleUser', 'Count as new').disabled).toBe(true)
  })

  it.each([
    ['ExampleEditor', 'Your decision: Count'],
    ['ExampleUser', undefined]
  ])('tells in words what was decided while a count runs: %s', async (account, words) => {
    await opened()
    await choose('Show', 'Everything')
    expect(text(card(account))).not.toContain('Your decision:')
    bot.replies[current] = () => [200, runCounting]
    await seen()
    if (words) expect(text(card(account))).toContain(words)
    else expect(text(card(account))).not.toContain('Your decision:')
  })

  it('tells a screen reader too that a reason was refused as a count runs', async () => {
    await opened()
    const field = await types('ExampleUser', 'met')
    bot.replies[current] = () => [200, runCounting]
    await seen()
    await leaves(field)
    expect(bot.count(save)).toBe(0)
    expect(above()).toEqual(['ExampleUser'])
    expect(text(byRole('status'))).toBe('ExampleUser: not saved')
  })

  it('does not make a screen that is not shown read the report', async () => {
    const report = 'GET api/reports/2025'
    bot.replies['POST api/check'] = () => [200, checkNone]
    await opened()
    await goTo('Check and count')
    const before = bot.count(report)
    await seen()
    expect(bot.count(report)).toBe(before)
    await goTo('Decisions')
    expect(bot.count(report)).toBe(before + 1)
    await seen()
    expect(bot.count(report)).toBe(before + 2)
  })

  it('learns it from a save that is refused, which waits for its end', async () => {
    await opened()
    bot.replies[save] = () => [409, { why: busy }]
    bot.replies[current] = () => [200, runCounting]
    await click(button('ExampleUser', 'Count as new'))
    expect(text(card('ExampleUser'))).toContain('Not saved: a count was running. Save it again once the count has ended.')
    expect(shown()).not.toContain(busy)
    expect(button('ExampleUser', 'Count as new').disabled).toBe(true)
  })

  it('tells why when no count runs any more', async () => {
    await opened()
    bot.replies[save] = () => [409, { why: busy }]
    await click(button('ExampleUser', 'Count as new'))
    expect(text(card('ExampleUser'))).toContain(`Not saved: ${busy}`)
  })
})

describe('A name on a list', () => {
  it('has no choice but the list to take it off, and a reason', async () => {
    await opened()
    expect(accounts()).not.toContain('ExampleSigner')
    await click(byRole('button', 'Names on your lists to look at (1)'))
    const words = text(card('ExampleSigner'))
    expect(words).toContain('take the name off the file people.txt')
    expect(words).toContain('Example marathon · On your list, to look at')
    expect(allByRole('group', 'Your decision on ExampleSigner')).toEqual([])
    await leaves(await types('ExampleSigner', 'asked'))
    expect(bot.bodies(save)[0]).toMatchObject({ rule: 'named', verdict: null, reason: 'asked' })
  })
})

describe('A decision that nothing needs', () => {
  it('stands apart and can be cleared', async () => {
    await opened()
    expect(accounts()).not.toContain('ExampleGone')
    await click(byRole('button', 'Decisions without a question now (1)'))
    await click(byRole('button', 'ExampleGone: clear the decision'))
    expect(table.cards.map(({ account }) => account)).not.toContain('ExampleGone')
    expect(allByRole('button', /^Decisions without a question/)).toEqual([])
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

  it('has the numbers of the question that is chosen', async () => {
    table.cards = [
      waiting,
      { ...waiting, rule: 'photo-person', compared: cards[1]!.compared },
      { ...cards[1]!, verdict: null }
    ]
    await opened()
    expect(text(byRole('heading', /^Example marathon/))).toContain('to decide: 2 of 2')
    await choose('Question', 'Who is a new editor')
    expect(text(byRole('heading', /^Example marathon/))).toContain('to decide: 1 of 1')
  })
})

describe('Counting again', () => {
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

  /** Counts 2025 from each of the three buttons that do. */
  const ways = ['Decisions', 'Results', 'Check and count']
  async function counts(way: string): Promise<void> {
    if (way === 'Results') {
      bot.replies['GET api/reports/2025'] = () => [
        200,
        { ...ready, report: { ...ready.report, completeness: 'count-again' } }
      ]
    }
    if (way !== 'Decisions') await goTo(way)
    await click(byRole('button', way === 'Check and count' ? 'Count 2025' : /^Recount/))
  }

  it.each(ways)('from “%s” takes along what is decided while the files are checked', async (way) => {
    await opened()
    let end = (): void => undefined
    bot.replies['POST api/check'] = () =>
      new Promise((resolve) => (end = () => resolve([200, checkNone])))
    if (way === 'Check and count') {
      await goTo(way)
      end()
      await flushPromises()
      await goTo('Decisions')
    }
    await counts(way)
    if (way !== 'Decisions') await goTo('Decisions')
    const answer = held()
    await click(button('ExampleUser', 'Count as new'))
    end()
    await flushPromises()
    expect(bot.count(save)).toBe(1)
    expect(bot.count(start)).toBe(0)
    await answer()
    expect(table.cards[0]!.verdict).toBe('count')
    expect(bot.count(start)).toBe(1)
  })

  it.each(ways)('from “%s” lets nothing be said until the start is answered', async (way) => {
    let refuse = (): void => undefined
    bot.replies[start] = () =>
      new Promise((resolve) => (refuse = () => resolve([409, { why: 'something is being saved' }])))
    await opened()
    await counts(way)
    if (way !== 'Decisions') await goTo('Decisions')
    expect(button('ExampleUser', 'Count as new').disabled).toBe(true)
    expect((byRole('textbox', 'Reason: ExampleUser') as HTMLInputElement).readOnly).toBe(true)
    expect(shown()).not.toContain('A count is running.')
    refuse()
    await flushPromises()
    expect(button('ExampleUser', 'Count as new').disabled).toBe(false)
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
    expect(shown()).toContain('Something you said above is not saved.')
  })

  it('keeps what was typed as it began, and saves it when a person says so', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    onTestFinished(() => void vi.useRealTimers())
    await opened()
    const field = await types('ExampleUser', 'met')
    bot.replies[current] = () => [200, runCounting]
    await seen()
    await leaves(field)
    expect(bot.count(save)).toBe(0)
    expect(text(card('ExampleUser'))).toContain('Not saved: a count was running. Save it again once the count has ended.')
    bot.replies[current] = () => [200, { ...runIdle, state: 'ended', written: true, year: 2025 }]
    await vi.advanceTimersByTimeAsync(5000)
    await flushPromises()
    await click(button('ExampleUser', 'Save again'))
    expect(table.cards[0]!.reason).toBe('met')
  })

  it('keeps what was typed on a card that is still being saved as it began', async () => {
    await opened()
    const answer = held()
    await click(button('ExampleUser', 'Count as new'))
    const field = await types('ExampleUser', 'met')
    bot.replies[current] = () => [200, runCounting]
    await seen()
    await leaves(field)
    await answer()
    expect(bot.count(save)).toBe(1)
    expect(text(card('ExampleUser'))).toContain('Not saved: a count was running.')
    expect((byRole('textbox', 'Reason: ExampleUser') as HTMLInputElement).value).toBe('met')
  })

  it('reads the decisions anew when the report that was held is saved', async () => {
    bot.replies[current] = () => [200, runHeld]
    bot.replies['GET api/runs/current/report'] = () => [200, held2025]
    bot.replies['POST api/runs/current/report/save'] = () => {
      table = changed(({ cards }) => (cards[0]!.account = 'ExampleNew'))
      return [200, { ...runHeld, held: null, written: true }]
    }
    await opened()
    await goTo('Results')
    await click(byRole('button', 'Save this report'))
    const replace = [...byRole('dialog').querySelectorAll('button')]
    await click(replace.find((one) => text(one) === 'Replace the saved report')!)
    await goTo('Decisions')
    expect(accounts()).toEqual(['ExampleNew'])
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

describe('What the bot found', () => {
  it('is told by data, and an older text only in the details, as English', async () => {
    table.cards[0]!.compared = [
      { ...waiting.compared[0]!, detail: 'a note of an older bot', found: [] }
    ]
    await opened()
    expect(text(card('ExampleUser'))).not.toContain('older bot')
    await click(byRole('button', 'ExampleUser: details'))
    expect(text(card('ExampleUser'))).toContain(
      'In the bot’s own words, in English: a note of an older bot'
    )
  })

  it('has the days as the page writes them', async () => {
    setLanguage('uk')
    await opened()
    const words = text(card('ExampleUser'))
    expect(words).toContain('Уперше зареєстровано у вікі заходу: 26 січня 2025')
    expect(words).toContain('Єдиний для всіх вікі обліковий запис створено: 3 травня 2014')
    expect(words).not.toMatch(/registered|2025-01-26/)
    // A day ends with a full stop of its own there.
    expect(words).not.toContain('..')
  })
})

describe('An edit with a hashtag', () => {
  it('is asked about in words, with both ways of counting it in the details', async () => {
    table = structuredClone(tagged) as DecisionsView
    await opened()
    const one = card('ExampleUser')
    expect(text(one)).toContain('Whom an edit with the hashtag counts')
    expect(text(one)).toContain('Pages with such edits: Example article 1; Example article 2;')
    expect(text(one)).toContain('Example article 10 and 2 more')
    expect(text(one)).toContain('Counts until you decide.')
    button('ExampleUser', 'Do not count')
    await click(button('ExampleUser', 'Details'))
    const details = text(one.querySelector('.decision__details')!)
    expect(details).toContain('whoever made an edit with the hashtag')
    expect(details).toContain('whoever added a source in an edit with the hashtag')
    expect(details).toContain('for its edits with the hashtag only')
    expect(details).not.toContain('files or articles')
    // There may be no such line: the bot compares these by itself.
    expect(details).not.toContain('In rules.tsv')
    expect(details).toContain('Without such a line the bot compares these two by itself.')
    expect(details).toContain('tagged tag source')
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

  it('and why a table was not taken back', async () => {
    bot.replies[read] = () => [200, { ...none, compares: true }]
    bot.replies['POST api/reports/2025/decisions/restore'] = () => [422, { why: 'no space is left' }]
    await opened()
    await click(byRole('button', 'Take the decisions back'))
    expect(shown()).toContain('The decisions could not be taken back: no space is left')
    byRole('button', 'Take the decisions back')
  })

  it('is a value to compare, when there is none, with a line to copy', async () => {
    const copied: string[] = []
    vi.stubGlobal('navigator', {
      ...navigator,
      clipboard: { writeText: async (what: string) => void copied.push(what) }
    })
    bot.replies[read] = () => [200, { ...none, keptAside: false }]
    await opened()
    expect(shown()).toContain('only when a rule has two ways of counting to compare')
    await click(byRole('button', 'Copy'))
    expect(text(byRole('status'))).toBe('Copied.')
    expect(copied[0]).toMatch(/^rule\tscope\tvalue\tcompare\nnew\t\t\S+\t(global|wiki):0\n$/)
  })
})

describe('A line for rules that are there', () => {
  it('says that the first line of the file may lack its columns', async () => {
    const files = project.files.map((file) => (file.role === 'rules' ? { ...file, there: true } : file))
    bot.replies['GET api/project'] = () => [200, { ...project, years: [2025], files }]
    bot.replies[read] = () => [200, { ...none, keptAside: false }]
    await opened()
    expect(shown()).toContain('These are the columns rule, scope, value and compare.')
    expect(shown()).toContain('If the first line of the file lacks one of them, add it there')
  })
})

describe('Nothing to decide', () => {
  const agree = 'the ways of counting that are compared agree on everybody'
  const again = 'does not tell yet whom you are to decide on'

  /** A report counted with ways to compare, but for `change`. */
  function report(change: object, data: object = {}): void {
    const compared = { ...ready.report, comparisons: [{ ...comparison, byCompare: 1 }], ...data }
    bot.replies['GET api/reports/2025'] = () => [
      200,
      { ...ready, changed: [], report: compared, ...change }
    ]
  }

  beforeEach(() => {
    table = { ...table, cards: [], undecided: 0, notInFigures: false, compares: true }
  })

  it('is said when the count compared and found no difference', async () => {
    report({})
    await opened()
    expect(shown()).toContain(agree)
    expect(shown()).not.toContain(again)
  })

  it('is not said while the report is not read', async () => {
    bot.replies['GET api/reports/2025'] = () => new Promise(() => undefined)
    await opened()
    expect(shown()).not.toContain(agree)
    expect(shown()).not.toContain(again)
  })

  it.each(['rules', 'register'])('is not said of %s changed since, which the year is to be counted by', async (input) => {
    report({ changed: [input] })
    bot.replies['POST api/check'] = () => [200, checkNone]
    bot.replies[start] = () => [202, runCounting]
    await opened()
    expect(shown()).not.toContain(agree)
    expect(shown()).toContain(again)
    await click(byRole('button', 'Recount'))
    expect(bot.count(start)).toBe(1)
  })

  it('offers one button to count when the decisions changed too', async () => {
    report({ changed: ['rules', 'decisions'] })
    table.notInFigures = true
    await opened()
    expect(shown()).toContain(again)
    expect(allByRole('button', 'Recount')).toHaveLength(1)
  })

  it('is not said without a table, nor by a report that the page cannot read', async () => {
    report({})
    table.version = ''
    await opened()
    expect(shown()).toContain(again)
    enough()
    table.version = 'ab12'
    report({ state: 'old', report: null })
    await opened()
    expect(shown()).toContain(again)
  })

  it('is said otherwise when the count had nothing to compare', async () => {
    report({}, { comparisons: [] })
    await opened()
    expect(shown()).toContain('have nothing that the rules compare')
    expect(shown()).not.toContain(agree)
  })

  it('goes by the report as it is when a person comes back from changing the rules', async () => {
    report({})
    table.compares = false
    await opened()
    table = { ...table, compares: true }
    report({ changed: ['rules'] })
    await seen()
    expect(shown()).toContain(again)
    expect(shown()).not.toContain(agree)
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
  expect(shown()).toContain('На ваше рішення чекає 1 питання.')
  byRole('button', 'Вважати новим')
})
