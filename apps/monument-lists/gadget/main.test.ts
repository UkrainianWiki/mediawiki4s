import { flushPromises } from '@vue/test-utils'
import * as codex from '@wikimedia/codex'
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import * as vue from 'vue'

import { configFor } from '../config/lists.ts'
import { memoryWiki } from '../editor/testing/memory.ts'
import { apisOf } from './api.ts'
import { goTo, lacking, open, type Needs } from './main.ts'
import type { Mw } from './mw.ts'
import { listPage, madeUpMw } from './testing.ts'

const config = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!
const templates = [`Шаблон:${config.templates.row[0]}`]
const pageName = 'Example:List of things'
const rowOf = (id: string, name: string) => `{{ВЛП-рядок\n| ID = ${id}\n| назва = ${name}\n}}\n`
const wikitext = `== A ==\n{{${config.templates.header[0]}}}\n${rowOf('99-999-0001', 'Mill')}${rowOf('99-999-0002', 'Church')}|}\n`

const settle = async (): Promise<void> => {
  for (let i = 0; i < 8; i++) {
    await new Promise(resolve => setTimeout(resolve))
    await flushPromises()
  }
}
const editor = () => document.querySelector<HTMLElement>('.ml-page .ml-editor')
const label = (text: string) =>
  document.querySelector<HTMLButtonElement>(`.ml-page button[aria-label="${text}"]`)!
const nothing: Needs = { vue: [], codex: {} }

/** A page of the wiki whose answers come from a list in memory. */
function pageOf(page = {}, asked: { id?: string } = {}, needs = nothing) {
  const wiki = memoryWiki({ [pageName]: wikitext })
  const made = madeUpMw({ ...page })
  // jQuery's promise settles with two arguments where it fails.
  const answering = (answer: Promise<unknown>) => ({
    then: (done: (value: unknown) => void, fail: (code: unknown, data?: unknown) => void) =>
      answer.then(done, ({ code }) =>
        code ? fail(code, { errors: [{ code, html: '' }] }) : fail('http', { textStatus: 'error' })
      )
  })
  made.mw.Api = class {
    get = (params: object) => answering(wiki.get(params as never))
    post = (params: object) => answering(wiki.post(params as never))
    postWithToken = (_: 'csrf', params: object) => answering(wiki.edit(params as never))
  }
  made.mw.ForeignApi = made.mw.Api as unknown as Mw['ForeignApi']
  const reload = vi.fn()
  let ended = false
  const over = open(made.mw, { templates, ...asked }, needs, reload).then(() => {
    ended = true
  })
  return { ...made, wiki, reload, over, ended: () => ended }
}

beforeEach(() => {
  document.body.innerHTML =
    '<div id="content"><a id="ca-monument-lists" href="#">Edit</a><p>The page</p></div>'
  vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
  Element.prototype.scrollIntoView = () => {}
  history.replaceState(null, '', '/wiki/List?a=b')
})
afterEach(async () => {
  label('Close')?.click()
  await settle()
  localStorage.clear()
  sessionStorage.clear()
})

