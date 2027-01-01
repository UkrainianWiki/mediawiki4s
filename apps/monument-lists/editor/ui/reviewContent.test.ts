// A save whose answer was lost is on the page only where what it was to leave there stands: the
// account and the summary alone name no more than a candidate.
import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import type { useList } from '../state/useList.ts'
import type { MemoryWiki } from '../testing/memory.ts'
import { WikiError, type Params } from '../wiki/api.ts'
import { button, opened, press, settle, shownText, text } from './review.testing.ts'
import { closeEditors, listOf, row, shut, title } from './testing.ts'

afterEach(() => {
  vi.useRealTimers()
  closeEditors()
})

type List = ReturnType<typeof useList>

/** The answer of the next save is lost; the wiki may store `store` of what was sent, or nothing. */
function lose(wiki: MemoryWiki, store: ((text: string) => string) | 'nothing' = sent => sent) {
  const edit = wiki.edit
  const sent: Params[] = []
  let late: (() => Promise<unknown>) | undefined
  wiki.edit = async params => {
    sent.push(params)
    if (store !== 'nothing') await edit({ ...params, text: store(String(params.text)) })
    else late = () => edit(params)
    throw new Error('timeout')
  }
  return { sent, heal: () => (wiki.edit = edit), arrive: () => late!() }
}

async function pageNow(wiki: MemoryWiki): Promise<string> {
  const asked = { action: 'query', prop: 'revisions', titles: title, rvprop: 'ids|content' }
  const answer: any = await wiki.get(asked)
  return answer.query.pages[0].revisions[0].slots.main.content
}

const set = async (list: List, row: number, value: string, field = 'name') => {
  list.set(list.rows.value[row]!.key, field, value)
  await nextTick()
}
const readAgain = async (list: List) => {
  await list.reload()
  await settle()
}

/** The same account saves something else under the same summary, from elsewhere. */
const elsewhere = (
  wiki: MemoryWiki,
  summary: unknown,
  make = (page: string) => page.replace('Church', 'Chapel')
) => wiki.change(title, make, { user: 'ExampleUser', comment: String(summary) })

/** A save of these changes is sent and its answer lost. */
async function lostSave(
  change: (list: List) => Promise<void> | void,
  store?: Parameters<typeof lose>[1]
) {
  const all = await opened()
  await change(all.list)
  await all.review()
  const lost = lose(all.wiki, store)
  await press('Save')
  return { ...all, lost }
}
const mill = (list: List) => set(list, 0, 'Water mill')

const saved = 'The page is saved.'
const notKnown = 'it cannot be told whether your save arrived'
const names = (list: List) => list.rows.value.map(row => row.values.get('name'))

describe('another save of the account with the same summary', () => {
  test('is not taken for the one that was sent', async () => {
    const { wiki, list, lost } = await lostSave(mill, 'nothing')
    elsewhere(wiki, lost.sent[0]!.summary)
    await readAgain(list)
    expect(shownText()).not.toContain(saved)
    expect(shownText()).toContain(notKnown)
    expect(names(list)).toEqual(['Water mill', 'Chapel'])
    expect(list.count.value).toBe(1)
    expect(list.canUndo.value || list.count.value > 0).toBe(true)
    expect(button('Save').disabled).toBe(true)
  })

  test('is not taken so later either, when the page is opened again', async () => {
    const { wiki, list, lost, editor } = await lostSave(mill, 'nothing')
    await readAgain(list)
    shut(editor)
    elsewhere(wiki, lost.sent[0]!.summary)
    const again = await opened(text, wiki)
    await settle()
    expect(again.list.count.value).toBe(1)
    expect(names(again.list)).toEqual(['Water mill', 'Chapel'])
    expect(again.list.outcome.value?.kind).not.toBe('saved')
  })

  test('is not taken so where the value stands in another row', async () => {
    const { wiki, list, lost } = await lostSave(l => set(l, 0, 'Church'), 'nothing')
    elsewhere(wiki, lost.sent[0]!.summary, page => `${page}<!-- x -->`)
    await readAgain(list)
    expect(shownText()).toContain(notKnown)
    expect(list.count.value).toBe(1)
  })

  test.each([
    ['a new row', (l: List) => { l.setValues(l.addAtEnd(0)!, [['ID', '01-003'], ['name', 'Bridge']]) }],
    ['a removal', (l: List) => { l.remove(l.rows.value[0]!.key) }],
    ['a move', (l: List) => { l.moveBy(l.rows.value[0]!.key, 'down') }]
  ])('is not taken for one of %s', async (_, change) => {
    const { wiki, list, lost } = await lostSave(change, 'nothing')
    elsewhere(wiki, lost.sent[0]!.summary, page => `${page}<!-- x -->`)
    await readAgain(list)
    expect(shownText()).toContain(notKnown)
    expect(list.count.value).toBe(1)
  })
})

