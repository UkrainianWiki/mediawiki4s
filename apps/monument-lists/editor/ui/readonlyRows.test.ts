import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import type { useList } from '../state/useList.ts'
import {
  closeEditors,
  listOf,
  openEditor,
  roomOf,
  row,
  rows
} from './testing.ts'

afterEach(closeEditors)

const text = listOf(row('01-001', 'Mill'), row('01-002', 'Church'))
const settle = async () => {
  for (let i = 0; i < 10; i++) {
    await new Promise(resolve => setTimeout(resolve))
    await flushPromises()
  }
}

/** An editor whose save got no answer, so that nothing can be changed. */
async function uncertain() {
  const opened = await openEditor(text)
  const { list } = opened.editor.vm as unknown as { list: ReturnType<typeof useList> }
  list.set(list.rows.value[0]!.key, 'name', 'Water mill')
  opened.wiki.edit = () => Promise.reject(new Error('timeout'))
  await list.save('s')
  await settle()
  return { ...opened, list }
}

describe('while the outcome of a save is not known', () => {
  test('the entries of a row’s menu are closed, and say why', async () => {
    const { editor } = await uncertain()
    await rows(editor)[1]!.find('.ml-rowmenu button').trigger('click')
    await settle()
    const entries = rows(editor)[1]!.findAll('.cdx-menu-item')
    expect(entries.length).toBeGreaterThan(3)
    for (const entry of entries) {
      expect(entry.attributes('aria-disabled')).toBe('true')
      expect(entry.text()).toContain('not known whether the page was saved')
    }
  })

  test('the phone’s buttons that add a row are closed, and say why', async () => {
    roomOf(300)
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(300)
    const { editor } = await uncertain()
    const add = editor.find('.ml-short__heading .ml-add')
    expect(add.attributes('disabled')).toBeDefined()
    expect(add.attributes('title')).toContain('not known whether the page was saved')
  })
})

describe('a row that is gone to', () => {
  async function added() {
    const scrolled: Element[] = []
    HTMLElement.prototype.scrollIntoView = function (this: Element) {
      scrolled.push(this)
    }
    const { editor } = await openEditor(text)
    const { list } = editor.vm as unknown as { list: ReturnType<typeof useList> }
    await rows(editor)[1]!.find('.ml-rowmenu button').trigger('click')
    await settle()
    await rows(editor)[1]!.findAll('.cdx-menu-item')[0]!.trigger('click')
    await settle()
    const cell = document.activeElement!
    const times = () => scrolled.filter(one => one === cell).length
    /** The row above takes more lines. */
    const grow = async () => {
      list.set(list.rows.value[0]!.key, 'name', 'A very long name '.repeat(30))
      await settle()
    }
    return { editor, times, grow }
  }

  test('is brought into sight again when rows above it grow', async () => {
    const { times, grow } = await added()
    const before = times()
    expect(before).toBeGreaterThan(0)
    await grow()
    expect(times()).toBeGreaterThan(before)
  })

  test('is left where it is once the person scrolls', async () => {
    const { times, grow } = await added()
    const before = times()
    window.dispatchEvent(new Event('wheel'))
    await grow()
    expect(times()).toBe(before)
  })
})

