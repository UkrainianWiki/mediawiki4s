// @vitest-environment node
import { describe, expect, test } from 'vitest'

import { partsFrom, unlinked } from './parts.ts'

const texts = (wikitext: string) => partsFrom(wikitext, 0).map(part => part.text)

describe('the parts between bars', () => {
  test.each([
    '<ref>a|b=c }}</ref>',
    '<ref name="x|y" />',
    '<REF group=n>[[a|b</ref >',
    '<gallery>\nFile:A.jpg|caption\n</gallery>',
    '<pre>{{</pre>',
    '<nowiki>a|b</nowiki>',
    '<!-- a|b -->'
  ])('are not parted within %s', piece => {
    expect(texts(`x ${piece} y|z`)).toEqual([`x ${piece} y`, 'z'])
    expect(partsFrom(`x ${piece} y|z`, 0)[0]!.equals).toBeUndefined()
  })

  test('are parted in a tag that the preprocessor reads, or that is not closed', () => {
    expect(texts('<span a="|">')).toEqual(['<span a="', '">'])
    expect(texts('<ref>a|b')).toEqual(['<ref>a', 'b'])
    expect(texts('<nowiki>a|b')).toEqual(['<nowiki>a', 'b'])
  })

  test('are not parted after a comment that is not closed', () => {
    expect(texts('a<!-- b|c')).toEqual(['a<!-- b|c'])
  })

  test('are parted after an unclosed link, not within a closed one after it', () => {
    expect(texts('[[a|[[b|c]]|d')).toEqual(['[[a', '[[b|c]]', 'd'])
  })

  test('keep a single bracket before a link', () => {
    expect(texts('[[[x|y]]]|z')).toEqual(['[[[x|y]]]', 'z'])
  })

  // Quadratic, these would take minutes.
  test.each(['[[', '<nowiki>', '<ref>', '[[a|{{'])('are found in time after many %s', opening => {
    const many = opening.repeat(100_000)
    const started = performance.now()
    partsFrom(many, 0)
    unlinked(many)
    expect(performance.now() - started).toBeLessThan(5_000)
  }, 30_000)
})

describe('links as their labels', () => {
  test.each([
    ['[[[x|y]]]', '[y]'],
    ['[[[x]]]', '[x]'],
    ['[[p|№ [1]]] end', '№ [1] end'],
    ['[[File:x|thumb|[[y|z]] cap]]', 'z cap'],
    ['[[a|[[b|c]]', '[[a|c'],
    ['<nowiki>[[a|b]]</nowiki> <!-- [[c|d]] -->', '<nowiki>[[a|b]]</nowiki> <!-- [[c|d]] -->'],
    ['<ref>[[a|b]]</ref>', '<ref>b</ref>']
  ])('of %s', (written, shown) => {
    expect(unlinked(written)).toBe(shown)
  })
})
