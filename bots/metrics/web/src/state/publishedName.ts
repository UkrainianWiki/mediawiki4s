/** A name in the published report, which the project may have under another. */
export interface PublishedName {
  kind: 'programme' | 'direction'
  name: string
  /** The published direction that a programme stands in; `null` for any, and for a direction. */
  direction: string | null
}

/** A name as the bot compares it: in any case and spaces, without marks around it or a colon. */
export function nameKey(name: string): string {
  const inside = /^\s*"(.*)"\s*$/s.exec(name)?.[1]
  const isQuoted = inside !== undefined && !inside.replaceAll('""', '').includes('"')
  return (isQuoted ? inside.replaceAll('""', '"') : name)
    .replace(/\s+/g, ' ')
    .trim()
    .toLowerCase()
    .replace(/:$/, '')
    .trim()
}

/** By what a name is told from the others of a year. */
export function keyOfName({ kind, name, direction }: PublishedName): string {
  return JSON.stringify([kind, nameKey(name), direction === null ? null : nameKey(direction)])
}
