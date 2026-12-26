import { beforeEach, describe, expect, it } from 'vitest'

import decisions from '../api/samples/decisions.json'
import type { CardView, ComparedView, DecisionRule, FoundKind, FoundView } from '../api/types'
import { setLanguage } from '../i18n/messages'
import { countsNow, foundTexts, rulesTexts, takeOffText, whyAsked } from './decisionTexts'
import { valueText } from './reportTexts'

const sample = decisions.cards[0] as CardView

function card(rule: DecisionRule, ...pairs: [string, string, boolean][]): CardView {
  const compared = pairs.map(
    ([value, compare, byValue]): ComparedView => ({
      value,
      compare,
      byValue,
      byCompare: !byValue,
      detail: '',
      found: []
    })
  )
  return { ...sample, rule, compared }
}

function found(kind: FoundKind, date: string | null = null, works = '', more = 0): FoundView {
  return { kind, date, works, more }
}

beforeEach(() => setLanguage('en'))

describe('Why a person is asked', () => {
  it.each([
    [card('photo-person', ['uploader', 'author', true]), /uploaded the photos, but/],
    [card('photo-person', ['uploader', 'author', false]), /name this account as the author/],
    [card('photo-person', ['author', 'uploader', true]), /name this account as the author/],
    [card('improved', ['added:1000', 'edits:1', false]), /did not do enough/],
    [card('improved', ['edits:1', 'added:1000', true]), /did enough for the articles by your rule/],
    [card('tagged', ['tag', 'source', true]), /edited with the hashtag, but the bot found no source/],
    [card('tagged', ['source', 'tag', false]), /edited with the hashtag, but the bot found no source/],
    [card('named', ['editors', 'any-edit', true]), /found no edit of it, or only edits deleted since/],
    [card('named', ['editors', 'works-edit', true]), /on the pages of the contest’s works, or only edits deleted since/],
    [card('named', ['editors', 'works-bot', true]), /it is a bot/]
  ])('is a sentence: %#', (of, words) => {
    expect(whyAsked(of)).toHaveLength(1)
    expect(whyAsked(of)[0]).toMatch(words)
  })

  const values = ['wiki:0', 'wiki:30', 'global:0', 'global:7', 'no-edits-before:0', 'no-edits-before:1']
  const pairs = values.flatMap((value) =>
    values.flatMap((compare) =>
      value === compare ? [] : [true, false].map((byValue) => [value, compare, byValue] as const)
    )
  )

  it.each(pairs)('says of a new editor what each way gives, and no more: %s, %s, %s', (value, compare, byValue) => {
    const by = (isNew: boolean, of: string) =>
      `It is ${isNew ? 'new' : 'not taken for new'} if new editors are those who ${valueText('new', of)}.`
    expect(whyAsked(card('new', [value, compare, byValue]))).toEqual([
      'The ways of telling who is new disagree on this account.',
      by(byValue, value),
      by(!byValue, compare)
    ])
  })

  it('names the days that a way allows', () => {
    expect(whyAsked(card('new', ['wiki:0', 'wiki:30', false])).join(' ')).toContain(
      'no earlier than 30 days before'
    )
  })

  it('says each way once, and none that the page has no words for', () => {
    const twice = card('new', ['wiki:0', 'global:0', true], ['wiki:0', 'no-edits-before:0', true])
    expect(whyAsked(twice)).toHaveLength(4)
    expect(whyAsked(card('new', ['wiki:0', 'something:1', true]))).toHaveLength(2)
  })
})

