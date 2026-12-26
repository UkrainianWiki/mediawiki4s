import { beforeEach, describe, expect, it } from 'vitest'

import decisions from '../api/samples/decisions.json'
import type { CardView, ComparedView, DecisionRule } from '../api/types'
import { setLanguage } from '../i18n/messages'
import { countsNow, takeOffText, whyAsked } from './decisionTexts'

const sample = decisions.cards[0] as CardView

function card(rule: DecisionRule, ...pairs: [string, string, boolean][]): CardView {
  const compared = pairs.map(
    ([value, compare, byValue]): ComparedView => ({
      value,
      compare,
      byValue,
      byCompare: !byValue,
      detail: ''
    })
  )
  return { ...sample, rule, compared }
}

beforeEach(() => setLanguage('en'))

describe('Why a person is asked', () => {
  it.each([
    [card('photo-person', ['uploader', 'author', true]), /uploaded the photos, but/],
    [card('photo-person', ['uploader', 'author', false]), /name this account as the author/],
    [card('photo-person', ['author', 'uploader', true]), /name this account as the author/],
    [card('new', ['wiki:0', 'global:0', true]), /new on the activity’s wiki, but its owner had/],
    [card('new', ['wiki:0', 'global:0', false]), /new among all wikis/],
    [card('new', ['wiki:0', 'no-edits-before:0', true]), /but it edited a wiki before/],
    [card('new', ['wiki:0', 'wiki:30', false]), /how many days/],
    [card('new', ['wiki:0', 'something:1', true]), /Two values of the rule disagree/],
    [card('improved', ['added:1000', 'edits:1', false]), /did not do enough/],
    [card('improved', ['edits:1', 'added:1000', true]), /did enough for the articles by your rule/],
    [card('named', ['editors', 'any-edit', true]), /found none of its edits in the days/],
    [card('named', ['editors', 'works-edit', true]), /pages of the contest’s works/],
    [card('named', ['editors', 'works-bot', true]), /it is a bot/]
  ])('is a sentence: %#', (of, words) => {
    expect(whyAsked(of)).toHaveLength(1)
    expect(whyAsked(of)[0]).toMatch(words)
  })

  it('is said once when two values say the same', () => {
    expect(whyAsked(card('new', ['wiki:0', 'wiki:30', false], ['wiki:0', 'wiki:60', false]))).toHaveLength(1)
  })
})

describe('What the figures have now', () => {
  it('is what the rule says', () => {
    expect(countsNow(card('photo-person', ['uploader', 'author', true]))).toMatch(/^Counts until/)
    expect(countsNow(card('improved', ['added:1000', 'net:1', false]))).toMatch(/^Does not count until/)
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
