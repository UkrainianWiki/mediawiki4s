import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

import NoteText from './NoteText.vue'

function links(note: string): (string | null)[] {
  const shown = mount(NoteText, { props: { note } })
  // Nothing of it is lost, whatever becomes a link.
  expect(shown.element.textContent).toBe(note)
  return [...shown.element.querySelectorAll('a')].map((link) => link.getAttribute('href'))
}

describe('A note', () => {
  it('that holds markup is shown as it is written', () => {
    const note = '<img src=x onerror=alert(1)> <a href="http://example.org">b</a> [[c]] {{d}}'
    const shown = mount(NoteText, { props: { note } })
    expect(shown.text()).toBe(note)
    expect(shown.element.children).toHaveLength(0)
  })

  it('has its address as a link that opens in a tab of its own', () => {
    const address = 'https://commons.wikimedia.org/w/index.php?oldid=7001'
    const shown = mount(NoteText, { props: { note: `read from ${address}, the page's revision` } })
    const link = shown.get('a')
    expect(link.text()).toBe(address)
    expect(link.attributes()).toMatchObject({
      href: address,
      target: '_blank',
      rel: 'noopener noreferrer'
    })
  })

  it.each([
    ['See https://example.org/a.', 'https://example.org/a'],
    ['(see https://example.org/a)', 'https://example.org/a'],
    ['(see https://example.org/a).', 'https://example.org/a'],
    ['[https://example.org/a]: b', 'https://example.org/a'],
    ['“https://example.org/a”', 'https://example.org/a'],
    ['https://example.org/A_(b)', 'https://example.org/A_(b)'],
    ['(https://example.org/A_(b))', 'https://example.org/A_(b)'],
    ['<https://example.org/a>', 'https://example.org/a']
  ])('%s leads to the address alone', (note, address) => {
    expect(links(note)).toEqual([address])
  })

  it('may have several addresses, and none that is not https', () => {
    expect(links('https://example.org/a and https://example.org/b')).toHaveLength(2)
    expect(links('http://example.org javascript:alert(1) https:// www.example.org')).toEqual([])
  })
})
