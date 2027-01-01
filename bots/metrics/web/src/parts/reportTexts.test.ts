import { afterEach, describe, expect, it } from 'vitest'

import readme from '../../../README.md?raw'
import en from '../i18n/en.json'
import { setLanguage } from '../i18n/messages'
import { measureHint, metricText } from './reportTexts'

const measures = [
  'participants',
  'editors',
  'new_editors',
  'returning_editors',
  'non_editors',
  'organisers',
  'partnerships',
  'pages_created:wikipedia',
  'pages_improved:wikipedia',
  'pages:wikipedia',
  'pages_validated:wikisource',
  'files',
  'objects',
  'objects_first',
  'edits',
  'edits_with_sources',
  'sources_added'
]

afterEach(() => setLanguage('en'))

describe('The hint of a measure', () => {
  it('is there for each that the bot has, and each has its own', () => {
    const hints = measures.map((measure) => measureHint(measure)?.text)
    expect(hints).not.toContain(undefined)
    expect(new Set(hints).size).toBe(measures.length)
    // No hint is left without its measure.
    const keys = Object.keys(en).filter((key) => key.startsWith('hint-') && key !== 'hint-grant')
    expect(keys).toHaveLength(measures.length)
  })

  it('is in the language of the page', () => {
    const inEnglish = measures.map((measure) => measureHint(measure)?.text)
    setLanguage('uk')
    const inUkrainian = measures.map((measure) => measureHint(measure)?.text)
    expect(new Set([...inEnglish, ...inUkrainian]).size).toBe(2 * measures.length)
    for (const text of inUkrainian) expect(text).toMatch(/[а-яіїєґ]/)
  })

  it('is by the rules that the README gives as those in force without a file of rules', () => {
    // When this fails, the hints of new editors, of those who did not edit and of participants
    // have to be read again, and then this.
    const usual = (rule: string): string | undefined =>
      new RegExp(`^\\| \`${rule}\` \\|.*\\| \`([^\`]+)\` \\|$`, 'm').exec(readme)?.[1]
    expect(usual('new')).toBe('wiki:0')
    expect(usual('improved')).toBe('added:1000')
  })

  it('is the same for the pages of every project', () => {
    expect(measureHint('pages_created:wikiquote')).toEqual(measureHint('pages_created:wikipedia'))
    expect(measureHint('pages_created:elsewhere')).toBeDefined()
  })

  it.each([
    ['wikidata', 'Wikidata', 'Вікідані'],
    ['commons', 'Wikimedia Commons', 'Вікісховище'],
    ['wiktionary', 'Wiktionary', 'Вікісловник'],
    ['species', 'Wikispecies', 'Віківиди'],
    ['mediawiki', 'MediaWiki', 'MediaWiki'],
    ['elsewhere', 'elsewhere', 'elsewhere']
  ])('names the project as it is written: %s', (id, en, uk) => {
    expect(metricText(`pages_improved:${id}`)).toBe(`Pages improved, ${en}`)
    setLanguage('uk')
    expect(metricText(`pages_improved:${id}`)).toBe(`Поліпшені сторінки, ${uk}`)
  })

  it('is not there for a measure of the register’s own', () => {
    for (const own of ['course_completed', 'pages_created', 'pages', 'files:wikipedia', 'toString', '']) {
      expect(measureHint(own), own).toBeUndefined()
      expect(metricText(own)).toBe(own)
    }
  })

  it('has the name by which a grant asks for it, in English in every language', () => {
    const named = (): object =>
      Object.fromEntries(
        measures.flatMap((measure) => {
          const grant = measureHint(measure)?.grant
          return grant === undefined ? [] : [[measure, grant]]
        })
      )
    const names = {
      participants: 'Number of all participants',
      editors: 'Number of all editors',
      new_editors: 'Number of new editors',
      organisers: 'Number of all organizers',
      partnerships: 'Partnerships'
    }
    expect(named()).toEqual(names)
    setLanguage('uk')
    expect(named()).toEqual(names)
  })

  it('does not take returning editors for a grant’s retained ones', () => {
    const hint = measureHint('returning_editors')
    expect(hint?.grant).toBeUndefined()
    expect(hint?.text).toContain('A grant may ask for “retained editors”')
    expect(hint?.text).toContain('is for your organisation to say')
  })
})
