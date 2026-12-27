import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from '../App.vue'
import project from '../api/samples/project.json'
import sample from '../api/samples/published.json'
import ready from '../api/samples/report-ready.json'
import type {
  DirectionPairView,
  PairView,
  PublishedNameView,
  PublishedNamesView,
  PublishedView
} from '../api/types'
import { setLanguage } from '../i18n/messages'
import { FakeBot, held } from '../testing/bot'
import { allByRole, byRole, text } from '../testing/find'
import { figure, finding } from '../testing/published'

const get = 'GET api/reports/2025/published'
const putName = 'PUT api/reports/2025/published/names'
const putDirection = 'PUT api/reports/2025/published/directions'

const published = sample as unknown as PublishedView
const heading = 'Names in the report that are not among yours'

const ours = {
  programmes: [
    { id: 'photos', name: 'Example photos', direction: 'contests' },
    { id: 'talks', name: 'Example talks', direction: 'contests' },
    { id: 'fairs', name: 'Spring fair', direction: 'meetings' }
  ],
  directions: [
    { id: 'contests', name: 'Example contests' },
    { id: 'meetings', name: 'Example meetings' }
  ]
}

interface Names {
  programmes?: string[]
  directions?: string[]
  paired?: Partial<PairView>[]
  pairedDirections?: DirectionPairView[]
  gone?: PublishedNameView[]
  canSave?: boolean
  version?: string
  /** The version of the figures' table. */
  figures?: string
}

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#results/published')
  setLanguage('en')
  bot = new FakeBot()
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025] }]
  bot.replies['GET api/reports/2025'] = () => [200, ready]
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

/**
 * What the bot has when these names wait and these are matched: the programmes stand in
 * `direction 1`, each with two figures, and are of what `matched` has.
 */
function viewOf(names: Names, matched: Record<string, string[]> = {}): PublishedView {
  const { programmes = [], directions = [], paired = [], pairedDirections = [] } = names
  const rows = [...programmes, ...Object.keys(matched)].sort()
  const of: PublishedNamesView = {
    version: names.version ?? 'v1',
    canSave: names.canSave ?? true,
    ours,
    unpaired: {
      programmes: programmes.map((name) => ({ name, direction: 'direction 1' })),
      directions
    },
    paired: {
      programmes: paired.map((one) => ({
        name: '',
        direction: 'direction 1',
        programmes: [],
        otherYears: [],
        ...one
      })),
      directions: pairedDirections
    },
    gone: { programmes: names.gone ?? [], directions: [] }
  }
  const figures = rows.flatMap((name, at) =>
    ['files', 'editors'].map((metric, column) =>
      figure({
        name,
        metric,
        place: `2025 Results!${'BC'[column]}${at + 2}`,
        ours: matched[name] ?? null
      })
    )
  )
  const total = figure({
    level: 'rows',
    name: 'direction 1',
    place: '2025 Results!B9',
    ours: directions.includes('direction 1') ? null : ['contests']
  })
  return {
    ...published,
    findings: [],
    figures: [...figures, total],
    figuresVersion: names.figures ?? 't1',
    names: of
  }
}

function has(view: PublishedView): void {
  bot.replies[get] = () => [200, view]
}

async function opened(view?: PublishedView): Promise<void> {
  if (view) has(view)
  mount(App, { attachTo: document.body })
  await flushPromises()
}

async function click(element: HTMLElement): Promise<void> {
  element.focus()
  await new DOMWrapper(element).trigger('click')
  await flushPromises()
}

/** Chooses or takes back a choice, as a press on it does. */
async function choose(name: string | RegExp, role = 'checkbox'): Promise<void> {
  const input = byRole(role, name) as HTMLInputElement
  input.focus()
  input.click()
  await flushPromises()
}

async function chooseFor(name: string, ...choices: string[]): Promise<void> {
  await click(byRole('button', `${name}: choose`))
  for (const one of choices) await choose(one)
}

async function comeBack(): Promise<void> {
  document.dispatchEvent(new Event('visibilitychange'))
  await flushPromises()
}

