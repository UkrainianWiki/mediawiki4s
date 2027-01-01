import { flushPromises, type DOMWrapper, type VueWrapper } from '@vue/test-utils'
import { nextTick } from 'vue'

import type { useList } from '../state/useList.ts'
import type { MemoryWiki } from '../testing/memory.ts'
import type { Params } from '../wiki/api.ts'
import { config, listOf, openEditor, row } from './testing.ts'

// jsdom has no scrolling, which Codex's dialog asks of what it focuses.
Element.prototype.scrollIntoView = () => {}

export const text = listOf(row('01-001', 'Mill'), row('01-002', 'Church'))

export const settle = async () => {
  for (let i = 0; i < 6; i++) {
    await new Promise(resolve => setTimeout(resolve))
    await flushPromises()
  }
}

export const dialog = (): HTMLElement | null => document.querySelector('.ml-review')
export const shownText = (): string => dialog()?.textContent?.replace(/\s+/g, ' ') ?? ''
export const buttons = (): HTMLButtonElement[] => [...dialog()!.querySelectorAll('button')]
export const button = (label: string): HTMLButtonElement =>
  buttons().find(one => one.textContent!.trim() === label)!
export const press = async (label: string) => {
  button(label).click()
  await settle()
}
export const reviewButton = (editor: VueWrapper): DOMWrapper<HTMLButtonElement> =>
  editor.findAll('.ml-bar button').find(one => one.text() === 'Review') as DOMWrapper<HTMLButtonElement>

export async function opened(wikitext = text, wiki?: MemoryWiki, settings = config) {
  const all = await openEditor(wikitext, {
    ...(wiki && { wiki }),
    settings,
    language: 'en'
  })
  const { list } = all.editor.vm as unknown as { list: ReturnType<typeof useList> }
  const change = async (name = 'Water mill') => {
    list.set(list.rows.value[0]!.key, 'name', name)
    await nextTick()
  }
  const review = async () => {
    await reviewButton(all.editor).trigger('click')
    await settle()
  }
  return { ...all, list, change, review }
}

export const asked = (wiki: MemoryWiki, action: string): Params[] =>
  wiki.asked.filter(one => one.action === action)
