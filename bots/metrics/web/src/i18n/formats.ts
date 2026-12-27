import type { Long } from '../api/types'
import { language } from './messages'

/*
 * Numbers and dates as the language of the page writes them. A template that shows one is drawn
 * again when the language changes.
 */

export function numberText(value: Long): string {
  return new Intl.NumberFormat(language.value).format(exact(value))
}

export function percentText(value: Long): string {
  return new Intl.NumberFormat(language.value, { style: 'unit', unit: 'percent' }).format(
    exact(value)
  )
}

/**
 * A decimal that is not negative, as the API writes it, such as `0.8`, with every digit. The older
 * browsers that the page is built for would round it: they format numbers only, with 20 digits
 * after the point at most. One with an exponent, as `1e-7` is written, is taken too.
 */
export function decimalText(value: string): string {
  const format = new Intl.NumberFormat(language.value)
  const [whole = '', fraction] = plain(value).split('.')
  const text = format.format(BigInt(whole))
  if (fraction === undefined) return text
  const point = format.formatToParts(0.5).find(({ type }) => type === 'decimal')?.value ?? '.'
  return text + point + fraction
}

/** `value` without an exponent. */
function plain(value: string): string {
  const [, whole = '', fraction = '', exponent] = /^(\d+)(?:\.(\d+))?e([+-]?\d+)$/i.exec(value) ?? []
  if (exponent === undefined) return value
  const point = whole.length + Number(exponent)
  const digits = (whole + fraction).padStart(whole.length + fraction.length + Math.max(0, 1 - point), '0')
  const at = Math.max(1, point)
  const rest = digits.slice(at)
  return digits.slice(0, at).padEnd(at, '0') + (rest && `.${rest}`)
}

/** The digits of a sum after the point. */
const cents = 2

/**
 * A sum of money as the API writes it, such as `-1234.5`, with two digits after the point, rounded
 * half up. It is never a number of JavaScript, which would not be exact.
 */
export function moneyText(amount: string): string {
  const [, sign, whole = '0', fraction = ''] = /^(-?)(\d+)(?:\.(\d+))?$/.exec(amount) ?? []
  const digits = fraction.padEnd(cents + 1, '0')
  const all = BigInt(whole + digits.slice(0, cents)) + (digits[cents]! >= '5' ? 1n : 0n)
  const text = all.toString().padStart(cents + 1, '0')
  const shown = decimalText(`${text.slice(0, -cents)}.${text.slice(-cents)}`)
  return sign && all ? `-${shown}` : shown
}

/** Two days as `2025-01-31`, or one when they are the same. */
export function daysText(start: string, end: string): string {
  const format = new Intl.DateTimeFormat(language.value, { dateStyle: 'long', timeZone: 'UTC' })
  return format.formatRange(new Date(start), new Date(end))
}

/** A day as `2025-01-31`. */
export function dayText(day: string): string {
  return daysText(day, day)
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
