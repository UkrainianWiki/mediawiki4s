import type { Long } from '../api/types'
import { language, msg } from './messages'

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
 * half up. A text that is no number is not known, and never 0.
 */
export function moneyText(amount: string): string {
  const { sign, whole, fraction } = rounded(amount, cents) ?? {}
  if (whole === undefined) return msg('mark-not-known')
  return `${sign}${decimalText(`${whole}.${fraction}`)}`
}

/** The digits of a rate after the point. */
const ofRate = 4

/** What one money is in another, with four digits after the point at most. */
export function rateText(rate: string): string {
  const { whole, fraction } = rounded(plain(rate), ofRate) ?? {}
  if (whole === undefined) return msg('mark-not-known')
  const digits = fraction!.replace(/0+$/, '')
  // A rate that would be 0 is shown as it is.
  if (whole === '0' && !digits) return decimalText(rate)
  return decimalText(digits ? `${whole}.${digits}` : whole)
}

/**
 * A decimal with so many `digits` after the point, rounded half up; none for a text that is no
 * decimal. It is never a number of JavaScript, which would not be exact.
 */
function rounded(value: string, digits: number) {
  const [, sign, whole, fraction = ''] = /^(-?)(\d+)(?:\.(\d+))?$/.exec(value) ?? []
  if (whole === undefined) return undefined
  const all = fraction.padEnd(digits + 1, '0')
  const sum = BigInt(whole + all.slice(0, digits)) + (all[digits]! >= '5' ? 1n : 0n)
  const text = sum.toString().padStart(digits + 1, '0')
  return {
    sign: sum ? sign! : '',
    whole: text.slice(0, -digits),
    fraction: text.slice(-digits)
  }
}

/** Whether two sums as the API writes them are one, however they are written. */
export function isSameAmount(one: string | null, other: string | null): boolean {
  return one === other || (one !== null && other !== null && bare(one) === bare(other))
}

/** A decimal without the zeros that say nothing. */
function bare(amount: string): string {
  const [, sign, whole, fraction = ''] = /^(-?)0*(\d+)(?:\.(\d*?)0*)?$/.exec(amount) ?? []
  if (whole === undefined) return amount
  return whole === '0' && !fraction ? '0' : `${sign}${whole}.${fraction}`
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

/** One of these. */
export function orText(items: string[]): string {
  return new Intl.ListFormat(language.value, { type: 'disjunction' }).format(items)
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
