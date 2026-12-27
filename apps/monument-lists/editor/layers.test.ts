import { expect, test } from 'vitest'

const sources = import.meta.glob<string>(['./**/*.ts', './**/*.vue'], {
  query: '?raw',
  import: 'default',
  eager: true
})

/** What a source imports, as paths from `editor/`. */
function importsOf(path: string): string[] {
  const named = sources[path]!.matchAll(/(?:from|import)\s*\(?\s*'(\.[^']*)'/g)
  return [...named].map(found => new URL(found[1]!, new URL(path, 'file:///editor/')).pathname)
}

test('only the screens know the screens', () => {
  const others = Object.keys(sources).filter(path => !path.startsWith('./ui/'))
  expect(importsOf('./state/review.ts')).toContain('/editor/wikitext/page.ts')
  const knowing = others.flatMap(path =>
    importsOf(path)
      .filter(imported => imported.startsWith('/editor/ui/'))
      .map(imported => `${path} imports ${imported}`)
  )
  expect(knowing).toEqual([])
})
