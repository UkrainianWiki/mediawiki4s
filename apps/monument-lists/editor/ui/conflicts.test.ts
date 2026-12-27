// Settling the changes that clash with somebody else's edits: nothing is settled but by the
// person's own answer.
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, test } from 'vitest'

import { opened, reviewButton, settle, shownText } from './review.testing.ts'
import { closeEditors, listOf, row, title } from './testing.ts'

afterEach(closeEditors)

// Enough values besides the name that a renamed row is still known for itself.
const mill = row('01-001', 'Mill', { note: 'By the river', type: 'A' })
const church = row('01-002', 'Church', { note: 'On the hill', type: 'H' })
const text = listOf(mill, church)

const dialog = (): HTMLElement | null => document.querySelector('.ml-conflicts')
const said = (): string => dialog()?.textContent?.replace(/\s+/g, ' ') ?? ''
const button = (label: string): HTMLButtonElement | undefined =>
  [...(dialog()?.querySelectorAll('button') ?? [])].find(one => one.textContent!.trim() === label)
const press = async (label: string) => {
  const found = button(label)
  if (!found) throw new Error(`no button ${label}: ${said()}`)
  found.click()
  await settle()
}
const settleButton = (): HTMLButtonElement | null =>
  document.querySelector('.ml-editor .ml-settle')

type Opening = Awaited<ReturnType<typeof opened>>

/** The person makes `make`, somebody else makes `theirs`, and the page is read again. */
async function clashing(
  make: (opening: Opening) => void,
  theirs: (wikitext: string) => string,
  wikitext = text
) {
  const opening = await opened(wikitext)
  make(opening)
  opening.wiki.change(title, theirs)
  await opening.list.reload()
  await settle()
  return opening
}

const rename = ({ list }: Opening, at = 0, to = 'Water mill') =>
  list.set(list.rows.value[at]!.key, 'name', to)
const theirName = (wikitext: string) => wikitext.replace('Mill', 'Windmill')

async function begin() {
  settleButton()!.click()
  await settle()
}

test('the editor offers to settle them, and nothing is settled by opening or closing', async () => {
  const { list } = await clashing(rename, theirName)
  settleButton()!.focus()
  await begin()
  expect(said()).toContain('1 of 1')
  expect((document.activeElement as HTMLElement).tagName).not.toBe('BUTTON')
  expect(dialog()!.contains(document.activeElement)).toBe(true)
  document.activeElement!.dispatchEvent(
    new KeyboardEvent('keydown', { key: 'Enter', bubbles: true })
  )
  await settle()
  dialog()!.querySelector<HTMLButtonElement>('.cdx-dialog__header__close-button')!.click()
  await settle()
  expect(list.conflicts.value).toHaveLength(1)
  expect(list.changes.value).toEqual([])
  expect(dialog()).toBeNull()
  expect(document.activeElement).toBe(settleButton())
})

test('a value changed by both shows all three, and mine leads to the review made anew', async () => {
  const { list } = await clashing(rename, theirName)
  await begin()
  expect(said()).toMatch(/Your value *Water mill/)
  expect(said()).toMatch(/On the page now *Windmill/)
  expect(said()).toMatch(/As you read it *Mill/)
  await press('Use my value')
  expect(list.conflicts.value).toEqual([])
  expect(list.changes.value).toMatchObject([{ from: 'Windmill', to: 'Water mill' }])
  expect(dialog()).toBeNull()
  expect(shownText()).toContain('Windmill → Water mill')
  list.undo()
  await flushPromises()
  expect(list.conflicts.value).toHaveLength(1)
})

test('keeping the page’s value drops mine', async () => {
  const { list } = await clashing(rename, theirName)
  await begin()
  await press('Keep the page’s value')
  expect(list.changes.value).toEqual([])
  expect(list.conflicts.value).toEqual([])
})

test('the review window leads there, and proposes no summary for conflicts alone', async () => {
  const { editor } = await clashing(rename, theirName)
  await reviewButton(editor).trigger('click')
  await settle()
  expect(document.querySelector<HTMLTextAreaElement>('.ml-review__summary textarea')!.value).toBe('')
  document.querySelector<HTMLButtonElement>('.ml-review__conflicts .ml-review__settle')!.click()
  await settle()
  expect(said()).toContain('1 of 1')
  expect(document.querySelector('.ml-review')).toBeNull()
})

describe('several', () => {
  const both = (wikitext: string) => wikitext.replace('Mill', 'Windmill').replace('Church', 'Chapel')
  const two = (opening: Opening) => {
    rename(opening, 0, 'A')
    rename(opening, 1, 'B')
  }

  test('go one at a time, forward and back, and the settled leave', async () => {
    const { list } = await clashing(two, both)
    await begin()
    expect(said()).toContain('1 of 2')
    await press('Next')
    expect(said()).toContain('2 of 2')
    expect(said()).toContain('Chapel')
    await press('Previous')
    await press('Use my value')
    expect(said()).toContain('1 of 1')
    expect(said()).toContain('Chapel')
    expect(list.changes.value).toMatchObject([{ to: 'A' }])
    // Not the same question: each is answered by itself.
    expect(said()).not.toContain('in all')
  })

  const same = (opening: Opening) => {
    rename(opening, 0, 'X')
    rename(opening, 1, 'X')
  }

  test('equal ones are answered together only where the page holds the same', async () => {
    const equal = (wikitext: string) =>
      wikitext.replace('Mill', 'Barn').replace('Church', 'Barn')
    const { list } = await clashing(same, equal)
    await begin()
    await press('Use my value in all 2 rows')
    expect(list.conflicts.value).toEqual([])
    expect(list.changes.value).toHaveLength(2)
    list.undo()
    expect(list.conflicts.value).toHaveLength(2)
  })

  test('are not offered together where the page holds different values', async () => {
    await clashing(same, both)
    await begin()
    expect(said()).not.toContain('in all')
  })
})

