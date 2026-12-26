import { expect, it } from 'vitest'

import tokens from '@wikimedia/codex-design-tokens/theme-wikimedia-ui.css?raw'

const files = import.meta.glob<string>('./**/*.vue', {
  query: '?raw',
  import: 'default',
  eager: true
})

/** The styles of the page's own components, each with its file. */
const styles = Object.entries(files).flatMap(([file, text]) =>
  [...text.matchAll(/<style[^>]*>([\s\S]*?)<\/style>/g)].map(([, style]) => ({
    file,
    style: style!.replace(/\/\*[\s\S]*?\*\//g, '')
  }))
)

/** The properties whose value may hold a colour. */
const coloured =
  /^(?:.*-)?color$|^(?:background|border|outline|text-decoration|column-rule)(?:-|$)|-shadow$|^(?:fill|stroke)$|^--/

/** What may stand in such a value beside `var(…)`: words that name no colour, and sizes. */
const colourless =
  /^(?:transparent|currentcolor|inherit|initial|unset|none|auto|inset|solid|dashed|dotted|underline|-?[\d.]+(?:px|rem|em|%)?)$/i

/** The declarations of `style` with a colour other than Codex's, or a word not known to be none. */
function ownColours(style: string): string[] {
  return [...style.matchAll(/([\w-]+)\s*:\s*([^;{}]+)(?=[;}])/g)]
    .filter(([, property, value]) => {
      if (/#[\da-f]{3,8}\b|\b(?:rgb|hsl|hwb|lab|lch|oklab|oklch|color(?:-mix)?)a?\(/i.test(value!)) return true
      if (property === 'color-scheme' || !coloured.test(property!)) return false
      const words = value!.replace(/var\(--[\w-]+\)/g, ' ').split(/[\s,/]+/).filter(Boolean)
      return words.some((word) => !colourless.test(word))
    })
    .map(([declaration]) => declaration.trim())
}

it.each([
  ['orange', 'a { color: orange }'],
  ['navy in a border', 'a { border: 1px solid navy; }'],
  ['silver in a shadow', 'a { margin: 0; box-shadow: 0 1px 2px silver; }'],
  ['yellow in a line', 'a { text-decoration: underline dotted yellow; }'],
  ['a number', 'a { color: #fff; }'],
  ['a function', 'a { background-image: linear-gradient(rgb(0 0 0), var(--color-base)); }'],
  ['a value beside a property', 'a { color: var(--color-base, black); }'],
  ['a property of its own', 'a { --mine: olive; }']
])('A colour that is not Codex\'s is found: %s', (_, style) => {
  expect(ownColours(style)).toHaveLength(1)
})

it('A style with Codex\'s colours alone, and with none, passes', () => {
  const style = `:root { color-scheme: light; }
    a:hover { color: var(--color-base); background: none; border: 1px solid var(--border-color-base) }
    b { color: currentColor; background-color: transparent; border-radius: 2px; white-space: nowrap; }`
  expect(ownColours(style)).toEqual([])
})

it('The page\'s own styles have no colour of their own', () => {
  expect(styles.length).toBeGreaterThan(10)
  const found = styles.flatMap(({ file, style }) =>
    ownColours(style).map((one) => `${file}: ${one}`)
  )
  expect(found).toEqual([])
})

it('The page\'s own styles use only properties that Codex gives, without a value beside them', () => {
  const given = new Set([...tokens.matchAll(/^\s*(--[\w-]+):/gm)].map(([, name]) => name))
  const used = styles.flatMap(({ file, style }) =>
    [...style.matchAll(/var\(([^)]*)\)/g)].map(([, name]) => ({ file, name: name! }))
  )
  expect(used.length).toBeGreaterThan(10)
  expect(used.filter(({ name }) => !given.has(name))).toEqual([])
})
