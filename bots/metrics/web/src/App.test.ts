import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from './App.vue'
import project from './api/samples/project.json'
import { setLanguage } from './i18n/messages'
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

beforeEach(() => {
  history.replaceState(null, '', '#')
  setLanguage('en')
  bot = new FakeBot()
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

  it('says in the tab of results where a report is', async () => {
    history.replaceState(null, '', '#results')
    await opened()
    const panel = page.get('[role=tabpanel]:not([aria-hidden=true])')
    expect(panel.get('p').text()).toContain('in the folder report-{year}.')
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
    const list = page.get('[role=combobox]')
    expect(list.attributes('aria-label')).toBe('Language of the page')
    await list.trigger('click')
    const ukrainian = page.findAll('[role=option]').find((one) => one.text() === 'Українська')
    await ukrainian!.trigger('mousedown')
    await ukrainian!.trigger('click')
    expect(chosen()).toBe('Перевірка й підрахунок')
  })
})
