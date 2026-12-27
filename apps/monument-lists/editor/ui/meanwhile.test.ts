// What the person is told when the page is moved, deleted, protected or saved by others while they
// have changes on it, in the window of changes, on the list and in the window of clashes.
import type { VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import { WikiError } from '../wiki/api.ts'
import { asked, button, dialog, opened, press, settle, shownText, text } from './review.testing.ts'
import { closeEditors, listOf, openEditor, row, shut, title } from './testing.ts'

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
})

const moved = 'List of other things'
const link = (within: Element, words: string): HTMLAnchorElement =>
  [...within.querySelectorAll('a')].find(one => one.textContent!.trim() === words)!
const bar = (editor: VueWrapper): string => editor.find('.ml-editor').text().replace(/\s+/g, ' ')
const difference = 'See what was changed'

/** An editor with one change, whose window of changes is open. */
async function reviewed(wikitext?: string) {
  const all = await opened(wikitext)
  await all.change()
  await all.review()
  return all
}

describe('a page that was moved', () => {
  test('is not saved; the way to the new title is shown, in the window and on the list', async () => {
    const { editor, wiki, review } = await reviewed()
    wiki.move(title, moved)
    await press('Save')
    expect(asked(wiki, 'edit')).toEqual([])
    expect(shownText()).toContain(`The page was moved meanwhile, to “${moved}”.`)
    expect(shownText()).toContain('you will find them under the new title')
    const way = link(dialog()!, `Open “${moved}”`)
    expect(way.getAttribute('href')).toBe('/made-up/List of other things#monument-lists')
    expect(way.target).toBe('')
    expect(button('Save').disabled).toBe(true)
    await press('Cancel')
    expect(bar(editor)).toContain('The page was moved meanwhile')
    await review()

    shut(editor)
    const there = await openEditor('', { wiki, given: { title: moved } })
    expect(there.editor.find('.ml-bar__changes').text()).toBe('1 change')
  })

  test('is told at once where it is moved as the editor is opened', async () => {
    const { wiki, editor: first } = await openEditor(text)
    shut(first)
    wiki.move(title, moved, false)
    const { editor } = await openEditor('', { wiki, given: { page: 101 } })
    expect(bar(editor)).toContain(`to “${moved}”`)
    expect(bar(editor)).not.toContain('could not be read')
  })
})

test('a page moved to where no editor opens says so, and leaves the changes to be copied', async () => {
  const { editor, wiki } = await reviewed()
  const there = 'User:ExampleUser/List'
  wiki.move(title, there)
  await press('Save')
  expect(shownText()).toContain(`to “${there}”. This editor does not open under the new title.`)
  expect(shownText()).toContain('copy your changes in the window of changes')
  expect(shownText()).not.toContain('you will find them')
  expect(dialog()!.querySelector<HTMLTextAreaElement>('.ml-as-text textarea')!.value).toContain(
    'Water mill'
  )
  expect(link(dialog()!, `Open “${there}”`).getAttribute('href')).toBe(`/made-up/${there}`)

  shut(editor)
  const { editor: again } = await openEditor('', { wiki, given: { page: 101 } })
  expect(bar(again)).toContain('This editor does not open under the new title.')
  expect(bar(again)).not.toContain('in the window of changes')
  expect(again.find('.ml-unapplied').text()).toContain('Water mill')
})

test('the first opening of a page that was deleted offers what is kept as text', async () => {
  const { editor, wiki } = await reviewed()
  shut(editor)
  wiki.remove(title)
  const { editor: again } = await openEditor('', { wiki, given: { page: 101 } })
  expect(bar(again)).toContain('Your changes are kept in this browser.')
  expect(again.find('.ml-unapplied').text()).toContain('“Mill” → “Water mill”')
})

