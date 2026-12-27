// A wiki turns every text that is saved into Unicode's form NFC, a script too: a character that
// this changes would then be another one, and one such in an expression keeps the script from
// running at all. So each is written by its number.
import { parse } from 'acorn'

/** What joins a character before it: marks, and the later parts of a Korean syllable. */
const joins = /[\p{M}\u1160-\u11ff\ud7b0-\ud7ff]/u
/** What a text may not hold or nobody sees in it; a line's end stays, as it cannot be in a string. */
const unseen = /[\p{C}\ufffd](?<![\t\n\r])/u

const changes = (one: string): boolean =>
  one !== one.normalize('NFC') || joins.test(one) || unseen.test(one)

const numbered = (one: string): string =>
  one
    .split('')
    .map(unit => `\\u${unit.charCodeAt(0).toString(16).padStart(4, '0')}`)
    .join('')

interface Node {
  type: string
  start: number
  end: number
}
const isNode = (value: unknown): value is Node =>
  typeof value === 'object' && value !== null && 'type' in value

/** The templates that are given to a function, which may read them as they are written. */
function tagged(node: Node): Node[] {
  const own = node.type === 'TaggedTemplateExpression' ? [(node as Node & { quasi: Node }).quasi] : []
  return [...own, ...Object.values(node).flat().filter(isNode).flatMap(tagged)]
}

/** The code with the same meaning, which a wiki saves as it is. */
export function stable(code: string): string {
  const raw = tagged(parse(code, { ecmaVersion: 'latest', sourceType: 'script' }))
  const written = code.replace(/[^\n\x20-\x7e]/gu, (one, at: number) => {
    if (!changes(one)) return one
    if (raw.some(({ start, end }) => at >= start && at < end)) {
      throw new Error(`a character of a tagged template would change on a wiki, at ${at}`)
    }
    const before = /\\*$/.exec(code.slice(Math.max(0, at - 50), at))![0].length
    if (before % 2 === 1) {
      throw new Error(`a character after a backslash would change on a wiki, at ${at}`)
    }
    return numbered(one)
  })
  if (written.normalize('NFC') !== written) throw new Error('the script would change on a wiki')
  return written
}
