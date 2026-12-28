import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { memoryWiki } from '../testing/memory.ts'
import { WikiError, type Params } from '../wiki/api.ts'
import { closeEditors, config, listOf, row, rows, title } from './testing.ts'
import {
  asked, button, dialog, opened, press, reviewButton, settle, shownText, text
} from './review.testing.ts'

afterEach(closeEditors)

describe('the window of the changes', () => {
  test('tells that a long summary is cut, though a character was not parted to fill it', async () => {
    const { change, review } = await opened(text, undefined, { ...config, summaryTag: '#tag' })
    await change()
    await review()
    const input = dialog()!.querySelector<HTMLTextAreaElement>('.ml-review__summary textarea')!
    input.value = '👨\u200d👩\u200d👧'.repeat(200)
    input.dispatchEvent(new Event('input'))
    await settle()
    expect(dialog()!.querySelector('.ml-review__cut')).not.toBeNull()
  })

  test('is offered once there is a change, and lists it', async () => {
    const { editor, change, review } = await opened()
    expect(reviewButton(editor).attributes('disabled')).toBeDefined()
    await change()
    await review()
    expect(shownText()).toContain('01-001 · Water mill')
    expect(shownText()).toContain('Mill → Water mill')
  })

  test('asks the wiki for the difference and shows it, with its changed parts', async () => {
    const { wiki, change, review } = await opened()
    await change()
    await review()
    expect(asked(wiki, 'compare')).toHaveLength(1)
    expect(dialog()!.querySelector('.ml-review__line--added')!.textContent).toContain('Water mill')
    expect(dialog()!.querySelector('.ml-review__line--added mark')).not.toBeNull()
  })

  test('works with the difference off, and remembers that', async () => {
    const first = await opened()
    await first.change()
    await first.review()
    const toggle = dialog()!.querySelector<HTMLInputElement>('.ml-review__switch input')!
    toggle.click()
    await settle()
    expect(dialog()!.querySelector('.ml-review__lines')).toBeNull()
    expect(button('Save').disabled).toBe(false)
    await press('Cancel')
    const before = asked(first.wiki, 'compare').length
    await first.review()
    expect(asked(first.wiki, 'compare')).toHaveLength(before)
    expect(dialog()!.querySelector<HTMLInputElement>('.ml-review__switch input')!.checked).toBe(false)
  })

  test('shows no button to close it while it saves', async () => {
    const wiki = memoryWiki({ [title]: text })
    const { change, review } = await opened(text, wiki)
    await change()
    await review()
    // Codex keeps the button and hides it by this class.
    const hidden = () =>
      dialog()!.querySelector('header')!.classList.contains('cdx-dialog__header--no-close-button')
    expect(hidden()).toBe(false)
    wiki.edit = () => new Promise(() => {})
    await press('Save')
    expect(hidden()).toBe(true)
  })

  test('opens for an empty new row alone, with nothing to save', async () => {
    const { list, review } = await opened()
    list.add(list.rows.value[0]!.key, 0)
    await settle()
    await review()
    expect(shownText()).toContain('1 new row is empty and will not be saved.')
    expect(button('Save').disabled).toBe(true)
    await press('Go to the row')
    expect(dialog()).toBeNull()
  })

  test('tells of a new row with nothing in it, and leads to it', async () => {
    const { list, change, review, editor } = await opened()
    await change()
    const made = list.add(list.rows.value[0]!.key, 0)!
    await review()
    expect(shownText()).toContain('1 new row is empty and will not be saved.')
    expect(shownText()).toContain('row 2')
    expect(shownText()).not.toContain('a row without id and name')
    expect(shownText()).not.toContain('warning')
    expect(button('Save').disabled).toBe(false)
    list.set(made, 'name', 'Barn')
    await settle()
    expect(shownText()).not.toContain('will not be saved')
    list.set(made, 'name', '')
    await settle()
    await press('Go to the row')
    expect(dialog()).toBeNull()
    expect(editor.find(`[data-key="${made}"]`).exists()).toBe(true)
  })

  test('works while the difference is awaited, and when it fails', async () => {
    const wiki = memoryWiki({ [title]: text })
    let fail!: () => void
    wiki.post = () =>
      new Promise((_, reject) => (fail = () => reject(new Error('no answer'))))
    const { change, review } = await opened(text, wiki)
    await change()
    await review()
    expect(shownText()).toContain('Asking the wiki for the difference')
    expect(button('Save').disabled).toBe(false)
    fail()
    await settle()
    expect(shownText()).toContain('could not be had')
    expect(button('Save').disabled).toBe(false)
  })

  test('saves the text shown, with the summary and what is added to it, once', async () => {
    const settings = { ...config, summaryTag: '#tag' }
    const { wiki, change, review, list } = await opened(text, undefined, settings)
    const sent: Params[] = []
    const edit = wiki.edit.bind(wiki)
    wiki.edit = params => (sent.push(params), edit(params))
    await change()
    await review()
    expect(shownText()).toContain('This is added to the summary: #tag')
    const meant = list.diff()
    button('Save').click()
    button('Save').click()
    await settle()
    expect(sent).toHaveLength(1)
    expect(sent[0]).toMatchObject({
      text: meant,
      summary: 'Name: 1 #tag',
      assertuser: 'ExampleUser'
    })
    expect(shownText()).toContain('The page is saved.')
    expect(dialog()!.querySelector('a')!.getAttribute('href')).toMatch(/^\/made-up\/Special:Diff\/\d+$/)
    expect(shownText()).toContain('Mill → Water mill')
    expect(button('Save')).toBeUndefined()
    // The pressed button is gone: the focus is on what came of it.
    expect(document.activeElement).toBe(dialog()!.querySelector('.ml-review__outcomes'))
  })

  test('sends what the person typed as the summary', async () => {
    const { wiki, change, review } = await opened()
    const sent: Params[] = []
    wiki.edit = async params => (sent.push(params), { edit: { result: 'Success', newrevid: 99 } })
    await change()
    await review()
    const input = dialog()!.querySelector<HTMLTextAreaElement>('.ml-review__summary textarea')!
    expect(input.value).toBe('Name: 1')
    input.value = 'my words'
    input.dispatchEvent(new Event('input'))
    await press('Save')
    expect(sent[0]).toMatchObject({ summary: 'my words' })
  })

  test('cannot be closed while the save is on its way', async () => {
    const { wiki, change, review } = await opened()
    wiki.edit = () => new Promise(() => {})
    await change()
    await review()
    await press('Save')
    expect(button('Cancel').disabled).toBe(true)
    dialog()!.dispatchEvent(new KeyboardEvent('keyup', { key: 'Escape', bubbles: true }))
    await settle()
    expect(dialog()).not.toBeNull()
    expect(shownText()).toContain('Saving…')
  })

  test('sends nothing when the page was read anew meanwhile, and says so', async () => {
    const { wiki, change, review, list } = await opened()
    await change()
    await review()
    wiki.change(title, old => old.replace('Church', 'Chapel'))
    await list.reload()
    await settle()
    expect(shownText()).toContain('Nothing was sent: check what is listed now.')
    expect(asked(wiki, 'edit')).toHaveLength(0)
  })

  test('tells of an edit made meanwhile, and overwrites nothing', async () => {
    const { wiki, change, review } = await opened()
    const sent: Params[] = []
    wiki.edit = async params => (sent.push(params), {})
    await change()
    await review()
    wiki.change(title, old => old.replace('Church', 'Chapel'))
    await press('Save')
    expect(shownText()).toContain('The page was changed meanwhile: ExampleOther.')
    expect(dialog()!.querySelector('[role="status"]')!.textContent).toContain('changed meanwhile: ExampleOther')
    expect(sent).toEqual([])
    // The window goes on with the page as it is now, its difference too.
    expect(dialog()!.querySelector('.ml-review__lines')).not.toBeNull()
    expect(shownText()).not.toContain('Asking the wiki')
  })

  test('says so when the save that got no answer had not arrived', async () => {
    const { wiki, change, review } = await opened()
    wiki.edit = () => Promise.reject(new Error('timeout'))
    await change()
    await review()
    await press('Save')
    await press('Read the page again')
    expect(shownText()).toContain('the save had not arrived')
    expect(document.activeElement).toBe(dialog()!.querySelector('.ml-review__outcomes'))
    expect(button('Save').disabled).toBe(false)
  })

  test('names a conflict with a way to its row, and switches saving off', async () => {
    const { wiki, change, review, list, editor } = await opened()
    await change()
    wiki.change(title, old => old.replace('Mill', 'Windmill'))
    await list.reload()
    await review()
    expect(shownText()).toContain('conflicts with the page')
    expect(button('Save').disabled).toBe(true)
    await press('Go to the row')
    expect(rows(editor)[0]!.element.contains(document.activeElement)).toBe(true)
  })

  test('names the row of a conflict as the list of changes does', async () => {
    const linked = listOf(row('01-001', '[[Mill]]<ref>note</ref>'), row('01-002', 'Church'))
    const { wiki, change, review, list } = await opened(linked)
    await change()
    wiki.change(title, old => old.replace('[[Mill]]', '[[Windmill]]'))
    await list.reload()
    await review()
    const named = dialog()!.querySelector('.ml-review__conflicts li')!.textContent
    expect(named).toContain('01-001 · Mill')
    expect(named).not.toContain('[[')
  })

  test.each([
    ['assertnameduserfailed', 'You are logged out'],
    ['blocked', 'Your account is blocked'],
    ['abusefilter-disallowed', 'The wiki refused the edit']
  ])('tells a refusal (%s) with the wiki’s message as text', async (code, words) => {
    const { wiki, change, review } = await opened()
    wiki.edit = () => Promise.reject(new WikiError(code, '<b>no</b>'))
    await change()
    await review()
    await press('Save')
    expect(shownText()).toContain(words)
    expect(shownText()).toContain('<b>no</b>')
    expect(dialog()!.querySelector('.ml-review__outcome b')).toBeNull()
    // Who is logged in is worth asking again only where that is what was refused.
    expect(button('Check again') !== undefined).toBe(code !== 'abusefilter-disallowed')
  })

  test('after no answer offers no save, only to look first', async () => {
    const { wiki, change, review } = await opened()
    const sent: Params[] = []
    wiki.edit = params => (sent.push(params), Promise.reject(new Error('timeout')))
    await change()
    await review()
    await press('Save')
    expect(shownText()).toContain('No answer told whether the page was saved')
    expect(button('Save')).toBeUndefined()
    expect(sent).toHaveLength(1)
    wiki.change(title, () => String(sent[0]!.text))
    await press('Read the page again')
    expect(shownText()).toContain('The page is saved.')
    // What was saved stays listed.
    expect(shownText()).toContain('Mill → Water mill')
    expect(sent).toHaveLength(1)
  })

  test('switches saving off for who is not logged in, until they are', async () => {
    const wiki = memoryWiki({ [title]: text })
    const get = wiki.get.bind(wiki)
    let anon = true
    wiki.get = params =>
      params.meta === 'userinfo' && anon
        ? Promise.resolve({ query: { userinfo: { name: '192.0.2.1', anon: true } } })
        : get(params)
    const { change, review } = await opened(text, wiki)
    await change()
    await review()
    expect(button('Save').disabled).toBe(true)
    anon = false
    await press('Check again')
    expect(button('Save').disabled).toBe(false)
  })

  test('names a stopping finding with a way to its row, and switches saving off', async () => {
    const { editor, list, review } = await opened()
    list.set(list.rows.value[1]!.key, 'name', 'a|b')
    await nextTick()
    await review()
    expect(button('Save').disabled).toBe(true)
    expect(shownText()).toContain('Saving is off')
    // The message names the value it is about, as at the cell.
    expect(dialog()!.querySelector('.ml-review__stops')!.textContent).toContain('a|b')
    await press('Go to the row')
    expect(dialog()).toBeNull()
    expect(rows(editor)[1]!.element.contains(document.activeElement)).toBe(true)
  })

  test('lists an unfinished wikitext with a way back, and saves without it', async () => {
    const { wiki, change, review, editor } = await opened()
    const sent: Params[] = []
    const edit = wiki.edit.bind(wiki)
    wiki.edit = params => (sent.push(params), edit(params))
    await change()
    const key = Number(rows(editor)[1]!.attributes('data-key'))
    const { setDraft } = editor.vm as unknown as {
      setDraft: (key: number, draft: { from: string; text: string }) => void
    }
    setDraft(key, { from: '{{Row}}', text: '{{Row|x}}' })
    await review()
    expect(shownText()).toContain('1 wikitext is not applied')
    expect(button('Save').disabled).toBe(false)
    await press('Save')
    expect(sent).toHaveLength(1)
    expect(String(sent[0]!.text)).not.toContain('{{Row|x}}')
    expect(shownText()).toContain('The page is saved.')
  })

  test('keeps the focus: into the window, and back to its button', async () => {
    const { editor, change, review } = await opened()
    await change()
    const opener = reviewButton(editor).element
    opener.focus()
    await review()
    // At its top, so that the window is not opened scrolled down to its first control.
    expect(document.activeElement).toBe(dialog()!.querySelector('.ml-review__count'))
    expect(document.activeElement!.textContent!.trim()).toBe('1 change')
    await press('Cancel')
    await vi.waitFor(() => expect(document.activeElement).toBe(opener))
  })
})

