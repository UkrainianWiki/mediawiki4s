// Stored changes that cannot be carried to the page never keep the list from being opened.
import { afterEach, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { opened, settle, text } from './review.testing.ts'
import { closeEditors, shut } from './testing.ts'

const broken = vi.hoisted(() => ({ now: false }))
vi.mock('../state/carry.ts', async original => {
  const real = await original<typeof import('../state/carry.ts')>()
  const reapplyGroups: typeof real.reapplyGroups = (...given) => {
    if (broken.now && given[1].length > 0) throw new TypeError('cannot be reapplied')
    return real.reapplyGroups(...given)
  }
  return { ...real, reapplyGroups }
})

afterEach(() => {
  broken.now = false
  closeEditors()
})

const key = () => Object.keys(localStorage).filter(one => one.startsWith('monument-lists:'))

test('the list opens, the person is told, and what was stored is kept to be copied', async () => {
  const first = await opened()
  await first.change()
  shut(first.editor)
  const record = localStorage.getItem(key()[0]!)!
  broken.now = true
  const again = await opened(text, first.wiki)
  await settle()
  expect(again.list.status.value).toBe('ready')
  expect(again.list.rows.value).toHaveLength(2)
  expect(again.list.count.value).toBe(0)
  const kept = () => document.querySelector<HTMLTextAreaElement>('.ml-unapplied textarea')?.value
  expect(document.body.textContent).toContain('could not be put on the page')
  expect(kept()).toContain(record)
  // It stays through later work and another opening, until the person dismisses it.
  broken.now = false
  again.list.set(again.list.rows.value[1]!.key, 'name', 'Chapel')
  await nextTick()
  shut(again.editor)
  const third = await opened(text, first.wiki)
  await settle()
  expect(third.list.count.value).toBe(1)
  expect(kept()).toContain(record)
  document.querySelector<HTMLButtonElement>('.ml-unapplied .ml-unapplied__dismiss')!.click()
  await settle()
  expect(kept()).toBeUndefined()
  expect(key()).toHaveLength(1)
})
