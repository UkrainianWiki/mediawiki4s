// Codex 2.7.0, which comes with MediaWiki 1.47, does not tell that the menu of a button opened or
// closed: the menus work by what each version shows.
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, expect, test, vi } from 'vitest'

import { messagesIn, messagesKey } from '../i18n/messages.ts'
import QuickFix from './QuickFix.vue'
import RowMenu from './RowMenu.vue'
import type { Action } from './actions.ts'
import { rowsKey, type Rows } from './rowMenu.ts'

vi.mock('@wikimedia/codex', async original => {
  const codex = await original<typeof import('@wikimedia/codex')>()
  type Emit = (event: string, ...values: unknown[]) => void
  type Setup = (props: object, context: { emit: Emit }) => object
  const { setup, ...rest } = codex.CdxMenuButton as unknown as { setup: Setup; emits: string[] }
  const older = {
    ...rest,
    emits: rest.emits.filter(name => name !== 'update:expanded'),
    setup: (props: object, context: { attrs: object; slots: object; expose: object; emit: Emit }) =>
      setup(props, {
        attrs: context.attrs,
        slots: context.slots,
        expose: context.expose,
        emit: (event, ...values) => {
          if (event !== 'update:expanded') context.emit(event, ...values)
        }
      } as { emit: Emit })
  }
  return { ...codex, CdxMenuButton: older }
})

const mounted: { unmount(): void }[] = []
afterEach(() => mounted.splice(0).forEach(one => one.unmount()))

const words = { [messagesKey as symbol]: messagesIn(() => 'en') }

test('the menu of a row has its entries, runs the chosen one, and asks anew at each opening', async () => {
  const run = vi.fn()
  let label = 'Move up'
  const rows = {
    items: vi.fn(() => [{ value: 'up', label }]),
    run,
    closed: () => undefined
  } as unknown as Rows
  const menu = mount(RowMenu, {
    props: { row: 7, number: 1 },
    global: { provide: { ...words, [rowsKey as symbol]: rows } },
    attachTo: document.body
  })
  mounted.push(menu)
  const entries = () => menu.findAll('.cdx-menu-item').map(one => one.text())
  await menu.find('button').trigger('click')
  await flushPromises()
  expect(entries()).toEqual(['Move up'])
  await menu.find('.cdx-menu-item').trigger('click')
  await flushPromises()
  expect(run).toHaveBeenCalledWith(7, 'up')
  label = 'Move down'
  await menu.find('button').trigger('click')
  await flushPromises()
  expect(entries()).toEqual(['Move down'])
  expect(rows.items).toHaveBeenCalledTimes(2)
})

test('the menu of fixes does what is chosen, and stays as it opened', async () => {
  const done: string[] = []
  const action = (label: string): Action => ({ label, safe: false, run: () => done.push(label) })
  const menu = mount(QuickFix, {
    props: { ask: () => [action('Keep a'), action('Keep b')] },
    global: { provide: words },
    attachTo: document.body
  })
  mounted.push(menu)
  await menu.find('button').trigger('click')
  await flushPromises()
  await menu.setProps({ of: {}, ask: () => [action('Keep c')] })
  const entries = () => menu.findAll('.cdx-menu-item')
  expect(entries().map(one => one.text())).toEqual(['Keep a', 'Keep b'])
  await entries()[1]!.trigger('click')
  await flushPromises()
  expect(done).toEqual(['Keep b'])
  await menu.find('button').trigger('click')
  await flushPromises()
  expect(entries().map(one => one.text())).toEqual(['Keep c'])
})