function shown(): string {
  const panels = document.querySelectorAll('[role=tabpanel]:not([aria-hidden=true])')
  return text([...panels].at(-1)!)
}

/** The headings of the names that are shown in the part, or in the list of the matched ones. */
function names(): string[] {
  return [...document.querySelectorAll('[data-name] .name__heading')].map(text)
}

function row(name: string): string {
  const found = [...document.querySelectorAll('[data-name]')].filter(
    (one) => text(one.querySelector('.name__heading')!) === name
  )
  expect(found, `${name} of ${names().join(' | ')}`).toHaveLength(1)
  return text(found[0]!)
}

function focused(): string {
  const { activeElement: element } = document
  return element?.getAttribute('aria-label') ?? text(element!)
}

function status(): string {
  return allByRole('status').map(text).join(' ').trim()
}

/** The groups of the choices with what each has. */
function groups(): Record<string, string[]> {
  return Object.fromEntries(
    allByRole('group').flatMap((group) => {
      const name = document.getElementById(group.getAttribute('aria-labelledby') ?? '')
      const own = [...group.querySelectorAll('input')].map((one) => text(one.labels![0]!))
      return name ? [[text(name), own]] : []
    })
  )
}

describe('The names that are not among the project’s', () => {
  it('tell where they stand and how many figures wait', async () => {
    await opened(viewOf({ programmes: ['Fair of spring', 'Walks'] }))
    byRole('heading', heading)
    expect(shown()).toContain('2 names in the report are not among')
    expect(names()).toEqual(['Fair of spring', 'Walks'])
    expect(row('Walks')).toContain('2025 Results, cell B3')
    expect(row('Walks')).toContain('2 figures wait')
  })

  it('stand before the findings', async () => {
    await opened({ ...viewOf({ programmes: ['Walks'] }), findings: [finding()] })
    const all = shown()
    expect(all.indexOf(heading)).toBeLessThan(all.indexOf('Example photos: Files'))
  })

  it('are no part of the page when there are none', async () => {
    await opened(viewOf({}))
    expect(allByRole('heading', heading)).toEqual([])
    expect(allByRole('button', /^Matched names/)).toEqual([])
  })

  it('of a direction without a name have the rows under it', async () => {
    await opened(viewOf({ directions: ['direction 1'] }, { 'Example photos': ['photos'] }))
    expect(row('unnamed direction 1')).toContain('“Example photos”')
  })
})

