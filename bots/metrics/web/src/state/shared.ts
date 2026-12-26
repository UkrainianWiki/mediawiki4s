/**
 * `now` with every part that says the same as in `before` taken from there, down to `before` itself,
 * so that what is shown of these parts is not made anew. Both are data as JSON has it.
 */
export function shared<T>(before: T | undefined, now: T): T {
  if (Object.is(before, now) || !isParts(before) || !isParts(now)) return now
  if (Array.isArray(before) !== Array.isArray(now)) return now
  const keys = Object.keys(now)
  const parts = keys.map((key) => shared(before[key], now[key]))
  const isSame =
    keys.length === Object.keys(before).length &&
    keys.every((key, at) => key in before && Object.is(parts[at], before[key]))
  if (isSame) return before
  return (Array.isArray(now) ? parts : Object.fromEntries(keys.map((key, at) => [key, parts[at]]))) as T
}

function isParts(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}
