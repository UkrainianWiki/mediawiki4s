// Settling the changes that clash with somebody else's edits: nothing is settled but by the
// person's own answer.
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'

import { opened, reviewButton, settle, shownText } from './review.testing.ts'
import { closeEditors, listOf, row, title } from './testing.ts'

// A press right after a conflict comes up is not taken: a person's press comes later than that.
let later = 0
const clock = performance.now.bind(performance)
beforeEach(() => {
  vi.spyOn(performance, 'now').mockImplementation(() => clock() + later)
})
afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
})
const click = (found: HTMLElement) => {
  later += 1000
  found.click()
}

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
  click(found)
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
    click(dialog()!.querySelectorAll<HTMLButtonElement>('.ml-compare__pick')[1]!)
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
    click(dialog()!.querySelectorAll<HTMLButtonElement>('.ml-compare__pick')[0]!)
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
  click(dialog()!.querySelectorAll<HTMLButtonElement>('.ml-compare__pick')[0]!)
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
  click(dialog()!.querySelectorAll<HTMLButtonElement>('.ml-compare__pick')[0]!)
  await settle()
  expect(said()).toContain('Another of your changes')
  expect(said()).not.toMatch(/On the page now *Old mill/)
  await press('Keep the other value')
  expect(list.changes.value).toMatchObject([{ to: 'Old mill' }])
  expect(list.conflicts.value).toEqual([])
})

describe('a second press meant for the answer before', () => {
  const park = row('01-003', 'Park', { note: 'By the road', type: 'H' })
  const three = () =>
    clashing(
      opening => {
        rename(opening, 0, 'One')
        rename(opening, 1, 'Two')
        rename(opening, 2, 'Three')
      },
      wikitext => wikitext.replace('Mill', 'M2').replace('Church', 'C2').replace('Park', 'P2'),
      listOf(mill, church, park)
    )

  test('is not taken for the next one, and is once it has been seen', async () => {
    const { list } = await three()
    await begin()
    await press('Keep the page’s value')
    later += 100
    button('Keep the page’s value')!.click()
    await settle()
    expect(list.conflicts.value).toHaveLength(2)
    await press('Keep the page’s value')
    expect(list.conflicts.value).toHaveLength(1)
  })

  test('the answer just given is told where it is seen, and can be taken back', async () => {
    const { list } = await three()
    await begin()
    const first = dialog()!.querySelector('.ml-conflicts__did')!.textContent
    await press('Use my value')
    const line = dialog()!.querySelector('.ml-conflicts__settled')!
    expect(line.textContent).toContain('Settled. 2 left.')
    expect(line.closest('.ml-hidden')).toBeNull()
    await press('Undo')
    expect(list.conflicts.value).toHaveLength(3)
    expect(list.changes.value).toEqual([])
    expect(dialog()!.querySelector('.ml-conflicts__did')!.textContent).toBe(first)
  })
})

describe('a row with the same id that cannot be changed, among rows that may be the one', () => {
  // The row is left with a field written twice, and beside it stand two rows that are as the one changed was.
  const broken = mill.replace('| name = Mill\n', '| name = Mill\n| name = Other\n')
  const split = () =>
    clashing(
      ({ list }) => list.set(list.rows.value[0]!.key, 'note', 'Mine'),
      wikitext => wikitext.replace(mill, broken.replace('By the river', 'Gone') + mill + mill)
    )

  test('is told of, and no value is called the page’s', async () => {
    const { list } = await split()
    expect(list.conflicts.value).toMatchObject([{ reason: 'which-row', row: 0 }])
    await begin()
    expect(said()).not.toContain('On the page now')
    expect(said()).toContain('Row 1 has the same id and cannot be changed as it is written.')
    expect(button('Open the row')).toBeDefined()
  })

  test('is among them once it is mended', async () => {
    const { list } = await split()
    expect(list.rewrite(list.rows.value[0]!.key, mill.replace('By the river', 'Gone').trimEnd())).toBe(
      'done'
    )
    expect(list.conflicts.value).toMatchObject([{ reason: 'which-row', candidates: [0, 1, 2] }])
    expect(list.conflicts.value[0]!.row).toBeUndefined()
    await begin()
    expect(said()).not.toContain('has the same id')
  })
})

describe('a row mended that holds what was read', () => {
  const broken = mill.replace('| name = Mill\n', '| name = Mill\n| town = A\n| town = B\n')
  test.each([
    ['set', (o: Opening) => rename(o), 'The value is on the page as you read it.'],
    [
      'delete',
      ({ list }: Opening) => list.remove(list.rows.value[0]!.key),
      'The row is on the page as you read it.'
    ]
  ])('is not told as changed by somebody (%s)', async (_, make, told) => {
    const opening = await clashing(make, wikitext => wikitext.replace(mill, broken))
    const { list } = opening
    expect(list.rewrite(list.rows.value[0]!.key, mill.trimEnd())).toBe('done')
    expect(list.conflicts.value).toMatchObject([{ reason: 'value' }])
    await begin()
    expect(said()).toContain(told)
    expect(said()).not.toContain('This value was changed')
  })
})

describe('on a phone', () => {
  afterEach(() => vi.unstubAllGlobals())

  const narrow = () =>
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: query === '(max-width: 40rem)',
      addEventListener: () => {},
      removeEventListener: () => {}
    }))

  test('each row that may be the one stands by itself, with what differs', async () => {
    narrow()
    // Two rows are alike, and neither is quite the one that was read.
    const like = mill.replace('type = A', 'type = B')
    const broken = mill.replace('| name = Mill\n', '| name = Mill\n| name = Other\n')
    const { list } = await clashing(
      ({ list }) => list.set(list.rows.value[0]!.key, 'note', 'Mine'),
      wikitext => wikitext.replace(mill, broken.replace('By the river', 'Gone') + like + like)
    )
    await begin()
    expect(dialog()!.querySelector('table')).toBeNull()
    const blocks = [...dialog()!.querySelectorAll('.ml-compare__row')]
    expect(blocks).toHaveLength(2)
    const first = blocks[0]!.textContent!.replace(/\s+/g, ' ')
    expect(first).toContain('Row 2 · 01-001 · Mill')
    expect(first).toContain('Type differs:A → B')
    expect(first).toContain('The same: ID, Name, Note')
    click(blocks[1]!.querySelector<HTMLButtonElement>('.ml-compare__pick')!)
    await settle()
    expect(list.changes.value).toMatchObject([{ kind: 'set', to: 'Mine' }])
  })
})
