import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, test } from 'vitest'

import { listConfig } from '../../config/lists.ts'
import { messagesIn, messagesKey } from '../i18n/messages.ts'
import type { ListFinding, Offer } from '../state/useList.ts'
import SafeFixes from './SafeFixes.vue'

const config = listConfig({
  country: 'xx',
  lang: 'en',
  project: 'wikipedia',
  rowTemplate: 'Row',
  headerTemplate: 'Head',
  primkey: 'id',
  fields: [{ source: 'ID', dest: 'id' }]
})

const sign = { kind: 'duplicate-param', row: 0, field: 'ID', text: 'ID', at: [] } as const
const finding = (row: number) => ({ row, stops: true, kind: 'x', sign }) as unknown as ListFinding
const offer = (key: number) =>
  ({ key, field: 'ID', sign, fix: { kind: 'remove', safe: true, edits: [] } }) as unknown as Offer

const mounted: { unmount(): void }[] = []
afterEach(() => {
  mounted.splice(0).forEach(one => one.unmount())
  document.body.innerHTML = ''
})

const idle = async () => {
  for (let i = 0; i < 10; i += 1) await new Promise(resolve => setTimeout(resolve, 2))
  await flushPromises()
}

function show() {
  const component = mount(SafeFixes, {
    props: {
      findings: [finding(1)],
      rows: [],
      offers: (found: ListFinding) => [offer(found.row!)],
      config,
      language: 'en',
      disabled: false
    },
    global: { provide: { [messagesKey as symbol]: messagesIn(() => 'en') } },
    attachTo: document.body
  })
  mounted.push(component)
  return component
}

describe('fix the safe ones', () => {
  test('does the list it was opened with', async () => {
    const component = show()
    await idle()
    await component.find('button').trigger('click')
    await component.setProps({ findings: [finding(1), finding(2)] })
    await idle()
    expect(document.querySelectorAll('.cdx-dialog li')).toHaveLength(1)
    document.querySelector<HTMLButtonElement>('.cdx-dialog__footer__primary-action')!.click()
    expect((component.emitted('apply')![0]![0] as Offer[]).map(one => one.key)).toEqual([1])
  })

  test('waits while the faults are looked through again', async () => {
    const component = show()
    await idle()
    expect(component.find('button').attributes('aria-label')).toBe('Fix safe ones (1)')
    await component.setProps({ findings: [finding(1), finding(2)] })
    expect(component.find('button').attributes('disabled')).toBeDefined()
    await idle()
    expect(component.find('button').attributes('disabled')).toBeUndefined()
    expect(component.find('.ml-safe__count').text()).toBe('2')
  })
})

test('the button says in words what it does, and how many', async () => {
  const component = show()
  await idle()
  const button = component.find('.ml-safe')
  expect(button.find('.ml-bar__word').text()).toBe('Fix safe ones (1)')
  expect(button.find('.ml-safe__count').text()).toBe('1')
  expect(button.attributes('aria-label')).toBe('Fix safe ones (1)')
  expect(button.attributes('title')).toBe('Fix safe ones (1)')
})