describe('a row that is not found for sure', () => {
  const park = row('01-003', 'Park', { note: 'By the road' })
  const twins = listOf(mill, mill, church, park)
  const start = listOf(mill, church, park)

  test('has its candidates side by side, none chosen, and none of these', async () => {
    const { list } = await clashing(rename, () => twins, start)
    await begin()
    const columns = [...dialog()!.querySelectorAll('.ml-compare th[scope="col"]')]
    expect(columns.map(column => column.textContent!.trim())).toEqual([
      expect.stringContaining('As you read it'),
      expect.stringContaining('Row 1'),
      expect.stringContaining('Row 2')
    ])
    expect(dialog()!.querySelectorAll('.ml-compare input:checked')).toHaveLength(0)
    expect(list.changes.value).toEqual([])
    await press('None of these')
    expect(list.conflicts.value).toEqual([])
    expect(list.changes.value).toEqual([])
  })

  test('takes the one chosen', async () => {
    const { list } = await clashing(rename, () => twins, start)
    await begin()
    dialog()!.querySelectorAll<HTMLButtonElement>('.ml-compare__pick')[1]!.click()
    await settle()
    expect(list.changes.value).toMatchObject([{ kind: 'set', row: 1, to: 'Water mill' }])
  })

  test('marks what differs', async () => {
    const sea = mill.replace('By the river', 'By the sea')
    const history = mill.replace('type = A', 'type = H')
    await clashing(rename, () => listOf(sea, history, church, park), start)
    await begin()
    expect([...dialog()!.querySelectorAll('.ml-compare mark')].map(m => m.textContent)).toContain(
      'By the sea'
    )
  })

  test('shows ten of many, and all when asked', async () => {
    const many = Array.from({ length: 13 }, () => mill)
    await clashing(rename, () => listOf(...many, church), listOf(mill, church))
    await begin()
    const picks = () => dialog()!.querySelectorAll('.ml-compare__pick')
    expect(picks()).toHaveLength(10)
    await press('Show all 13')
    expect(picks()).toHaveLength(13)
  })

  test('that holds another value once chosen is asked again, not told as settled', async () => {
    const changed = listOf(mill.replace('Mill', 'Barn'), mill.replace('Mill', 'Shed'), church, park)
    const { list } = await clashing(rename, () => changed, start)
    await begin()
    dialog()!.querySelectorAll<HTMLButtonElement>('.ml-compare__pick')[0]!.click()
    await settle()
    expect(list.changes.value).toEqual([])
    expect(said()).toContain('not made')
    expect(said()).toMatch(/On the page now *(Barn|Shed)/)
  })
})

test('a row that cannot be changed is opened to be mended, or the change dropped', async () => {
  const broken = (wikitext: string) =>
    wikitext.replace('| name = Mill\n', '| name = Mill\n| name = Other\n')
  const { list, editor } = await clashing(rename, broken)
  await begin()
  expect(button('Use my value')).toBeUndefined()
  await press('Open the row')
  expect(dialog()).toBeNull()
  const box = document.activeElement as HTMLTextAreaElement
  expect(box.tagName).toBe('TEXTAREA')
  expect(editor.element.contains(box)).toBe(true)
  // Mended, it is asked about again, and only the person's answer makes the change.
  box.value = box.value.replace('| name = Other\n', '')
  box.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
  const apply = [...document.querySelectorAll<HTMLButtonElement>('.ml-mend__buttons button')][0]!
  apply.click()
  await settle()
  expect(list.changes.value).toEqual([])
  expect(list.conflicts.value).toMatchObject([{ reason: 'value', now: 'Mill' }])
})

test('a row removed meanwhile is told: nothing was made', async () => {
  const park = row('01-003', 'Park', { note: 'By the road' })
  const { list } = await clashing(
    rename,
    () => listOf(mill, mill, church, park),
    listOf(mill, church, park)
  )
  list.remove(list.rows.value[0]!.key)
  await flushPromises()
  await begin()
  dialog()!.querySelectorAll<HTMLButtonElement>('.ml-compare__pick')[0]!.click()
  await settle()
  expect(said()).toContain('nothing was made')
  expect(said()).toContain('No clashes are left')
  await press('Review the changes')
  expect(shownText()).not.toBe('')
})

test('an answer that goes for other changes of the row too says so beforehand', async () => {
  const park = row('01-003', 'Park', { note: 'By the road' })
  const both = (opening: Opening) => {
    rename(opening)
    opening.list.set(opening.list.rows.value[0]!.key, 'note', 'Old mill')
  }
  const { list } = await clashing(both, () => listOf(mill, mill, church, park), listOf(mill, church, park))
  await begin()
  expect(dialog()!.querySelector('.ml-conflicts__along')!.textContent).toContain('Note: Old mill')
  await press('None of these')
  expect(list.conflicts.value).toEqual([])
})

test('a value that is the person’s own other change is not told as the page’s', async () => {
  const park = row('01-003', 'Park', { note: 'By the road' })
  const { list } = await clashing(rename, () => listOf(mill, mill, church, park), listOf(mill, church, park))
  list.set(list.rows.value[0]!.key, 'name', 'Old mill')
  await flushPromises()
  await begin()
  dialog()!.querySelectorAll<HTMLButtonElement>('.ml-compare__pick')[0]!.click()
  await settle()
  expect(said()).toContain('Another of your changes')
  expect(said()).not.toMatch(/On the page now *Old mill/)
  await press('Keep the other value')
  expect(list.changes.value).toMatchObject([{ to: 'Old mill' }])
  expect(list.conflicts.value).toEqual([])
})
