import type { ProgrammePlace, YearData } from '../api/types'

/** A part of a direction, `name` a section or, without one, a programme. */
export interface Part<T> {
  key: string
  /** `null` for the items whose programme is not known. */
  name: string | null
  items: T[]
}

/** A direction with its parts. */
export interface Group<T> {
  key: string
  /** The direction's id; `null` for the items whose programme is not known. */
  direction: string | null
  /** `null` for the items whose programme is not known. */
  name: string | null
  count: number
  parts: Part<T>[]
}

/**
 * `items` under the directions and the parts of the affiliate's report, in the order of `places`:
 * in each direction its sections, then its programmes without one, and last the items whose
 * programme is not among them. A group without items is left out. Without places all are in one
 * group, which has no name.
 */
export function groupsOf<T extends { programme: string }>(
  items: T[],
  places: ProgrammePlace[]
): Group<T>[] {
  const directions = new Map(places.map((place) => [place.direction, place.directionName]))
  const groups = [...directions].map(([direction, name]) => {
    const own = places.filter((place) => place.direction === direction)
    const sections = [...new Set(own.flatMap((place) => place.section ?? []))].map((section) => ({
      key: keyOf(direction, 'section', section),
      name: section,
      items: itemsOf(own.filter((place) => place.section === section))
    }))
    const alone = own
      .filter((place) => place.section === null)
      .map((place) => ({
        key: keyOf(direction, 'programme', place.id),
        name: place.name,
        items: itemsOf([place])
      }))
    return group(keyOf(direction), direction, name, [...sections, ...alone])
  })
  const known = new Set(places.map((place) => place.id))
  const others = items.filter((item) => !known.has(item.programme))
  const last = group(keyOf(), null, null, [{ key: keyOf('others'), name: null, items: others }])
  return [...groups, last].filter(({ count }) => count > 0)

  function itemsOf(of: ProgrammePlace[]): T[] {
    const ids = new Set(of.map((place) => place.id))
    return items.filter((item) => ids.has(item.programme))
  }
}

/**
 * Where the programmes of a report stand. Those of an older one are found by their names, and none
 * is told when a name is in two directions, as nothing says which of them a programme is of.
 */
export function placesOf(whole: YearData | null): ProgrammePlace[] {
  if (whole === null) return []
  const places = whole.directions.flatMap((direction) =>
    whole.programmes
      .filter((programme) =>
        programme.direction === null
          ? direction.programmes.includes(programme.name)
          : programme.direction === direction.id
      )
      .map(({ id, name, section }) => ({
        id,
        name,
        direction: direction.id,
        directionName: direction.name,
        section
      }))
  )
  return new Set(places.map(({ id }) => id)).size === places.length ? places : []
}

function group<T>(
  key: string,
  direction: string | null,
  name: string | null,
  parts: Part<T>[]
): Group<T> {
  const shown = parts.filter((part) => part.items.length)
  const count = shown.reduce((sum, part) => sum + part.items.length, 0)
  return { key, direction, name, parts: shown, count }
}

/** The key of what `names` name; that of a direction has its id alone. */
export function keyOf(...names: string[]): string {
  return JSON.stringify(names)
}