describe('The choices', () => {
  it('stand by direction, the likely ones first, and none is chosen', async () => {
    await opened(viewOf({ programmes: ['Fair of spring'] }))
    await chooseFor('Fair of spring')
    expect(Object.entries(groups())).toEqual([
      ['Likely', ['Spring fair (direction “Example meetings”)']],
      ['Example contests', ['Example photos', 'Example talks']]
    ])
    byRole('checkbox', 'None of yours')
    const boxes = allByRole('checkbox') as HTMLInputElement[]
    expect(boxes.filter(({ checked }) => checked)).toEqual([])
    expect(focused()).toBe(text(boxes[0]!))
    expect(document.activeElement).toBe(boxes[0])
  })

  it('of a direction are one of several, none of which is chosen', async () => {
    await opened(viewOf({ directions: ['direction 1'] }))
    await chooseFor('unnamed direction 1')
    const all = allByRole('radio') as HTMLInputElement[]
    expect(all.map((one) => text(one.labels![0]!))).toEqual([
      'Example contests',
      'Example meetings',
      'None of yours'
    ])
    expect(all.filter(({ checked }) => checked)).toEqual([])
    bot.replies[putDirection] = () => [200, viewOf({})]
    await choose('None of yours', 'radio')
    await click(byRole('button', 'Save'))
    expect(bot.bodies(putDirection)).toMatchObject([{ directions: [] }])
  })

  it('of programmes with one name tell their directions', async () => {
    const same = [
      { id: 'one', name: 'Trainings', direction: 'contests' },
      { id: 'two', name: 'Trainings', direction: 'meetings' }
    ]
    const programmes = [...ours.programmes, ...same]
    const withSame = (view: PublishedView): PublishedView => ({
      ...view,
      names: { ...view.names, ours: { ...ours, programmes } }
    })
    const paired = [{ name: 'Walks', programmes: ['photos', 'two'] }]
    const now = withSame(viewOf({ paired }, { Walks: ['photos', 'two'] }))
    bot.replies[putName] = () => [200, now]
    await opened(withSame(viewOf({ programmes: ['Trainings 2025', 'Walks'] })))
    const [first, second] = ['Example contests', 'Example meetings'].map(
      (direction) => `Trainings (direction “${direction}”)`
    ) as [string, string]
    await chooseFor('Trainings 2025')
    expect(groups().Likely).toEqual([first, second])
    await click(byRole('button', 'Cancel'))
    await chooseFor('Walks', 'Example photos', second)
    expect(groups()['Example contests']).toEqual(['Example photos', 'Example talks', first])
    await click(byRole('button', 'Save'))
    expect(row('Walks')).toContain(`Matched with Example photos and ${second}.`)
    await click(byRole('button', 'Matched names (1)'))
    expect(shown().split(second)).toHaveLength(3)
  })

  it('have no likely ones when no words are the same', async () => {
    await opened(viewOf({ programmes: ['Walks'] }))
    await chooseFor('Walks')
    expect(Object.keys(groups())).toEqual(['Example contests', 'Example meetings'])
  })

  it('cannot be saved empty', async () => {
    await opened(viewOf({ programmes: ['Walks'] }))
    await chooseFor('Walks')
    expect(byRole('button', 'Save').hasAttribute('disabled')).toBe(true)
    await choose('Example photos')
    expect(byRole('button', 'Save').hasAttribute('disabled')).toBe(false)
    await choose('Example photos')
    expect(byRole('button', 'Save').hasAttribute('disabled')).toBe(true)
  })

  it('of none and of some shut each other out', async () => {
    await opened(viewOf({ programmes: ['Walks'] }))
    const chosen = () =>
      (allByRole('checkbox') as HTMLInputElement[])
        .filter(({ checked }) => checked)
        .map((one) => text(one.labels![0]!))
    await chooseFor('Walks', 'Example photos', 'Example talks')
    expect(chosen()).toEqual(['Example photos', 'Example talks'])
    await choose('None of yours')
    expect(chosen()).toEqual(['None of yours'])
    await choose('Spring fair')
    expect(chosen()).toEqual(['Spring fair'])
  })

  it('can be left, which forgets them', async () => {
    await opened(viewOf({ programmes: ['Walks'] }))
    await chooseFor('Walks', 'Example photos')
    await click(byRole('button', 'Cancel'))
    expect(allByRole('checkbox')).toEqual([])
    expect(focused()).toBe('Walks: choose')
  })
})

describe('A choice for a direction that the report does not name', () => {
  const name = 'unnamed direction 1'
  const dropped = 'has other rows here now'
  const viewWith = (programme: string, figures: string) =>
    viewOf({ directions: ['direction 1'], figures }, { [programme]: ['photos'] })
  const before = viewWith('Example photos', 't1')

  it('is dropped when other rows stand under it, which is told', async () => {
    await opened(before)
    await click(byRole('button', `${name}: choose`))
    await choose('Example contests', 'radio')
    has(viewWith('Example photos', 't2'))
    await comeBack()
    expect((byRole('radio', 'Example contests') as HTMLInputElement).checked).toBe(true)
    has(viewWith('Example talks', 't3'))
    await comeBack()
    expect(allByRole('radio')).toEqual([])
    expect(row(name)).toContain(dropped)
    await click(byRole('button', `${name}: choose`))
    expect(row(name)).not.toContain(dropped)
    const all = allByRole('radio') as HTMLInputElement[]
    expect(all.filter(({ checked }) => checked)).toEqual([])
  })

  it('and for a programme in it is dropped with it', async () => {
    await opened(viewOf({ programmes: ['Walks'] }))
    await chooseFor('Walks', 'Example photos')
    has(viewOf({ programmes: ['Fairs', 'Walks'], figures: 't2' }))
    await comeBack()
    expect(allByRole('checkbox')).toEqual([])
    expect(row('Walks')).toContain(dropped)
  })

  it('is dropped when the bot has another table than the page', async () => {
    bot.replies[putDirection] = () => [412, { why: 'changed' }]
    await opened(before)
    await click(byRole('button', `${name}: choose`))
    await choose('Example contests', 'radio')
    has(viewWith('Example talks', 't2'))
    await click(byRole('button', 'Save'))
    expect(bot.bodies(putDirection)).toMatchObject([{ figures: 't1' }])
    expect(row(name)).toContain(dropped)
    expect(allByRole('radio')).toEqual([])
    expect(focused()).toBe(`${name}: choose`)
  })

  it('is saved for the table that a person saw, whatever is loaded before its turn', async () => {
    bot.replies[putDirection] = () => [412, { why: 'changed' }]
    await opened(before)
    await click(byRole('button', `${name}: choose`))
    await choose('Example contests', 'radio')
    const { reply, answer } = held()
    bot.replies[get] = () => reply
    await comeBack()
    await click(byRole('button', 'Save'))
    has(viewWith('Example talks', 't2'))
    await answer(viewWith('Example talks', 't2'))
    expect(bot.bodies(putDirection)).toMatchObject([{ figures: 't1' }])
  })
})

