import { expect, test } from 'vitest'

import { beyond, beyondInStyle, newer } from './floor.ts'

test('what is newer than the browsers is named, however it is reached', () => {
  const code = `const { groupBy } = Map; new Set().union(a); new Intl.Segmenter();
    a.toSorted(); a.map(b); "x".at(0); /(?<=a)b/; new RegExp("(?<!a)b"); \`(?<!\${a})b\`; /[a]/v`
  expect(beyond(code, newer.editor)).toEqual(
    ['Segmenter', 'groupBy', 'lookbehind', 'the flag v', 'union'])
  expect(beyond(code, newer.loader)).toContain('toSorted')
  expect(beyond('a.map(b); /(?<name>a)(?!b)/; "toSorted"', newer.loader)).toEqual([])
})

test('and in a style', () => {
  expect(beyondInStyle('.a:has(.b){color:red}.c{field-sizing:content}')).toEqual([
    ':has(',
    'field-sizing'
  ])
  expect(beyondInStyle('/* :has( & */.a:is(.b){overflow:hidden;background:url("a?b&c")}')).toEqual([])
})
