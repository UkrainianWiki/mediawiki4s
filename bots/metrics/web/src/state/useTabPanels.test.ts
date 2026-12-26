import { CdxTab, CdxTabs } from '@wikimedia/codex'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref, useTemplateRef } from 'vue'

import { useShownTab } from './useTabPanels'

/** The widths of the tabs' list, which jsdom does not have. */
const widths = { own: 300, inside: 300 }
let resized: (() => void)[] = []

enableAutoUnmount(afterEach)

beforeEach(() => {
  Object.assign(widths, { own: 300, inside: 300 })
  resized = []
  const of = (inside: boolean) => ({
    configurable: true,
    get(this: Element) {
      return this.matches('[role=tablist]') ? (inside ? widths.inside : widths.own) : 0
    }
  })
  Object.defineProperty(Element.prototype, 'clientWidth', of(false))
  Object.defineProperty(Element.prototype, 'scrollWidth', of(true))
  vi.stubGlobal('ResizeObserverEntry', class {})
  vi.stubGlobal(
    'ResizeObserver',
    class {
      constructor(private readonly tell: (entries: object[]) => void) {}
      observe(element: Element): void {
        if (!element.matches('[role=tablist]')) return
        resized.push(() =>
          this.tell([{ contentRect: { width: widths.own, height: 40 }, target: element }])
        )
      }
      unobserve(): void {}
      disconnect(): void {}
    }
  )
  Element.prototype.scrollBy = () => undefined
})

afterEach(() => {
  Reflect.deleteProperty(Element.prototype, 'clientWidth')
  Reflect.deleteProperty(Element.prototype, 'scrollWidth')
  vi.unstubAllGlobals()
})

const chosen = ref('one')
const label = ref('Two')

const Page = defineComponent({
  setup() {
    const tabs = useTemplateRef<{ $el: unknown }>('tabs')
    useShownTab(tabs, () => [chosen.value, label.value].join(' '))
    return () =>
      h(CdxTabs, { ref: 'tabs', active: chosen.value }, () => [
        h(CdxTab, { name: 'one', label: 'One' }),
        h(CdxTab, { name: 'two', label: label.value })
      ])
  }
})

describe('The arrows of the tabs', () => {
  const overflows = () => document.querySelector('.cdx-tabs')!.hasAttribute('data-overflows')

  async function opened(): Promise<void> {
    mount(Page, { attachTo: document.body })
    await flushPromises()
  }

  it('have no place while all tabs fit', async () => {
    await opened()
    expect(overflows()).toBe(false)
  })

  it('have one when the tabs do not fit from the start', async () => {
    widths.inside = 400
    await opened()
    expect(overflows()).toBe(true)
  })

  it('come and go with a longer name of a tab', async () => {
    await opened()
    widths.inside = 400
    label.value = 'Two (1,000)'
    await flushPromises()
    expect(overflows()).toBe(true)
    widths.inside = 300
    label.value = 'Two'
    await flushPromises()
    expect(overflows()).toBe(false)
  })

  it('come and go with the width of the page', async () => {
    await opened()
    Object.assign(widths, { own: 200, inside: 300 })
    resized.forEach((tell) => tell())
    await flushPromises()
    expect(overflows()).toBe(true)
    Object.assign(widths, { own: 300, inside: 300 })
    resized.forEach((tell) => tell())
    await flushPromises()
    expect(overflows()).toBe(false)
  })
})

describe('The chosen tab', () => {
  it('is brought into sight when it is chosen, and when a name grows', async () => {
    const rects: Record<string, number> = { tablist: 0, tab: 500 }
    vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (this: Element) {
      const left = rects[this.getAttribute('role') ?? ''] ?? 0
      return { left, width: left ? 100 : 300 } as DOMRect
    })
    chosen.value = 'one'
    mount(Page, { attachTo: document.body })
    await flushPromises()
    const list = document.querySelector('[role=tablist]')!
    // In the middle: 500 less half of what the tab leaves of the list.
    expect(list.scrollLeft).toBe(400)
    chosen.value = 'two'
    await flushPromises()
    expect(list.scrollLeft).toBe(800)
    vi.restoreAllMocks()
  })
})