describe('A dropped change of a match', () => {
  it('that cannot be taken back tells why', async () => {
    const pairedDirections = [{ name: 'direction 1', directions: ['contests'], otherYears: [] }]
    const viewWith = (programme: string, figures: string) =>
      viewOf({ pairedDirections, figures }, { [programme]: ['photos'] })
    bot.replies[putDirection] = () => [422, { why: 'the file has a mistake' }]
    await opened(viewWith('Example photos', 't1'))
    await click(byRole('button', 'Matched names (1)'))
    const name = 'unnamed direction 1'
    await click(byRole('button', `${name}: Change`))
    has(viewWith('Example talks', 't2'))
    await comeBack()
    expect(row(name)).toContain('has other rows here now')
    await click(byRole('button', `${name}: Take back`))
    expect(row(name)).toContain('the file has a mistake')
    expect(row(name)).not.toContain('has other rows here now')
  })
})

describe('Saving', () => {
  const both = viewOf({ programmes: ['Fairs', 'Walks'] })
  const one = viewOf(
    {
      version: 'v2',
      programmes: ['Walks'],
      paired: [{ name: 'Fairs', programmes: ['photos', 'fairs'] }]
    },
    { Fairs: ['photos', 'fairs'] }
  )

  it('gives a name with several programmes, which stays in its place', async () => {
    bot.replies[putName] = () => [200, { ...one, findings: [finding()] }]
    await opened(both)
    await chooseFor('Fairs', 'Spring fair', 'Example photos')
    await click(byRole('button', 'Save'))
    expect(bot.bodies(putName)).toEqual([
      { version: 'v1', figures: 't1', name: 'Fairs', direction: 'direction 1', programmes: ['photos', 'fairs'] }
    ])
    expect(names()).toEqual(['Fairs', 'Walks'])
    expect(row('Fairs')).toContain('Matched with Example photos and Spring fair.')
    expect(row('Fairs')).toContain('2 figures.')
    expect(shown()).toContain('1 name in the report is not among')
    expect(shown()).toContain('Example photos: Files')
    expect(status()).toContain('Fairs: matched.')
    expect(focused()).toBe('Walks: choose')
  })

  it('gives none of the project’s as no id', async () => {
    bot.replies[putName] = () => [200, viewOf({ programmes: ['Walks'] }, { Fairs: [] })]
    await opened(both)
    await chooseFor('Fairs', 'None of yours')
    await click(byRole('button', 'Save'))
    expect(bot.bodies(putName)).toMatchObject([{ programmes: [] }])
    expect(row('Fairs')).toContain('Marked as none of yours.')
  })

  it('leaves out what is matched at the next look of the page', async () => {
    bot.replies[putName] = () => [200, one]
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    await click(byRole('button', 'Save'))
    has(one)
    await comeBack()
    expect(names()).toEqual(['Walks'])
  })

  it('of the last one leaves nothing but the matched ones', async () => {
    const all = viewOf({ paired: [{ name: 'Walks', programmes: ['fairs'] }] }, { Walks: ['fairs'] })
    bot.replies[putName] = () => [200, all]
    await opened(viewOf({ programmes: ['Walks'] }))
    await chooseFor('Walks', 'Spring fair')
    await click(byRole('button', 'Save'))
    expect(shown()).toContain('All these names are matched now.')
    expect(focused()).toBe('Matched names (1)')
    has(all)
    await comeBack()
    expect(allByRole('heading', heading)).toEqual([])
    byRole('button', 'Matched names (1)')
  })

  it('gives a direction with one of the project’s, or with none', async () => {
    bot.replies[putDirection] = () => [200, viewOf({ programmes: ['Walks'] })]
    await opened(viewOf({ programmes: ['Walks'], directions: ['direction 1'] }))
    expect(names()).toEqual(['unnamed direction 1', 'Walks'])
    await click(byRole('button', 'unnamed direction 1: choose'))
    await choose('Example contests', 'radio')
    await click(byRole('button', 'Save'))
    expect(bot.bodies(putDirection)).toEqual([
      { version: 'v1', figures: 't1', name: 'direction 1', directions: ['contests'] }
    ])
    expect(row('unnamed direction 1')).toContain('Matched with Example contests.')
  })

  it('is asked once, and leaves the focus where a person went meanwhile', async () => {
    const { reply, answer } = held()
    bot.replies[putName] = () => reply
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    const save = byRole('button', 'Save')
    await click(save)
    await click(save)
    expect(status()).toContain('being saved')
    byRole('button', 'Read again').focus()
    await answer(one)
    expect(bot.count(putName)).toBe(1)
    expect(focused()).toBe('Read again')
  })

  it('that is refused keeps the choice and tells why', async () => {
    bot.replies[putName] = () => [422, { why: 'the reason' }]
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    await click(byRole('button', 'Save'))
    expect(text(byRole('alert'))).toBe('Not saved: the reason')
    expect((byRole('checkbox', 'Spring fair') as HTMLInputElement).checked).toBe(true)
  })

  it('that is refused offers only what the project has now', async () => {
    bot.replies[putName] = () => [422, { why: 'the project has no such programme' }]
    await opened(both)
    await chooseFor('Fairs', 'Spring fair', 'Example photos')
    const programmes = ours.programmes.filter(({ id }) => id !== 'fairs')
    has({ ...both, names: { ...both.names, ours: { ...ours, programmes } } })
    await click(byRole('button', 'Save'))
    expect(text(byRole('alert'))).toBe('Not saved: the project has no such programme')
    expect(allByRole('checkbox', /Spring fair/)).toEqual([])
    bot.replies[putName] = () => [200, one]
    await click(byRole('button', 'Save'))
    expect(bot.bodies(putName)[1]).toMatchObject({ programmes: ['photos'] })
  })

  it('goes on while another tab is open, and tells there what came of it', async () => {
    const { reply, answer } = held()
    bot.replies[putName] = () => reply
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    await click(byRole('button', 'Save'))
    await click(byRole('tab', 'People'))
    await click(byRole('tab', 'Compared with the report'))
    expect(byRole('button', 'Save').hasAttribute('disabled')).toBe(true)
    await answer({ why: 'the reason' }, 422)
    expect(text(byRole('alert'))).toBe('Not saved: the reason')
    expect(byRole('button', 'Save').hasAttribute('disabled')).toBe(false)
  })

  it('of a name that went while another tab is open is told above the others', async () => {
    const { reply, answer } = held()
    bot.replies[putName] = () => reply
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    await click(byRole('button', 'Save'))
    await click(byRole('tab', 'People'))
    has(viewOf({ programmes: ['Walks'] }))
    await answer({ why: 'no such name' }, 404)
    await click(byRole('tab', 'Compared with the report'))
    expect(names()).toEqual(['Walks'])
    expect(shown()).toMatch(/Fairs ?Not saved: the report has no such name any more\./)
  })

  it('against a changed file loads it anew and keeps the choice', async () => {
    bot.replies[putName] = () => [412, { why: 'changed' }]
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    has(viewOf({ version: 'v9', programmes: ['Fairs', 'Walks'] }))
    await click(byRole('button', 'Save'))
    expect(text(byRole('alert'))).toContain('Not saved: these names were changed elsewhere')
    expect((byRole('checkbox', 'Spring fair') as HTMLInputElement).checked).toBe(true)
    bot.replies[putName] = () => [200, one]
    await click(byRole('button', 'Save'))
    expect(bot.bodies(putName)[1]).toMatchObject({ version: 'v9' })
  })

  it('of a name that is matched meanwhile tells with what', async () => {
    bot.replies[putName] = () => [412, { why: 'changed' }]
    await opened(both)
    await chooseFor('Fairs', 'Example talks')
    has(one)
    await click(byRole('button', 'Save'))
    expect(row('Fairs')).toContain('Matched with Example photos and Spring fair.')
    expect(row('Fairs')).toContain('Not saved')
    expect(allByRole('checkbox')).toEqual([])
  })

  it('of a name that the report has no more says so above the others', async () => {
    bot.replies[putName] = () => [404, { why: 'no such name' }]
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    has(viewOf({ programmes: ['Walks'] }))
    await click(byRole('button', 'Save'))
    expect(names()).toEqual(['Walks'])
    expect(shown()).toMatch(/Fairs ?Not saved: the report has no such name any more\./)
  })

  it('of a name that went can be dismissed, which leaves the focus on the page', async () => {
    bot.replies[putName] = () => [404, { why: 'no such name' }]
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    has(viewOf({ programmes: ['Walks'] }))
    await click(byRole('button', 'Save'))
    await click(byRole('button', 'Fairs: Dismiss'))
    expect(shown()).not.toContain('Not saved')
    expect(focused()).toBe('Walks: choose')
  })

  it('without an answer is settled by what the bot has', async () => {
    bot.replies[putName] = () => Promise.reject(new TypeError('no connection'))
    await opened(both)
    await chooseFor('Fairs', 'Spring fair', 'Example photos')
    await click(byRole('button', 'Save'))
    expect(text(byRole('alert'))).toContain('the bot did not answer')
    has(one)
    await click(byRole('button', 'Save'))
    expect(row('Fairs')).toContain('Matched with Example photos and Spring fair.')
    expect(status()).toContain('Fairs: matched.')
  })

  it('without an answer to anything is told as not known', async () => {
    await opened(both)
    await chooseFor('Fairs', 'Spring fair')
    bot.replies[putName] = () => Promise.reject(new TypeError('no connection'))
    bot.replies[get] = () => Promise.reject(new TypeError('no connection'))
    await click(byRole('button', 'Save'))
    expect(row('Fairs')).toContain('not known whether this was saved')
  })
})

