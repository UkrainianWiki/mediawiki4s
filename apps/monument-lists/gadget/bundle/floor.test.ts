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

test('a name that is newer only on one object is told of that one', () => {
  const code = `AbortSignal.any([a]); Promise.any(b); URL.parse(c); JSON.parse(d); Promise.try(e);
    RegExp.escape(f); URL["canParse"](g); Symbol.dispose; h.dispose()`
  expect(beyond(code, newer.editor)).toEqual([
    'AbortSignal.any',
    'Promise.try',
    'RegExp.escape',
    'Symbol.dispose',
    'URL.parse',
    'canParse'
  ])
  expect(beyond('a.addEventListener("scrollend", b)', newer.editor)).toEqual(['scrollend'])
})

test.each([
  ['@media (width >= 40rem){.a{color:red}}', '(width >='],
  ['@media (400px<width){.a{color:red}}', '(400px<'],
  ['.a{height:2lh}', '2lh'],
  ['.a:dir(rtl){color:red}', ':dir('],
  ['.a{color:red;.b{color:blue}}', 'nesting'],
  ['.a{color:oklch(50% 0.1 20)}', 'oklch('],
  ['.a{mask-image:url(b)}.c{-webkit-mask-image:url(b)}', 'mask-image'],
  ['.a{color:red}@media print{.b{&:hover{color:red}}}', '&']
])('%s', (style, found) => expect(beyondInStyle(style)).toContain(found))

test('what looks like it but is not newer is let be', () => {
  const style = `@media (min-width:40rem){.a>.b{width:calc(1rem*2)}}
    @keyframes c{from{top:0}to{top:1px}}
    @supports (display:grid){.d{-webkit-mask-image:url(e);mask-image:url(e)}}
    .f:nth-child(2n+1){height:calc(100dvh - 2ch)}`
  expect(beyondInStyle(style)).toEqual([])
})
