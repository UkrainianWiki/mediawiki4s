import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { ref } from 'vue'

import published from '../api/samples/published.json'
import asks from '../api/samples/published-read.json'
import NotSavedText from '../parts/NotSavedText.vue'
import { FakeBot, held } from '../testing/bot'
import type { Asked, Bot } from './bot'
import { newPublished } from './usePublished'

describe('Keeping a reading without an answer', () => {
  it('is not taken for done when the year was changed before its turn', async () => {
    const bot = new FakeBot()
    const get = 'GET api/reports/2025/published'
    bot.replies[get] = () => [200, published]
    bot.replies['GET api/reports/2024/published'] = () => [200, { ...published, year: 2024 }]
    bot.replies['POST api/reports/2025/published/read'] = () => [200, { ...asks, changes: [] }]
    bot.replies['POST api/reports/2025/published/keep'] = () =>
      Promise.reject(new TypeError('no connection'))
    const ask = async <A>(call: () => Promise<A>): Promise<Asked<A>> => {
      try {
        return { answer: await call() } as Asked<A>
      } catch {
        return {} as Asked<A>
      }
    }
    const year = ref<number | undefined>(2025)
    const state = newPublished({ ask } as unknown as Bot, year)
    await state.again()
    await state.read()
    const { reply, answer } = held()
    bot.replies[get] = () => reply
    const first = state.again()
    const kept = state.keep()
    year.value = 2024
    bot.replies[get] = () => [200, published]
    await answer(published)
    await Promise.all([first, kept])
    await flushPromises()
    expect(state.readings.get(2025)?.notKept).toBe('no-answer')
  })
})

describe('What waits for its turn when another year is opened', () => {
  it('is not sent, and is told so by its cause', async () => {
    const bot = new FakeBot()
    const get = 'GET api/reports/2025/published'
    bot.replies[get] = () => [200, published]
    const ask = async <A>(call: () => Promise<A>): Promise<Asked<A>> => ({ answer: await call() })
    const year = ref<number | undefined>(2025)
    const state = newPublished({ ask } as unknown as Bot, year)
    await state.again()
    const { reply, answer } = held()
    bot.replies[get] = () => reply
    const first = state.again()
    const name = { kind: 'programme', name: 'Fairs', direction: null } as const
    const saves = [state.explain([], 'mine'), state.match(name, ['fairs'])]
    year.value = 2024
    await answer(published)
    await first
    expect(await Promise.all(saves)).toEqual(['other-year', 'other-year'])
  })

  it.each(['explain', 'match'] as const)('has its words (%s)', (of) => {
    const shown = mount(NotSavedText, { props: { of, problem: 'other-year' } })
    expect(shown.text()).toContain('Not saved: another year was opened')
  })
})
