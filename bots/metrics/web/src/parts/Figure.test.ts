import { DOMWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { marks, type FigureData, type Mark } from '../api/types'
import { setLanguage } from '../i18n/messages'
import { allByRole, byRole, text } from '../testing/find'
import FigureText from './Figure.vue'

enableAutoUnmount(afterEach)

beforeEach(() => {
  setLanguage('en')
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe(): void {}
      unobserve(): void {}
      disconnect(): void {}
    }
  )
})

function shown(value: FigureData['value'], ...marks: Mark[]): string {
  const figure = { metric: 'files', value, marks }
  return text(mount(FigureText, { props: { figure }, attachTo: document.body }).element)
}

describe('A figure', () => {
  it('that is not known says so, and 0 is 0', () => {
    expect(shown(null)).toBe('not known')
    expect(shown(0)).toBe('0')
  })

  it('is written as the language of the page writes numbers', () => {
    expect(shown(1234567)).toBe('1,234,567')
    setLanguage('uk')
    expect(shown(1234567)).toBe('1 234 567')
  })

  it('beyond the numbers of JavaScript has all its digits', () => {
    expect(shown('9007199254740993')).toBe('9,007,199,254,740,993')
  })

  it('has a bound before it and the other marks after it', () => {
    expect(shown(40, 'incomplete', 'so-far', 'at-least')).toBe('at least 40 incomplete, so far')
    expect(shown(75, 'at-most', 'see-notes')).toBe('at most 75 see the notes')
    expect(shown(null, 'so-far')).toBe('not known, so far')
  })

  it('waits, or tells that something is still to come', async () => {
    expect(shown(null, 'incomplete', 'waiting')).toBe('waiting')
    expect(shown(null, 'incomplete')).toBe('not known, incomplete')
    expect(shown(40, 'incomplete', 'waiting', 'so-far')).toBe('40 incomplete, so far')
    allByRole('button', 'incomplete').at(-1)!.click()
    await flushPromises()
    expect(text(byRole('dialog', 'incomplete'))).toContain('not counted yet')
  })

  // What waits has no word of its own beside a number.
  const shownMarks = marks.filter((mark) => mark !== 'waiting')
  it.each([...shownMarks, undefined])('tells what its mark %s means, by keyboard', async (mark) => {
    shown(mark ? 40 : null, ...(mark ? [mark] : []))
    // A button of the browser, which Enter and the space bar press.
    const button = byRole('button')
    expect(button.tagName).toBe('BUTTON')
    expect(button.getAttribute('aria-expanded')).toBe('false')
    button.focus()
    button.click()
    await flushPromises()
    const meaning = byRole('dialog', text(button))
    expect(button.getAttribute('aria-expanded')).toBe('true')
    expect(text(meaning).length).toBeGreaterThan(text(button).length + 'Close'.length)
    expect(meaning.contains(document.activeElement)).toBe(true)

    await new DOMWrapper(document.body).trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(allByRole('dialog')).toEqual([])
    expect(document.activeElement).toBe(button)
  })
})
