import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from '../App.vue'
import project from '../api/samples/project.json'
import none from '../api/samples/published-none.json'
import readFailed from '../api/samples/published-read-failed.json'
import readAsks from '../api/samples/published-read.json'
import sample from '../api/samples/published.json'
import ready from '../api/samples/report-ready.json'
import type { ExplainRequest, PublishedView } from '../api/types'
import { setLanguage } from '../i18n/messages'
import { FakeBot, held } from '../testing/bot'
import { allByRole, byRole, text } from '../testing/find'
import { figure, finding, remark, total } from '../testing/published'

const report = 'GET api/reports/2025'
const get = 'GET api/reports/2025/published'
const read = 'POST api/reports/2025/published/read'
const keep = 'POST api/reports/2025/published/keep'
const explained = 'PUT api/reports/2025/published/explained'
const workbook = 'PUT api/reports/2025/published/workbook'

const published = sample as unknown as PublishedView
const saved = { ...readAsks, state: 'saved', read: null, asks: [] }
const problem = {
  role: 'published',
  file: 'published-names.tsv',
  folder: null,
  line: 3,
  column: 'name',
  message: 'an odd thing'
} as never

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  history.replaceState(null, '', '#results/published')
  setLanguage('en')
  bot = new FakeBot()
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025] }]
  bot.replies[report] = () => [200, ready]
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

