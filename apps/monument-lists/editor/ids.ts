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