describe('the editor over the page', () => {
  test('has the list, and the page comes back as it was', async () => {
    const button = document.querySelector<HTMLElement>('#ca-monument-lists')!
    button.focus()
    vi.spyOn(window, 'scrollY', 'get').mockReturnValue(340)
    const { ended, reload, told } = pageOf()
    await settle()
    expect(editor()!.textContent).toContain(pageName)
    expect(document.documentElement.classList.contains('ml-open')).toBe(true)
    expect(document.activeElement!.closest('.ml-page')).not.toBeNull()
    expect(ended()).toBe(false)

    label('Close').click()
    await settle()
    expect(ended()).toBe(true)
    expect(document.querySelector('.ml-page')).toBeNull()
    expect(document.documentElement.classList.contains('ml-open')).toBe(false)
    expect(document.body.textContent).toContain('The page')
    expect(window.scrollTo).toHaveBeenLastCalledWith(0, 340)
    expect(document.activeElement).toBe(button)
    expect([reload.mock.calls, told]).toEqual([[], []])
  })

  test('has its dialogs within itself, where its styles reach them', async () => {
    pageOf()
    await settle()
    const review = [...document.querySelectorAll('.ml-page .ml-ticked, .ml-page .ml-tick input')]
    ;(review[0] as HTMLInputElement).click()
    await settle()
    ;[...document.querySelectorAll<HTMLButtonElement>('.ml-ticked button')][0]!.click()
    await settle()
    expect(document.querySelector('.cdx-dialog')!.closest('.ml-page')).not.toBeNull()
  })

  test('goes to the row that is asked for', async () => {
    pageOf({}, { id: '99-999-0002' })
    await settle()
    expect(document.activeElement!.closest('[data-key]')!.textContent).toContain('0002')
  })

  test('goes to another row while it is open, and to the same one again', async () => {
    pageOf({}, { id: '99-999-0002' })
    await settle()
    const line = () => document.activeElement!.closest('[data-key]')?.textContent
    for (const id of ['99-999-0001', '99-999-0002', '99-999-0002']) {
      label('Close').focus()
      goTo(id)
      await settle()
      expect(line()).toContain(id)
    }
    goTo('99-999-0003')
    await settle()
    expect(editor()!.textContent).toContain('No row has the id 99-999-0003.')
    label('Close').click()
    await settle()
    expect(() => goTo('99-999-0001')).not.toThrow()
  })

  test('is in the language of the reader, or in English', async () => {
    pageOf({ wgUserLanguage: 'uk' })
    await settle()
    expect(editor()!.lang).toBe('uk')
    label('Закрити').click()
    await settle()
    pageOf({ wgUserLanguage: 'nl' })
    await settle()
    expect(label('Close')).not.toBeNull()
  })
})

const change = async () => {
  const box = document.querySelector<HTMLInputElement>('.ml-page [data-key] .ml-tick input')!
  box.click()
  await settle()
  const menu = document.querySelector<HTMLElement>('.ml-page [data-key] .cdx-menu-button button')!
  menu.click()
  await settle()
  const remove = [...document.querySelectorAll<HTMLElement>('.ml-page .cdx-menu-item')].find(
    item => /Remove/.test(item.textContent!)
  )!
  remove.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, button: 0 }))
  remove.click()
  await settle()
}
const pressed = async (text: string) => {
  ;[...document.querySelectorAll<HTMLButtonElement>('.ml-page button')]
    .find(one => one.textContent!.trim() === text)!
    .click()
  await settle()
}

describe('closing', () => {
  test('with changes not saved tells what the editor tells', async () => {
    const { told, reload } = pageOf()
    await settle()
    await change()
    label('Close').click()
    await settle()
    expect(told).toEqual(['The changes are kept in this browser.'])
    expect(reload).not.toHaveBeenCalled()
  })

  test('after a save reads the page anew, without the address that opened the editor', async () => {
    history.replaceState(null, '', '/wiki/List?a=b#monument-lists')
    const { reload } = pageOf()
    await settle()
    await change()
    await pressed('Review')
    await pressed('Save')
    expect(document.querySelector('.ml-page')!.textContent).toContain('The page is saved.')
    expect(reload).not.toHaveBeenCalled()
    await pressed('Close')
    if (editor()) label('Close').click()
    await settle()
    expect(reload).toHaveBeenCalledTimes(1)
    expect(location.pathname + location.search + location.hash).toBe('/wiki/List?a=b')
  })
})

test('changes made after a save are told once the page is there again', async () => {
  const { reload, told } = pageOf()
  await settle()
  await change()
  await pressed('Review')
  await pressed('Save')
  await pressed('Close')
  await change()
  label('Close').click()
  await settle()
  expect([reload.mock.calls.length, told]).toEqual([1, []])
  expect(sessionStorage.getItem('monument-lists-told')).toBe('The changes are kept in this browser.')
})

test('a save whose answer was lost has the page read anew too', async () => {
  const { reload, wiki } = pageOf()
  await settle()
  await change()
  await pressed('Review')
  wiki.edit = () => Promise.reject(new Error('timeout'))
  await pressed('Save')
  expect(reload).not.toHaveBeenCalled()
  await pressed('Cancel')
  if (editor()) label('Close').click()
  await settle()
  expect(reload).toHaveBeenCalledTimes(1)
})

