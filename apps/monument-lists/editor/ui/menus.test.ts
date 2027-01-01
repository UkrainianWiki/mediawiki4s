import { flushPromises, mount } from '@vue/test-utils'
import { expect, test } from 'vitest'
import { h, ref } from 'vue'

import { messagesIn, messagesKey } from '../i18n/messages.ts'
import QuickFix from './QuickFix.vue'
import RowMenu from './RowMenu.vue'
import { rowsKey } from './rowMenu.ts'

// The styles make room for an open menu by these marks: Firefox before 121 has no `:has()`.
const global = {
  provide: {
    [messagesKey as symbol]: messagesIn(() => 'en'),
    [rowsKey as symbol]: { items: () => [{ value: 'move', label: 'Move' }], run() {}, closed() {} }
  }
}
const marked = (kind: string) =>
  [...document.querySelectorAll(`[data-ml-${kind}]`)].map(one => one.className)

test('what holds a menu of fixes is marked while it is open, also when another opens in it', async () => {
  const there = ref(true)
  const fix = () => h(QuickFix, { ask: () => [], manual: () => {} })
  const made = mount(
    { render: () => h('div', { class: 'ml-cell' }, there.value ? [fix(), fix()] : []) },
    { global, attachTo: document.body }
  )
  const [first, second] = made.findAll('button')
  await first!.trigger('click')
  expect(marked('fix')).toEqual(['ml-cell'])
  await second!.trigger('click')
  await first!.trigger('blur')
  await flushPromises()
  expect(marked('fix')).toEqual(['ml-cell'])
  await second!.trigger('click')
  await flushPromises()
  expect(marked('fix')).toEqual([])
  await first!.trigger('click')
  there.value = false
  await flushPromises()
  expect(marked('fix')).toEqual([])
  made.unmount()
})

test('what holds a row\u2019s menu is marked, and the table with it', async () => {
  const made = mount(
    {
      render: () =>
        h('div', { class: 'ml-body' }, [
          h('div', { class: 'ml-cell ml-cell--number' }, [h(RowMenu, { row: 1, number: 1 })])
        ])
    },
    { global, attachTo: document.body }
  )
  const button = made.find('button')
  await button.trigger('click')
  expect(marked('row')).toEqual(['ml-body', 'ml-cell ml-cell--number', 'ml-rowmenu'])
  await button.trigger('click')
  await flushPromises()
  expect(marked('row')).toEqual([])
  made.unmount()
})
