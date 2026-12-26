// The signs that the markup of a list is broken, each with its place and the piece as written. Here
// they are only found, as at each keystroke; the fixes of one are asked of fixes.ts when wanted.
import type { ListConfig } from '../config/lists.ts'
import { found, valueFound, type Found } from './detect.ts'
import type { Page } from './wikitext/page.ts'

export { nearField, type Doubled } from './detect.ts'
export { fixesOf, fixesOfValue, type Fix } from './fixes.ts'

export interface Sign extends Found {
  /** The piece as written, its blanks collapsed, cut where long. */
  text: string
}

const longest = 60

function shown(source: string, { kind, at }: Found): string {
  const span = kind === 'duplicate-param' ? at.at(-1) : at[0]
  const piece = span ? source.slice(span.start, span.end).replace(/\s+/g, ' ') : ''
  return piece.length > longest ? `${piece.slice(0, longest)}…` : piece
}

const byPage = new WeakMap<ListConfig, WeakMap<Page, Sign[]>>()

export function signsOf(page: Page, config: ListConfig): Sign[] {
  let pages = byPage.get(config)
  if (!pages) byPage.set(config, (pages = new WeakMap()))
  let signs = pages.get(page)
  if (!signs) {
    signs = found(page, config).map(sign => ({
      ...sign,
      ...(sign.inValue && { inValue: sign.inValue }),
      text: shown(page.text, sign)
    }))
    pages.set(page, signs)
  }
  return signs
}

const none: Sign[] = []

// By what was found, which is kept between the keystrokes.
const ofValue = new WeakMap<Found[], Sign[]>()

/** The signs of a value alone, their places in it. */
export function valueSigns(field: string, value: string, config: ListConfig): Sign[] {
  const signs = valueFound(field, value, config)
  // Most cells: nothing is made or kept for them.
  if (signs.length === 0) return none
  let made = ofValue.get(signs)
  if (!made) {
    made = signs.map(sign => ({
      ...sign,
      at: [],
      text: sign.kind === 'unknown-field' ? field : shown(value, sign)
    }))
    ofValue.set(signs, made)
  }
  return made
}
