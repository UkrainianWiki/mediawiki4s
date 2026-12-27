// A save whose answer was lost: whether it arrived, had not, or cannot be told, and what the
// window and the editor behind it say and allow.
import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import type { useList } from '../state/useList.ts'
import type { MemoryWiki } from '../testing/memory.ts'
import { WikiError, type Params } from '../wiki/api.ts'
import { button, dialog, opened, press, settle, shownText } from './review.testing.ts'
import { closeEditors, title } from './testing.ts'

afterEach(() => {
  vi.useRealTimers()
  closeEditors()
})

/** The answer of the next save is lost; the wiki may store `store` of what was sent, or nothing. */
function lose(wiki: MemoryWiki, store: ((text: string) => string) | 'nothing' = text => text) {
  const edit = wiki.edit.bind(wiki)
  const sent: Params[] = []
  let late: (() => Promise<unknown>) | undefined
  wiki.edit = async params => {
    sent.push(params)
    if (store !== 'nothing') await edit({ ...params, text: store(String(params.text)) })
    else late = () => edit(params)
    throw new Error('timeout')
  }
  return {
    sent,
    /** The wiki answers again. */
    heal: () => (wiki.edit = params => (sent.push(params), edit(params))),
    /** What was not stored arrives after all. */
    arrive: () => late!()
  }
}

const times = (wikitext: string, what: string): number => wikitext.split(what).length - 1
async function pageNow(wiki: MemoryWiki): Promise<string> {
  const asked = { action: 'query', prop: 'revisions', titles: title, rvprop: 'ids|content' }
  const answer: any = await wiki.get(asked)
  return answer.query.pages[0].revisions[0].slots.main.content
}

async function newRow(list: ReturnType<typeof useList>, name = 'Bridge') {
  const key = list.addAtEnd(0)!
  list.setValues(key, [['ID', '01-003'], ['name', name]])
  await nextTick()
}

/** A save of a new row is sent and its answer lost, then the page is read again. */
async function lostSave(store?: Parameters<typeof lose>[1], name?: string) {
  const all = await opened()
  await newRow(all.list, name)
  await all.review()
  const lost = lose(all.wiki, store)
  await press('Save')
  return { ...all, lost }
}
const readAgain = () => press('Read the page again')
const rowsOn = async (wiki: MemoryWiki) => times(await pageNow(wiki), '01-003')
const save = () => button('Save')
const tick = async () => {
  dialog()!.querySelector<HTMLInputElement>('.ml-review__looked input')!.click()
  await settle()
}
const others = (wiki: MemoryWiki, n: number) => {
  for (let i = 0; i < n; i++) wiki.change(title, t => `${t}<!-- ${i} -->`)
}

const arrived = 'The page is saved.'
const notArrived = 'the save had not arrived'
const notKnown = 'it cannot be told whether your save arrived'

describe('a save that arrived with another text than the one sent', () => {
  test.each([
    ['a pipe trick', '[[Bridge (town)|]]', '[[Bridge (town)|Bridge]]'],
    ['a signature', 'Bridge ~~~~', 'Bridge ExampleUser'],
    ['a substitution', '{{subst:Bridge}}', 'Bridge']
  ])('cannot be told by its content, and is kept: %s', async (_, typed, written) => {
    const { wiki, list, lost } = await lostSave(t => t.replace(typed, written), typed)
    await readAgain()
    expect(shownText()).toContain(notKnown)
    expect(list.count.value + list.conflicts.value.length).toBe(1)
    expect(save().disabled).toBe(true)
    lost.heal()
    expect(await list.save('')).not.toEqual({ kind: 'saved' })
    expect(await rowsOn(wiki)).toBe(1)
  })

  test('is so known when another’s edit was merged into it', async () => {
    const { wiki, list } = await lostSave(t => t.replace('Church', 'Chapel'))
    await readAgain()
    expect(shownText()).toContain(arrived)
    expect(list.count.value).toBe(0)
    expect(await rowsOn(wiki)).toBe(1)
  })

  test('is so known when more than fifty edits followed it', async () => {
    const { wiki, list } = await lostSave()
    wiki.listed = 50
    others(wiki, 51)
    await readAgain()
    expect(shownText()).toContain(arrived)
    expect(list.count.value).toBe(0)
  })
})

