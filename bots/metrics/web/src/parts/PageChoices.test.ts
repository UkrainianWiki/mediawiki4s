import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { language, setLanguage } from '../i18n/messages'
import { allByRole, byRole, text } from '../testing/find'
import { setTheme, theme } from '../theme'
import PageChoices from './PageChoices.vue'

const root = document.documentElement

let choices: VueWrapper

/** Presses `key` where the focus is. */
async function press(key: string): Promise<void> {
  const at = document.activeElement!
  for (const type of ['keydown', 'keyup']) {
    at.dispatchEvent(new KeyboardEvent(type, { key, bubbles: true, cancelable: true }))
    await flushPromises()
  }
}

async function click(element: HTMLElement): Promise<void> {
  element.click()
  await flushPromises()
}

/** The languages of the menu: their names, how each is marked, and whether it is the present one. */
function items(): [string, string | null | undefined, string | null][] {
  return allByRole('menuitemradio').map((item) => [
    text(item),
    item.querySelector('[lang]')?.getAttribute('lang'),
    item.getAttribute('aria-checked')
  ])
}

/** The names of the themes' buttons, in their order, each with whether it is pressed. */
function pressed(): [string | null, string | null][] {
  return [...byRole('group').querySelectorAll('button')].map((button) => [
    button.getAttribute('aria-label'),
    button.getAttribute('aria-pressed')
  ])
}

beforeEach(() => {
  setLanguage('en')
  setTheme('system')
  choices = mount(PageChoices, { attachTo: document.body })
})

afterEach(() => choices.unmount())

describe('The language', () => {
  it('is a button named by what it is and the present language, in its tooltip too', async () => {
    const button = byRole('button', 'Language: English')
    expect(button.title).toBe('Language: English')
    expect(text(button)).toBe('')
    expect(button.getAttribute('aria-expanded')).toBe('false')
    setLanguage('uk')
    await flushPromises()
    expect(byRole('button', 'Мова: Українська').title).toBe('Мова: Українська')
  })

  it('has a menu of the languages by their own names, the present one selected', async () => {
    const button = byRole('button', 'Language: English')
    await click(button)
    expect(button.getAttribute('aria-expanded')).toBe('true')
    expect(byRole('menu').getAttribute('aria-labelledby')).toBe(button.id)
    expect(items()).toEqual([
      ['English', 'en', 'true'],
      ['Українська', 'uk', 'false']
    ])
  })

  it('is chosen by the pointer', async () => {
    await click(byRole('button', 'Language: English'))
    await click(byRole('menuitemradio', 'Українська'))
    expect(language.value).toBe('uk')
    expect(root.lang).toBe('uk')
    expect(byRole('button', 'Мова: Українська').getAttribute('aria-expanded')).toBe('false')
    expect(items().map(([, , isChosen]) => isChosen)).toEqual(['false', 'true'])
  })

  it('is chosen by the keyboard, which leaves the focus on the button', async () => {
    byRole('button', 'Language: English').focus()
    await press('Enter')
    await press('ArrowDown')
    expect(document.activeElement).toBe(byRole('menuitemradio', 'Українська'))
    await press('Enter')
    expect(root.lang).toBe('uk')
    expect(document.activeElement).toBe(byRole('button', 'Мова: Українська'))
  })

  it('stays when the menu is closed by Escape', async () => {
    byRole('button', 'Language: English').focus()
    await press('Enter')
    await press('ArrowDown')
    await press('Escape')
    expect(root.lang).toBe('en')
    expect(document.activeElement).toBe(byRole('button', 'Language: English'))
    expect(document.activeElement!.getAttribute('aria-expanded')).toBe('false')
  })
})

describe('The theme', () => {
  it('is a named group of three buttons, light, dark and the same as the system, one of them pressed', () => {
    expect(byRole('group').getAttribute('aria-label')).toBe('Theme')
    expect(pressed()).toEqual([
      ['Light', 'false'],
      ['Dark', 'false'],
      ['Same as the system', 'true']
    ])
  })

  it('has the names as tooltips too, in the language of the page', async () => {
    const tooltips = (): (string | undefined)[] =>
      [...byRole('group').querySelectorAll('button')].map(
        (button) => button.querySelector<HTMLElement>('[title]')?.title
      )
    expect(tooltips()).toEqual(['Light', 'Dark', 'Same as the system'])
    setLanguage('uk')
    await flushPromises()
    expect(byRole('group').getAttribute('aria-label')).toBe('Тема')
    expect(tooltips()).toEqual(['Світла', 'Темна', 'Як у системі'])
    expect(pressed().map(([name]) => name)).toEqual(tooltips())
  })

  it('shows the name of the button that the keyboard is at', async () => {
    const named = () => document.querySelector('.page-choices__name')?.textContent
    expect(named()).toBeUndefined()
    byRole('button', 'Light').focus()
    await flushPromises()
    expect(named()).toBe('Light')
    byRole('button', 'Language: English').focus()
    await flushPromises()
    expect(named()).toBe('Language: English')
    await press('Escape')
    expect(named()).toBeUndefined()
  })

  it('is chosen by the pointer', async () => {
    await click(byRole('button', 'Dark'))
    expect(root.dataset['theme']).toBe('dark')
    expect(pressed().map(([, isPressed]) => isPressed)).toEqual(['false', 'true', 'false'])
    await click(byRole('button', 'Light'))
    expect(root.dataset['theme']).toBe('light')
    expect(pressed().map(([, isPressed]) => isPressed)).toEqual(['true', 'false', 'false'])
    await click(byRole('button', 'Same as the system'))
    expect(root.dataset['theme']).toBeUndefined()
    expect(pressed().map(([, isPressed]) => isPressed)).toEqual(['false', 'false', 'true'])
  })

  it.each(['Enter', ' '])('is chosen by the keyboard: "%s"', async (key) => {
    byRole('button', 'Light').focus()
    await press('ArrowRight')
    expect(document.activeElement).toBe(byRole('button', 'Dark'))
    expect(theme.value).toBe('system')
    await press(key)
    expect(root.dataset['theme']).toBe('dark')
    expect(document.activeElement).toBe(byRole('button', 'Dark'))
  })

  it('stays when the pressed one is pressed again', async () => {
    await click(byRole('button', 'Dark'))
    const kept = vi.spyOn(document, 'cookie', 'set')
    await click(byRole('button', 'Dark'))
    expect(kept).not.toHaveBeenCalled()
    expect(root.dataset['theme']).toBe('dark')
    expect(pressed().map(([, isPressed]) => isPressed)).toEqual(['false', 'true', 'false'])
  })
})
