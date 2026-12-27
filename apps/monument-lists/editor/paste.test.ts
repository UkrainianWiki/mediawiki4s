import { describe, expect, test } from 'vitest'

import { pastedLines } from './paste.ts'

describe('text pasted from a spreadsheet or a wiki', () => {
  test.each([
    ['one value', [['one value']]],
    ['a\nb', [['a'], ['b']]],
    ['a\r\nb\r\n', [['a'], ['b']]],
    ['a\rb\r', [['a'], ['b']]],
    ['a\n\nb\n', [['a'], [''], ['b']]],
    // Only the line end of the last line is no line of its own.
    ['a\nb\n\n', [['a'], ['b'], ['']]],
    ['1\tMill\n2\tBarn', [['1', 'Mill'], ['2', 'Barn']]],
    ['1\t\n2\tBarn', [['1', ''], ['2', 'Barn']]],
    ['', []],
    ['\n', [['']]]
  ])('%j', (text, lines) => {
    expect(pastedLines(text)).toEqual(lines)
  })

  test('a quoted cell keeps its line breaks and tabs, and its doubled quotes are one', () => {
    expect(pastedLines('1\t"a\nb"\n2\t"c\td"\r\n')).toEqual([['1', 'a\nb'], ['2', 'c\td']])
    expect(pastedLines('"the ""old"" mill"\nb')).toEqual([['the "old" mill'], ['b']])
    expect(pastedLines('"a\r\nb"')).toEqual([['a\nb']])
  })

  test('quotes that a spreadsheet would not have added stay as they are written', () => {
    expect(pastedLines('"Dim"\n"Dim" house\n" open')).toEqual([['"Dim"'], ['"Dim" house'], ['" open']])
    expect(pastedLines('say "x"\n"a\nb" c')).toEqual([['say "x"'], ['"a'], ['b" c']])
  })
})

test('one line with several line ends after it is one line', () => {
  expect(pastedLines('One\n\n\n')).toEqual([['One']])
  expect(pastedLines('One\r\n\r\n')).toEqual([['One']])
  expect(pastedLines('One\tTwo\n\n')).toEqual([['One', 'Two']])
  // An empty line between two leaves its row as it is, so the lines stand.
  expect(pastedLines('One\n\nTwo\n\n')).toEqual([['One'], [''], ['Two'], ['']])
})
