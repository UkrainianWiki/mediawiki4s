// The little of geometry that tells whether a photo was taken at a sight.

/** Latitude and longitude, in degrees. */
export type Point = readonly [lat: number, lon: number]

/** As GeoJSON has it: parts of rings, the first of a part its edge and the others holes; the longitude first. */
export type MultiPolygon = [lon: number, lat: number][][][]

const radius = 6371000
const radians = Math.PI / 180

/** The metres that `point` is from `from`, east and north. Good for the few kilometres asked about. */
function offset([lat0, lon0]: Point, lon: number, lat: number): [number, number] {
  const turn = ((lon - lon0 + 540) % 360) - 180
  return [turn * radians * radius * Math.cos(((lat0 + lat) / 2) * radians), (lat - lat0) * radians * radius]
}

export const metres = (a: Point, b: Point): number => Math.hypot(...offset(a, b[1], b[0]))

/** Whether a point lies in an area: a line from it crosses the rings an odd number of times. */
export function inside([lat, lon]: Point, area: MultiPolygon): boolean {
  return area.some(part => {
    let within = false
    for (const ring of part) {
      ring.forEach(([x, y], at) => {
        const [px, py] = ring.at(at - 1)!
        if (y > lat !== py > lat && lon < ((px - x) * (lat - y)) / (py - y) + x) within = !within
      })
    }
    return within
  })
}

/** How many metres a point is outside an area, 0 for one inside. */
export function distanceTo(point: Point, area: MultiPolygon): number {
  if (inside(point, area)) return 0
  let least = Infinity
  for (const ring of area.flat()) {
    ring.forEach(([lon, lat], at) => {
      const [ax, ay] = offset(point, ...ring.at(at - 1)!)
      const [bx, by] = offset(point, lon, lat)
      const [dx, dy] = [bx - ax, by - ay]
      const along = dx || dy ? Math.min(1, Math.max(0, -(ax * dx + ay * dy) / (dx * dx + dy * dy))) : 0
      least = Math.min(least, Math.hypot(ax + along * dx, ay + along * dy))
    })
  }
  return least
}

const isRing = (value: unknown): boolean =>
  Array.isArray(value) &&
  value.length > 2 &&
  value.every(one => Array.isArray(one) && Number.isFinite(one[0]) && Number.isFinite(one[1]))

const isPart = (value: unknown): boolean =>
  Array.isArray(value) && value.length > 0 && value.every(isRing)

/** The areas of a GeoJSON answer; null for one that has none, as of a road's line. */
export function polygonsOf(answer: unknown): MultiPolygon | null {
  const features = (answer as { features?: unknown } | null | undefined)?.features
  if (!Array.isArray(features)) return null
  const parts = features.flatMap((feature): unknown[] => {
    const { type, coordinates } = (feature as { geometry?: { type?: string; coordinates?: unknown } } | null)?.geometry ?? {}
    if (type === 'Polygon') return [coordinates]
    return type === 'MultiPolygon' && Array.isArray(coordinates) ? coordinates : []
  })
  return parts.length > 0 && parts.every(isPart) ? (parts as MultiPolygon) : null
}