describe('a save that had not arrived', () => {
  test('is so where the page has its revision still', async () => {
    const { wiki, lost } = await lostSave('nothing')
    await readAgain()
    expect(shownText()).toContain(notArrived)
    expect(shownText()).not.toContain('Nothing was sent')
    lost.heal()
    await press('Save')
    expect(await rowsOn(wiki)).toBe(1)
  })

  test('is so where only others have edited since', async () => {
    const { wiki, lost } = await lostSave('nothing')
    wiki.change(title, t => `${t}<!-- x -->`)
    await readAgain()
    expect(shownText()).toContain(notArrived)
    expect(shownText()).not.toContain('Nothing was sent')
    lost.heal()
    await press('Save')
    expect(await rowsOn(wiki)).toBe(1)
  })

  test('is not mistaken for an earlier save with the same summary', async () => {
    const { wiki, list, review, editor } = await opened()
    await newRow(list)
    // What the person saved before, and another's edit since the reading that the save is based on.
    wiki.change(title, t => t, { user: 'ExampleUser', comment: list.summary() })
    await list.reload()
    await review()
    lose(wiki, 'nothing')
    await press('Save')
    wiki.change(title, t => `${t}<!-- x -->`)
    await readAgain()
    expect(shownText()).toContain(notArrived)
    expect(list.count.value).toBeGreaterThan(0)
    expect(editor.exists()).toBe(true)
  })
})

describe('a save of which it cannot be told', () => {
  async function doubtful(more: (wiki: MemoryWiki) => void) {
    const all = await lostSave('nothing')
    more(all.wiki)
    await readAgain()
    return all
  }
  test.each([
    ['another edit of the same account', (w: MemoryWiki) => w.change(title, t => `${t}<!-- x -->`, { user: 'ExampleUser', comment: 'other' })],
    ['an edit of a hidden user', (w: MemoryWiki) => w.change(title, t => `${t}<!-- x -->`, { comment: '' })],
    ['more edits than are listed', (w: MemoryWiki) => ((w.listed = 50), others(w, 51))]
  ])('is so after %s, and is saved only when the person has looked', async (_, more) => {
    const { wiki, lost, editor } = await doubtful(more)
    expect(shownText()).toContain(notKnown)
    expect(shownText()).not.toContain('Nothing was sent')
    expect(editor.text()).toContain(notKnown)
    expect(dialog()!.querySelector('a[href*="action=history"]')).not.toBeNull()
    expect(save().disabled).toBe(true)
    lost.heal()
    await tick()
    expect(save().disabled).toBe(false)
    await press('Save')
    expect(lost.sent).toHaveLength(2)
    expect(await rowsOn(wiki)).toBe(1)
  })

  test('is not sent by the state either without that word', async () => {
    const { list, lost } = await doubtful(w => others(Object.assign(w, { listed: 50 }), 51))
    lost.heal()
    expect(await list.save('')).toEqual({ kind: 'doubt' })
    expect(lost.sent).toHaveLength(1)
  })
})

describe('a save that arrives after the page was read again', () => {
  test('is found at the next save, which does not write it twice', async () => {
    const { wiki, list, lost } = await lostSave('nothing')
    await readAgain()
    await lost.arrive()
    lost.heal()
    await press('Save')
    expect(shownText()).toContain(arrived)
    expect(list.count.value).toBe(0)
    expect(lost.sent).toHaveLength(1)
    expect(await rowsOn(wiki)).toBe(1)
  })

  test('takes off what it held, and keeps what was changed after it', async () => {
    const { wiki, list, lost } = await lostSave('nothing')
    await readAgain()
    list.set(list.rows.value[1]!.key, 'name', 'Chapel')
    await nextTick()
    await lost.arrive()
    lost.heal()
    await press('Save')
    expect(shownText()).toContain('Your earlier save is on the page after all')
    // The somebody who saved it was the person.
    expect(shownText()).not.toContain('changed meanwhile')
    expect(list.count.value).toBe(1)
    expect(save().disabled).toBe(true)
    await tick()
    await press('Save')
    expect(await rowsOn(wiki)).toBe(1)
    expect(await pageNow(wiki)).toContain('Chapel')
  })
})

