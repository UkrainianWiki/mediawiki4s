// What the shell around the editor gives it and hears of it: the row to open at, and a save.
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, test } from 'vitest'

import { opened, press } from './review.testing.ts'
import { closeEditors, focused, listOf, openEditor, roomOf, row, rows } from './testing.ts'

afterEach(closeEditors)

const settle = async (): Promise<void> => {
  await new Promise(resolve => setTimeout(resolve, 20))
  await flushPromises()
}
const wikitext = listOf(row('99-001', 'One'), row('99-002', 'Two'), row('99-002', 'Two again'), row('S/N', 'No id'))
const lineOfFocus = () => focused().closest<HTMLElement>('[data-key]')?.textContent

describe('opened at an id', () => {
  test('the editor goes to the first row with it', async () => {
    roomOf(1200)
    const { editor } = await openEditor(wikitext, { given: { openAt: '99-002' } })
    await settle()
    expect(lineOfFocus()).toContain('Two')
    expect(lineOfFocus()).not.toContain('again')
    expect(editor.find('.ml-told').exists()).toBe(false)
  })

  test('that has not the form of one the row is found too', async () => {
    roomOf(1200)
    await openEditor(wikitext, { given: { openAt: 'S/N' } })
    await settle()
    expect(lineOfFocus()).toContain('No id')
  })

  test('that no row has, it says so, and markup in it is text', async () => {
    const id = '<img src=x onerror=alert(1)>'
    const { editor } = await openEditor(wikitext, { given: { openAt: id } })
    await settle()
    expect(editor.find('.ml-told').text()).toBe(`No row has the id ${id}.`)
    expect(editor.find('img[src="x"]').exists()).toBe(false)
    expect(rows(editor)).toHaveLength(4)
  })

  test('nothing is told when the page could not be read', async () => {
    const { editor } = await openEditor(wikitext, { given: { openAt: '99-002', title: 'Missing' } })
    await settle()
    expect(editor.find('.ml-told').exists()).toBe(false)
  })
})

test('a save is told to the shell, and nothing before it', async () => {
  const { editor, change, review } = await opened()
  await change()
  await review()
  expect(editor.emitted('saved')).toBeUndefined()
  await press('Save')
  expect(editor.emitted('saved')).toEqual([[]])
})
