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

it('The page\'s own styles have no colour of their own', () => {
  expect(styles.length).toBeGreaterThan(10)
  const colour = /#[\da-f]{3,8}\b|\b(?:rgb|hsl|hwb|lab|lch|oklab|oklch|color)a?\(|:[^;{}]*\b(?:black|white|gr[ae]y|red|green|blue)\b/gi
  const found = styles.flatMap(({ file, style }) =>
    (style.match(colour) ?? []).map((one) => `${file}: ${one}`)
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