test('within a frame of another site the editor does not open, whoever loaded it', async () => {
  vi.stubGlobal('self', {})
  const { mw } = madeUpMw({ wgServerName: 'uk.wikipedia.org' })
  const over = open(mw, { templates }, nothing)
  vi.unstubAllGlobals()
  await expect(over).rejects.toThrow(/frame/)
  await settle()
  expect(document.querySelector('.ml-page')).toBeNull()
})

describe('what the wiki lacks', () => {
  const needs: Needs = { vue: ['ref'], codex: { CdxButton: ['weight'], CdxSelect: ['selected'] } }

  test('is nothing with the packages that the editor is made with', () => {
    expect(lacking(vue, codex, needs)).toEqual([])
  })

  test('is named: a function, a component, a property', () => {
    const { CdxSelect } = codex
    const older = { CdxButton: { ...codex.CdxButton, props: { action: {} } }, CdxSelect }
    expect(lacking({}, older, needs)).toEqual(['ref', 'CdxButton.weight'])
    expect(lacking(vue, {}, needs)).toEqual(['CdxButton', 'CdxSelect'])
  })

  test('is named: an event that a component does not send, in either form of its list', () => {
    const asked: Needs = { vue: [], codex: { CdxDialog: ['@update:open', '@update:newValue'] } }
    const sends = (emits: unknown) => lacking(vue, { CdxDialog: { props: {}, emits } }, asked)
    expect(sends(['update:open', 'update:new-value'])).toEqual([])
    expect(sends({ 'update:open': null })).toEqual(['CdxDialog.@update:newValue'])
    expect(sends(undefined)).toEqual(['CdxDialog.@update:open', 'CdxDialog.@update:newValue'])
  })

  test('is told, and the editor does not open', async () => {
    const { told, ended } = pageOf({}, {}, { vue: ['fromTomorrow'], codex: {} })
    await settle()
    expect(told).toEqual([expect.stringContaining('lacks: fromTomorrow')])
    expect([ended(), editor()]).toEqual([true, null])
  })
})

test('an editor that cannot be made leaves the page as it was', async () => {
  const { mw } = madeUpMw()
  await expect(open(mw, { templates: ['Template:Other'] }, nothing)).rejects.toThrow()
  expect(document.documentElement.classList.contains('ml-open')).toBe(false)
  expect(document.querySelector('.ml-page')).toBeNull()
})

describe('the wikis', () => {
  const given = (page = {}): unknown[][] => {
    const { mw, apis } = madeUpMw(page)
    apisOf(mw)
    return apis
  }

  test('are the page\u2019s own, and Commons and Wikidata read without an account', () => {
    const tool = 'mediawiki4s-monument-lists (https://github.com/UkrainianWiki/mediawiki4s)'
    expect(given()).toEqual([
      [{ userAgent: tool }],
      ['https://commons.wikimedia.org/w/api.php', { userAgent: tool, anonymous: true }],
      ['https://www.wikidata.org/w/api.php', { userAgent: tool, anonymous: true }],
      // For the edits of photos, as the person.
      ['https://commons.wikimedia.org/w/api.php', { userAgent: tool }]
    ])
  })

  test('are asked for borders at the wikis\u2019 own map server', () => {
    expect(apisOf(madeUpMw().mw).borders).toBe('https://maps.wikimedia.org/geoshape')
    const places = { borders: 'http://localhost:8080/map' }
    expect(apisOf(madeUpMw({ monumentListsPlaces: places }).mw).borders).toBe(places.borders)
  })

  test('are a trial\u2019s where it names them', () => {
    const one = 'http://localhost:8080/api.php'
    const places = { wiki: listPage.wgServerName, commons: one, wikidata: one }
    expect(given({ monumentListsPlaces: places }).slice(1).map(([url]) => url)).toEqual([one, one, one])
  })

  test('answer with an error as the editor reads it', async () => {
    const { mw } = madeUpMw()
    mw.Api = class {
      get = () => ({
        then: (_: unknown, fail: (code: unknown, data: unknown) => void) =>
          fail('protectedpage', { errors: [{ code: 'protectedpage', html: '<b>No</b>' }] })
      })
      post = this.get
      postWithToken = this.get
    } as Mw['Api']
    await expect(apisOf(mw).list.edit({})).rejects.toMatchObject({
      name: 'WikiError',
      code: 'protectedpage',
      message: 'No'
    })
  })
})
