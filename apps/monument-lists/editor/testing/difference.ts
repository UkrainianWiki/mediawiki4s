// The table of differences as a wiki's action=compare gives it, made for the wiki in memory: near
// enough for the screens, not MediaWiki's own algorithm.

const escaped = (text: string): string =>
  text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')

const marker = '<td class="diff-marker"></td>'
const empty = '<td colspan="2" class="diff-empty"></td>'
const cell = (kind: string, html: string): string =>
  `${marker}<td class="diff-${kind}"><div>${html}</div></td>`

/** Of a pair of lines, what stands between their common start and end, marked. */
function marked(line: string, other: string, tag: 'del' | 'ins'): string {
  let start = 0
  while (start < line.length && line[start] === other[start]) start += 1
  let end = 0
  while (
    end < Math.min(line.length, other.length) - start &&
    line[line.length - 1 - end] === other[other.length - 1 - end]
  ) {
    end += 1
  }
  const middle = line.slice(start, line.length - end)
  const changed = middle && `<${tag} class="diffchange">${escaped(middle)}</${tag}>`
  return escaped(line.slice(0, start)) + changed + escaped(line.slice(line.length - end))
}

/** How far ahead a place where the texts agree again is looked for. */
const reach = 2000
/** As many lines alike make such a place. */
const alike = 2

export function differenceTable(before: string, after: string): string {
  const old = before.split('\n')
  const made = after.split('\n')
  const agree = (i: number, j: number): boolean =>
    Array.from({ length: alike }, (_, k) => old[i + k] === made[j + k]).every(Boolean)
  let rows = ''
  let i = 0
  let j = 0
  while (i < old.length || j < made.length) {
    if (old[i] === made[j]) {
      i += 1
      j += 1
      continue
    }
    // The fewest lines left out on either side before the texts agree again.
    let gone = old.length - i
    let come = made.length - j
    search: for (let sum = 1; sum < reach; sum += 1) {
      for (let a = 0; a <= sum; a += 1) {
        if (i + a <= old.length && j + sum - a <= made.length && agree(i + a, j + sum - a)) {
          gone = a
          come = sum - a
          break search
        }
      }
    }
    rows += `<tr><td colspan="2" class="diff-lineno">Line ${i + 1}:</td><td colspan="2" class="diff-lineno">Line ${j + 1}:</td></tr>`
    if (i > 0) {
      const line = cell('context', escaped(old[i - 1]!))
      rows += `<tr>${line}${line}</tr>`
    }
    for (let k = 0; k < Math.max(gone, come); k += 1) {
      const was = k < gone ? old[i + k]! : undefined
      const is = k < come ? made[j + k]! : undefined
      const left =
        was === undefined ? empty : cell('deletedline', marked(was, is ?? '', 'del'))
      const right = is === undefined ? empty : cell('addedline', marked(is, was ?? '', 'ins'))
      rows += `<tr>${left}${right}</tr>`
    }
    i += gone
    j += come
  }
  return rows
}