describe('a wikitext that is written for a broken row', () => {
  const broken = listOf(
    row('01-001', 'Mill').replace('}}\n', '| stray\n}}\n'),
    row('01-002', 'Church')
  )
  const area = (editor: VueWrapper) => editor.find<HTMLTextAreaElement>('.ml-broken textarea')

  async function written() {
    const all = await opened(broken)
    const { editor } = all
    await editor.find('.ml-broken .ml-quickfix button').trigger('click')
    await settle()
    await editor
      .findAll('.cdx-menu-item')
      .find(one => one.text().startsWith('Fix by hand'))!
      .trigger('click')
    await settle()
    await area(editor).setValue(`${area(editor).element.value}\nearly words`)
    return all
  }
  const apply = (editor: VueWrapper) =>
    editor.findAll('.ml-broken button').find(one => one.text() === 'Apply')!

  test('takes no more once the page has another title', async () => {
    const { editor, wiki, list } = await written()
    list.set(list.rows.value[1]!.key, 'name', 'Chapel')
    expect(area(editor).element.readOnly).toBe(false)
    wiki.move(title, moved)
    await list.save('s')
    await settle()
    expect(area(editor).element.readOnly).toBe(true)
    expect(area(editor).element.value).toContain('early words')
    expect(apply(editor).attributes('disabled')).toBeDefined()
  })

  test('is among the changes as text, as are those that wait for an answer', async () => {
    const { wiki, list, review } = await written()
    list.set(list.rows.value[1]!.key, 'name', 'Chapel')
    wiki.change(title, all => all.replace('Church', 'Cathedral'))
    await list.reload()
    expect(list.conflicts.value).toHaveLength(1)
    wiki.allow(title, false)
    await list.reload()
    await review()
    const box = dialog()!.querySelector<HTMLTextAreaElement>('.ml-as-text textarea')!
    expect(box.value).toContain('01-002 · Church\nName: Church → Chapel')
    expect(box.value).toContain('early words')
  })
})

test('a page that was deleted: the changes are kept, and it can be tried again', async () => {
  const { wiki } = await reviewed()
  wiki.remove(title)
  await press('Save')
  expect(shownText()).toContain('The page was deleted meanwhile. Nothing was saved.')
  expect(shownText()).toContain('Your changes are kept in this browser.')
  expect(dialog()!.querySelector('.ml-as-text textarea')).not.toBeNull()
  // The wiki compares nothing with a page that is gone, and nobody is to read that it can be saved.
  expect(dialog()!.querySelector('.ml-review__diff')).toBeNull()
  expect(button('Save').disabled).toBe(false)
})

test('a page that was made a redirect by hand', async () => {
  const { wiki } = await reviewed()
  wiki.change(title, () => '#REDIRECT [[Other]]')
  await press('Save')
  expect(shownText()).toContain('The page is a redirect now and holds no list any more.')
  expect(asked(wiki, 'edit')).toEqual([])
})

test('a page that was deleted and made anew is told as such', async () => {
  const { wiki } = await reviewed()
  wiki.remake(title, text)
  await press('Save')
  expect(shownText()).toContain('deleted meanwhile and made anew: ExampleOther.')
  expect(link(dialog()!, difference)).toBeUndefined()
})

describe('a page that was protected', () => {
  test('is told as such, with the changes as text to copy', async () => {
    const { editor, wiki } = await reviewed()
    wiki.allow(title, false)
    await press('Save')
    expect(shownText()).toContain('The page is protected now')
    const box = dialog()!.querySelector<HTMLTextAreaElement>('.ml-as-text textarea')!
    expect(box.value).toBe('01-001 · Water mill\nName: Mill → Water mill')
    const copied = vi.fn(async () => {})
    vi.stubGlobal('navigator', { clipboard: { writeText: copied } })
    await press('Copy')
    expect(copied).toHaveBeenCalledWith(box.value)
    vi.unstubAllGlobals()
    // The wiki decides: the protection may be gone by now.
    expect(button('Save').disabled).toBe(false)
    await press('Save')
    expect(shownText()).toContain('The wiki refused the edit: This page has been protected.')
    expect(dialog()!.querySelector('.ml-as-text textarea')).not.toBeNull()
    expect(bar(editor)).toContain('The page is protected now')
  })
})

test.each([
  ['the account’s own limit', 'You’ve exceeded your rate limit.', 'too often in a short time'],
  ['a wiki that is busy', '', 'The wiki is too busy']
])('a save refused for %s', async (_, words, told) => {
  const { wiki } = await reviewed()
  wiki.edit = () => Promise.reject(new WikiError('ratelimited', words))
  await press('Save')
  expect(shownText()).toContain(told)
  expect(dialog()!.querySelector('.ml-as-text')).toBeNull()
})

test('who saved meanwhile is not told in a window that was opened since', async () => {
  const { wiki, change, review } = await reviewed()
  const [edit, get] = [wiki.edit.bind(wiki), wiki.get.bind(wiki)]
  let user = 'ExampleFirst'
  wiki.edit = params => {
    wiki.change(title, all => `${all}<!-- -->\n`, { user, comment: '' })
    return edit(params)
  }
  const answers: (() => void)[] = []
  wiki.get = async params => {
    if (params.rvdir === 'newer') await new Promise<void>(resolve => answers.push(resolve))
    return get(params)
  }
  await press('Save')
  await press('Close')
  await change('Windmill')
  await review()
  answers.shift()!()
  await settle()
  user = 'ExampleSecond'
  await press('Save')
  expect(shownText()).toContain('the wiki merged')
  expect(shownText()).not.toContain('ExampleFirst')
  answers.shift()!()
  await settle()
  expect(shownText()).toContain('ExampleSecond')
})

