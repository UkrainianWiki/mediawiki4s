// The last look at a photo's page before it is saved: that nothing but the id was changed. It shares
// nothing with photoId.ts, which makes the change, so that a mistake there does not pass here too.
// It knows only the plain forms of a call, and refuses what it does not know.

const escape = (text: string): string => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

/** The text with all that is no wikitext blotted out, of the same length. */
const visible = (text: string): string =>
  text.replace(
    /<!--[^]*?(?:-->|$)|<(nowiki|pre|includeonly|gallery|math|syntaxhighlight|source|ref|poem)\b[^>]*>[^]*?<\/\1\s*>/gi,
    hidden => ' '.repeat(hidden.length)
  )

function namePattern({ names, prefixes = [] }: { names: readonly string[]; prefixes?: readonly string[] }): string {
  const spaces = '[ _\\t\\u00a0]'
  const written = names.map(name => {
    const [first = '', ...rest] = name.replace(/_/g, ' ')
    const pattern = rest.map(sign => (sign === ' ' ? `${spaces}+` : escape(sign))).join('')
    return `[${escape(first.toUpperCase())}${escape(first.toLowerCase())}]${pattern}`
  })
  const either = (sign: string): string =>
    sign.toUpperCase() === sign.toLowerCase() ? escape(sign) : `[${sign.toUpperCase()}${sign.toLowerCase()}]`
  const spaced = ['Template', ...prefixes].map(one => [...one].map(either).join('')).join('|')
  return `[\\s_]*(?:(?:${spaced})${spaces}*:${spaces}*)?(?:${written.join('|')})[\\s_]*`
}

/** Whether `after` is `before` with the id `from` made `to` in calls of the templates, or, where a call with `to` stands beside, with the call of `from` taken out. */
export function onlyIdChanged(
  before: string,
  after: string,
  templates: { names: readonly string[]; prefixes?: readonly string[] },
  from: string,
  to: string
): boolean {
  if (before === after || !from || !to) return false
  const seen = visible(before)
  const name = namePattern(templates)
  return changed(before, after, seen, name, from, to) || takenOut(before, after, seen, name, from, to)
}

function takenOut(before: string, after: string, seen: string, name: string, from: string, to: string): boolean {
  const call = (id: string): RegExp => new RegExp(`\\{\\{${name}\\|\\s*(?:1\\s*=\\s*)?${escape(id)}\\s*\\}\\}`, 'gu')
  // One bare call, with nothing beside it but the blanks of its line.
  if (!call(to).test(visible(after))) return false
  return [...seen.matchAll(call(from))].some(({ index, 0: found }) => {
    const head = before.slice(0, index)
    const tail = before.slice(index + found.length)
    const own = /(?:^|\n)([ \t]*)$/.exec(head)
    if (!own) return head + tail === after
    return head.slice(0, head.length - own[1]!.length) + tail.replace(/^[ \t]*\n?/, '') === after
  })
}

function changed(before: string, after: string, seen: string, name: string, from: string, to: string): boolean {
  const opening = new RegExp(`^\\{\\{${name}(?:\\|[^{}|]*)*\\|\\s*(?:1\\s*=\\s*)?$`, 'u')
  const pieces = before.split(from)
  let at = 0
  let place = 0
  let count = 0
  for (const [n, piece] of pieces.entries()) {
    if (!after.startsWith(piece, at)) return false
    at += piece.length
    place += piece.length
    if (n === pieces.length - 1) break
    const kept = after.startsWith(from + pieces[n + 1]!, at)
    if (!kept) {
      if (!after.startsWith(to, at)) return false
      const start = seen.lastIndexOf('{{', place)
      const rest = seen.slice(place + from.length)
      if (start < 0 || !opening.test(seen.slice(start, place)) || !/^\s*(?:\||\}\})/.test(rest)) return false
      count += 1
    }
    at += (kept ? from : to).length
    place += from.length
  }
  return count > 0 && at === after.length
}
