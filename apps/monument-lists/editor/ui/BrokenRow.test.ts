import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import { messagesIn, messagesKey } from '../i18n/messages.ts'
import BrokenRow from './BrokenRow.vue'
import type { Fix, Sign } from '../signs.ts'
import type { Action } from './actions.ts'

const mounted: { unmount(): void }[] = []
afterEach(() => mounted.splice(0).forEach(one => one.unmount()))

const offset = 1000
const wikitext = [
  '{{Row',
  '| ID = 01-002',
  '| name = Barn',
  '| photo = x.jpg|thumb',
  '| type = A',
  '| gone = ',
  '| note = ',
  '}}'
].join('\n')

const at = (piece: string, from = 0) => {
  const start = wikitext.indexOf(piece, from) + offset
  return { start, end: start + piece.length }
}

const fix: Fix = {
  kind: 'remove',
  edits: [{ at: at('|thumb'), to: '' }],
  safe: true,
  loses: '|thumb'
}
const sign: Sign = {
  kind: 'photo-form',
  row: 0,
  field: 'photo',
  text: '|thumb',
  at: [at('|thumb')]
}

const run = vi.fn()
const action: Action = { label: 'Remove “|thumb”', safe: true, preview: fix, run }

const idle = async () => {
  await new Promise(resolve => setTimeout(resolve, 5))
  await flushPromises()
}

function show(signs: Sign[], props: object = {}, language = 'en') {
  const component = mount(BrokenRow, {
    props: { wikitext, offset, signs, ask: () => [action], label: 'Wikitext of row 2', ...props },
    global: { provide: { [messagesKey as symbol]: messagesIn(() => language) } },
    attachTo: document.body
  })
  mounted.push(component)
  return component
}

/** The text as it is seen: what is only read aloud left out. */
function seen(component: ReturnType<typeof show>): string {
  const pre = component.find('pre').element.cloneNode(true) as HTMLElement
  pre.querySelectorAll('.ml-hidden').forEach(one => one.remove())
  return pre.textContent!
}

describe('a broken row', () => {
  test('names the piece and marks it, with a line around it', () => {
    const row = show([sign])
    expect(row.text()).toContain('Extra “|thumb” after the name of the photo. Remove it.')
    expect(seen(row)).toBe('| name = Barn\n| photo = x.jpg|thumb\n| type = A')
    expect(row.find('mark').text()).toContain('|thumb')
    expect(row.find('mark .ml-hidden').text()).toBe('marked:')
  })

  test('says it in Ukrainian', () => {
    expect(show([sign], {}, 'uk').text()).toContain(
      'Зайве «|thumb» після назви фото. Вилучіть його.'
    )
  })

  test('shows the whole when asked, with the mark', async () => {
    const row = show([sign], { whole: true })
    expect(seen(row)).toBe(wikitext)
    expect(row.find('mark').text()).toContain('|thumb')
  })

  test('cuts a long line around the mark and never the mark', () => {
    const piece = `|${'m'.repeat(60)}`
    const long = `{{Row|ID = 1|note = ${'x'.repeat(300)}${piece}|type = ${'y'.repeat(300)}}}`
    const start = long.indexOf(piece) + offset
    const row = show([{ ...sign, at: [{ start, end: start + piece.length }] }], {
      wikitext: long,
      most: 40
    })
    expect(row.find('mark').text()).toContain(piece)
    expect(seen(row).length).toBeLessThan(120)
    expect(seen(row).startsWith('…')).toBe(true)
  })

  test('says the general sentence and shows the end where no place is known', () => {
    const row = show([{ kind: 'unclosed', row: 0, text: '', at: [] }])
    expect(row.text()).toContain('a bracket is not closed')
    expect(seen(row)).toBe('| gone = \n| note = \n}}')
    expect(row.find('mark').exists()).toBe(false)
  })

  test.each([
    [['a', 'b'], 'written twice: “a” and “b”. Keep one.'],
    [['a', 'a'], 'written twice with the same value. Remove one.']
  ])('tells a field written twice with %s', (values, text) => {
    const [first, second] = values as [string, string]
    const twice: Sign = {
      kind: 'duplicate-param',
      row: 0,
      field: 'name',
      text: '',
      values: { first, second, same: first === second },
      at: []
    }
    expect(show([twice]).text()).toContain(text)
  })

  test('keeps its buttons from Tab when its row is not the one Tab reaches', async () => {
    const row = show([sign], { tabbable: false })
    await idle()
    expect(row.findAll('button').map(button => button.attributes('tabindex'))).toEqual(['-1', '-1'])
  })

  test('repeats the marked line at the top of the menu, as each fix would make it', async () => {
    const other: Action = { ...action, preview: { ...fix, edits: [] } }
    const row = show([sign], { ask: () => [action, other] })
    await idle()
    await row.find('.ml-quickfix button').trigger('click')
    await flushPromises()
    const items = () => row.findAll('.cdx-menu-item')
    const line = () => items()[0]!
    expect(line().attributes('aria-disabled')).toBe('true')
    expect(line().find('mark').text()).toContain('|thumb')
    await items()[1]!.trigger('mousemove')
    await flushPromises()
    expect(line().find('del').text()).toContain('|thumb')
    expect(row.find('pre del').text()).toContain('|thumb')
  })

  test('does the one safe fix at once', async () => {
    const row = show([sign])
    await idle()
    const button = row.find('.ml-quickfix button')
    expect(button.text()).toBe('Remove “|thumb”')
    await button.trigger('click')
    expect(run).toHaveBeenCalledOnce()
  })

  test('takes the person’s own wikitext, with the piece selected', async () => {
    const row = show([sign], { ask: () => [] })
    await idle()
    await row.find('.ml-quickfix button').trigger('click')
    await flushPromises()
    const area = row.find('textarea')
    const { selectionStart, selectionEnd, value } = area.element as HTMLTextAreaElement
    expect(value.slice(selectionStart, selectionEnd)).toBe('|thumb')
    expect(row.emitted('mend')).toEqual([[sign.at[0]]])
    await area.setValue(wikitext.replace('|thumb', ''))
    await row.findAll('.ml-mend__buttons button')[0]!.trigger('click')
    expect(row.emitted('rewrite')).toEqual([[wikitext.replace('|thumb', '')]])
    // What is refused is not to be written again: the table closes it once it is taken.
    expect(row.find('textarea').exists()).toBe(true)
  })

  test('gives each message only the lines its row has for it', () => {
    const row = show([sign], { lines: [3] })
    expect(row.find('.ml-sign__words').attributes('style')).toContain('--ml-lines: 3')
  })

  test('keeps what was written at Escape, and gives it up by Cancel alone', async () => {
    const row = show([sign], { ask: () => [] })
    await idle()
    await row.find('.ml-quickfix button').trigger('click')
    await flushPromises()
    await row.find('textarea').setValue('other')
    await row.find('textarea').trigger('keydown', { key: 'Escape' })
    expect(row.find('textarea').element.value).toBe('other')
    await row.findAll('.ml-mend__buttons button')[1]!.trigger('click')
    expect(row.find('textarea').exists()).toBe(false)
    expect(row.emitted('rewrite')).toBeUndefined()
  })
})
