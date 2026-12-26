// What a broken row shows of its wikitext: the lines around each mark, or all of them, with the
// marked pieces told apart, and what a fix would make of them.
import type { Msg } from '../i18n/messages.ts'
import type { ListFinding, RowView } from '../state/useList.ts'
import { labelIn, type Column } from './columns.ts'
import { linesIn } from './text.ts'
import type { Fix, Sign } from '../signs.ts'

export interface Piece {
  text: string
  /** A marked place, or what a looked at fix takes out or puts in. */
  as?: 'mark' | 'del' | 'ins'
}

interface Range {
  start: number
  end: number
}

export interface Shown {
  wikitext: string
  /** Where the wikitext begins in the page's text. */
  offset: number
  signs: readonly Sign[]
  whole?: boolean
  /** The most characters of a line shown, when not whole. */
  most?: number
  preview?: Fix
}

const closers: Record<string, string> = { '[[': ']]', '{{': '}}', '-{': '}-', '<!--': '-->' }

/** What closes a piece that opens something; none for a piece that closes. */
function closerOf(piece: string): string | undefined {
  const tag = /^<([a-z]+)/i.exec(piece)?.[1]
  return tag === undefined ? closers[piece] : `</${tag}>`
}

const address = /^\[?https?:/i

/** What is wrong, naming the piece; a general sentence where the piece is not known. */
export function signText(msg: Msg, sign: Sign): string {
  const { kind, field, near, name, count, text, values } = sign
  if (kind === 'duplicate-param' && field !== undefined && values) {
    const { first, second, same } = values
    return same ? msg('sign-twice-same', field) : msg('sign-twice', field, first, second)
  }
  if (kind === 'unknown-field' && field !== undefined && near !== undefined) {
    return msg('sign-unknown-field', field, near)
  }
  if (kind === 'lost-bar') return msg('sign-lost-bar', name!, field!)
  if (kind === 'row-name') return msg('sign-row-name', name!)
  if (kind === 'no-header') return msg('sign-no-header')
  if (kind === 'swallowed') return msg('sign-swallowed', count!, text)
  if (text === '') {
    if (kind === 'unclosed' || kind === 'positional' || kind === 'duplicate-param') {
      return msg(`broken-${kind}`)
    }
    return msg('broken-other')
  }
  if (kind === 'photo-form') {
    if (address.test(text)) return msg('sign-photo-address', text)
    return /^(?:\||\{\{!\}\})/.test(text)
      ? msg('sign-after-photo', text)
      : msg('sign-photo-name', text)
  }
  if (kind === 'stray-close') return msg('sign-stray-close', text)
  if (kind === 'text-after') return msg('sign-text-after', text)
  if (kind === 'unclosed' || kind === 'unbalanced') {
    const closer = closerOf(text)
    if (closer === undefined) {
      return field === undefined ? msg('sign-other', text) : msg('sign-unbalanced', text, field)
    }
    return field === undefined
      ? msg('sign-unclosed-row', text, closer)
      : msg('sign-unclosed', text, field, closer)
  }
  if (kind === 'positional' && sign.photo) return msg('sign-after-photo', text)
  if (kind === 'positional') {
    const words = text.replace(/^\|\s*/, '')
    return field === undefined
      ? msg('sign-positional-first', words)
      : msg('sign-positional', field, words)
  }
  return msg('sign-other', text)
}

/** A piece short enough for a button. */
const short = (piece: string): string => (piece.length > 30 ? `${piece.slice(0, 29)}…` : piece)

/** What a fix does, naming the piece. */
export function fixLabel(msg: Msg, sign: Sign, { kind, values = {}, loses }: Fix): string {
  if (kind === 'remove') {
    if (sign.kind === 'duplicate-param') return msg('fix-remove-copy', sign.field!)
    if (sign.kind === 'photo-form' && address.test(sign.text)) return msg('fix-file-name')
    return msg('fix-remove', short(loses ?? sign.text))
  }
  if (kind === 'keep-first' || kind === 'keep-second') return msg('fix-keep', short(values.value!))
  if (kind === 'join') return msg('fix-join', values.field!)
  if (kind === 'add-equals') return msg('fix-add-equals', values.field!)
  if (kind === 'add-bar') return msg('fix-add-bar', values.field!)
  if (kind === 'close') return msg('fix-close', values.text!)
  if (kind === 'unopen') return msg('fix-remove', short(values.text!))
  if (kind === 'comment') return msg('fix-comment')
  return msg('fix-rename', values.to!)
}

const overlaps = (a: Range, b: Range): boolean => a.start < b.end && b.start < a.end

/** The parts of a line that are shown: all of it, or what is around the places in it. */
function windows(line: Range, places: Range[], most: number): Range[] {
  if (line.end - line.start <= most) return [line]
  if (places.length === 0) return [{ start: line.start, end: line.start + most }]
  const taken = places.reduce((sum, place) => sum + place.end - place.start, 0)
  const around = Math.max(8, Math.floor((most - taken) / (2 * places.length)))
  const found: Range[] = []
  for (const place of places) {
    const start = Math.max(line.start, place.start - around)
    const end = Math.min(line.end, Math.max(place.end, line.start) + around)
    const last = found.at(-1)
    if (last && start <= last.end) last.end = Math.max(last.end, end)
    else found.push({ start, end })
  }
  return found
}

/** The pieces of a part of the wikitext, cut where a mark or an edit begins or ends. */
function pieces(wikitext: string, part: Range, marks: Range[], edits: (Range & { to: string })[]) {
  const cuts = new Set([part.start, part.end])
  for (const { start, end } of [...marks, ...edits]) {
    for (const at of [start, end]) if (at > part.start && at < part.end) cuts.add(at)
  }
  const at = [...cuts].sort((a, b) => a - b)
  const made: Piece[] = []
  for (const [i, start] of at.entries()) {
    for (const edit of edits) {
      // What is put in stands where the taken out text ends, or where nothing was.
      const here = edit.start === edit.end ? edit.start : edit.end
      if (here === start && edit.to !== '' && (start > part.start || edit.start === edit.end)) {
        made.push({ text: edit.to, as: 'ins' })
      }
    }
    const end = at[i + 1]
    if (end === undefined) break
    const piece = { start, end }
    const as = edits.some(edit => overlaps(edit, piece))
      ? ('del' as const)
      : marks.some(mark => overlaps(mark, piece))
        ? ('mark' as const)
        : undefined
    made.push({ text: wikitext.slice(start, end), as })
  }
  return made
}

/** The lines shown, each a run of pieces. */
export function brokenLines(shown: Shown): Piece[][] {
  const { offset, signs, whole, most = 120, preview } = shown
  const wikitext = shown.wikitext.replace(/\n+$/, '')
  const local = ({ start, end }: Range): Range => ({ start: start - offset, end: end - offset })
  const marks = signs.flatMap(sign => sign.at.map(local)).sort((a, b) => a.start - b.start)
  const edits = (preview?.edits ?? []).map(edit => ({ ...local(edit.at), to: edit.to }))

  let start = 0
  const lines = wikitext.split('\n').map(text => {
    const line = { start, end: start + text.length }
    start = line.end + 1
    return line
  })
  const within = (line: Range): Range[] =>
    marks.filter(mark => mark.start <= line.end && mark.end >= line.start)
  const found = lines.flatMap((line, i) => (within(line).length ? [i] : []))

  const wanted = new Set(
    whole
      ? lines.keys()
      : found.length
        ? found.flatMap(i => [i - 1, i, i + 1]).filter(i => i >= 0 && i < lines.length)
        : // No place is known: the end, where what is left open shows.
          [...lines.keys()].slice(-3)
  )
  const made: Piece[][] = []
  let last: number | undefined
  for (const i of [...wanted].sort((a, b) => a - b)) {
    if (last !== undefined && i > last + 1) made.push([{ text: '⋯' }])
    last = i
    const line = lines[i]!
    const parts = whole ? [line] : windows(line, within(line), most)
    made.push(
      parts.flatMap((part, at) => [
        ...(part.start > line.start && at === 0 ? [{ text: '…' }] : []),
        ...pieces(wikitext, part, marks, edits),
        ...(part.end < line.end ? [{ text: '…' }] : [])
      ])
    )
  }
  return made
}

/** The most lines of the box of wikitext, above which it is scrolled, in rem. */
const tallest = 12

/** The box of wikitext in rem. */
export const boxHeight = (shown: Shown): number =>
  Math.min(tallest, brokenLines(shown).length + (shown.whole ? 2 : 0)) + 0.625

/**
 * The text area for mending by hand in rem: as high as the row's wikitext, and room for the scroll
 * bar that its long lines bring.
 */
export const areaHeight = (wikitext: string): number =>
  Math.min(tallest, wikitext.replace(/\n+$/, '').split('\n').length) + 1.625

/** The lines a sign's message is given, in a room of that many rem. */
export function signLines(msg: Msg, sign: Sign, room: number, narrow: boolean): number {
  // Beside the message the button takes its room, under it its own line.
  return linesIn(signText(msg, sign), room - 2.5 - (narrow ? 0 : 15), 6)
}

/** How high the whole of a broken row's content is in rem, in a room of that many rem. */
export function brokenHeight(
  msg: Msg,
  shown: Shown,
  room: number,
  narrow: boolean,
  byHand = false
): number {
  const signs = shown.signs.reduce((sum, sign) => {
    // Each has its button, if only for the fix by hand.
    const fix = 2
    const words = signLines(msg, sign, room, narrow)
    return sum + (narrow ? words + fix : Math.max(words, fix))
  }, 0)
  // The padding, the line with the id and the button, the signs and the box.
  return 0.75 + 2 + signs + 0.25 + (byHand ? areaHeight(shown.wikitext) : boxHeight(shown))
}

/** The signs found in each row, by its key. */
export function signsByRow(findings: readonly ListFinding[]): ReadonlyMap<number, Sign[]> {
  const made = new Map<number, Sign[]>()
  for (const { row, sign } of findings) {
    if (row === undefined || !sign) continue
    const of = made.get(row)
    if (of) of.push(sign)
    else made.set(row, [sign])
  }
  return made
}

/** How a broken row of the page as read is told: its wikitext, what is wrong, and which it is. */
export interface Reading {
  wikitext: (row: number) => string
  offset: (row: number) => number
  /** The signs found in a row, by its key. */
  signs: (key: number) => Sign[] | undefined
}

export function brokenRow(
  row: RowView,
  columns: readonly Column[],
  language: string,
  read: Reading
) {
  const at = row.row!
  const wikitext = read.wikitext(at)
  const offset = read.offset(at)
  // A row that the reader refuses for what the signs do not name says why in general.
  const signs =
    read.signs(row.key) ?? (row.problem ? [{ kind: row.problem, row: at, text: '', at: [] }] : [])
  // Its id and the name of the monument: the first field of text that is no id.
  const name = columns.find(column => !column.id && column.field.kind === 'text')
  const known = [...columns.filter(column => column.id), name]
    .flatMap(column => {
      const value = column && row.values.get(column.field.name)
      if (!value) return []
      // The value of an unclosed row may run on over the fields that follow it.
      const line = value.split(/\n/)[0]!
      const short = line.length > 40 ? `${line.slice(0, 39)}…` : line
      return [`${labelIn(column.field.label, language)}: ${short}`]
    })
    .join(' · ')
  return { wikitext, offset, signs, known }
}
