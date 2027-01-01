import { expect, test } from 'vitest'

import { countries } from '../config/lists.ts'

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

// A name of one country's list in the shared code would work there alone, so it belongs in config/.
// Tests and the texts may name what they like.
test('the shared code knows no country’s fields or templates', () => {
  const shared = Object.entries(sources).filter(
    ([path]) => !/\.test\.ts$|testing|^\.\/i18n\//.test(path)
  )
  // Names in ASCII, as `name` or `lat`, are ordinary words of code.
  const fields = countries
    .filter(country => country.id.startsWith('ua'))
    .flatMap(country => country.fields.map(field => field.name))
    .filter(name => /(?![\x00-\x7f])\p{L}/u.test(name))
  const templates = countries.flatMap(({ templates, aliases, references = [], photoTemplates = [] }) => [
    ...photoTemplates,
    ...templates.row,
    ...templates.header,
    ...(aliases?.row ?? []),
    ...(aliases?.header ?? []),
    ...references.map(reference => reference.template)
  ])
  const names = [...new Set([...fields, ...templates])]
  expect(names).toEqual(expect.arrayContaining(['фото', 'ВЛП-рядок', 'Tabelrij rijksmonument']))
  expect(shared.map(([path]) => path)).toContain('./state/summary.ts')

  // As a whole word: a short name may be a part of another word.
  const words = names.map(name => {
    const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
    return [name, new RegExp(`(?<![\\p{L}\\p{N}_])${escaped}(?![\\p{L}\\p{N}_])`, 'iu')] as const
  })
  const found = shared.flatMap(([path, text]) =>
    words.filter(([, word]) => word.test(text)).map(([name]) => `${path} names ${name}`)
  )
  expect(found).toEqual([])
})
