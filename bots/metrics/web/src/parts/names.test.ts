import { describe, expect, it } from 'vitest'

import sample from '../api/samples/published.json'
import type { PublishedView } from '../api/types'
import { figure } from '../testing/published'
import { figuresOf, likelyOf, matchedOf, namePlaces, waitingOf } from './names'

const published = sample as unknown as PublishedView

function viewOf(of: Partial<PublishedView>, unpaired: Partial<PublishedView['names']['unpaired']>) {
  const names = { ...published.names, unpaired: { programmes: [], directions: [], ...unpaired } }
  return { ...published, names, ...of }
}

describe('The likely ones', () => {
  const ours = ['Example photos', 'Example walks', 'Articles about “old” towns', 'М’яка іграшка'].map(
    (name) => ({ id: name, name })
  )
  const of = (name: string) => likelyOf(name, ours).map(({ id }) => id)

  it('have the same words, whatever the case, quotes, dashes and year', () => {
    expect(of('EXAMPLE – “Photos” 2025')).toEqual(['Example photos'])
    expect(of('Articles-about-old-towns (2024)')).toEqual(['Articles about “old” towns'])
  })

  it('are found in any language', () => {
    expect(of("«м'яка» іграшка – 2025")).toEqual(['М’яка іграшка'])
  })

  it('are none by a word that several have, or by a year', () => {
    expect(of('Example fair')).toEqual([])
    expect(of('2025')).toEqual([])
  })

  it('stand by how much they have in common', () => {
    const several = [
      { id: 'one', name: 'Contest of photos and articles about towns' },
      { id: 'two', name: 'Contest of photos' }
    ]
    expect(likelyOf('Contest of photos', several).map(({ id }) => id)).toEqual(['two', 'one'])
  })

  it('are none by the words that a family of names has', () => {
    const family = ['Wiki Loves Monuments', 'Wiki Loves Earth', 'Training for teachers'].map(
      (name) => ({ id: name, name })
    )
    expect(likelyOf('Wiki Loves Africa', family)).toEqual([])
    expect(likelyOf('Training of librarians', family)).toEqual([])
  })

  it('are none for a direction that the report does not name', () => {
    expect(likelyOf('direction 1', [{ id: 'one', name: 'Direction 1' }])).toEqual([])
  })
})

describe('The names that wait', () => {
  const photos = { name: 'Photos', direction: 'direction 1' }
  const walks = { name: 'Walks', direction: 'direction 2' }
  const figures = [
    figure({ name: 'Walks', direction: 'direction 2' }),
    figure({ level: 'rows', name: 'direction 2', direction: 'direction 2' }),
    figure({ name: 'Photos', direction: 'direction 1' }),
    figure({ level: 'rows', name: 'direction 1', direction: 'direction 1' })
  ]
  const waiting = (unpaired: Partial<PublishedView['names']['unpaired']>) =>
    waitingOf(viewOf({ figures }, unpaired)).map(({ name }) => name)

  it('stand as in the report', () => {
    expect(waiting({ programmes: [photos, walks] })).toEqual(['Walks', 'Photos'])
    expect(waiting({ programmes: [walks], directions: ['direction 1'] })).toEqual([
      'Walks',
      'direction 1'
    ])
  })

  it('begin with the directions by which a programme is told', () => {
    expect(waiting({ programmes: [photos, walks], directions: ['direction 1'] })).toEqual([
      'direction 1',
      'Walks',
      'Photos'
    ])
  })
})

describe('A name in the report', () => {
  const name = { kind: 'programme', name: 'Example photos', direction: 'direction 1' } as const
  const figures = [
    figure({ place: '2025 Results!B2', ours: ['photos'] }),
    figure({ name: 'Example Photos:', metric: 'editors', place: '2025 Results!C2' }),
    figure({ part: 'target', place: '2025 Plan!B4' }),
    figure({ direction: 'direction 2', place: '2025 Results!B9' }),
    figure({ level: 'rows', name: 'Example photos', place: '2025 Results!B10' })
  ]

  it('has the figures of all its spellings in its direction', () => {
    expect(figuresOf(viewOf({ figures }, {}), name)).toHaveLength(3)
    expect(figuresOf(viewOf({ figures }, {}), { ...name, direction: null })).toHaveLength(4)
  })

  it('stands at the first place of each of its rows', () => {
    const again = figure({ name: '"Example photos"', place: '2025 Results!B7' })
    expect(namePlaces(viewOf({ figures: [...figures, again] }, {}), name)).toEqual([
      '2025 Results!B2',
      '2025 Plan!B4',
      '2025 Results!B7'
    ])
  })

  it('is matched with what its figures are of', () => {
    expect(matchedOf(viewOf({ figures }, {}), name)).toEqual(['photos'])
    expect(matchedOf(viewOf({ figures: figures.slice(3) }, {}), name)).toBeUndefined()
  })
})
