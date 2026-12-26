// The fixes of a finding that is a sign of broken markup, as something that can be taken: asked
// when wanted, since each is tried on the whole page, and then kept for as long as the page is.
import type { ListConfig } from '../../config/lists.ts'
import { fixesOf, fixesOfValue, type Fix, type Sign } from '../signs.ts'
import type { Page } from '../wikitext/page.ts'

/** A fix of a row, with what it was made of, to see that the page and the value are still those. */
export interface Offer {
  key: number
  sign: Sign
  fix: Fix
  page: Page
  /** The value the fix is of, and the field. */
  field?: string
  value?: string
}

const ofPage = new WeakMap<Page, WeakMap<Sign, Fix[]>>()
const safeOfPage = new WeakMap<Page, WeakMap<Sign, Fix[]>>()

/** `value` is that of the sign's field as the row holds it now. */
export function offersOf(
  page: Page,
  config: ListConfig,
  key: number,
  sign: Sign,
  value: string | undefined,
  safeOnly = false
): Offer[] {
  // What is known of all the fixes answers for the safe ones too.
  const of = safeOnly && !ofPage.get(page)?.has(sign) ? safeOfPage : ofPage
  let known = of.get(page)
  if (!known) of.set(page, (known = new WeakMap()))
  // A sign of a value alone may be that of many cells: it is asked by its value each time, which is
  // cheap, where one of the page is tried on the page and kept.
  const ofValue = sign.row === undefined
  let fixes = ofValue ? undefined : known.get(sign)
  if (!fixes) {
    if (!ofValue) known.set(sign, (fixes = fixesOf(page, sign, config, safeOnly)))
    else if (sign.field === undefined || value === undefined) fixes = []
    else fixes = fixesOfValue(sign.field, value, sign, config)
  }
  return fixes.map(fix => ({
    key,
    sign,
    fix,
    page,
    ...(sign.field !== undefined && { field: sign.field }),
    ...(value !== undefined && { value })
  }))
}

/** Whether the fixes have been asked for already, so that asking costs nothing. */
export const isKnownOffer = (page: Page, sign: Sign): boolean =>
  ofPage.get(page)?.has(sign) === true