describe('What the bot found', () => {
  const of = (rule: DecisionRule, ...all: FoundView[]): string[] => {
    const one = card(rule, ['wiki:0', 'global:0', true])
    return foundTexts({ ...one, compared: [{ ...one.compared[0]!, found: all }] })
  }

  it.each([
    ['registered', 'First registered on a wiki of the activity: January 26, 2025.'],
    ['registered-unknown', 'When it was registered on a wiki of the activity is not known.'],
    [
      'registered-long-ago',
      'A wiki of the activity has no day of its registration, as of accounts of long ago, so by that wiki it is not new.'
    ],
    ['registered-elsewhere', 'Another wiki of the activity registered it: January 26, 2025.'],
    ['unified', 'Its account for all wikis was registered: January 26, 2025.'],
    ['unified-unknown', 'When its account for all wikis was registered is not known.'],
    ['edited', 'It edited a wiki before this day: January 26, 2025.'],
    ['not-edited', 'It made no edit on any wiki before this day: January 26, 2025.'],
    ['edited-unknown', 'Whether it edited a wiki before this day is not known: January 26, 2025.']
  ] as const)('is told of a new editor: %s', (kind, words) => {
    expect(of('new', found(kind, '2025-01-26'))).toEqual([words])
  })

  it('does not call the day of another wiki the first one', () => {
    const both = [found('registered-long-ago', null), found('registered-elsewhere', '2025-01-26')]
    expect(of('new', ...both).join(' ')).not.toContain('First')
    setLanguage('uk')
    expect(of('new', ...both).join(' ')).not.toContain('Уперше')
  })

  it('is told once when two values found the same', () => {
    const { compared } = sample
    expect(compared.flatMap((one) => one.found)).toHaveLength(4)
    expect(foundTexts(sample)).toHaveLength(3)
  })

  it('names the works, and how many more', () => {
    expect(of('photo-person', found('works', null, 'File:A.jpg; File:B.jpg'))).toEqual([
      'Files: File:A.jpg; File:B.jpg'
    ])
    expect(of('tagged', found('works', null, 'Example; Talk:Example', 2))).toEqual([
      'Pages with such edits: Example; Talk:Example and 2 more'
    ])
    setLanguage('uk')
    expect(of('improved', found('works', null, 'Example', 3))).toEqual(['Статті: Example та ще 3'])
  })
})

describe('The rules in the details', () => {
  it('are said of new editors as ways to tell who is new', () => {
    const one = card('new', ['wiki:0', 'global:0', true])
    expect(rulesTexts(one)).toEqual([
      `By the rule in use, new editors are those who ${valueText('new', 'wiki:0')}.`,
      `By the rule compared with it, new editors are those who ${valueText('new', 'global:0')}.`
    ])
    setLanguage('uk')
    expect(rulesTexts(one).join(' ')).not.toContain('зараховує')
  })

  it('are said of the others as what they count', () => {
    expect(rulesTexts(card('photo-person', ['uploader', 'author', true]))).toEqual([
      'The rule in use counts the account that uploaded the file first.',
      `The rule compared with it counts ${valueText('photo-person', 'author')}.`
    ])
  })

  it('name the hashtag in each way of counting its edits, as each stands alone', () => {
    const one = card('tagged', ['tag', 'source', true])
    expect(rulesTexts(one)).toHaveLength(2)
    expect(rulesTexts(one).every((words) => words.includes('hashtag'))).toBe(true)
    setLanguage('uk')
    expect(rulesTexts(one).every((words) => words.includes('гештегом'))).toBe(true)
  })
})

describe('What the figures have now', () => {
  it('is what the rule says', () => {
    expect(countsNow(card('photo-person', ['uploader', 'author', true]))).toMatch(/^Counts until/)
    expect(countsNow(card('improved', ['added:1000', 'net:1', false]))).toMatch(/^Does not count until/)
    expect(countsNow(card('tagged', ['tag', 'source', true]))).toMatch(/^Counts until/)
    expect(countsNow(card('tagged', ['source', 'tag', false]))).toMatch(/^Does not count until/)
    expect(countsNow(card('new', ['wiki:0', 'global:0', true]))).toMatch(/^Counts as new/)
  })
})

describe('Where a name is taken off', () => {
  it('names every list that may have it', () => {
    const { lists } = decisions.cards[2] as CardView
    expect(takeOffText(lists)).toContain(
      'the file people.txt and the page “Project:Example” of uk.wikipedia'
    )
  })

  it('is the register when the page knows no list', () => {
    expect(takeOffText([])).toContain('your register')
  })
})
