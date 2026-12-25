import type { Long } from '../api/types'
import { language } from './messages'

/*
 * Numbers and dates as the language of the page writes them. A template that shows one is drawn
 * again when the language changes.
 */

/** Every digit of a coefficient. */
const allDigits = { maximumFractionDigits: 20 }

export function numberText(value: Long): string {
  return new Intl.NumberFormat(language.value).format(exact(value))
}

export function percentText(value: Long): string {
  return new Intl.NumberFormat(language.value, { style: 'unit', unit: 'percent' }).format(
    exact(value)
  )
}

/** A decimal as the API writes it, such as `0.8`. */
export function decimalText(value: string): string {
  return new Intl.NumberFormat(language.value, allDigits).format(Number(value))
}

/** Two days as `2025-01-31`, or one when they are the same. */
export function daysText(start: string, end: string): string {
  const format = new Intl.DateTimeFormat(language.value, { dateStyle: 'long', timeZone: 'UTC' })
  return format.formatRange(new Date(start), new Date(end))
}

export function instantText(instant: string, timeZone: string): string {
  return new Intl.DateTimeFormat(language.value, {
    dateStyle: 'long',
    timeStyle: 'short',
    timeZone
  }).format(new Date(instant))
}

export function listText(items: string[]): string {
  return new Intl.ListFormat(language.value).format(items)
}

/** `zone`, or `UTC` in a browser that does not know it: Java has names of its own. */
export function knownZone(zone: string): string {
  try {
    new Intl.DateTimeFormat('en', { timeZone: zone })
    return zone
  } catch {
    return 'UTC'
  }
}

/** Beyond 2^53 it comes as its digits. */
function exact(value: Long): number | bigint {
  return typeof value === 'string' ? BigInt(value) : value
}