describe('others who saved the page', () => {
  const by = (user?: string) => ({ user, comment: '' })
  const noted = (wiki: Awaited<ReturnType<typeof opened>>['wiki'], ...users: (string | undefined)[]) =>
    users.forEach((user, at) => wiki.change(title, all => `${all}<!-- ${at} -->\n`, by(user)))

  test('are named, with the difference between the two revisions in a new tab', async () => {
    const { editor, wiki } = await reviewed()
    const from = editor.findComponent({ name: 'ReviewDialog' }).props('list').revision.value.id
    noted(wiki, 'ExampleOther')
    await press('Save')
    expect(shownText()).toContain('The page was changed meanwhile: ExampleOther.')
    expect(shownText()).toContain('Nothing was overwritten')
    expect([...dialog()!.querySelectorAll('bdi')].map(one => one.textContent)).toEqual([
      'ExampleOther'
    ])
    const { href, target } = link(dialog()!, difference)
    expect(href).toMatch(new RegExp(`/made-up/Special:Diff/${from}/\\d+$`))
    expect(target).toBe('_blank')
    expect(dialog()!.querySelector('[role="status"]')!.textContent).toContain('ExampleOther')
  })

  test.each([
    [['ExampleB', 'ExampleC', 'ExampleB'], 'ExampleB, ExampleC.'],
    [['A', 'B', 'C', 'D', 'E'], 'A, B, C and 2 others.'],
    [['ExampleB', 'ExampleUser'], 'you (in another tab or on the page itself), ExampleB.'],
    [[undefined], 'an account whose name is hidden.'],
    [['192.0.2.7', '~2026-101'], '192.0.2.7, ~2026-101.']
  ])('%s', async (users, words) => {
    const { wiki } = await reviewed()
    noted(wiki, ...users)
    await press('Save')
    expect(shownText()).toContain(`The page was changed meanwhile: ${words}`)
  })

  test('are too many to be counted', async () => {
    const { wiki } = await reviewed()
    wiki.listed = 3
    noted(wiki, 'A', 'B', 'C', 'D')
    await press('Save')
    expect(shownText()).toContain('The page was changed meanwhile: A, B and others.')
  })

  test('are told on the list until that is dismissed, and as it is opened again', async () => {
    const { editor, wiki, review } = await reviewed()
    noted(wiki, 'ExampleOther')
    await press('Save')
    await press('Cancel')
    const note = () => editor.find('.ml-meanwhile')
    expect(note().text()).toContain('ExampleOther')
    await note().find('button').trigger('click')
    await settle()
    expect(note().exists()).toBe(false)
    await review()
    await press('Cancel')

    shut(editor)
    noted(wiki, 'ExampleThird')
    const again = await openEditor('', { wiki })
    expect(again.editor.find('.ml-meanwhile').text()).toContain('ExampleThird')
  })

  test('are named where a change clashes with theirs', async () => {
    const { editor, wiki } = await reviewed()
    wiki.change(title, all => all.replace('Mill', 'Windmill'), by('ExampleOther'))
    await press('Save')
    await press('Settle them')
    const clashes = document.querySelector('.ml-conflicts')!
    expect(clashes.textContent).toContain('The page was changed meanwhile: ExampleOther.')
    expect(link(clashes, difference)).toBeDefined()
    expect(editor.exists()).toBe(true)
  })

  test('whose edit the wiki merged with the one saved are named too', async () => {
    const { wiki } = await reviewed()
    const edit = wiki.edit.bind(wiki)
    wiki.edit = params => {
      noted(wiki, 'ExampleOther')
      return edit(params)
    }
    await press('Save')
    expect(shownText()).toContain('The page was changed meanwhile: ExampleOther.')
    expect(shownText()).toContain('the wiki merged the changes')
  })
})

test('what another tab has saved since is not offered once the person comes back', async () => {
  // With more than a name in its row, so that the row is known again.
  const full = listOf(row('01-001', 'Mill', { note: 'By the river' }), row('01-002', 'Church'))
  const one = await opened(full)
  const two = await opened('', one.wiki)
  one.list.set(one.list.rows.value[0]!.key, 'name', 'Water mill')
  two.list.set(two.list.rows.value[1]!.key, 'name', 'Cathedral')
  await settle()
  expect(bar(two.editor)).toContain('other unsaved changes of this list too')
  one.wiki.change(title, all => all.replace('Mill', 'Water mill'))
  window.dispatchEvent(new Event('focus'))
  await settle()
  expect(bar(two.editor)).not.toContain('other unsaved changes of this list too')
})