/** What the bot has of the published report from now on: the sample, but for `of`. */
function has(of: Partial<PublishedView>): void {
  bot.replies[get] = () => [200, { ...published, ...of }]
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

async function type(words: string): Promise<void> {
  await new DOMWrapper(byRole('textbox', /^Reason/)).setValue(words)
}

function panel(): HTMLElement {
  return [...document.querySelectorAll<HTMLElement>('[role=tabpanel]:not([aria-hidden=true])')].at(-1)!
}

function shown(): string {
  return text(panel())
}

function tabs(): string[] {
  return [...document.querySelectorAll('.results [role=tab]')].map(text)
}

function status(): string {
  return allByRole('status').map(text).join(' ').trim()
}

/** The headings of the cards that are shown. */
function cards(): string[] {
  return [...panel().querySelectorAll('[data-finding] :is(h4, h5)')].map(text)
}

function card(heading: string): HTMLElement {
  const found = [...panel().querySelectorAll<HTMLElement>('[data-finding]')].filter(
    (one) => text(one.querySelector('.finding__heading')!) === heading
  )
  expect(found, `${heading} of ${cards().join(' | ')}`).toHaveLength(1)
  return found[0]!
}

function focused(): string {
  return text(document.activeElement!)
}

describe('The tab', () => {
  it('stands after the pages and files', async () => {
    await opened()
    const all = tabs()
    expect(all[all.indexOf('Pages and files') + 1]).toBe('Compared with the report')
    expect(shown()).toContain('Which of them is right, this does not say')
  })

  it('asks again once the bot is back', async () => {
    const { reply, answer } = held()
    bot.replies['GET api/reports/2025/undecided'] = () => reply
    bot.replies[get] = () => Promise.reject(new TypeError('no connection'))
    await opened()
    expect(shown()).toContain('is being read')
    has({})
    await answer({ undecided: null })
    expect(shown()).toContain('Read on')
  })

  it('asks for nothing published while another tab is open', async () => {
    history.replaceState(null, '', '#results/everything')
    await opened()
    expect(bot.count(get)).toBe(0)
  })

  it('tells why it has nothing when the bot says so', async () => {
    bot.replies[get] = () => [422, { why: 'the reason' }]
    await opened()
    expect(shown()).toContain('could not be read: the reason')
  })
})

describe('A year without a count', () => {
  beforeEach(() => {
    bot.replies[report] = () => [404, { why: 'none' }]
  })

  it('shows what the report alone tells', async () => {
    has({ compared: false, findings: [total('rows-left-out', 'files', 100, 300, { A: 200 })] })
    await opened()
    expect(document.querySelector('.results')!.textContent).toContain('There is no report of 2025 yet')
    expect(tabs()).toEqual(['Compared with the report'])
    expect(shown()).toContain('The bot has not counted 2025 yet')
    expect(shown()).toContain('The total leaves out the row “A”')
    await click(byRole('button', 'Open all'))
    expect(byRole('region', 'The figures of the report').textContent).toContain('Example walks')
    expect(shown()).not.toContain('in the report: ')
  })

  it('tells how to add an address when there is none', async () => {
    bot.replies[get] = () => [200, none]
    await opened()
    expect(shown()).toContain('The bot does not know where the report of 2025 is')
    expect(panel().querySelector('a')!.getAttribute('href')).toBe('#check')
    expect(allByRole('button', 'Read the report')).toEqual([])
    expect(shown()).not.toContain('agree')
    expect(allByRole('region')).toEqual([])
  })
})

describe('Before a reading', () => {
  const nothing = { reading: null, notRead: null, figures: [], findings: [], explained: [] }

  it('shows the address, what will be opened, and the button', async () => {
    has({ ...nothing, problems: [], names: none.names })
    await opened()
    expect(byRole('link', published.address!).getAttribute('href')).toBe(published.address)
    expect(shown()).toContain('the bot opens this page and then each spreadsheet that the page links to')
    byRole('button', 'Read the report')
    expect(bot.count(read)).toBe(0)
  })

  it('tells of the file that is taken in place of the sheets', async () => {
    has({ ...nothing, workbook: 'tables.xlsx', workbooks: ['tables.xlsx'] })
    await opened()
    expect(shown()).toContain('takes the spreadsheet from the file tables.xlsx')
  })

  it.each([
    ['not-wikimedia', 'only from a page of a Wikimedia wiki'],
    ['no-contact', 'MEDIAWIKI4S_USER_AGENT is set']
  ] as const)('tells why it cannot be read: %s', async (cannotRead, words) => {
    has({ ...nothing, cannotRead })
    await opened()
    expect(shown()).toContain(words)
    expect(allByRole('button', 'Read the report')).toEqual([])
  })

  it('makes no link of an address that is none', async () => {
    has({ ...nothing, address: 'javascript:alert(1)', cannotRead: 'not-wikimedia' })
    await opened()
    expect(panel().querySelector('a[href^=javascript]')).toBeNull()
  })
})

describe('What was read', () => {
  it('has its day and its sources with links', async () => {
    await opened()
    expect(shown()).toMatch(/Read on February 3, 2026 at \d+:05 [AP]M \(.*\):/)
    const page = byRole('link', /^page “Example affiliate\/Report 2025”/)
    expect(page.getAttribute('href')).toBe(published.address)
    expect(text(page.closest('li')!)).toMatch(/, as it was saved on January 2, 2026/)
    byRole('link', 'spreadsheet, sheet “2025 Results”')
  })

  it('tells what was not read, by its place', async () => {
    await opened()
    expect(shown()).toContain('Spreadsheet: there are no targets of the year by programme')
    expect(shown()).toContain('called by their order: unnamed direction 1')
  })

  it('folds a long list of what was not read', async () => {
    const one = published.notRead![0]!
    has({ notRead: Array.from({ length: 6 }, (_, at) => ({ ...one, place: `Row ${at}` })) })
    await opened()
    expect(shown()).not.toContain('Row 3')
    await click(byRole('button', 'Not read, or good to know (6)'))
    expect(shown()).toContain('Row 3')
  })

  it('says so when that is not known, and when the table is none that the bot knows', async () => {
    has({ notRead: null, edited: true, reading: null })
    await opened()
    expect(shown()).toContain('What the bot could not read in the report is not known')
    expect(shown()).toContain('did not write this table')
    expect(shown()).not.toContain('changed by hand')
    expect(shown()).toContain('It is not known when these figures were read')
  })

  it('of a table changed by hand tells what a new reading does, beside what still holds', async () => {
    has({ notRead: null, edited: true })
    await opened()
    expect(shown()).toContain('A new reading replaces these changes')
    expect(shown()).toContain('new differences in the spreadsheet are looked for only then')
    expect(cards()).toContain('Example photos: Files')
  })

  it.each([
    [1, '1 name in the report is not among'],
    [2, '2 names in the report are not among']
  ])('tells how many names have no pair: %i', async (n, words) => {
    const { names } = published
    const programmes = [{ name: 'Example fair', direction: null }].slice(0, n - 1)
    has({ names: { ...names, unpaired: { programmes, directions: ['direction 1'] } } })
    await opened()
    expect(shown()).toContain(words)
  })

  it('shows the problems of its files', async () => {
    has({ problems: [problem] })
    await opened()
    expect(shown()).toContain('an odd thing')
  })
})

describe('Without a difference', () => {
  const agree = /agree|fit each other|is explained/

  it('says that the numbers agree where the bot could compare', async () => {
    has({ findings: [], explained: [] })
    await opened()
    expect(shown()).toContain('Wherever the bot could compare, the numbers agree.')
  })

  it.each([
    ['nobody knows what was not read', { notRead: null }],
    ['the table was changed by hand', { notRead: null, edited: true }],
    ['a file does not read', { problems: [problem] }]
  ] as [string, Partial<PublishedView>][])('claims no agreement when %s', async (_, of) => {
    has({ ...of, findings: [], explained: [] })
    await opened()
    expect(shown()).toContain('The bot knows of no difference, but it could not look for all of them.')
    expect(shown()).not.toMatch(agree)
    has({ ...of, findings: [] })
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    expect(shown()).toContain(
      'Every difference that the bot knows of is explained, but it could not look for all of them.'
    )
    expect(shown()).not.toContain('agree')
  })

  it('says of a year without a count only that the report fits itself', async () => {
    has({ compared: false, findings: [], explained: [] })
    await opened()
    expect(shown()).toContain(
      'The numbers of the report fit each other wherever the bot could check.'
    )
    expect(shown()).not.toContain('agree')
  })

  it('says nothing of agreement when there are no figures', async () => {
    has({ figures: [], findings: [], explained: [] })
    await opened()
    expect(shown()).toContain('Read on')
    expect(shown()).not.toMatch(agree)
    expect(shown()).not.toContain('no difference')
  })
})

describe('A reading', () => {
  it('goes on while another tab is shown, and shows the new figures at its end', async () => {
    const { reply, answer } = held()
    bot.replies[read] = () => reply
    await opened()
    const button = byRole('button', 'Read again')
    await click(button)
    expect(shown()).toContain('The bot is reading the report')
    expect(status()).toContain('The bot is reading the report')
    expect(document.activeElement).toBe(button)
    await click(button)
    expect(bot.count(read)).toBe(1)
    await click(byRole('tab', 'People'))
    await click(byRole('tab', 'Compared with the report'))
    expect(shown()).toContain('The bot is reading the report')
    has({ findings: [], explained: [] })
    await answer(saved)
    expect(shown()).toContain('The report was read. 2 figures are not as before.')
    expect(shown()).toContain('Wherever the bot could compare, the numbers agree.')
    expect(status()).toContain('The report was read.')
  })

  it('shows what changed and what is to be paired anew', async () => {
    bot.replies[read] = () => [200, { ...saved, others: 1 }]
    await opened()
    await click(byRole('button', 'Read again'))
    const table = byRole('region', '2 figures are not as before.').querySelector('table')!
    expect([...table.rows].map((row) => [...row.cells].map(text))).toEqual([
      ['Whose', 'Figure', 'Before', 'Now'],
      ['Example walks', 'Files', '222', '200'],
      ['Example fair', 'Files', 'none', '5']
    ])
    expect(shown()).toContain('1 other figure has the same number')
    expect(shown()).toContain('programmes and directions: unnamed direction 1.')
  })

  it('says so when nothing changed', async () => {
    const same = { ...saved, changes: [], dropped: { ...none.names.unpaired, otherYears: [] } }
    bot.replies[read] = () => [200, same]
    await opened()
    await click(byRole('button', 'Read again'))
    expect(shown()).toContain('The figures are the same as before.')
  })

  it('that failed tells why, and that nothing changed', async () => {
    bot.replies[read] = () => [200, readFailed]
    await opened()
    await click(byRole('button', 'Read again'))
    expect(shown()).toContain('The page of the report was not read: the site did not answer now: try later.')
    expect(shown()).toContain('What was read before is still here.')
    expect(cards()).toContain('Example photos: Files')
  })

  it('of a file that failed names the file', async () => {
    const problem = { of: 'workbook', reason: 'not-workbook', values: [], text: '' }
    bot.replies[read] = () => [200, { ...readFailed, problem }]
    await opened()
    await click(byRole('button', 'Read again'))
    expect(shown()).toContain('The file with the spreadsheet was not read: it is no spreadsheet file')
  })

  it('that lost pairs shows how it is now', async () => {
    bot.replies[read] = () => [422, { why: 'pair them again: Example fair' }]
    await opened()
    has({ findings: [finding({ name: 'New' })] })
    await click(byRole('button', 'Read again'))
    expect(shown()).toContain('pair them again: Example fair')
    expect(cards()).toEqual(['New: Files'])
  })

  it('that the bot refused tells its reason', async () => {
    bot.replies[read] = () => [409, { why: 'a reading goes on' }]
    await opened()
    await click(byRole('button', 'Read again'))
    expect(shown()).toContain('The report was not read: a reading goes on')
  })
})

describe('A reading without an answer', () => {
  it('shows what the bot has now, since it may have been done', async () => {
    bot.replies[read] = () => Promise.reject(new TypeError('no connection'))
    await opened()
    has({ findings: [finding({ name: 'New' })] })
    await click(byRole('button', 'Read again'))
    expect(shown()).toContain('not known whether the report was read')
    expect(cards()).toEqual(['New: Files'])
  })
})

describe('A reading that asks', () => {
  beforeEach(() => {
    bot.replies[read] = () => [200, readAsks]
  })

  async function asked(): Promise<void> {
    await opened()
    await click(byRole('button', 'Read again'))
  }

  it('shows what would change and why it asks, and has the focus', async () => {
    await asked()
    expect(focused()).toBe('Keep what was read now?')
    expect(shown()).toContain('those changes will be gone')
    expect(byRole('region', /figures are not as before/).textContent).toContain('Example fair')
    expect(bot.count(get)).toBe(1)
  })

  it('is kept at a word', async () => {
    const dropped = { programmes: [], directions: [], otherYears: [] }
    bot.replies[keep] = () => [200, { ...published, findings: [], explained: [], dropped }]
    await asked()
    await click(byRole('button', 'Keep what was read'))
    expect(bot.bodies(keep)).toEqual([{ read: readAsks.read }])
    expect(shown()).toContain('The report was read.')
    expect(cards()).toEqual([])
    expect(focused()).toBe('Read again')
  })

  it('tells of the pairs that went at the keeping, and of the other years that had them', async () => {
    const dropped = { programmes: [{ name: 'Example fair', direction: null }], directions: [] }
    bot.replies[keep] = () => [200, { ...published, dropped: { ...dropped, otherYears: [2023, 2024] } }]
    await asked()
    await click(byRole('button', 'Keep what was read'))
    expect(shown()).toContain('programmes and directions: Example fair.')
    expect(shown()).toContain('the reports of 2023 and 2024')
  })

  it('tells before the keeping of the other years that lose a pair', async () => {
    const dropped = { ...readAsks.dropped, otherYears: [2024] }
    bot.replies[read] = () => [200, { ...readAsks, dropped }]
    await asked()
    expect(shown()).toContain('the report of 2024')
  })

  it('without another figure tells that something of the table goes', async () => {
    bot.replies[read] = () => [200, { ...readAsks, asks: ['edited'], changes: [], others: 0 }]
    await asked()
    expect(shown()).toContain('The figures are the same as before.')
    expect(shown()).toContain('such as a column of your own')
    expect(allByRole('region', /figures are not as before/)).toEqual([])
  })

  it('is left at another', async () => {
    await asked()
    await click(byRole('button', 'Leave as it was'))
    expect(shown()).toContain('What was read before stays.')
    expect(focused()).toBe('Read again')
    expect(bot.count(keep)).toBe(0)
  })

  it.each([404, 412])('that is gone is to be done again (%i)', async (code) => {
    bot.replies[keep] = () => [code, { why: 'no' }]
    await asked()
    await click(byRole('button', 'Keep what was read'))
    expect(shown()).toContain('Read the report again.')
    expect(allByRole('button', 'Keep what was read')).toEqual([])
    expect(focused()).toBe('Read again')
  })

  it('that cannot be kept yet can be kept later', async () => {
    bot.replies[keep] = () => [422, { why: 'the names have a mistake' }]
    await asked()
    await click(byRole('button', 'Keep what was read'))
    expect(shown()).toContain('It was not kept: the names have a mistake')
    byRole('button', 'Keep what was read')
  })

  it('that is kept without an answer can be kept again while nothing else was', async () => {
    bot.replies[keep] = () => Promise.reject(new TypeError('no connection'))
    await asked()
    await click(byRole('button', 'Keep what was read'))
    expect(shown()).toContain('Not saved: the bot did not answer.')
    byRole('button', 'Keep what was read')
  })

  it.each([['the same numbers', []], ['its numbers', readAsks.changes]])(
    'that is kept without an answer is not known to be the one that is there now, with %s',
    async (_, changes) => {
      bot.replies[read] = () => [200, { ...readAsks, changes }]
      bot.replies[keep] = () => Promise.reject(new TypeError('no connection'))
      await asked()
      const reading = { ...published.reading!, readAt: '2026-03-01T10:00:00Z' }
      const figures = changes.flatMap(({ id, now }) =>
        now === null ? [] : [figure({ id, figure: now })]
      )
      has({ reading, figures })
      await click(byRole('button', 'Keep what was read'))
      expect(shown()).toContain('not known whether what was just read is what the project has now')
      expect(shown()).not.toContain('The report was read.')
      expect(allByRole('button', 'Keep what was read')).toEqual([])
      expect(focused()).toBe('Read again')
      expect(status()).toContain('not known whether')
    }
  )

  it('that the bot does not have when asked again may have been kept the first time', async () => {
    bot.replies[keep] = () => Promise.reject(new TypeError('no connection'))
    await asked()
    bot.replies[get] = () => Promise.reject(new TypeError('no connection'))
    await click(byRole('button', 'Keep what was read'))
    has({})
    bot.replies[keep] = () => [404, { why: 'no such reading' }]
    await click(byRole('button', 'Keep what was read'))
    expect(shown()).toContain('not known whether what was just read is what the project has now')
    expect(shown()).not.toContain('It was not kept')
  })

  it('that is kept without an answer to anything is told as not known', async () => {
    bot.replies[keep] = () => Promise.reject(new TypeError('no connection'))
    await asked()
    bot.replies[get] = () => Promise.reject(new TypeError('no connection'))
    await click(byRole('button', 'Keep what was read'))
    expect(shown()).toContain('not known whether this was kept')
    byRole('button', 'Keep what was read')
  })

  it('that lost pairs at its keeping names them, and shows how it is now', async () => {
    const why = 'the reading was not kept, so pair them again: Example fair'
    bot.replies[keep] = () => [422, { why }]
    await asked()
    has({ findings: [finding({ name: 'New' })] })
    await click(byRole('button', 'Keep what was read'))
    expect(shown()).toContain(why)
    expect(cards()).toEqual(['New: Files'])
  })

  it.each(['Keep what was read', 'Leave as it was', 'Read again'])(
    'is kept once, whatever is pressed meanwhile: %s',
    async (name) => {
      const { reply, answer } = held()
      const dropped = { programmes: [], directions: ['Example fairs'], otherYears: [] }
      let times = 0
      bot.replies[keep] = () => (times++ ? [404, { why: 'no such reading' }] : reply)
      await asked()
      const button = byRole('button', name)
      await click(byRole('button', 'Keep what was read'))
      expect(byRole('button', 'Keep what was read').getAttribute('aria-disabled')).toBe('true')
      await click(button)
      expect(shown()).toContain('This is being saved.')
      await answer({ ...published, dropped })
      expect(bot.count(keep)).toBe(1)
      expect(bot.count(read)).toBe(1)
      expect(shown()).toContain('The report was read.')
      expect(shown()).toContain('programmes and directions: Example fairs.')
      expect(shown()).not.toMatch(/was not kept|stays/)
    }
  )

  it('tells of the pairs as of what a keeping would do', async () => {
    await asked()
    expect(shown()).toContain('If you keep what was read, you will have to say anew')
    expect(shown()).not.toContain('is gone, so say anew')
  })

  it.each([
    ['fewer', 'no results by programme'],
    ['names', 'Correct it first']
  ])('says why: %s', async (why, words) => {
    bot.replies[read] = () => [200, { ...readAsks, asks: [why] }]
    await asked()
    expect(shown()).toContain(words)
  })
})

describe('The file in place of the sheets', () => {
  it('is chosen among those of the folder', async () => {
    has({ workbooks: ['tables.xlsx'] })
    bot.replies[workbook] = () => [200, { ...published, workbooks: ['tables.xlsx'], workbook: 'tables.xlsx' }]
    await opened()
    const choice = byRole('combobox', 'Where to take the spreadsheet')
    expect(text(choice)).toBe('From the web, where the page links to')
    await click(choice)
    await click(byRole('option', 'tables.xlsx'))
    expect(bot.bodies(workbook)).toEqual([{ file: 'tables.xlsx' }])
    expect(text(byRole('combobox', 'Where to take the spreadsheet'))).toBe('tables.xlsx')
  })

  describe('while it is being chosen', () => {
    const choose = async (): Promise<void> => {
      await click(byRole('combobox', 'Where to take the spreadsheet'))
      await click(byRole('option', 'tables.xlsx'))
    }
    const now = { workbooks: ['tables.xlsx'], workbook: 'tables.xlsx' }

    beforeEach(() => has({ workbooks: ['tables.xlsx'] }))

    it('lets no reading begin, which could take the file before', async () => {
      const { reply, answer } = held()
      bot.replies[workbook] = () => reply
      bot.replies[read] = () => [200, saved]
      await opened()
      await choose()
      const button = byRole('button', 'Read again')
      expect(button.getAttribute('aria-disabled')).toBe('true')
      expect(status()).toContain('being saved')
      await click(button)
      expect(bot.count(read)).toBe(0)
      has(now)
      await answer({ ...published, ...now })
      await click(byRole('button', 'Read again'))
      expect(bot.count(read)).toBe(1)
    })

    it('is settled by what the bot has when no answer comes', async () => {
      bot.replies[workbook] = () => {
        has(now)
        return Promise.reject(new TypeError('no connection'))
      }
      await opened()
      await choose()
      expect(text(byRole('combobox', 'Where to take the spreadsheet'))).toBe('tables.xlsx')
      expect(shown()).not.toContain('did not answer')
    })

    it('is told as not saved, or as not known, when no answer comes', async () => {
      bot.replies[workbook] = () => Promise.reject(new TypeError('no connection'))
      await opened()
      await choose()
      expect(shown()).toContain('Not saved: the bot did not answer.')
      bot.replies[get] = () => Promise.reject(new TypeError('no connection'))
      await choose()
      expect(shown()).toContain('not known whether this choice was saved')
      expect(shown()).not.toContain('Not saved: the bot')
    })

    it('tells what came of it also when another tab was open', async () => {
      const { reply, answer } = held()
      bot.replies[workbook] = () => reply
      await opened()
      await choose()
      await click(byRole('tab', 'People'))
      await answer({ why: 'the disk is full' }, 422)
      await click(byRole('tab', 'Compared with the report'))
      expect(shown()).toContain('Not saved: the disk is full')
    })
  })

  it('is not offered when there is none', async () => {
    await opened()
    expect(allByRole('combobox', 'Where to take the spreadsheet')).toEqual([])
  })

  it('that is gone is told', async () => {
    has({ workbook: 'old.xlsx' })
    await opened()
    expect(shown()).toContain('The file old.xlsx is no longer in the project’s folder')
    byRole('combobox', 'Where to take the spreadsheet')
  })
})

describe('A finding', () => {
  it('has its sentence, what is to be known, and links to its place and its row', async () => {
    await opened()
    const counted = [...panel().querySelectorAll<HTMLElement>('[data-finding]')].find((of) =>
      text(of).includes('the bot counted 140')
    )!
    expect(text(counted)).toContain('40 of them count in the year’s totals under the programme Example talks.')
    const link = counted.querySelector<HTMLAnchorElement>('a[target=_blank]')!
    expect(text(link)).toBe('2025 Results, cell B2')
    expect(link.rel).toBe('noopener noreferrer')
    expect(link.href).toMatch(/gid=11&range=B2$/)
  })

  it('has its heading in the names of its links', async () => {
    has({ findings: [finding()] })
    await opened()
    byRole('link', 'Example photos: Files: Show in the table')
    byRole('link', 'Example photos: Files: 2025 Results, cell B2')
  })

  it('quotes the comments of the spreadsheet as text', async () => {
    has({ findings: [finding({ comments: ['two <b>walks</b>'] })] })
    await opened()
    expect(text(card('Example photos: Files').querySelector('blockquote')!)).toBe('two <b>walks</b>')
    expect(shown()).toContain('In the spreadsheet:')
  })

  it('leads to its programme in the table, opened', async () => {
    const [programme] = ready.report.whole.programmes
    has({
      figures: [figure({ id: 'one', ours: [programme!.id] })],
      findings: [finding({ figures: ['one'] })]
    })
    await opened()
    const links = card('Example photos: Files').querySelectorAll('a')
    await click([...links].find((link) => text(link) === 'Show in the table')!)
    expect(document.activeElement!.closest('tr')).not.toBeNull()
    expect(focused()).toContain(programme!.name)
    expect(location.hash).toBe('#results/published')
  })

  it('of the same rows for several measures is one card with a table', async () => {
    const direction = { level: 'direction', name: 'direction 1' } as const
    const year = { level: 'year', direction: null } as const
    const sum = { rows: ['Sum'], without: [], times: 0.65, roundedTo: 10 }
    has({
      figures: [
        figure({ id: 'rows', level: 'rows', name: 'direction 1', figure: 173 }),
        figure({ id: 'direction', ...direction, figure: 110, sum }),
        figure({ id: 'other', ...direction, name: 'direction 2', figure: 130 }),
        figure({ id: 'year', ...year, name: '', place: 'Content: files', figure: 240 })
      ],
      findings: [
        total('rows-left-out', 'files', 173, 193, { 'Example walks': 20 }, { figures: ['rows'] }),
        total('rows-left-out', 'editors', 1000, 1007, { 'Example walks': 7 }),
        finding({ ...direction, published: 110, counted: 130, figures: ['direction'] }),
        finding({ ...year, name: null, published: 240, counted: 260, figures: ['year'] })
      ]
    })
    await opened()
    expect(cards()).toEqual(['unnamed direction 1'])
    const one = card('unnamed direction 1')
    const table = [...one.querySelector('table')!.rows].map((row) => [...row.cells].map(text))
    expect(table).toEqual([
      ['Figure', 'In the report', 'Example walks', 'With all rows added'],
      ['Files', '173', '20', '193'],
      ['Editors', '1,000', '7', '1,007']
    ])
    expect(text(one)).toContain('This also shows in:')
    expect(text(one)).toContain('Whole year: Files: the report says 240, the bot counted 260')
  })

  it('of a total that leaves one row out and takes another away is one line that adds up', async () => {
    has({
      findings: [
        total('rows-left-out', 'files', 1400, 3440, { A: 1520 }),
        total('rows-taken-away', 'files', 1400, 3440, { B: 520 }),
        total('rows-left-out', 'editors', 100, 136, { A: 20 }),
        total('rows-taken-away', 'editors', 100, 136, { B: 8 })
      ]
    })
    await opened()
    expect(cards()).toEqual(['unnamed direction 1'])
    const one = card('unnamed direction 1')
    const table = [...one.querySelector('table')!.rows].map((row) => [...row.cells].map(text))
    expect(table).toEqual([
      ['Figure', 'In the report', 'A', 'B', 'With all rows added'],
      ['Files', '1,400', '1,520', '520', '3,440'],
      ['Editors', '100', '20', '2 × 8', '136']
    ])
    expect(text(one)).toContain('The total leaves out the row “A”. The total takes away the row “B”.')
  })

  it('stands in the group of what it is about, the small ones folded', async () => {
    has({
      findings: [
        finding({ kind: 'page-and-sheet', name: 'One' }),
        finding({ name: 'Two' }),
        finding({ name: 'Three', small: true })
      ]
    })
    await opened()
    const headings = [...panel().querySelectorAll('h3, h4')].map(text)
    expect(headings).toEqual(
      expect.arrayContaining(['In the report itself', 'One: Files', 'The report and the bot’s count', 'Two: Files'])
    )
    expect(cards()).toEqual(['One: Files', 'Two: Files'])
    await click(byRole('button', 'Small differences, below 10% (1)'))
    expect(cards()).toEqual(['One: Files', 'Two: Files', 'Three: Files'])
    expect(card('Two: Files').querySelector('h4')).not.toBeNull()
    expect(card('Three: Files').querySelector('h5')).not.toBeNull()
  })

  it('that is small tells below what share, which is another in the report itself', async () => {
    has({
      findings: [
        finding({ kind: 'page-and-sheet', name: 'One', small: true }),
        finding({ name: 'Two', small: true })
      ]
    })
    await opened()
    await click(byRole('button', 'Small differences, below 1% (1)'))
    expect(cards()).toEqual(['One: Files'])
    await click(byRole('button', 'Small differences, below 10% (1)'))
    expect(cards()).toEqual(['One: Files', 'Two: Files'])
  })

  it('that is a target the file lacks is a line in a folded list', async () => {
    has({
      findings: [
        finding({
          kind: 'target-differs',
          part: 'target',
          name: null,
          published: 7680,
          counted: null,
          names: [
            { name: 'A', figure: 7000 },
            { name: 'B', figure: 680 }
          ],
          remarks: [remark('target-alone', { metric: 'files', n: 5 })]
        })
      ]
    })
    await opened()
    expect(shown()).not.toContain('7,680')
    await click(byRole('button', 'Targets missing in the bot’s file (1)'))
    expect(shown()).toContain('Files — 2 programmes together: 7,680')
    expect(shown()).toContain('The file of targets has only this: Files — 5.')
    expect(shown()).toContain('By programme: A: 7,000 and B: 680.')
    expect(cards()).toEqual([])
  })
})

describe('Explaining', () => {
  const [one, other] = [finding({ name: 'One' }), finding({ name: 'Two' })]

  beforeEach(() => {
    let view = { ...published, findings: [one, other], explained: [] } as PublishedView
    let version = 1
    bot.replies[get] = () => [200, view]
    bot.replies[explained] = (body) => {
      const { findings, reason } = body as ExplainRequest
      const isAsked = ({ key }: { key: string }) => findings.some((of) => of.key === key)
      const all = [...view.findings, ...view.explained.map(({ finding }) => finding)]
      const found = all.filter(isAsked)
      view = {
        ...view,
        explainedVersion: `${++version}`,
        findings: [...view.findings.filter((of) => !isAsked(of)), ...(reason ? [] : found)],
        explained: [
          ...view.explained.filter(({ finding }) => !isAsked(finding)),
          ...(reason ? found.map((finding) => ({ finding, reason })) : [])
        ]
      }
      return [200, view]
    }
  })

  async function explain(heading: string, words: string): Promise<void> {
    await click(byRole('button', `${heading}: explain`))
    await type(words)
    await click(byRole('button', 'Save'))
  }

  it('opens a field with the focus, which can be left', async () => {
    await opened()
    await click(byRole('button', 'One: Files: explain'))
    expect(document.activeElement).toBe(byRole('textbox', 'Reason: One: Files'))
    expect(byRole('button', 'Save')).toHaveProperty('disabled', true)
    await click(byRole('button', 'Cancel'))
    expect(document.activeElement).toBe(byRole('button', 'One: Files: explain'))
    expect(bot.count(explained)).toBe(0)
  })

  it('moves the card, tells it, and puts the focus on the next one', async () => {
    await opened()
    await explain('One: Files', ' a known thing ')
    expect(bot.bodies(explained)).toEqual([
      {
        version: published.explainedVersion,
        findings: [{ key: one.key, published: 100, counted: 140 }],
        reason: 'a known thing'
      }
    ])
    expect(cards()).toEqual(['Two: Files'])
    expect(focused()).toBe('Two: Files')
    expect(status()).toContain('One: Files: explained.')
    await click(byRole('button', 'Explained (1)'))
    expect(text(card('One: Files'))).toContain('Your explanation: a known thing')
  })

  it('puts the focus on the explained ones when no card is left', async () => {
    await opened()
    await explain('One: Files', 'x')
    await explain('Two: Files', 'x')
    expect(focused()).toBe('Explained (2)')
    expect(shown()).toContain('Every difference that the bot found is explained.')
  })

  it('can be taken back and changed', async () => {
    await opened()
    await explain('One: Files', 'first')
    await click(byRole('button', 'Explained (1)'))
    await click(byRole('button', 'One: Files: Change the reason'))
    expect((document.activeElement as HTMLInputElement).value).toBe('first')
    await type('second')
    await click(byRole('button', 'Save'))
    expect(text(card('One: Files'))).toContain('Your explanation: second')
    expect(focused()).toBe('One: Files')
    await click(byRole('button', 'One: Files: Take the explanation back'))
    expect(cards()).toEqual(['Two: Files', 'One: Files'])
    expect(focused()).toBe('One: Files')
  })

  it('keeps what was typed while another tab is open', async () => {
    await opened()
    await click(byRole('button', 'One: Files: explain'))
    await type('half a th')
    await click(byRole('tab', 'People'))
    await click(byRole('tab', 'Compared with the report'))
    expect((byRole('textbox', /^Reason/) as HTMLInputElement).value).toBe('half a th')
  })

  it.each([
    [412, 'the explanations were changed elsewhere', 2],
    [404, 'the numbers have changed meanwhile', 2],
    [422, 'Not saved: the file has a mistake', 1]
  ])('that is refused with %i stays as typed, and says why', async (code, words, asked) => {
    bot.replies[explained] = () => [code, { why: 'the file has a mistake' }]
    await opened()
    await explain('One: Files', 'mine')
    expect(text(card('One: Files'))).toContain(words)
    expect((byRole('textbox', /^Reason/) as HTMLInputElement).value).toBe('mine')
    expect(bot.count(get)).toBe(asked)
  })

  describe('a card of several findings', () => {
    const rows = ['files', 'editors'].map((metric) =>
      total('rows-left-out', metric, 1, 3, { A: 2 }, { figures: [metric] })
    )
    const year = finding({
      level: 'year',
      name: null,
      direction: null,
      published: 5,
      counted: 7,
      figures: ['year']
    })
    const figures = [
      figure({ id: 'files', level: 'direction', name: 'direction 1', figure: 1 }),
      figure({ id: 'other', level: 'direction', name: 'direction 2', figure: 4 }),
      figure({ id: 'year', level: 'year', name: '', place: 'Content: files', figure: 5 })
    ]
    const heading = 'unnamed direction 1'
    const reason = 'one cause'

    beforeEach(() => has({ figures, findings: [...rows, year], explained: [] }))

    it('is one request for all of them', async () => {
      const all = [...rows, year]
      bot.replies[explained] = () => [
        200,
        {
          ...published,
          figures,
          findings: [],
          explained: all.map((finding) => ({ finding, reason }))
        }
      ]
      await opened()
      await explain(heading, reason)
      expect(bot.bodies(explained)).toEqual([
        {
          version: published.explainedVersion,
          findings: all.map(({ key, published, counted }) => ({ key, published, counted })),
          reason
        }
      ])
      await click(byRole('button', 'Explained (1)'))
      expect(cards()).toEqual([heading])
    })

    it('that is refused is one card still, with what was typed and the reason of the bot', async () => {
      bot.replies[explained] = () => [422, { why: 'the disk is full' }]
      await opened()
      await explain(heading, reason)
      expect(bot.count(explained)).toBe(1)
      expect(cards()).toEqual([heading])
      expect(text(card(heading))).toContain('Not saved: the disk is full')
      expect((byRole('textbox', /^Reason/) as HTMLInputElement).value).toBe(reason)
      expect(shown()).not.toContain('the numbers have changed')
    })
  })

  it.each([
    [404, 'the numbers have changed meanwhile', 'the explanations were changed'],
    [412, 'the explanations were changed elsewhere', 'the numbers have changed']
  ])('of a card that went (%i) says why, with what was typed', async (code, words, others) => {
    bot.replies[explained] = () => [code, { why: 'no' }]
    await opened()
    await click(byRole('button', 'One: Files: explain'))
    await type('mine')
    has({ findings: [other], explained: [] })
    await click(byRole('button', 'Save'))
    expect(cards()).toEqual(['Two: Files'])
    expect(shown()).toContain(words)
    expect(shown()).toContain('What you typed: “mine”')
    expect(shown()).not.toContain(others)
    expect(focused()).toContain('One: Files')
  })

  it('of a card that went can be dismissed, which leaves the focus on the page', async () => {
    bot.replies[explained] = () => [404, { why: 'no' }]
    await opened()
    await click(byRole('button', 'One: Files: explain'))
    await type('mine')
    has({ findings: [other], explained: [] })
    await click(byRole('button', 'Save'))
    await click(byRole('button', 'One: Files: Dismiss'))
    expect(shown()).not.toContain('the numbers have changed')
    expect(shown()).not.toContain('What you typed')
    expect(focused()).toBe('Two: Files')
  })

  it('that could not be taken back can be dismissed on its card', async () => {
    has({ findings: [other], explained: [{ finding: one, reason: 'mine' }] })
    bot.replies[explained] = () => [422, { why: 'the disk is full' }]
    await opened()
    await click(byRole('button', 'Explained (1)'))
    await click(byRole('button', 'One: Files: Take the explanation back'))
    expect(text(card('One: Files'))).toContain('Not saved: the disk is full')
    await click(byRole('button', 'One: Files: Dismiss'))
    expect(text(card('One: Files'))).not.toContain('Not saved')
    expect(document.activeElement).toBe(byRole('button', 'One: Files: Change the reason'))
  })

  it('of a total that lacks rows in both ways is of all its findings', async () => {
    const both = [
      total('rows-left-out', 'files', 1400, 3440, { A: 1520 }),
      total('rows-taken-away', 'files', 1400, 3440, { B: 520 })
    ]
    has({ findings: both, explained: [] })
    const reason = 'one cause'
    bot.replies[explained] = () => [
      200,
      { ...published, findings: [], explained: both.map((finding) => ({ finding, reason })) }
    ]
    await opened()
    await explain('unnamed direction 1: Files', reason)
    expect((bot.bodies(explained)[0] as ExplainRequest).findings.map(({ key }) => key)).toEqual(
      both.map(({ key }) => key)
    )
    await click(byRole('button', 'Explained (1)'))
    expect(cards()).toEqual(['unnamed direction 1: Files'])
  })

  it('without an answer is settled by what the bot has', async () => {
    const reason = 'mine'
    bot.replies[explained] = () => {
      has({ findings: [other], explained: [{ finding: one, reason }] })
      return Promise.reject(new TypeError('no connection'))
    }
    await opened()
    await explain('One: Files', reason)
    expect(status()).toContain('One: Files: explained.')
    expect(shown()).not.toContain('Not saved')
    bot.replies[explained] = () => Promise.reject(new TypeError('no connection'))
    await explain('Two: Files', reason)
    expect(text(card('Two: Files'))).toContain('Not saved: the bot did not answer.')
  })

  it('without an answer to anything is told as not known', async () => {
    await opened()
    await click(byRole('button', 'One: Files: explain'))
    await type('mine')
    bot.running = false
    await click(byRole('button', 'Save'))
    expect(text(card('One: Files'))).toContain('it is not known whether this was saved')
    expect((byRole('textbox', /^Reason/) as HTMLInputElement).value).toBe('mine')
  })

  it('says that it saves, and leaves the focus where a person went meanwhile', async () => {
    const { reply, answer } = held()
    bot.replies[explained] = () => reply
    await opened()
    await explain('One: Files', 'mine')
    const field = byRole('textbox', 'Reason: One: Files') as HTMLInputElement
    expect([field.disabled, field.value]).toEqual([true, 'mine'])
    expect(text(card('One: Files'))).toContain('This is being saved.')
    const elsewhere = byRole('button', 'Read again')
    elsewhere.focus()
    await answer({ ...published, findings: [other], explained: [] })
    expect(cards()).toEqual(['Two: Files'])
    expect(document.activeElement).toBe(elsewhere)
  })

  describe('while another tab is open', () => {
    async function answered(code: number): Promise<void> {
      const { reply, answer } = held()
      bot.replies[explained] = () => reply
      await opened()
      await explain('One: Files', 'mine')
      await click(byRole('tab', 'People'))
      await click(byRole('tab', 'Compared with the report'))
      expect(byRole('textbox', 'Reason: One: Files')).toHaveProperty('disabled', true)
      expect(text(card('One: Files'))).toContain('This is being saved.')
      await click(byRole('tab', 'People'))
      if (code === 404) has({ findings: [other], explained: [] })
      await answer({ why: 'the disk is full' }, code)
      await click(byRole('tab', 'Compared with the report'))
    }

    it('tells on its card why it was not saved', async () => {
      await answered(422)
      expect(text(card('One: Files'))).toContain('Not saved: the disk is full')
      const field = byRole('textbox', 'Reason: One: Files') as HTMLInputElement
      expect([field.disabled, field.value]).toEqual([false, 'mine'])
    })

    it('tells it above the others when the card is gone', async () => {
      await answered(404)
      expect(cards()).toEqual(['Two: Files'])
      expect(shown()).toContain('the numbers have changed meanwhile')
      expect(shown()).toContain('What you typed: “mine”')
    })
  })

  it('in a folded list lets the list be closed, and keeps what was typed', async () => {
    has({ findings: [{ ...one, small: true }], explained: [] })
    await opened()
    const list = 'Small differences, below 10% (1)'
    await click(byRole('button', list))
    await click(byRole('button', 'One: Files: explain'))
    await type('mine')
    await click(byRole('button', list))
    expect(cards()).toEqual([])
    await click(byRole('button', list))
    expect((byRole('textbox', /^Reason/) as HTMLInputElement).value).toBe('mine')
  })
})

describe('The table', () => {
  it('has the published figures beside those that were counted', async () => {
    const [programme] = ready.report.whole.programmes
    has({
      figures: [
        figure({ level: 'year', name: '', direction: null, figure: 77 }),
        figure({ ours: [programme!.id], metric: 'objects', figure: 1234 }),
        figure({ name: 'Example fair', direction: 'Other things', figure: 5 })
      ]
    })
    await opened()
    const table = byRole('region', 'The report beside the count')
    expect(text(table)).toContain('in the report: 77')
    expect(text(table)).toContain('Other things')
    for (const button of allByRole('button', 'Open all')) await click(button)
    expect(text(table)).toContain('not counted in the report: 1,234')
    expect(text(table)).toContain('Example fair')
  })
})

describe('A cell without a number of the report', () => {
  it('does not say that the report has none, as when the name has no pair', async () => {
    const [programme] = ready.report.whole.programmes
    has({
      figures: [
        figure({ ours: [programme!.id], metric: 'files' }),
        figure({ name: 'Example snaps', metric: 'editors', ours: null })
      ]
    })
    await opened()
    const table = byRole('region', 'The report beside the count')
    for (const button of allByRole('button', 'Open all')) await click(button)
    expect(text(table)).toContain('no number found in the report')
    expect(text(table)).not.toContain('in the report: none')
    expect(shown()).toContain('under a name that is not among yours')
  })
})

describe('In Ukrainian', () => {
  it('has no English words of the page', async () => {
    setLanguage('uk')
    await opened()
    for (const words of [
      'Порівняння зі звітом',
      'Звіт і підрахунок бота',
      'У звіті 100, бот підрахував 140.',
      'Пояснити…',
      'Пояснені (1)',
      'Прочитати ще раз',
      '1 назви зі звіту немає серед ваших програм і напрямів',
      'Звіт поруч із підрахунком'
    ]) {
      expect(text(document.querySelector('.results')!), words).toContain(words)
    }
    expect(shown()).not.toMatch(/published|finding-|reading-|remark-/)
  })
})