describe('a save of which the content is on the page', () => {
  test.each([
    ['a value', mill],
    ['a new row', (l: List) => { l.setValues(l.addAtEnd(0)!, [['ID', '01-003'], ['name', 'Bridge']]) }],
    ['a removal', (l: List) => { l.remove(l.rows.value[0]!.key) }],
    ['a move', (l: List) => { l.moveBy(l.rows.value[0]!.key, 'down') }]
  ])('is found, with another’s change merged into it: %s', async (_, change) => {
    const { list } = await lostSave(change, page => `<!-- another’s -->\n${page}`)
    await readAgain(list)
    expect(shownText()).toContain(saved)
    expect(list.count.value).toBe(0)
  })

  test('cannot be told where the wiki rewrites a part of it, and every change stays', async () => {
    const { list } = await lostSave(
      async l => {
        await set(l, 0, '[[Mill (water)|]]')
        await set(l, 1, 'Chapel')
      },
      page => page.replace('[[Mill (water)|]]', '[[Mill (water)|Mill]]')
    )
    await readAgain(list)
    expect(shownText()).toContain(notKnown)
    expect(button('Save').disabled).toBe(true)
  })

  test('cannot be told where the wiki rewrites all of it', async () => {
    const { list } = await lostSave(
      l => set(l, 0, 'Mill ~~~~'),
      page => page.replace('~~~~', 'ExampleUser')
    )
    await readAgain(list)
    expect(shownText()).toContain(notKnown)
    expect(list.count.value + list.conflicts.value.length).toBe(1)
  })
})

describe('two saves without an answer', () => {
  test('are judged each by what it sent: the later is not told saved by the earlier', async () => {
    const { wiki, list, lost } = await lostSave(mill, 'nothing')
    await readAgain(list)
    await set(list, 0, 'Wind mill')
    lost.heal()
    const second = lose(wiki, 'nothing')
    await press('Save')
    expect(second.sent[0]!.summary).toBe(lost.sent[0]!.summary)
    await lost.arrive()
    await readAgain(list)
    expect(await pageNow(wiki)).toContain('Water mill')
    expect(shownText()).not.toContain(saved)
    const listed = [...list.changes.value, ...list.conflicts.value.map(one => one.change)]
    expect(JSON.stringify(listed)).toContain('Wind mill')
  })
})

test('a save found late with more than is listed says what more it has', async () => {
  const { list, lost } = await lostSave(async l => {
    await set(l, 0, 'Water mill')
    await set(l, 1, 'Chapel')
  }, 'nothing')
  await readAgain(list)
  list.undo()
  await lost.arrive()
  await readAgain(list)
  expect(shownText()).toContain('arrived as it was sent')
  expect(shownText()).toContain('name = Chapel')
  expect(shownText()).not.toContain('name = Water mill')
  // With nothing listed there is nothing to look for before saving.
  expect(shownText()).not.toContain('I looked')
})

test('a record without what the save was to leave is read without a loss', async () => {
  const { wiki, lost, editor } = await lostSave(mill, 'nothing')
  shut(editor)
  const key = Object.keys(localStorage).find(one => one.startsWith('monument-lists:'))!
  const record = JSON.parse(localStorage.getItem(key)!)
  delete record.about.left
  localStorage.setItem(key, JSON.stringify(record))
  elsewhere(wiki, lost.sent[0]!.summary)
  const again = await opened(text, wiki)
  await settle()
  expect(again.list.count.value).toBe(1)
  expect(again.list.failure.value).toBeNull()
})

