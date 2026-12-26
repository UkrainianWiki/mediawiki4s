import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from '../App.vue'
import project from '../api/samples/project.json'
import held from '../api/samples/report-held.json'
import ready from '../api/samples/report-ready.json'
import runCounting from '../api/samples/run-counting.json'
import runHeld from '../api/samples/run-held.json'
import runIdle from '../api/samples/run-idle.json'
import runWaits from '../api/samples/run-waits.json'
import { setLanguage } from '../i18n/messages'
import { FakeBot, type Reply } from '../testing/bot'
import { allByRole, byRole, text } from '../testing/find'

const current = 'GET api/runs/current'

let bot: FakeBot

enableAutoUnmount(afterEach)

beforeEach(() => {
  setLanguage('en')
  bot = new FakeBot()
  bot.replies['GET api/project'] = () => [200, { ...project, years: [2025] }]
  bot.replies['GET api/reports/2025'] = () => [200, ready]
  bot.replies['GET api/runs/current/report'] = () => [200, held]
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

async function opened(tab: 'check' | 'results', run: object): Promise<void> {
  history.replaceState(null, '', `#${tab}`)
  bot.replies[current] = () => [200, run]
  mount(App, { attachTo: document.body })
  await flushPromises()
}

async function click(element: HTMLElement): Promise<void> {
  element.focus()
  await new DOMWrapper(element).trigger('click')
  await flushPromises()
}

function dialog(): string {
  return text(byRole('dialog'))
}

/** The button `name` of the open dialog. */
function inDialog(name: string): HTMLElement {
  const found = [...byRole('dialog').querySelectorAll('button')].filter((one) => text(one) === name)
  expect(found, name).toHaveLength(1)
  return found[0]!
}

function shown(): string {
  return text(document.querySelector('[role=tabpanel]:not([aria-hidden=true])')!)
}

function names(role: string, name: RegExp): string[] {
  return allByRole(role, name).map((one) => one.getAttribute('aria-label') ?? text(one))
}

/** The count with the activity `id` changed. */
function changed(run: object, id: string, change: object): typeof runCounting {
  const next = structuredClone(run) as typeof runCounting
  next.activities = next.activities.map((one) => (one.id === id ? { ...one, ...change } : one))
  return next
}

/** Takes what is said of an activity, and answers with `run` from then on. */
function takes(what: string, run: object): string {
  const route = `POST api/runs/current/${what}`
  bot.replies[route] = () => {
    bot.replies[current] = () => [200, run]
    return [200, run]
  }
  return route
}

describe('An activity of a count', () => {
  it('can be skipped or put off until it is listed or counted', async () => {
    await opened('check', runCounting)
    expect(names('button', /^(Skip|Later|Continue): /)).toEqual([
      'Later: Example monuments',
      'Skip: Example monuments',
      'Later: Example training',
      'Skip: Example training'
    ])
  })

  it('cannot be while the count stops or writes, nor once its lists are read', async () => {
    const listed = runCounting.activities.find(({ id }) => id === 'contest')!.listed
    await opened('check', changed(runCounting, 'monuments', { listed }))
    expect(names('button', /^Skip: /)).toEqual(['Skip: Example training'])
  })

  it('that is being read is skipped once a person knows what the report lacks', async () => {
    const after = changed(runCounting, 'monuments', { state: 'skipped', steps: [] })
    const route = takes('skip', after)
    await opened('check', runCounting)
    await click(byRole('button', 'Skip: Example monuments'))
    expect(dialog()).toContain(
      'The report will lack this activity. If you count the year again later, the bot uses the answers it has saved'
    )
    await click(inDialog('Cancel'))
    expect(bot.count(route)).toBe(0)
    await click(byRole('button', 'Skip: Example monuments'))
    await click(inDialog('Skip'))
    expect(bot.bodies(route)).toEqual([{ activity: 'monuments' }])
    expect(allByRole('dialog')).toEqual([])
    expect(names('button', /Example monuments$/)).not.toContain('Skip: Example monuments')
    expect(text(byRole('status'))).toBe('Example monuments: skipped')
    expect(document.activeElement).not.toBe(document.body)
  })

  it.each(['waiting', 'put-off'])('that is %s is skipped only after the question too', async (state) => {
    const now = changed(runCounting, 'training', { state, waitsFor: null })
    const route = takes('skip', changed(now, 'training', { state: 'skipped' }))
    await opened('check', now)
    await click(byRole('button', 'Skip: Example training'))
    expect(dialog()).toContain('The report will lack this activity.')
    expect(bot.count(route)).toBe(0)
    await click(inDialog('Skip'))
    expect(bot.bodies(route)).toEqual([{ activity: 'training' }])
  })

  it('has the words of its figures, not only that they may change', async () => {
    await opened('check', runCounting)
    const photos = [...document.querySelectorAll<HTMLElement>('li.activity')].find((one) =>
      text(one).startsWith('Example photos')
    )!
    expect(text(photos.querySelector('.activity__state')!)).toBe('counted incomplete, so far')
  })

  it('that is being read is put off without a question', async () => {
    const off = changed(runCounting, 'monuments', { state: 'put-off', steps: [] })
    const route = takes('later', off)
    await opened('check', runCounting)
    await click(byRole('button', 'Later: Example monuments'))
    expect(allByRole('dialog')).toEqual([])
    expect(bot.bodies(route)).toEqual([{ activity: 'monuments' }])
    expect(document.activeElement).toBe(byRole('button', 'Continue: Example monuments'))
  })

  it('that only waits is put off at once, and its button then takes it up again', async () => {
    const off = changed(runCounting, 'training', { state: 'put-off', waitsFor: null })
    const later = takes('later', off)
    await opened('check', runCounting)
    await click(byRole('button', 'Later: Example training'))
    expect(bot.bodies(later)).toEqual([{ activity: 'training' }])
    const button = byRole('button', 'Continue: Example training')
    expect(document.activeElement).toBe(button)
    const again = takes('continue', runCounting)
    await click(button)
    expect(bot.bodies(again)).toEqual([{ activity: 'training' }])
    expect(names('button', /^Continue: /)).toEqual([])
  })

  it('that was counted meanwhile is shown as it is', async () => {
    const after = changed(runCounting, 'training', { state: 'counted', figures: [] })
    await opened('check', runCounting)
    bot.replies['POST api/runs/current/skip'] = (): Reply => {
      bot.replies[current] = () => [200, after]
      return [409, { why: 'the activity is counted' }]
    }
    await click(byRole('button', 'Skip: Example training'))
    await click(inDialog('Skip'))
    expect(names('button', /^Skip: /)).toEqual(['Skip: Example monuments'])
    expect(shown()).not.toContain('skipped')
  })
})

describe('A count', () => {
  it('with only put off activities left says that it waits', async () => {
    await opened('check', runCounting)
    expect(shown()).not.toContain('The count waits for you')
    bot.replies[current] = () => [200, runWaits]
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    expect(shown()).toContain(
      'The count waits for you. It goes on once you continue or skip each activity that was put off.'
    )
    expect(text(byRole('status'))).toContain('The count waits for you')
    expect(names('button', /^(Skip|Later|Continue): /)).toEqual([
      'Continue: Example training',
      'Skip: Example training'
    ])
  })

  it('is finished with what is counted once a person knows how much is left out', async () => {
    const route = takes('finish', runHeld)
    await opened('check', runCounting)
    await click(byRole('button', 'Finish with what is counted'))
    expect(dialog()).toContain('2 activities')
    await click(inDialog('Finish with what is counted'))
    expect(bot.count(route)).toBe(1)
    expect(shown()).toContain('The count of 2025 has ended without the activities that were skipped')
  })

  it('cannot be finished while nothing is counted, nor when nothing is left', async () => {
    const [counted, listed, monuments, training] = runCounting.activities
    await opened('check', { ...runCounting, activities: [monuments, training] })
    expect(allByRole('button', 'Finish with what is counted')).toEqual([])
    bot.replies[current] = () => [200, { ...runCounting, activities: [counted, listed] }]
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    expect(allByRole('button', 'Finish with what is counted')).toEqual([])
  })

  it('asks no more whether to finish once nothing is left to leave out', async () => {
    await opened('check', runCounting)
    await click(byRole('button', 'Finish with what is counted'))
    const [counted, listed] = runCounting.activities
    bot.replies[current] = () => [200, { ...runCounting, activities: [counted, listed] }]
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    expect(allByRole('dialog', /./)).toEqual([])
  })

  it('can be finished while only who edited later is still looked for', async () => {
    const [counted, listed] = runCounting.activities
    const progress = { ...runCounting.progress, cohorts: 1 }
    const route = takes('finish', { ...runHeld, held: { counted: 3, of: 3 } })
    await opened('check', { ...runCounting, activities: [counted, listed], progress })
    await click(byRole('button', 'Finish with what is counted'))
    expect(dialog()).toContain(
      'No activity of the year will be left out, but the report will not tell for all of them who edited again later'
    )
    expect(dialog()).not.toContain('0 activities')
    await click(inDialog('Finish with what is counted'))
    expect(bot.count(route)).toBe(1)
    expect(shown()).toContain('for some activities who edited later was not looked at')
    expect(shown()).not.toContain('without the activities that were skipped')
  })

  it('says so when nothing was left to finish without after all', async () => {
    await opened('check', runCounting)
    const [counted, listed] = runCounting.activities
    bot.replies['POST api/runs/current/finish'] = (): Reply => {
      bot.replies[current] = () => [200, { ...runCounting, activities: [counted, listed] }]
      return [409, { why: 'no count runs, or it has nothing left to skip' }]
    }
    await click(byRole('button', 'Finish with what is counted'))
    await click(inDialog('Finish with what is counted'))
    expect(text(byRole('status'))).toBe(
      'There was nothing left to skip, so the count goes on to its end.'
    )
    expect(allByRole('button', 'Finish with what is counted')).toEqual([])
    expect(document.activeElement).not.toBe(document.body)
  })

  it('tells how it is when it could not be finished as it had come to its end', async () => {
    await opened('check', runCounting)
    bot.replies['POST api/runs/current/finish'] = (): Reply => {
      bot.replies[current] = () => [200, { ...runCounting, state: 'writing', step: null }]
      return [409, { why: 'no count runs, or it has nothing left to skip' }]
    }
    await click(byRole('button', 'Finish with what is counted'))
    await click(inDialog('Finish with what is counted'))
    expect(text(byRole('status'))).not.toContain('nothing left to skip')
    expect(text(byRole('status'))).not.toBe('')
  })

  it('asks no more whether to stop once the report is being written', async () => {
    await opened('check', runCounting)
    await click(byRole('button', 'Stop'))
    bot.replies[current] = () => [200, { ...runCounting, state: 'writing', step: null }]
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    expect(allByRole('dialog', /./)).toEqual([])
    expect(shown()).toContain('The report is being written, so the count can no longer be stopped.')
    expect(document.activeElement).not.toBe(document.body)
  })

  it('that can no longer be stopped is shown as it is when a stop comes too late', async () => {
    await opened('check', runCounting)
    bot.replies['POST api/runs/current/stop'] = (): Reply => {
      bot.replies[current] = () => [200, { ...runCounting, state: 'writing', step: null }]
      return [409, { why: 'no count runs, or its report is being written' }]
    }
    await click(byRole('button', 'Stop'))
    await click(inDialog('Stop'))
    expect(allByRole('dialog', /./)).toEqual([])
    expect(shown()).toContain('The report is being written, so the count can no longer be stopped.')
    expect(byRole('button', 'Stop')).toHaveProperty('disabled', true)
    expect(document.activeElement).not.toBe(document.body)
  })

  it.each(['check', 'results'] as const)('is stopped in "%s" once a person knows what is lost', async (tab) => {
    bot.replies['GET api/runs/current/live'] = () => [404, { why: 'example' }]
    const route = takes('stop', { ...runCounting, state: 'stopping' })
    await opened(tab, runCounting)
    await click(byRole('button', 'Stop'))
    expect(dialog()).toContain('No report will be made of what is counted so far')
    expect(dialog().includes('choose “Finish')).toBe(tab === 'check')
    await click(inDialog('Cancel'))
    expect(bot.count(route)).toBe(0)
    await click(byRole('button', 'Stop'))
    await click(inDialog('Stop'))
    expect(bot.count(route)).toBe(1)
    expect(allByRole('dialog')).toEqual([])
  })

  it('is stopped at once while nothing is counted', async () => {
    const run = { ...runCounting, activities: runCounting.activities.slice(1) }
    const route = takes('stop', { ...run, state: 'stopping' })
    await opened('check', run)
    await click(byRole('button', 'Stop'))
    expect(bot.count(route)).toBe(1)
  })

  it('tells those skipped apart from those done', async () => {
    await opened('check', runWaits)
    expect(shown()).toContain('1 of 3 done, 1 skipped')
  })

  it('tells where its history files are from only under the details', async () => {
    await opened('check', runCounting)
    expect(shown()).not.toContain('the history files are those')
    await click(byRole('button', 'Details'))
    expect(shown()).toContain("the history files are those of the dumps' site")
  })

  it('warns before it begins while a report is held', async () => {
    bot.replies['POST api/runs'] = () => [202, runCounting]
    await opened('check', runHeld)
    expect(shown()).toContain('until the bot ends')
    await click(byRole('button', 'Count 2025'))
    expect(dialog()).toContain('is not saved')
    await click(inDialog('Cancel'))
    expect(bot.count('POST api/runs')).toBe(0)
    await click(byRole('button', 'Count 2025'))
    await click(inDialog('Count anyway'))
    expect(bot.count('POST api/runs')).toBe(1)
  })

  it('without a held report begins at once', async () => {
    bot.replies['POST api/runs'] = () => [202, runCounting]
    await opened('check', runIdle)
    await click(byRole('button', 'Count 2025'))
    expect(bot.count('POST api/runs')).toBe(1)
  })
})

describe('A held report', () => {
  const save = 'POST api/runs/current/report/save'

  it('is shown as partial, and the saved one when it is asked for', async () => {
    await opened('results', runHeld)
    expect(shown()).toContain('Partial: 1 of 3 activities')
    expect(shown()).toContain('until the bot ends')
    await click(byRole('button', 'Open all'))
    expect(shown()).toMatch(/Example contest\s*skipped during the count/)
    expect(shown()).not.toContain('Example marathon')
    expect(allByRole('link', 'report.wiki')).toEqual([])
    await click(byRole('button', 'Show the saved report'))
    await click(byRole('button', 'Open all'))
    expect(shown()).toContain('Example marathon')
    await click(byRole('button', 'Show the partial report'))
    expect(shown()).not.toContain('Example marathon')
  })

  it('does not offer the people of the saved one', async () => {
    await opened('results', runHeld)
    await click(byRole('button', 'Open all'))
    await click(byRole('button', 'Example photos'))
    expect(allByRole('button', 'Show the people')).toEqual([])
    expect(shown()).toContain('once the report is saved')
  })

  it('is saved once a person knows that the saved one has more', async () => {
    const saved = { ...runHeld, held: null, written: true, ended: 'incomplete' }
    bot.replies[save] = () => {
      bot.replies[current] = () => [200, saved]
      bot.replies['GET api/reports/2025'] = () => [200, held.report]
      return [200, saved]
    }
    await opened('results', runHeld)
    await click(byRole('button', 'Save this report'))
    expect(dialog()).toContain('The saved report has more activities: 3 of 3. This one has 1 of 3.')
    await click(inDialog('Cancel'))
    expect(bot.count(save)).toBe(0)
    await click(byRole('button', 'Save this report'))
    await click(inDialog('Replace the saved report'))
    expect(bot.count(save)).toBe(1)
    expect(allByRole('button', 'Save this report')).toEqual([])
    expect(shown()).toContain('Partial: 1 of 3 activities')
    expect(text(byRole('status'))).toBe('The report is saved.')
    expect(document.activeElement).not.toBe(document.body)
  })

  it.each([
    [{ counted: 1, of: 3 }, 'as many activities'],
    [{ counted: 0, of: 3 }, 'fewer activities'],
    [null, 'cannot tell']
  ])('beside one with %o says so', async (existing, words) => {
    bot.replies['GET api/runs/current/report'] = () => [200, { ...held, existing }]
    await opened('results', runHeld)
    await click(byRole('button', 'Save this report'))
    expect(dialog()).toContain(words)
  })

  it('is saved at once when the year has no report any more', async () => {
    bot.replies['GET api/runs/current/report'] = () => [200, { ...held, existing: null }]
    bot.replies['GET api/reports/2025'] = () => [404, { why: 'there is no report of this year' }]
    bot.replies[save] = () => [422, { why: 'the report cannot be written, and is still held' }]
    await opened('results', runHeld)
    expect(shown()).not.toContain('There is no report of 2025 yet')
    await click(byRole('button', 'Save this report'))
    expect(bot.count(save)).toBe(1)
    expect(shown()).toContain('cannot be written, and is still held')
    expect(allByRole('button', 'Save this report')).toHaveLength(1)
  })

  it('that another window saved gives way to the one in the folder, with the reason', async () => {
    const saved = { ...runHeld, held: null, written: true, ended: 'incomplete' }
    await opened('results', runHeld)
    bot.replies[save] = () => {
      bot.replies[current] = () => [200, saved]
      bot.replies['GET api/reports/2025'] = () => [200, held.report]
      return [409, { why: 'no report is held' }]
    }
    await click(byRole('button', 'Save this report'))
    await click(inDialog('Replace the saved report'))
    expect(shown()).toContain('The report could not be saved: no report is held')
    expect(shown()).toContain('Partial: 1 of 3 activities')
    expect(allByRole('button', 'Save this report')).toEqual([])
  })

  it('that cannot be read is told of, with the reason', async () => {
    bot.replies['GET api/runs/current/report'] = () => [404, { why: 'no report is held' }]
    await opened('results', runHeld)
    expect(shown()).toContain('The partial report could not be read: no report is held')
  })

  it('is asked for again once the bot is back', async () => {
    let first = true
    bot.replies['GET api/runs/current/report'] = () => {
      if (first) {
        first = false
        bot.running = false
        throw new TypeError('no connection')
      }
      return [200, held]
    }
    await opened('results', runHeld)
    expect(allByRole('button', 'Save this report')).toEqual([])
    bot.running = true
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    byRole('button', 'Save this report')
  })

  it('gives way to a count of the missing, with the saved answers', async () => {
    bot.replies['POST api/runs'] = () => [202, runCounting]
    await opened('results', runHeld)
    await click(byRole('button', 'Count the missing'))
    await click(inDialog('Count anyway'))
    expect(bot.bodies('POST api/runs')).toEqual([{ year: 2025, keep: true, history: false }])
  })

  it('stays until the saved one is read, so that the old one is not taken for it', async () => {
    const saved = { ...runHeld, held: null, written: true, ended: 'incomplete' }
    let answer: (reply: [number, object]) => void = () => undefined
    bot.replies[save] = () => {
      bot.replies[current] = () => [200, saved]
      bot.replies['GET api/reports/2025'] = () => new Promise((resolve) => (answer = resolve))
      return [200, saved]
    }
    await opened('results', runHeld)
    await click(byRole('button', 'Open all'))
    await click(byRole('button', 'Save this report'))
    await click(inDialog('Replace the saved report'))
    expect(shown()).toContain('Partial: 1 of 3 activities')
    expect(shown()).not.toContain('Example marathon')
    expect(text(byRole('status'))).not.toBe('The report is saved.')
    for (const name of ['Save this report', 'Count the missing', 'Show the saved report']) {
      expect((byRole('button', name) as HTMLButtonElement).disabled, name).toBe(true)
    }
    answer([200, held.report])
    await flushPromises()
    expect(bot.count(save)).toBe(1)
    expect(allByRole('button', 'Save this report')).toEqual([])
    expect(shown()).not.toContain('Example marathon')
    expect(text(byRole('status'))).toBe('The report is saved.')
  })

  it('stays while the bot is gone before the saved one is read', async () => {
    const saved = { ...runHeld, held: null, written: true, ended: 'incomplete' }
    bot.replies[save] = () => {
      bot.replies[current] = () => [200, saved]
      bot.replies['GET api/reports/2025'] = () => [200, held.report]
      bot.running = false
      return [200, saved]
    }
    await opened('results', runHeld)
    await click(byRole('button', 'Open all'))
    await click(byRole('button', 'Save this report'))
    await click(inDialog('Replace the saved report'))
    expect(shown()).toMatch(/Example contest\s*skipped during the count/)
    expect(shown()).not.toContain('Example marathon')
    bot.running = true
    document.dispatchEvent(new Event('visibilitychange'))
    await flushPromises()
    expect(allByRole('button', 'Save this report')).toEqual([])
    expect(shown()).not.toContain('Example marathon')
    expect(text(byRole('status'))).toBe('The report is saved.')
  })

  it('is read from the folder once the bot is found again without the page being looked at', async () => {
    const saved = { ...runHeld, held: null, written: true, ended: 'incomplete' }
    let reads = 0
    let isFound = false
    bot.replies[save] = () => {
      bot.replies[current] = () => [200, saved]
      bot.replies['GET api/reports/2025'] = () => {
        reads += 1
        if (reads === 1) throw new TypeError('no connection')
        return [200, held.report]
      }
      // The decisions are read anew too, and would find the bot again.
      bot.replies['GET api/reports/2025/decisions'] = () => {
        if (!isFound) throw new TypeError('no connection')
        return [404, { why: 'there is no report of this year' }]
      }
      return [200, saved]
    }
    await opened('results', runHeld)
    await click(byRole('button', 'Save this report'))
    await click(inDialog('Replace the saved report'))
    expect(text(byRole('status'))).not.toBe('The report is saved.')
    isFound = true
    // The request that finds it is of the first screen, which knows nothing of the report.
    const buttons = [...document.querySelectorAll<HTMLElement>('.check button')]
    await click(buttons.find((one) => text(one) === 'Check again')!)
    expect(text(byRole('status'))).toBe('The report is saved.')
    expect(allByRole('button', 'Save this report')).toEqual([])
  })

  it('that lacks only later edits says so', async () => {
    bot.replies['GET api/runs/current/report'] = () => [200, { ...held, report: withoutLater() }]
    await opened('results', runHeld)
    expect(shown()).toContain('Partial, though every activity is counted')
    expect(shown()).toContain(laterEdits)
    await click(byRole('button', 'Save this report'))
    expect(dialog()).toContain(laterEdits)
  })

  it('is told in Ukrainian too', async () => {
    setLanguage('uk')
    await opened('results', runHeld)
    expect(shown()).toContain('Частковий звіт: 1 з 3 заходів')
    byRole('button', 'Зберегти цей звіт')
  })
})

const laterEdits = 'who edited later was not looked at'

/** The held report, had only the editors of an activity of the year before been skipped. */
function withoutLater(): typeof held.report {
  const view = structuredClone(held.report)
  const [contest] = view.report.notCounted
  view.report.notCounted = []
  view.report.notFollowed = [contest!] as never
  view.lacks = { ...view.lacks, part: { counted: 1, of: 1 }, laterEdits: true }
  return view
}

describe('A partial report that is saved', () => {
  it('and lacks only later edits says that, and not that activities were skipped', async () => {
    bot.replies['GET api/reports/2025'] = () => [200, withoutLater()]
    await opened('results', runIdle)
    expect(shown()).toContain('Partial, though every activity is counted.')
    expect(shown()).toContain(laterEdits)
    expect(shown()).not.toContain('The others were skipped')
  })

  it('says so, and lets the missing be counted', async () => {
    bot.replies['GET api/reports/2025'] = () => [200, held.report]
    bot.replies['POST api/runs'] = () => [202, runCounting]
    await opened('results', runIdle)
    expect(shown()).toContain('Partial: 1 of 3 activities')
    expect(shown()).not.toContain('could be counted')
    expect(allByRole('button', 'Save this report')).toEqual([])
    await click(byRole('button', 'Count the missing'))
    expect(bot.bodies('POST api/runs')).toEqual([{ year: 2025, keep: true, history: false }])
  })
})
