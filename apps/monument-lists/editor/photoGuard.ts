// The last look at a photo's page before it is saved: that nothing but the id was changed. It shares
// nothing with photoId.ts, which makes the change, so that a mistake there does not pass here too.
// It knows only the plain forms of a call, and refuses what it does not know.

const escape = (text: string): string => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

const hiding =
  'nowiki|pre|includeonly|gallery|math|chem|ce|score|timeline|templatedata|syntaxhighlight|source|ref|' +
  'poem|indicator|imagemap|inputbox|mapframe|maplink|graph|hiero|categorytree'

/**
 * The text with all that is no wikitext blotted out, of the same length; what follows an
 * <includeonly> without an end is none. No end is looked for twice, so that a page of many tags
 * without one takes no longer than another.
 */
function visible(text: string): string {
  const lastEnds = new Map<string, number>()
  for (const { 1: name, index } of text.matchAll(new RegExp(`</(${hiding})\\s*>`, 'gi'))) {
    lastEnds.set(name!.toLowerCase(), index)
  }
  const opening = new RegExp(`<!--|<(${hiding})\\b`, 'gi')
  let made = ''
  let from = 0
  /** Past the first `>` from here on. */
  let inner = 0
  const past = (at: number): number => (at < 0 ? Infinity : at)
  for (let found = opening.exec(text); found; found = opening.exec(text)) {
    let end: number
    if (found[1] === undefined) end = past(text.indexOf('-->', opening.lastIndex)) + 3
    else {
      const name = found[1].toLowerCase()
      if (inner <= opening.lastIndex) inner = past(text.indexOf('>', opening.lastIndex)) + 1
      if (inner <= (lastEnds.get(name) ?? -1)) {
        const closing = new RegExp(`</${name}\\s*>`, 'gi')
        closing.lastIndex = inner
        closing.exec(text)
        end = closing.lastIndex
      } else if (name === 'includeonly' && inner < Infinity) end = text.length
      else continue
    }
    end = Math.min(end, text.length)
    made += text.slice(from, found.index) + ' '.repeat(end - found.index)
    from = opening.lastIndex = end
  }
  return made + text.slice(from)
}

/** Whether a text has a sign of a tag; a comment is none. */
function hasTag(text: string): boolean {
  for (let at = text.indexOf('<'); at >= 0; at = text.indexOf('<', at)) {
    const end = text.startsWith('<!--', at) ? text.indexOf('-->', at + 4) : -1
    if (end < 0) return true
    at = end + 3
  }
  return false
}

/** Without the blanks that the wiki takes off a parameter. */
function trimmed(text: string): string {
  let end = text.length
  while (end > 0 && ' \t\r\n'.includes(text[end - 1]!)) end--
  return text.slice(0, end).replace(/^[ \t\r\n]+/, '')
}

/** How deep templates and links in a call may be: deeper ones would be gone through again for each call. */
const deepest = 40

interface Part {
  text: string
  at: number
  equals: number
}

/** The parts of the call that opens at `start`, between its bars, each with its place and that of its first sign of equality, as far as they are not within a template or a link in it; none where it has no end or holds what is not known here. */
function partsOf(text: string, seen: string, start: number): Part[] | undefined {
  if (seen[start - 1] === '{') return undefined
  const parts: Part[] = []
  let equals = -1
  const open: string[] = []
  let from = start + 2
  for (let at = from; at < seen.length; at++) {
    const two = seen.slice(at, at + 2)
    const ends = open.length > 0 ? two === open.at(-1) : two === '}}'
    if (ends || (open.length === 0 && two[0] === '|')) {
      if (open.length === 0) parts.push({ text: seen.slice(from, at), at: from, equals })
      if (open.length === 0 && ends) {
        // A tag may hide a bar, and only a comment is known to be nothing.
        return hasTag(text.slice(start, at)) ? undefined : parts
      }
      if (open.length === 0) {
        from = at + 1
        equals = -1
      } else {
        open.pop()
        at++
      }
    } else if (two === '{{' || two === '[[') {
      if (seen[at + 2] === '{' || open.length === deepest) return undefined
      open.push(two === '{{' ? '}}' : ']]')
      at++
    } else if (two === '-{') return undefined
    else if (open.length === 0 && two[0] === '=' && equals < 0) equals = at - from
  }
  return undefined
}

/** Whether what stands at `place` is the whole of the parameter that the wiki takes for the first of the call around it. */
function isFirst(text: string, seen: string, name: RegExp, place: number, length: number): boolean {
  const [called, ...parts] = partsOf(text, seen, seen.lastIndexOf('{{', place)) ?? []
  if (!called || !name.test(called.text)) return false
  let unnamed = 0
  /** Of a number given twice the later one counts. */
  let first: { value: string; at: number } | undefined
  for (const part of parts) {
    const { equals } = part
    const key = equals < 0 ? String(++unnamed) : trimmed(part.text.slice(0, equals))
    // A name that a template makes may be any.
    if (/[{}[\]]/.test(key)) return false
    if (key === '1') first = { value: part.text.slice(equals + 1), at: part.at + equals + 1 }
  }
  if (!first) return false
  const value = trimmed(first.value)
  return first.at + first.value.indexOf(value) === place && value.length === length
}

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
  if (before === after || !from || !to || /[{}[\]<>|=\n]/.test(to)) return false
  const seen = visible(before)
  const name = namePattern(templates)
  return changed(before, after, seen, name, from, to) || takenOut(before, after, seen, name, from, to)
}

function takenOut(before: string, after: string, seen: string, name: string, from: string, to: string): boolean {
  const call = (id: string): RegExp => new RegExp(`\\{\\{${name}\\|\\s*(?:1\\s*=\\s*)?${escape(id)}\\s*\\}\\}`, 'gu')
  // One bare call, with nothing beside it but the blanks of its line.
  if (!call(to).test(visible(after))) return false
  return [...seen.matchAll(call(from))].some(({ index, 0: found }) => {
    if (seen[index - 1] === '{') return false
    const head = before.slice(0, index)
    const tail = before.slice(index + found.length)
    const own = /(?:^|\n)([ \t]*)$/.exec(head)
    if (!own) return head + tail === after
    return head.slice(0, head.length - own[1]!.length) + tail.replace(/^[ \t]*\n?/, '') === after
  })
}

function changed(before: string, after: string, seen: string, name: string, from: string, to: string): boolean {
  const called = new RegExp(`^${name}$`, 'u')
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
      if (!isFirst(before, seen, called, place, from.length)) return false
      count += 1
    }
    at += (kept ? from : to).length
    place += from.length
  }
  return count > 0 && at === after.length
}