test('a wiki that is too busy to save is said to be so', async () => {
  const { wiki, change, review } = await opened()
  wiki.edit = async () => {
    throw new WikiError('ratelimited', '')
  }
  await change()
  await review()
  await press('Save')
  expect(shownText()).toContain('The wiki is too busy; nothing was saved')
  expect(shownText()).not.toContain('refused the edit')
})

test('a new row is found on the page', async () => {
  const { list } = await lostSave(l => {
    l.setValues(l.addAtEnd(0)!, [['name', 'Kiln']])
  })
  await readAgain(list)
  expect(shownText()).toContain(saved)
  expect(list.count.value).toBe(0)
})

describe('a row written by the person’s own wikitext, in no value', () => {
  const noted = (list: List) => {
    list.rewrite(list.rows.value[0]!.key, '{{Row\n| ID = 01-001\n| name = Mill\n<!-- seen -->\n}}\n')
  }

  test('is found by its lines', async () => {
    const { list } = await lostSave(noted)
    await readAgain(list)
    expect(shownText()).toContain(saved)
  })

  test('is not found where they are not', async () => {
    const { wiki, list, lost } = await lostSave(noted, 'nothing')
    elsewhere(wiki, lost.sent[0]!.summary)
    await readAgain(list)
    expect(shownText()).toContain(notKnown)
  })
})

describe('a save found by its content only when all of it was compared', () => {
  const church = async (list: List, value: string) => {
    await set(list, 0, 'Water mill')
    await set(list, 1, value)
  }

  test.each(['[[Quay (m)|]]', 'Quay {{subst:x}}'])(
    'does not leave out a later value that the wiki rewrites: %s',
    async quay => {
      const { wiki, list, lost } = await lostSave(l => church(l, 'Port'), 'nothing')
      await readAgain(list)
      await set(list, 1, quay)
      lost.heal()
      lose(wiki, 'nothing')
      await press('Save')
      await lost.arrive()
      await readAgain(list)
      expect(shownText()).not.toContain(saved)
      const listed = [...list.changes.value, ...list.conflicts.value.map(one => one.change)]
      expect(JSON.stringify(listed)).toContain(quay)
    }
  )

  test('does not pass a move whose neighbour is not found', async () => {
    const { wiki, list, lost } = await lostSave(
      l => { l.moveBy(l.rows.value[0]!.key, 'down') },
      'nothing'
    )
    elsewhere(wiki, lost.sent[0]!.summary, page => page.replace('01-002', '01-009'))
    await readAgain(list)
    expect(shownText()).toContain(notKnown)
    expect(list.count.value + list.conflicts.value.length).toBe(1)
  })

  test('does not pass a removal of a row without an id', async () => {
    const page = listOf(row('', 'Mill'), row('01-002', 'Church'))
    const all = await opened(page)
    all.list.remove(all.list.rows.value[0]!.key)
    await nextTick()
    await all.review()
    lose(all.wiki, sent => `<!-- another’s -->\n${sent}`)
    await press('Save')
    await readAgain(all.list)
    expect(shownText()).toContain(notKnown)
  })

  test('compares where a new row stands', async () => {
    const { wiki, list, lost } = await lostSave(
      l => { l.setValues(l.addAtEnd(0)!, [['ID', '01-003'], ['name', 'Bridge']]) },
      'nothing'
    )
    await readAgain(list)
    list.moveBy(list.rows.value[2]!.key, 'up')
    lost.heal()
    const second = lose(wiki, 'nothing')
    // The window shows the new order first, and sends it at the next press.
    await press('Save')
    await press('Save')
    expect(second.sent).toHaveLength(1)
    await lost.arrive()
    await readAgain(list)
    expect(shownText()).not.toContain(saved)
    expect(shownText()).not.toContain(saved)
    const held = [...list.changes.value, ...list.conflicts.value.map(one => one.change)]
    // The row is on the page at the end, and the list still has where the person put it.
    expect(JSON.stringify(held)).toContain('"after":0')
  })
})