describe('The matched names', () => {
  const pair = { name: 'Fairs', programmes: ['fairs'] }

  it('are folded, and there also when none waits', async () => {
    await opened(viewOf({ paired: [pair] }, { Fairs: ['fairs'] }))
    expect(names()).toEqual([])
    await click(byRole('button', 'Matched names (1)'))
    expect(row('Fairs')).toContain('Matched with Spring fair.')
  })

  it('can be changed, from what they are', async () => {
    const now = viewOf({ paired: [{ ...pair, programmes: ['talks'] }] }, { Fairs: ['talks'] })
    bot.replies[putName] = () => [200, now]
    await opened(viewOf({ paired: [pair] }, { Fairs: ['fairs'] }))
    await click(byRole('button', 'Matched names (1)'))
    await click(byRole('button', 'Fairs: Change'))
    expect((byRole('checkbox', 'Spring fair') as HTMLInputElement).checked).toBe(true)
    await choose('Spring fair')
    await choose('Example talks')
    await click(byRole('button', 'Save'))
    expect(bot.bodies(putName)).toMatchObject([{ programmes: ['talks'] }])
    expect(row('Fairs')).toContain('Matched with Example talks.')
    expect(focused()).toBe('Fairs: Change')
  })

  it('are changed from what is chosen, wherever it stands', async () => {
    await opened(viewOf({ paired: [pair] }, { Fairs: ['fairs'] }))
    await click(byRole('button', 'Matched names (1)'))
    await click(byRole('button', 'Fairs: Change'))
    expect(document.activeElement).toBe(byRole('checkbox', 'Spring fair'))
  })

  it('can be taken back, and then wait again', async () => {
    bot.replies[putName] = () => [200, viewOf({ programmes: ['Fairs'] })]
    await opened(viewOf({ paired: [pair] }, { Fairs: ['fairs'] }))
    await click(byRole('button', 'Matched names (1)'))
    await click(byRole('button', 'Fairs: Take back'))
    expect(bot.bodies(putName)).toEqual([
      { version: 'v1', figures: 't1', name: 'Fairs', direction: 'direction 1', programmes: null }
    ])
    expect(row('Fairs')).toContain('2 figures wait')
    expect(status()).toContain('Fairs: no longer matched.')
    expect(focused()).toBe('Fairs: choose')
  })

  describe('whose change was refused', () => {
    const list = 'Matched names (1)'
    const view = viewOf({ programmes: ['Walks'], paired: [pair] }, { Fairs: ['fairs'] })

    beforeEach(async () => {
      bot.replies[putName] = () => [422, { why: 'the reason' }]
      await opened(view)
      await click(byRole('button', list))
    })

    async function change(): Promise<void> {
      await click(byRole('button', 'Fairs: Change'))
      await choose('Example talks')
      await click(byRole('button', 'Save'))
      expect(row('Fairs')).toContain('Not saved: the reason')
      await click(byRole('button', list))
      expect(shown()).toMatch(/Fairs ?Not saved: the reason/)
    }

    async function isKept(): Promise<void> {
      expect(shown()).not.toContain('Not saved')
      await click(byRole('button', list))
      expect((byRole('checkbox', 'Example talks') as HTMLInputElement).checked).toBe(true)
    }

    it('keep what was chosen while the list is folded and another name is saved', async () => {
      await change()
      bot.replies[putName] = () => [200, view]
      await chooseFor('Walks', 'Example photos')
      await click(byRole('button', 'Save'))
      await isKept()
    })

    it('keep it also when the warning is dismissed', async () => {
      await change()
      await click(byRole('button', 'Fairs: Dismiss'))
      await isKept()
    })

    it('have a warning that can be dismissed when they were to be taken back', async () => {
      await click(byRole('button', 'Fairs: Take back'))
      expect(row('Fairs')).toContain('Not saved: the reason')
      await click(byRole('button', 'Fairs: Dismiss'))
      expect(row('Fairs')).not.toContain('Not saved')
      expect(focused()).toBe('Fairs: Change')
    })
  })

  describe('that hold for other years too', () => {
    const wide = { name: 'Contests', directions: ['contests'], otherYears: [2023, 2024] }

    beforeEach(async () => {
      bot.replies[putDirection] = () => [200, viewOf({})]
      await opened(viewOf({ pairedDirections: [wide] }))
      await click(byRole('button', 'Matched names (1)'))
    })

    it('are taken back only after a question that names the years', async () => {
      await click(byRole('button', 'Contests: Take back'))
      expect(text(byRole('dialog'))).toContain('the reports of 2023 and 2024')
      await click(byRole('button', 'Cancel'))
      expect(bot.count(putDirection)).toBe(0)
      await click(byRole('button', 'Contests: Take back'))
      await click(byRole('button', 'Take back'))
      expect(bot.bodies(putDirection)).toEqual([
        { version: 'v1', figures: 't1', name: 'Contests', directions: null }
      ])
    })

    it('are changed only after one too', async () => {
      await click(byRole('button', 'Contests: Change'))
      await choose('Example meetings', 'radio')
      await click(byRole('button', 'Save'))
      expect(text(byRole('dialog'))).toContain('the reports of 2023 and 2024')
      expect(bot.count(putDirection)).toBe(0)
      await click(byRole('button', 'Change'))
      expect(bot.bodies(putDirection)).toMatchObject([{ directions: ['meetings'] }])
    })
  })

  it('with what the project has no more are asked about too, for other years', async () => {
    const wide = { ...pair, programmes: ['old'], otherYears: [2024] }
    const gone = [{ name: 'Fairs', direction: 'example fairs' }]
    const view = viewOf({ programmes: ['Fairs'] })
    const figures = view.figures.map((one) => ({ ...one, direction: 'example fairs' }))
    const { names } = view
    has({
      ...view,
      figures,
      names: {
        ...names,
        unpaired: { programmes: gone, directions: [] },
        gone: { programmes: gone, directions: [] },
        paired: { programmes: [{ ...wide, direction: 'example fairs' }], directions: [] }
      }
    })
    await opened()
    await chooseFor('Fairs', 'Example talks')
    await click(byRole('button', 'Save'))
    expect(text(byRole('dialog'))).toContain('the report of 2024')
    expect(bot.count(putName)).toBe(0)
  })

  it('without a name of their own are changed for their year alone, so without a question', async () => {
    const own = { name: 'direction 1', directions: ['contests'], otherYears: [2024] }
    bot.replies[putDirection] = () => [200, viewOf({ pairedDirections: [own] })]
    await opened(viewOf({ pairedDirections: [own] }))
    await click(byRole('button', 'Matched names (1)'))
    await click(byRole('button', 'unnamed direction 1: Change'))
    await choose('Example meetings', 'radio')
    await click(byRole('button', 'Save'))
    expect(bot.count(putDirection)).toBe(1)
  })

  it('with what the project has no more are told on top', async () => {
    const gone = { name: 'Fairs', direction: 'direction 1' }
    await opened(viewOf({ gone: [gone], paired: [{ ...pair, programmes: ['old'] }] }))
    expect(shown()).toContain('which your project does not have any more: Fairs.')
    await click(byRole('button', 'Matched names (1)'))
    expect(row('Fairs')).toContain('Matched with “old”, which your project does not have any more.')
  })
})

