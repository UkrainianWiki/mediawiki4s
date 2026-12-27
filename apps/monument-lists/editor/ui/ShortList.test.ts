import { nextTick } from 'vue'
import { afterEach, describe, expect, test, vi } from 'vitest'

import { closeEditors, listOf, openEditor, row } from './testing.ts'

afterEach(() => {
  closeEditors()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  document.documentElement.style.fontSize = ''
})

/** A room that the test can change, as a window or a column of a site does. */
function room(width: number): (width: number) => Promise<void> {
  let now = width
  vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockImplementation(() => now)
  vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockImplementation(() => now)
  return async next => {
    now = next
    window.dispatchEvent(new Event('resize'))
    await nextTick()
  }
}

const long = 'A very long name of a mill that stands by the river below the village'
const mills = () => listOf(row('01-001', long), row('01-001', 'Church'))

describe('the layout', () => {
  test('goes to the phone’s under 40 rem, and back only well above it', async () => {
    const resize = room(700)
    const { editor } = await openEditor(mills())
    const short = () => editor.find('.ml-short').exists()
    expect(short()).toBe(false)
    await resize(639)
    expect(short()).toBe(true)
    // A scrollbar that went gives the room back, and must not undo what its going did.
    await resize(660)
    expect(short()).toBe(true)
    await resize(672)
    expect(short()).toBe(false)
    await resize(650)
    expect(short()).toBe(false)
  })
})

describe('a short entry', () => {
  const height = (entry: { element: Element }): number =>
    parseFloat((entry.element as HTMLElement).style.height)

  test('is reckoned anew when the room changes', async () => {
    const resize = room(600)
    const { editor } = await openEditor(mills())
    const first = () => editor.find('.ml-short__entry')
    const wide = height(first())
    await resize(120)
    expect(height(first())).toBeGreaterThan(wide)
  })

  test('has room for all the lines of its warnings, however many', async () => {
    room(100)
    document.documentElement.style.fontSize = '32px'
    const { editor } = await openEditor(mills())
    const entry = editor.find('.ml-short__entry')
    // At this room a line of a warning holds two letters, so the warning takes ten lines of 1 rem.
    expect(height(entry)).toBeGreaterThan(14 * 32)
  })

  test('is described by its name and by what is wrong with it', async () => {
    room(360)
    const { editor } = await openEditor(mills())
    const open = editor.find('.ml-short__open')
    const described = open
      .attributes('aria-describedby')!
      .split(' ')
      .map(id => document.getElementById(id)!.textContent)
      .join(' ')
    expect(described).toContain(long)
    expect(described).toContain('Same id as row 2')
  })
})