describe('a late arrival with later wikitext of the person’s own', () => {
  const own = (id: string, name: string, more = '') =>
    `{{Row\n| ID = ${id}\n| name = ${name}\n${more}}}\n`
  const times = (page: string, what: string) => page.split(what).length - 1

  async function late(sent: string, later: (list: List) => void) {
    const all = await lostSave(l => { l.rewrite(l.rows.value[0]!.key, sent, true) }, 'nothing')
    await readAgain(all.list)
    later(all.list)
    await all.lost.arrive()
    all.lost.heal()
    await readAgain(all.list)
    return all
  }

  test('keeps the later one and does not lock the list', async () => {
    const { wiki, list, editor } = await late(own('01-001', 'Mill', '<!-- first -->\n'), l => {
      l.rewrite(l.rows.value[1]!.key, own('01-002', 'Church', '<!-- second -->\n'))
    })
    expect(list.status.value).toBe('ready')
    expect(list.failure.value).toBeNull()
    expect(list.count.value).toBe(1)
    expect(list.lost.value).toEqual([])
    shut(editor)
    const again = await opened(text, wiki)
    await settle()
    expect(again.list.status.value).toBe('ready')
    await again.list.save('x', { revision: again.list.revision.value!.id, text: again.list.diff(), looked: true })
    const page = await pageNow(wiki)
    expect(times(page, '<!-- first -->')).toBe(1)
    expect(times(page, '<!-- second -->')).toBe(1)
  })

  test('that added a row does not shift the rows that later changes speak of', async () => {
    const two = own('01-001', 'Mill') + own('01-005', 'Dam')
    const { wiki, list } = await late(two, l => { l.set(l.rows.value[2]!.key, 'name', 'Chapel') })
    expect(list.status.value).toBe('ready')
    expect(list.conflicts.value).toEqual([])
    expect(names(list)).toEqual(['Mill', 'Dam', 'Chapel'])
    await list.save('x', { revision: list.revision.value!.id, text: list.diff(), looked: true })
    const page = await pageNow(wiki)
    expect(times(page, '01-005')).toBe(1)
    expect(page).toContain('Chapel')
  })
})

describe('a late arrival of a save that could not be compared', () => {
  const page = listOf(row('01-001', 'Mill'), row('01-002', 'Church'), row('', 'No id'))

  test('still names a change that was taken off the list meanwhile', async () => {
    const all = await opened(page)
    // A removal without an id cannot be compared.
    all.list.remove(all.list.rows.value[2]!.key)
    await set(all.list, 0, 'Water mill')
    await set(all.list, 1, 'Chapel')
    await all.review()
    const lost = lose(all.wiki, 'nothing')
    await press('Save')
    await readAgain(all.list)
    all.list.undo()
    await nextTick()
    await lost.arrive()
    await readAgain(all.list)
    expect(shownText()).toContain('arrived as it was sent')
    const note = document.querySelector('.ml-review .ml-arrival')!.textContent
    expect(note).toContain('01-002: name = Chapel')
    expect(note).not.toContain('Water mill')
  })
})

describe('later wikitext of one of two identical rows', () => {
  const same = row('01-005', 'Dam')
  const two = listOf(row('01-001', 'Mill'), same, same)
  const mended = same.replace('| name', '<!-- mine -->| name').trimEnd()

  // The rows are found by what stands there, and only the other one still does.
  test.each<[string, string]>([['late', 'Weir'], ['unknown', '[[Weir (dam)|]]']])(
    'is not put on the other one when the save turns out %s',
    async (verdict, name) => {
      const all = await opened(two)
      await set(all.list, 1, name)
      await all.review()
      const lost = lose(all.wiki, 'nothing')
      await press('Save')
      await readAgain(all.list)
      all.list.rewrite(all.list.rows.value[1]!.key, mended)
      if (verdict === 'unknown') {
        all.wiki.change(title, () => String(lost.sent[0]!.text).replace('|]]', '|Weir]]'), {
          user: 'ExampleUser',
          comment: String(lost.sent[0]!.summary)
        })
      } else await lost.arrive()
      await readAgain(all.list)
      expect(all.list.lost.value).toEqual([expect.objectContaining({ to: mended })])
      expect(all.list.diff()).not.toContain('<!-- mine -->')
    }
  )
})
