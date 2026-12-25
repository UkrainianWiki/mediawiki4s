import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import App from './App.vue'
import project from './api/samples/project.json'
import { setLanguage } from './i18n/messages'

const fetched = vi.fn<typeof fetch>()
let page: VueWrapper

function answers(status: number, body: string, type: string): void {
  fetched.mockResolvedValue(new Response(body, { status, headers: { 'Content-Type': type } }))
}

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
  vi.stubGlobal('fetch', fetched)
  // Codex scrolls to the chosen tab, which jsdom cannot.
  Element.prototype.scrollBy = () => undefined
  answers(200, JSON.stringify(project), 'application/json')
})

afterEach(() => page.unmount())

describe('The page', () => {
  it('has the project\'s name as its heading and its title', async () => {
    answers(200, JSON.stringify({ ...project, name: '<i>2025</i>' }), 'application/json')
    await opened()
    expect(page.get('h1').text()).toBe('<i>2025</i>')
    expect(document.title).toBe('<i>2025</i>')
  })

  it('says that the bot is not running', async () => {
    fetched.mockRejectedValue(new TypeError('no connection'))
    await opened()
    expect(page.get('[role=alert]').text()).toContain('The bot is not running')
  })

  it('says why the project was not opened', async () => {
    answers(500, 'the bot could not answer this request', 'text/plain')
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
