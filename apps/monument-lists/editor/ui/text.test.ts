import { describe, expect, test } from 'vitest'

import { wrappedLines } from './text.ts'

describe('the lines a text takes', () => {
  test.each([
    ['', 10, 1],
    ['mill', 10, 1],
    ['mill mill mill', 5, 2],
    // A word that does not fit beside another goes down whole.
    ['mmmmm mmmmm mmmmm', 5, 3],
    // One longer than a line is broken.
    ['mmmmmmmmmmmmmmmm', 5, 3]
  ])('%j in %s rem', (text, room, lines) => expect(wrappedLines(text, room, 1)).toBe(lines))
})
