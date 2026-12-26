// A field that holds several choices: what is typed and picked, and what it then holds.
import { afterEach, describe, expect, test } from 'vitest'
import type { VueWrapper } from '@vue/test-utils'

import type { ListConfig } from '../../config/lists.ts'
import {
  cell,
  changes,
  closeEditors,
  config,
  focused,
  listOf,
  openEditor,
  press,
  row,
  type
} from './testing.ts'

afterEach(closeEditors)

const choices = ['А-нац', 'А-місц', 'І-нац', 'І-місц'].map(value => ({
  value,
  label: { en: value.startsWith('А') ? 'architecture' : 'history' }
}))
const settings: ListConfig = {
  ...config,
  fields: config.fields.map(field => (field.name === 'type' ? { ...field, choices } : field))
}

async function editing(held: string, of: ListConfig = settings) {
  const page = listOf(row('01-001', 'Mill', { type: held }))
  const { editor } = await openEditor(page, { settings: of })
  await cell(editor, 0, 'Type').trigger('click')
  return editor
}

const holds = (editor: VueWrapper) => cell(editor, 0, 'Type').find('.ml-cell__value').text()
const listed = (editor: VueWrapper) =>
  editor.findAll('.cdx-menu-item').map(item => item.find('.cdx-menu-item__text__label').text())

/** Takes the entry reached by so many presses of an arrow. */
async function pick(editor: VueWrapper, times = 1, arrow = 'ArrowDown') {
  for (let i = 0; i < times; i++) await press(editor, arrow)
  await press(editor, 'Enter')
}

describe('a field of several choices', () => {
  test('lists all of them when nothing is typed, the held ones marked', async () => {
    const editor = await editing('А-нац, І-нац')
    expect(listed(editor)).toEqual(['✓ А-нац', 'А-місц', '✓ І-нац', 'І-місц', 'Add another'])
  })

  test('lists what matches the part being typed, and replaces that part', async () => {
    const editor = await editing('А-місц')
    await type('І')
    expect(listed(editor).slice(0, -1)).toEqual(['І-нац', 'І-місц'])
    await pick(editor)
    expect(holds(editor)).toBe('І-нац')
  })

  test('replaces the typed part after a comma, keeping what is before it', async () => {
    const editor = await editing('І-місц')
    await type('І-місц, А')
    await pick(editor)
    expect(holds(editor)).toBe('І-місц, А-нац')
  })

  test('replaces the one value it holds, and keeps it when it is picked again', async () => {
    const editor = await editing('А-місц')
    await pick(editor, 2)
    expect(holds(editor)).toBe('А-місц')
    expect(changes(editor)).toBe('')
    await cell(editor, 0, 'Type').trigger('click')
    await pick(editor)
    expect(holds(editor)).toBe('А-нац')
  })

  test('replaces a value that the list does not know, when it is the only one', async () => {
    const editor = await editing('X')
    await pick(editor)
    expect(holds(editor)).toBe('А-нац')
  })

  test('adds to several, or takes out a held one, keeping what the list does not know', async () => {
    let editor = await editing('А-місц, X')
    await pick(editor)
    expect(holds(editor)).toBe('А-місц, X, А-нац')
    closeEditors()
    editor = await editing('А-нац, І-місц')
    await pick(editor)
    expect(holds(editor)).toBe('І-місц')
  })

  test('begins a new part after a comma', async () => {
    const editor = await editing('А-місц')
    await type('А-місц,')
    await pick(editor)
    expect(holds(editor)).toBe('А-місц, А-нац')
  })

  test('begins a new part by the last entry, and goes on being edited', async () => {
    const editor = await editing('А-місц')
    await pick(editor, 1, 'ArrowUp')
    expect(focused().value).toBe('А-місц, ')
    await pick(editor)
    expect(holds(editor)).toBe('А-місц, А-нац')
  })

  test('leaves no comma behind when nothing is added after it', async () => {
    const editor = await editing('А-місц')
    await pick(editor, 1, 'ArrowUp')
    await press(editor, 'Tab')
    expect(holds(editor)).toBe('А-місц')
    expect(changes(editor)).toBe('')
  })
})

/** The settings with other choices for the type, of several values or of one. */
const offering = (offered: typeof choices, several?: string): ListConfig => ({
  ...config,
  fields: config.fields.map(field =>
    field.name === 'type' ? { ...field, choices: offered, several } : field
  )
})

describe('an entry reached and then typed past', () => {
  test('is not taken by Enter, though the menu no longer shows it', async () => {
    const editor = await editing('А-місц')
    await type('І')
    await press(editor, 'ArrowDown')
    await type('М-нац')
    await press(editor, 'Enter')
    expect(holds(editor)).toBe('М-нац')
  })

  test('nor by Enter or Tab after another value is typed beside', async () => {
    for (const key of ['Enter', 'Tab']) {
      const editor = await editing('А-місц')
      await press(editor, 'ArrowDown')
      await type('А-місц, Х')
      await press(editor, key)
      expect(holds(editor), key).toBe('А-місц, Х')
      closeEditors()
    }
  })

  test('nor in a field of one value, where the menu still shows it', async () => {
    const editor = await editing('А-місц', offering(choices))
    await press(editor, 'ArrowDown')
    await type('Х')
    await press(editor, 'Enter')
    expect(holds(editor)).toBe('Х')
  })
})

test('the choices whose value begins as typed come before those with such a word', async () => {
  const offered = [
    { value: 'mill', label: { en: 'water house' } },
    { value: 'barn', label: { en: 'stone' } },
    { value: 'wall', label: { en: 'stone' } }
  ]
  const editor = await editing('', offering(offered, ', '))
  await type('wa')
  expect(listed(editor).slice(0, -1)).toEqual(['wall', 'mill'])
})
