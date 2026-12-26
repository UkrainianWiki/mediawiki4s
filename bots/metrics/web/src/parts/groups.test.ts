import { describe, expect, it } from 'vitest'

import ready from '../api/samples/report-ready.json'
import type { ProgrammePlace, YearData } from '../api/types'
import { groupsOf, placesOf } from './groups'

function place(id: string, direction: string, section: string | null = null): ProgrammePlace {
  return { id, name: `${id} name`, direction, directionName: `${direction} name`, section }
}

/** The groups of activities named by their programmes. */
function grouped(programmes: string[], places: ProgrammePlace[]): unknown[] {
  return groupsOf(
    programmes.map((programme) => ({ programme })),
    places
  ).map(({ name, count, parts }) => [
    name,
    count,
    parts.map((part) => [part.name, part.items.map((item) => item.programme)])
  ])
}

describe('The groups of the activities', () => {
  it('are the programmes where no programme of the direction has a section', () => {
    expect(grouped(['b', 'a', 'b'], [place('a', 'One'), place('b', 'One')])).toEqual([
      [
        'One name',
        3,
        [
          ['a name', ['a']],
          ['b name', ['b', 'b']]
        ]
      ]
    ])
  })

  it('are the sections by their first programmes, then the programmes without one', () => {
    const places = [
      place('alone', 'One'),
      place('late', 'One', 'Late'),
      place('early', 'One', 'Early'),
      place('late-too', 'One', 'Late')
    ]
    expect(grouped(['alone', 'late-too', 'early', 'late'], places)).toEqual([
      [
        'One name',
        4,
        [
          ['Late', ['late-too', 'late']],
          ['Early', ['early']],
          ['alone name', ['alone']]
        ]
      ]
    ])
  })

  it('leave out what has no activity, and have last those of no known programme', () => {
    const places = [place('a', 'One', 'Same'), place('b', 'Two', 'Same'), place('c', 'Three')]
    expect(grouped(['x', 'b', 'a'], places)).toEqual([
      ['One name', 1, [['Same', ['a']]]],
      ['Two name', 1, [['Same', ['b']]]],
      [null, 1, [[null, ['x']]]]
    ])
  })

  it('are apart for two directions of one name', () => {
    const places = [place('a', 'one'), place('b', 'two')].map((of) => ({
      ...of,
      directionName: 'Same'
    }))
    const groups = groupsOf([{ programme: 'a' }, { programme: 'b' }], places)
    expect(groups.map(({ name, count }) => [name, count])).toEqual([
      ['Same', 1],
      ['Same', 1]
    ])
    expect(new Set(groups.map(({ key }) => key)).size).toBe(2)
  })

  it('are one without a name where there are no programmes', () => {
    expect(grouped(['a', 'b'], [])).toEqual([[null, 2, [[null, ['a', 'b']]]]])
    expect(grouped([], [])).toEqual([])
  })

  it('have keys of their own', () => {
    const places = [place('a', 'One', 'Same'), place('b', 'Two', 'Same')]
    const groups = groupsOf([{ programme: 'a' }, { programme: 'b' }, { programme: 'x' }], places)
    const keys = groups.flatMap((group) => [group.key, ...group.parts.map((part) => part.key)])
    expect(new Set(keys).size).toBe(6)
  })
})

describe('The places of the programmes of a report', () => {
  const whole = ready.report.whole as YearData

  it('are in the order of its directions', () => {
    expect(placesOf(whole)).toEqual([
      {
        id: 'contests',
        name: 'Contests',
        direction: 'content',
        directionName: 'Content',
        section: 'Contests and campaigns'
      },
      {
        id: 'training',
        name: 'Training',
        direction: 'content',
        directionName: 'Content',
        section: null
      }
    ])
    expect(placesOf(null)).toEqual([])
  })

  it('go by the names of the programmes in one written before it had them', () => {
    const programmes = whole.programmes.map((one) => ({ ...one, direction: null, section: null }))
    expect(placesOf({ ...whole, programmes })).toEqual([
      {
        id: 'contests',
        name: 'Contests',
        direction: 'content',
        directionName: 'Content',
        section: null
      },
      {
        id: 'training',
        name: 'Training',
        direction: 'content',
        directionName: 'Content',
        section: null
      }
    ])
  })

  it('are not told of the programmes of an older one whose name is in two directions', () => {
    const [contests, training] = whole.programmes
    const programmes = [contests!, { ...contests!, id: 'other' }, training!].map((of) => ({
      ...of,
      direction: null,
      section: null
    }))
    const [content] = whole.directions
    const directions = [
      { ...content!, programmes: [contests!.name, training!.name] },
      { ...content!, id: 'other', programmes: [contests!.name] }
    ]
    expect(placesOf({ ...whole, programmes, directions }).map(({ id }) => id)).toEqual(['training'])
  })
})
