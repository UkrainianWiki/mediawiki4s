/** A name in the published report, which the project may have under another. */
export interface PublishedName {
  kind: 'programme' | 'direction'
  name: string
  /** The published direction that a programme stands in; `null` for any, and for a direction. */
  direction: string | null
}

/*
 * A name as the bot compares it (`KeptCell.key`), so that both take the same names for one. Its
 * blanks are fewer than those of `\s` here: `publishedName.cases.json` has them, for the tests of
 * both.
 */

const quoted = /^[\0- ]*"([^]*)"[\0- ]*$/
const blanks = /(?:[\0- \x7f\x85\xa0\u2009\u202f\u2028\u2029]|&nbsp;|<br[\t-\r ]*\/?>)+/g

/** A name in any case and spaces, without marks around it or a colon after it. */
export function nameKey(name: string): string {
  const inside = quoted.exec(name)?.[1]
  const isQuoted = inside !== undefined && !inside.replaceAll('""', '').includes('"')
  return lineKey(isQuoted ? inside.replaceAll('""', '"') : name)
}

/** The same with the marks around it, by which alone two programmes of a sheet may differ. */
export function lineKey(name: string): string {
  return name
    .replace(blanks, ' ')
    .replace(/^ | $/g, '')
    .toLowerCase()
    .replace(/ ?:$/, '')
}

/** By what a name is told from the others of a year. */
export function keyOfName({ kind, name, direction }: PublishedName): string {
  return JSON.stringify([kind, nameKey(name), direction === null ? null : nameKey(direction)])
}
