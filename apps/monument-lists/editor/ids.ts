// The next id that no row of the page has, in the series of a given one.
import type { ListConfig } from '../config/lists.ts'

/** None where the list has no series, or the id is of none of them, or its series is full. */
export function nextId(id: string, used: Iterable<string>, config: ListConfig): string | undefined {
  const { idSeries, idPrefixLength, idSeparator = '' } = config
  if (!idSeries || idPrefixLength === undefined) return undefined
  const prefix = id.slice(0, idPrefixLength) + idSeparator
  const numberOf = (other: string): string | undefined => {
    const rest = other.slice(prefix.length)
    return other.startsWith(prefix) && /^\d+$/.test(rest) ? rest : undefined
  }
  const own = numberOf(id)
  if (own === undefined) return undefined
  const series = idSeries.find(one => one.from <= Number(own) && Number(own) <= one.to)
  if (!series) return undefined
  const taken = new Set<number>()
  for (const other of used) {
    const number = numberOf(other)
    if (number !== undefined) taken.add(Number(number))
  }
  let last = series.from - 1
  for (const number of taken) if (number > last && number <= series.to) last = number
  let next = last + 1
  // At the end of the series, the first gap in it.
  for (let at = series.from; next > series.to && at <= series.to; at += 1) {
    if (!taken.has(at)) next = at
  }
  return next > series.to ? undefined : prefix + String(next).padStart(own.length, '0')
}

/**
 * The id that a new row may be given: with the prefix of the first of `around`, its neighbours from
 * the nearest, that has one of this form, the next after those `used` in that id's series, else in
 * the usual one.
 */
export function proposedId(
  around: Iterable<string>,
  used: Iterable<string>,
  config: ListConfig
): string | undefined {
  const { idSeries, idPrefixLength, idSeparator = '', idPattern } = config
  const usual = idSeries?.[0]
  if (!usual || idPrefixLength === undefined) return undefined
  const pattern = idPattern === undefined ? undefined : new RegExp(idPattern)
  for (const id of around) {
    const prefix = id.slice(0, idPrefixLength) + idSeparator
    const number = id.slice(prefix.length)
    if (!id.startsWith(prefix) || !/^\d+$/.test(number) || pattern?.test(id) === false) continue
    const own = idSeries.find(one => one.from <= Number(number) && Number(number) <= one.to)
    const from = (own ?? usual).from
    return nextId(prefix + String(from).padStart(number.length, '0'), used, config)
  }
  return undefined
}