describe('reading the page again', () => {
  test('is shown while it runs, and its failure is told', async () => {
    const { wiki } = await lostSave()
    const get = wiki.get.bind(wiki)
    let fail!: () => void
    wiki.get = () => new Promise((_, reject) => (fail = () => reject(new Error('offline'))))
    await readAgain()
    expect(shownText()).toContain('Reading the page…')
    fail()
    await settle()
    expect(shownText()).toContain('The page could not be read')
    wiki.get = get
  })

  test('after a conflict is told only when it was done', async () => {
    const { wiki, change, review } = await opened()
    await change()
    await review()
    wiki.change(title, t => t.replace('Church', 'Chapel'))
    const get = wiki.get.bind(wiki)
    let asked = 0
    wiki.get = params => (++asked > 1 ? Promise.reject(new Error('offline')) : get(params))
    await press('Save')
    expect(shownText()).not.toContain('was read anew')
    expect(shownText()).toContain('could not be read anew')
  })
})

test('a captcha is told in words of its own', async () => {
  const { wiki, change, review } = await opened()
  wiki.edit = async () => ({ edit: { result: 'Failure', captcha: { type: 'simple' } } })
  await change()
  await review()
  await press('Save')
  expect(shownText()).toContain('CAPTCHA')
  expect(shownText()).not.toContain('refused the edit')
})

test('a refusal without a message is told by its code', async () => {
  const { wiki, change, review } = await opened()
  wiki.edit = async () => ({ edit: { result: 'Failure' } })
  await change()
  await review()
  await press('Save')
  expect(shownText()).toContain('The wiki refused the edit: failure')
})

test('an account that is never told is said, and is not waited for', async () => {
  const { wiki, change, editor } = await opened()
  const get = wiki.get.bind(wiki)
  wiki.get = params => (params.meta === 'userinfo' ? new Promise(() => {}) : get(params))
  await change()
  vi.useFakeTimers()
  await editor.findAll('.ml-bar button').find(one => one.text() === 'Review')!.trigger('click')
  await vi.advanceTimersByTimeAsync(100)
  expect(shownText()).toContain('which account')
  expect(save().disabled).toBe(true)
  await vi.advanceTimersByTimeAsync(10_000)
  expect(shownText()).not.toContain('which account')
  expect(save().disabled).toBe(false)
})

test('the refusal of a logged-out account goes once an account is found', async () => {
  const { wiki, change, review } = await opened()
  wiki.edit = async () => {
    throw new WikiError('assertuserfailed', 'Log in.')
  }
  await change()
  await review()
  await press('Save')
  expect(shownText()).toContain('You are logged out')
  await press('Check again')
  expect(shownText()).not.toContain('You are logged out')
})

test('a choice is listed by its label, with its code', async () => {
  const { list, review } = await opened()
  list.set(list.rows.value[0]!.key, 'type', 'A, H')
  await nextTick()
  await review()
  expect(shownText()).toContain('architecture (A), history (H)')
})

test('a text not applied is named by its row’s id and name', async () => {
  const { editor, list, change, review } = await opened()
  await change()
  const { setDraft } = editor.vm as unknown as {
    setDraft: (key: number, draft: { from: string; text: string }) => void
  }
  setDraft(list.rows.value[1]!.key, { from: '{{Row}}', text: '{{Row|x}}' })
  await review()
  const told = dialog()!.querySelector('.ml-review__unfinished li')!.textContent
  expect(told).toContain('01-002 · Church')
})
