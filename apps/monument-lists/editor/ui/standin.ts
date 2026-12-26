// The signs of a broken row, made of what the reader tells today: its one problem. It stands in for
// editor/signs.ts, which is being written elsewhere and tells the places itself; this file goes
// when that arrives. The shapes of a sign and of a fix are those agreed with it.
import type { ListConfig } from '../../config/lists.ts'
import { readPage, type Row, type Span } from '../wikitext/page.ts'

export interface Fix {
  kind: string
  edits: { at: Span; to: string }[]
  /** Whether it may be done without asking which. */
  safe: boolean
  /** The text that would be gone with it. */
  loses?: string
  /** What its label names. */
  values?: string[]
}

export interface Sign {
  kind: string
  /** The index of the row on the page. */
  row: number
  field?: string
  near?: string
  /** The piece that is wrong. */
  text: string
  /** Where the pieces are, in the page's text. */
  at: Span[]
  values?: string[]
  /** The best first. */
  fixes?: Fix[]
}

const comments = /<!--[\s\S]*?(?:-->|$)/g

/** The offset of a part that has no name: text between the parameters that are read. */
function strayAt(text: string, row: Row): number | undefined {
  const first = text.indexOf('|')
  if (first < 0) return undefined
  const last = text.lastIndexOf('}}')
  const starts = [first, ...row.params.map(param => param.valueSpan.end)]
  const ends = [...row.params.map(param => param.nameSpan.start), last < 0 ? text.length : last]
  for (const [at, start] of starts.entries()) {
    const gap = text.slice(start, ends[at]).replace(comments, blank => ' '.repeat(blank.length))
    const found = gap.search(/[^|\s]/)
    if (found >= 0) return start + found
  }
  return undefined
}

/** The last bracket or comment that is not closed, the row's own bracket left aside. */
function unclosedAt(text: string): number | undefined {
  const comment = text.lastIndexOf('<!--')
  if (comment >= 0 && !text.includes('-->', comment)) return comment
  const open: { bracket: string; index: number }[] = []
  for (const { 0: bracket, index } of text.matchAll(/\{\{|\[\[|\}\}|\]\]/g)) {
    if (bracket === '{{' || bracket === '[[') open.push({ bracket, index })
    // Braces close no link and brackets no template, as the wiki reads them.
    else if (open.at(-1)?.bracket === (bracket === '}}' ? '{{' : '[[')) open.pop()
  }
  return open.filter(({ index }) => index > 0).at(-1)?.index
}

/** `offset` is where the row begins in the page's text. */
export function readerSigns(
  wikitext: string,
  row: number,
  offset: number,
  problem: NonNullable<Row['problem']>,
  config: ListConfig
): Sign[] {
  const read = readPage(wikitext, config.templates).rows[0]
  const span = (start: number, end: number): Span => ({ start: offset + start, end: offset + end })
  const fieldBefore = (at: number): string | undefined =>
    read?.params.filter(param => param.nameSpan.start < at).at(-1)?.name
  const unplaced: Sign[] = [{ kind: problem, row, text: '', at: [] }]
  if (!read) return unplaced

  if (problem === 'duplicate-param') {
    const second = read.params.findIndex((param, i) =>
      read.params.slice(0, i).some(before => before.name === param.name)
    )
    const name = read.params[second]?.name
    const both = read.params.filter(param => param.name === name).slice(0, 2)
    if (both.length < 2) return unplaced
    const at = both.map(({ nameSpan, valueSpan }) => {
      const start = wikitext.lastIndexOf('|', nameSpan.start)
      return span(start, start + wikitext.slice(start, valueSpan.end).trimEnd().length)
    })
    const values = both.map(param => param.value.trim())
    return [{ kind: problem, row, field: name, text: '', at, values }]
  }

  if (problem === 'positional') {
    const stray = strayAt(wikitext, read)
    if (stray === undefined) return unplaced
    const pipe = wikitext.lastIndexOf('|', stray)
    const length = wikitext.slice(pipe + 1).search(/\||\n|\}\}/)
    const end = length < 0 ? wikitext.length : pipe + 1 + length
    const text = wikitext.slice(pipe, end).trimEnd()
    const field = fieldBefore(pipe)
    const photo = config.fields.some(one => one.name === field && one.kind === 'photo')
    const kind = photo ? 'photo-form' : problem
    return [{ kind, row, field, text, at: [span(pipe, pipe + text.length)] }]
  }

  const open = unclosedAt(wikitext.replace(/\n+$/, ''))
  if (open === undefined) return unplaced
  const text = wikitext.startsWith('<!--', open) ? '<!--' : wikitext.slice(open, open + 2)
  const at = [span(open, open + text.length)]
  return [{ kind: problem, row, field: fieldBefore(open), text, at }]
}