describe('closing the editor', () => {
  test('with changes says once that they are kept, without a question', async () => {
    const { editor, change } = await opened()
    await change()
    await editor.find('.ml-bar button[aria-label="Close"]').trigger('click')
    expect(editor.emitted('close')).toEqual([['The changes are kept in this browser.']])
  })

  test('without changes says nothing', async () => {
    const { editor } = await opened()
    await editor.find('.ml-bar button[aria-label="Close"]').trigger('click')
    expect(editor.emitted('close')).toEqual([[undefined]])
  })

  test('asks first where the changes cannot be kept', async () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('full')
    })
    const { editor, change } = await opened()
    await change()
    await editor.find('.ml-bar button[aria-label="Close"]').trigger('click')
    await settle()
    expect(editor.emitted('close')).toBeUndefined()
    expect(document.body.textContent).toContain('Close and lose them?')
    const event = new Event('beforeunload', { cancelable: true })
    // A text in browsers, where Chrome before 119 asks by it alone; jsdom has the old property.
    Object.defineProperty(event, 'returnValue', { value: '', writable: true })
    window.dispatchEvent(event)
    expect(event.defaultPrevented).toBe(true)
    expect(event.returnValue).toBeTruthy()
    ;[...document.querySelectorAll('button')]
      .find(one => one.textContent!.trim() === 'Close and lose')!
      .click()
    await settle()
    expect(editor.emitted('close')).toHaveLength(1)
    vi.restoreAllMocks()
  })
})
