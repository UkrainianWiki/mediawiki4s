import { flushPromises, mount, type DOMWrapper, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from './App.vue'
import project from './api/samples/project.json'
import { setLanguage } from './i18n/messages'
import { setTheme } from './theme'
import { FakeBot } from './testing/bot'

let bot: FakeBot
let page: VueWrapper

async function opened(): Promise<void> {
  page = mount(App, { attachTo: document.body })
  await flushPromises()
}

/** The name of the tab that is chosen. */
function chosen(): string {
  return page.get('[role=tab][aria-selected=true]').text()
}

/** The list of choices that has the name `name`. */
function list(name: string): Omit<DOMWrapper<Element>, 'exists'> {
  return page.get(`[role=combobox][aria-label="${name}"]`)
}

/** Chooses `item` in the list `name`. */
async function choose(name: string, item: string): Promise<void> {
  await list(name).trigger('click')
  const found = page.findAll('[role=option]').find((one) => one.text() === item)
  await found!.trigger('mousedown')
  await found!.trigger('click')
}

beforeEach(() => {
  history.replaceState(null, '', '#')
  setLanguage('en')
  setTheme('system')
  bot = new FakeBot()
  // So that the results open on 2025 too.
  bot.replies['GET api/project'] = () => [200, { ...project, reports: [] }]
  // Codex scrolls to the chosen tab, which jsdom cannot.
  Element.prototype.scrollBy = () => undefined
})

afterEach(() => page.unmount())

describe('The page', () => {
  it('has the project\'s name as its heading and its title', async () => {
    bot.replies['GET api/project'] = () => [200, { ...project, name: '<i>2025</i>' }]
    await opened()
    expect(page.get('h1').text()).toBe('<i>2025</i>')
    expect(document.title).toBe('<i>2025</i>')
  })

  it('says that the bot is not running', async () => {
    bot.running = false
    await opened()
    expect(page.get('[role=alert]').text()).toContain('The bot is not running')
  })

  it('says why the project was not opened', async () => {
    const why = 'the bot could not answer this request'
    bot.replies['GET api/project'] = () => [500, { why }]
    await opened()
    expect(page.get('[role=alert]').text()).toBe(
      'The project could not be opened: the bot could not answer this request'
    )
  })

  it('opens the tab of its address, else the first', async () => {
    await opened()
    expect(chosen()).toBe('Check and count')
    page.unmount()
    history.replaceState(null, '', '#nothing')
    await opened()
    expect(chosen()).toBe('Check and count')
    page.unmount()
    history.replaceState(null, '', '#results')
    await opened()
    expect(chosen()).toBe('Results')
  })

  it('keeps the chosen tab in its address, and follows the address', async () => {
    await opened()
    await page.findAll('[role=tab]')[1]!.trigger('click')
    expect(location.hash).toBe('#results')
    expect(chosen()).toBe('Results')
    location.hash = '#check'
    await vi.waitFor(() => expect(chosen()).toBe('Check and count'))
  })

  it('has the results of the year in their tab, with what leads there keeping the focus', async () => {
    await opened()
    expect(bot.count('GET api/reports/2025')).toBe(0)
    location.hash = '#results'
    await vi.waitFor(() => expect(page.text()).toContain('There is no report of 2025 yet.'))
    expect(document.activeElement).toBe(page.get('[role=tab][aria-selected=true]').element)
  })

  it('leads to the licences at its foot, also when no bot answers', async () => {
    bot.running = false
    await opened()
    const link = page.get('footer a')
    expect(link.text()).toBe('Licences of the software in this page')
    expect(link.attributes('href')).toBe('licences.txt')
  })

  it('changes its language by a list with a name', async () => {
    await opened()
    await choose('Language of the page', 'Українська')
    expect(chosen()).toBe('Перевірка й підрахунок')
  })

  it('changes its theme by a list with a name, whose words follow the language', async () => {
    await opened()
    expect(list('Theme of the page').text()).toBe('System')
    await choose('Theme of the page', 'Dark')
    expect(document.documentElement.dataset['theme']).toBe('dark')
    expect(list('Theme of the page').text()).toBe('Dark')
    await choose('Language of the page', 'Українська')
    expect(list('Тема сторінки').text()).toBe('Темна')
    await choose('Тема сторінки', 'Як у системі')
    expect(document.documentElement.dataset['theme']).toBeUndefined()
  })
})