describe('Names that cannot be saved', () => {
  const problem = {
    role: 'published',
    file: 'published-names.tsv',
    folder: null,
    line: 3,
    column: 'name',
    message: 'an odd thing'
  } as never

  it('have the reason in place of the choices', async () => {
    await opened({ ...viewOf({ programmes: ['Walks'], canSave: false }), problems: [problem] })
    expect(names()).toEqual(['Walks'])
    expect(allByRole('button', /: choose$/)).toEqual([])
    expect(shown()).toContain('until the file published-names.tsv is mended')
  })

  it('tell of columns of a person’s own', async () => {
    const paired = [{ name: 'Fairs', programmes: ['fairs'] }]
    await opened(viewOf({ programmes: ['Walks'], paired, canSave: false }))
    expect(shown()).toContain('columns of your own')
    await click(byRole('button', 'Matched names (1)'))
    expect(allByRole('button', /^Fairs: /)).toEqual([])
  })
})

describe('The questions', () => {
  it.each(['en', 'uk'] as const)('have buttons that differ: %s', async (language) => {
    setLanguage(language)
    const wide = { name: 'Contests', directions: ['contests'], otherYears: [2024] }
    await opened(viewOf({ pairedDirections: [wide] }))
    await click(document.querySelector<HTMLElement>('[data-made] button')!)
    await click(document.querySelector<HTMLElement>('[data-back]')!)
    const buttons = () => [...byRole('dialog').querySelectorAll('footer button')].map(text)
    expect(new Set(buttons())).toHaveLength(2)
    expect(buttons()).toHaveLength(2)
  })
})

describe('In Ukrainian', () => {
  it('has the words of the language', async () => {
    setLanguage('uk')
    await opened(viewOf({ programmes: ['Walks'], paired: [{ name: 'Fairs' }] }))
    await click(byRole('button', 'Walks: вибрати'))
    for (const words of ['Назви зі звіту, яких немає серед ваших', '2 показники чекають', 'Жодна з ваших']) {
      expect(shown()).toContain(words)
    }
    expect(shown()).not.toMatch(/names-|match-/)
  })
})
