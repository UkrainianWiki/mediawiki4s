import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, test } from 'vitest'

import { messagesIn, messagesKey } from '../i18n/messages.ts'
import QuickFix from './QuickFix.vue'
import type { Fix } from './standin.ts'

const mounted: { unmount(): void }[] = []
afterEach(() => mounted.splice(0).forEach(one => one.unmount()))

const keep = (value: string, loses: string): Fix => ({
  kind: 'keep',
  edits: [],
  safe: false,
  loses,
  values: [value]
})
const fixes = [keep('Q1', 'Q2'), keep('Q2', 'Q1')]

function show(of: Fix[]) {
  const component = mount(QuickFix, {
    props: { fixes: of },
    global: { provide: { [messagesKey as symbol]: messagesIn(() => 'en') } },
    attachTo: document.body
  })
  mounted.push(component)
  return component
}

async function opened() {
  const component = show(fixes)
  await component.find('button').trigger('click')
  await flushPromises()
  const items = () => component.findAll('.cdx-menu-item')
  return { component, items }
}

describe('the menu of fixes', () => {
  test('tells what each would leave and lose, the fix by hand last', async () => {
    const { component, items } = await opened()
    expect(component.find('button').text()).toContain('Fix…')
    expect(items().map(item => item.text())).toEqual([
      'Keep “Q1”Will be lost: Q2',
      'Keep “Q2”Will be lost: Q1',
      'Fix by hand'
    ])
  })

  test('sends the fix that is chosen, and nothing for by hand', async () => {
    const { component, items } = await opened()
    await items()[1]!.trigger('click')
    await flushPromises()
    expect(component.emitted('fix')).toEqual([[fixes[1]]])
    await component.find('button').trigger('click')
    await items()[2]!.trigger('click')
    await flushPromises()
    expect(component.emitted('fix')![1]).toEqual([undefined])
  })

  test('tells which entry is looked at, and no more once it is closed', async () => {
    const { component, items } = await opened()
    await items()[0]!.trigger('mousemove')
    await flushPromises()
    expect(component.emitted('preview')!.at(-1)).toEqual([fixes[0]])
    await component.find('button').trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(component.emitted('preview')!.at(-1)).toEqual([undefined])
  })

  test('asks before it does a single fix that is not safe', () => {
    expect(show([fixes[0]!]).find('button').text()).toContain('Fix…')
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
    expect(component.emitted('preview')!.at(-1)).toEqual([fixes[0]])
    await down()
    expect(marked()).toEqual([false, true, false])
  })
})
