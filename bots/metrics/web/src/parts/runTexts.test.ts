import { afterEach, beforeEach, describe, expect, it } from 'vitest'

import type { ActivityStepView } from '../api/types'
import { msg, setLanguage } from '../i18n/messages'
import { doingText, leftText } from './runTexts'

const files: ActivityStepView = {
  step: 'files',
  done: 0,
  of: null,
  state: 'doing',
  rows: { at: 3, of: 30 },
  secondsLeft: null
}

beforeEach(() => setLanguage('en'))
afterEach(() => setLanguage('en'))

describe('What is done for an activity', () => {
  it('tells the row while not all that there is to do is known', () => {
    expect(doingText(files)).toBe('Photos and their authors: category 3 of 30')
    expect(doingText({ ...files, done: 5200 })).toBe(
      'Photos and their authors: category 3 of 30, 5,200 so far'
    )
    expect(doingText({ ...files, step: 'lists' })).toBe(
      'Finding its articles, photos and people: list 3 of 30'
    )
    expect(doingText({ ...files, step: 'edits', rows: { at: 1, of: 2 } })).toBe(
      'The edits of the articles: wiki 1 of 2'
    )
    expect(doingText({ ...files, step: 'tagged', rows: { at: 1, of: 2 } })).toBe(
      'The edits with the hashtag: hashtag 1 of 2'
    )
  })

  it('keeps the row of a step that goes on after another one', () => {
    expect(doingText({ ...files, state: 'waiting', done: 5200 })).toBe(
      'Photos and their authors: category 3 of 30, 5,200 so far'
    )
    expect(doingText({ ...files, state: 'waiting', done: 100, of: 100, rows: null })).toBe(
      'Photos and their authors: 100 so far'
    )
    expect(doingText({ ...files, state: 'waiting', rows: null })).toBe('Photos and their authors')
  })

  it('tells how long a long list has left', () => {
    const long = { ...files, done: 31500, of: 82000, rows: null, secondsLeft: 2400 }
    expect(doingText(long)).toBe(
      'Photos and their authors: 31,500 of about 82,000, about 40 minutes left'
    )
    setLanguage('uk')
    expect(doingText(long).replace(/\s/g, ' ')).toBe(
      'Фотографії та їхні автори: 31 500 з приблизно 82 000, залишилося близько 40 хвилин'
    )
    expect(doingText({ ...files, done: 5200 }).replace(/\s/g, ' ')).toBe(
      'Фотографії та їхні автори: категорія 3 з 30, поки що 5 200'
    )
  })
})

describe('How long a count takes', () => {
  it('is told as the least when it is no more than that', () => {
    expect(leftText(2400, true)).toBe('at least about 40 minutes left')
    expect(leftText(60, true)).toBe('at least about 1 minute left')
    setLanguage('uk')
    expect(leftText(2400, true)).toBe('залишилося щонайменше приблизно 40 хвилин')
    expect(leftText(60, true)).toBe('залишилося щонайменше приблизно 1 хвилина')
  })

  it('says in Ukrainian too that the time gone by is that', () => {
    setLanguage('uk')
    expect([1, 2, 29].map((minutes) => msg('run-minutes', minutes))).toEqual([
      'минула 1 хвилина',
      'минуло 2 хвилини',
      'минуло 29 хвилин'
    ])
  })
})
