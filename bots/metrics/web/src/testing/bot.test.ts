import { expect, it } from 'vitest'

import { FakeBot } from './bot'

it('A request that a test has no answer to fails the test, and does not look like a stopped bot', async () => {
  const bot = new FakeBot()
  await fetch('api/elsewhere', { method: 'GET' }).catch(() => undefined)
  expect(() => bot.verify()).toThrow('GET api/elsewhere')
  bot.running = false
  await fetch('api/elsewhere', { method: 'GET' }).catch(() => undefined)
  expect(() => bot.verify()).not.toThrow()
})
