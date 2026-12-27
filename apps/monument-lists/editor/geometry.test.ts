import { describe, expect, test } from 'vitest'

import { distanceTo, inside, metres, polygonsOf, type MultiPolygon } from './geometry.ts'

const square = (west: number, south: number, size: number): [number, number][] => [
  [west, south],
  [west + size, south],
  [west + size, south + size],
  [west, south + size],
  [west, south]
]
/** Two parts, the first with a hole. */
const park: MultiPolygon = [
  [square(30, 50, 0.1), square(30.04, 50.04, 0.02)],
  [square(31, 50, 0.1)]
]

test('a distance is that on the ground', () => {
  expect(metres([50, 30], [51, 30])).toBeCloseTo(111195, -2)
  expect(metres([50, 30], [50, 31])).toBeCloseTo(71474, -2)
  expect(metres([0, 179.99], [0, -179.99])).toBeCloseTo(2224, -1)
})

describe('a point', () => {
  test('is inside either part, and not in a hole or outside', () => {
    expect(inside([50.01, 30.01], park)).toBe(true)
    expect(inside([50.05, 31.05], park)).toBe(true)
    expect(inside([50.05, 30.05], park)).toBe(false)
    expect(inside([50.05, 30.5], park)).toBe(false)
  })

  test('is as far as the nearest side', () => {
    expect(distanceTo([50.05, 30.05], park)).toBeCloseTo(0.01 * 71474, -2)
    expect(distanceTo([50.05, 30.11], park)).toBeCloseTo(0.01 * 71440, -2)
    expect(distanceTo([50.05, 30.01], park)).toBe(0)
  })
})

test('an answer gives its areas, and none where it has lines only', () => {
  const feature = (type: string, coordinates: unknown) => ({ type: 'Feature', geometry: { type, coordinates } })
  const all = (...features: unknown[]) => ({ type: 'FeatureCollection', features })
  expect(polygonsOf(all(feature('MultiPolygon', park), feature('Polygon', [square(0, 0, 1)])))).toEqual([
    ...park,
    [square(0, 0, 1)]
  ])
  expect(polygonsOf(all(feature('LineString', square(0, 0, 1))))).toBeNull()
  for (const other of [undefined, null, {}, all(), all(null), all(feature('Polygon', [[['a', 1]]])), all(feature('Polygon', 7))]) {
    expect(polygonsOf(other)).toBeNull()
  }
})
