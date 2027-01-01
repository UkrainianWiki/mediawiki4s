import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import { messagesIn, messagesKey } from '../i18n/messages.ts'
import QuickFix from './QuickFix.vue'
import type { Action } from './actions.ts'

const mounted: { unmount(): void }[] = []
afterEach(() => mounted.splice(0).forEach(one => one.unmount()))

const done: string[] = []
const keep = (value: string, loses: string): Action => ({
  label: `Keep “${value}”`,
  description: `Will be lost: ${loses}`,
  safe: false,
  preview: { kind: 'keep-first', edits: [], safe: false },
  run: () => done.push(value)
})
const actions = [keep('Q1', 'Q2'), keep('Q2', 'Q1')]
const safe: Action = { label: 'Remove “x”', safe: true, run: () => done.push('x') }

function show(of: Action[], more: object = {}) {
  const ask = vi.fn(() => of)
  const component = mount(QuickFix, {
    props: { ask, manual: () => done.push('manual'), ...more },
    global: { provide: { [messagesKey as symbol]: messagesIn(() => 'en') } },
    attachTo: document.body
  })
  mounted.push(component)
  done.length = 0
  return { component, ask }
}

const idle = async () => {
  await new Promise(resolve => setTimeout(resolve, 5))
  await flushPromises()
}

async function opened() {
  const { component, ask } = show(actions)
  await component.find('button').trigger('click')
  await flushPromises()
  const items = () => component.findAll('.cdx-menu-item')
  return { component, ask, items }
}

describe('the menu of fixes', () => {
  test('asks for them as it opens, and tells what each would leave and lose', async () => {
    const before = show(actions)
    await idle()
    expect(before.ask).not.toHaveBeenCalled()
    const { component, ask, items } = await opened()
    expect(ask).toHaveBeenCalledOnce()
    expect(component.find('button').text()).toContain('Fix…')
    expect(items().map(item => item.text())).toEqual([
      'Keep “Q1”Will be lost: Q2',
      'Keep “Q2”Will be lost: Q1',
      'Fix by hand'
    ])
  })

  test('does the one that is chosen, or turns to the hand', async () => {
    const { component, items } = await opened()
    await items()[1]!.trigger('click')
    await flushPromises()
    expect(done).toEqual(['Q2'])
    await component.find('button').trigger('click')
    await items()[2]!.trigger('click')
    await flushPromises()
    expect(done).toEqual(['Q2', 'manual'])
  })

  test('tells which entry is looked at, and no more once it is closed', async () => {
    const { component, items } = await opened()
    await items()[0]!.trigger('mousemove')
    await flushPromises()
    expect(component.emitted('preview')!.at(-1)).toEqual([actions[0]!.preview])
    await component.find('button').trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(component.emitted('preview')!.at(-1)).toEqual([undefined])
  })
})

describe('the menu while it is open', () => {
  const other = [keep('Z', 'Q')]

  test('stays as it opened while what it is of is told anew, and does what was chosen', async () => {
    const { component, items } = await opened()
    const before = items().map(item => item.text())
    const later = vi.fn(() => other)
    const manual = () => done.push('of another')
    await component.setProps({ of: {}, ask: later, manual })
    await idle()
    expect(items().map(item => item.text())).toEqual(before)
    expect(later).not.toHaveBeenCalled()
    await items()[1]!.trigger('click')
    expect(done).toEqual(['Q2'])

    await component.find('button').trigger('click')
    await flushPromises()
    expect(items().map(item => item.text())).toEqual(['Keep “Z”Will be lost: Q', 'Fix by hand'])
    await component.setProps({ manual: () => done.push('of a third') })
    await items()[1]!.trigger('click')
    expect(done).toEqual(['Q2', 'of another'])
  })

  test('is no button of one fix before it is closed, and asks then', async () => {
    const { component } = show(actions, { eager: true })
    await idle()
    await component.find('button').trigger('click')
    await flushPromises()
    const ask = vi.fn(() => [safe])
    await component.setProps({ of: {}, ask })
    await idle()
    expect(ask).not.toHaveBeenCalled()
    expect(component.findAll('.cdx-menu-item')).toHaveLength(3)
    await component.find('button').trigger('click')
    await idle()
    expect(ask).toHaveBeenCalledOnce()
    expect(component.find('button').text()).toBe('Remove “x”')
  })
})

describe('a button that names its fix', () => {
  test('is the one safe fix, asked for once there is time', async () => {
    const { component, ask } = show([safe], { eager: true })
    expect(ask).not.toHaveBeenCalled()
    await idle()
    expect(component.find('button').text()).toBe('Remove “x”')
    await component.find('button').trigger('click')
    expect(done).toEqual(['x'])
  })

  test('is a menu for a single fix that needs a thought', async () => {
    const { component } = show([actions[0]!], { eager: true })
    await idle()
    expect(component.find('button').text()).toContain('Fix…')
  })

  test('is for the hand where there is no fix', async () => {
    const { component } = show([], { eager: true })
    await idle()
    expect(component.find('button').text()).toBe('Fix by hand')
  })

  test('marks the first fix by the first ArrowDown after a click opened it', async () => {
    const { component, items } = await opened()
    const marked = () => items().map(item => item.classes('cdx-menu-item--highlighted'))
    expect(marked()).toEqual([false, false, false])
    const down = async () => {
      document.activeElement!.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true })
      )
      await flushPromises()
    }
    await down()
    expect(marked()).toEqual([true, false, false])
    expect(component.emitted('preview')!.at(-1)).toEqual([actions[0]!.preview])
    await down()
    expect(marked()).toEqual([false, true, false])
  })
})
