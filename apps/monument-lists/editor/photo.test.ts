import { describe, expect, test } from 'vitest'

import { cleanPhoto } from './photo.ts'

const prefixes = ['Файл', 'Зображення']
const clean = (text: string) => cleanPhoto(text, prefixes)

describe('a pasted name of a photo', () => {
  test.each([
    ['Mill.jpg', 'Mill.jpg', []],
    ['[[Файл:Mill.jpg|thumb|A mill]]', 'Mill.jpg', ['[[', 'Файл:', '|thumb|A mill', ']]']],
    ['Mill.jpg|thumb', 'Mill.jpg', ['|thumb']],
    ['File:Mill.jpg', 'Mill.jpg', ['File:']],
    ['image : Mill.jpg', 'Mill.jpg', ['image :']],
    ['зображення:Mill.jpg', 'Mill.jpg', ['зображення:']],
    ['Old_mill_1.jpg', 'Old mill 1.jpg', ['_']],
    ['[[:Файл:Mill.jpg]]', 'Mill.jpg', ['[[:', 'Файл:', ']]']],
    ['[[Файл:A.jpg]] [[Файл:B.jpg]]', 'A.jpg', ['[[', 'Файл:', ']]', '[[Файл:B.jpg]]']],
    [
      '[[File:A.jpg|A [[mill]]]][[File:B.jpg|thumb]]',
      'A.jpg',
      ['[[', 'File:', '|A [[mill]]', ']]', '[[File:B.jpg|thumb]]']
    ]
  ])('%s', (text, name, taken) => {
    expect(clean(text)).toEqual({ name, taken, address: false })
  })

  test.each([
    'https://commons.wikimedia.org/wiki/File:Old_mill.jpg',
    'https://commons.wikimedia.org/wiki/%D0%A4%D0%B0%D0%B9%D0%BB:Old%20mill.jpg',
    'https://commons.wikimedia.org/w/index.php?title=File:Old_mill.jpg&action=view',
    'https://commons.m.wikimedia.org/wiki/File:Old_mill.jpg#mw-jump-to-license',
    'https://uk.wikipedia.org/wiki/Приклад#/media/Файл:Old_mill.jpg',
    'https://upload.wikimedia.org/wikipedia/commons/9/99/Old_mill.jpg',
    'https://upload.wikimedia.org/wikipedia/commons/thumb/9/99/Old_mill.jpg/250px-Old_mill.jpg',
    'commons.wikimedia.org/wiki/File:Old_mill.jpg',
    '//upload.wikimedia.org/wikipedia/commons/9/99/Old_mill.jpg'
  ])('is taken from the address %s', text => {
    expect(clean(text)).toEqual({ name: 'Old mill.jpg', taken: [], address: true })
  })

  test('keeps a question mark that the address does not write as %3F', () => {
    expect(clean('https://commons.wikimedia.org/wiki/File:Whose?_mill.jpg').name).toBe(
      'Whose? mill.jpg'
    )
    expect(clean('https://commons.wikimedia.org/wiki/File:Mill.jpg?uselang=uk').name).toBe('Mill.jpg')
  })

  test.each([
    'Mill.jpg <!-- not this | but that_one -->',
    '[[File:Mill.jpg|thumb]]<!-- checked -->',
    'https://commons.wikimedia.org/wiki/Category:Mills',
    'https://example.org/wiki/File:Mill.jpg',
    'Mill 100%.jpg',
    'Mill: the old one.jpg',
    ''
  ])('leaves alone what is no name of a file: %s', text => {
    expect(clean(text)).toEqual({ name: text, taken: [], address: false })
  })
})
