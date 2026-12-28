/*
 * The parts of a payment while a person types them. The sums are whole numbers of the smallest part
 * that the payment has, never numbers of JavaScript, which would not be exact. The bot checks them
 * again when they are saved.
 */

/** The digits after the point that every sum may have. */
const cents = 2

function digitsOf(amount: string): number {
  return Math.max(cents, amount.split('.')[1]?.length ?? 0)
}

function toUnits(amount: string, digits: number): bigint {
  const [whole = '0', fraction = ''] = amount.split('.')
  return BigInt(whole + fraction.padEnd(digits, '0'))
}

function toText(units: bigint, digits: number): string {
  const text = String(units).padStart(digits + 1, '0')
  return `${text.slice(0, -digits)}.${text.slice(-digits)}`
}

/** A sum without its sign. */
export function plainAmount(amount: string): string {
  return amount.replace(/^-/, '')
}

/** A sum above 0 as a person types it, with a comma or a point; none when it is something else. */
function typedAmount(typed: string, digits: number): string | undefined {
  const bare = typed.replace(/\s/g, '').replace(',', '.')
  const [, whole, fraction = ''] = /^(\d{1,15})(?:\.(\d*))?$/.exec(bare) ?? []
  if (whole === undefined || fraction.length > digits || !/[1-9]/.test(whole + fraction)) {
    return undefined
  }
  return fraction ? `${whole}.${fraction}` : whole
}

export interface Divided {
  /** What is to be sent of each part, with the sign of the payment; none for what is no sum. */
  amounts: (string | undefined)[]
  /** What the parts lack, without a sign; none when they are too much. */
  rest: string | undefined
  /** By how much they are too much. */
  over: string | undefined
  isWhole: boolean
}

/** The parts of a payment of `amount` as they are `typed`. */
export function divided(amount: string, typed: string[]): Divided {
  const digits = digitsOf(amount)
  const sign = amount.startsWith('-') ? '-' : ''
  const given = typed.map((one) => typedAmount(one, digits))
  const sum = given.reduce((all, one) => all + (one === undefined ? 0n : toUnits(one, digits)), 0n)
  const left = toUnits(plainAmount(amount), digits) - sum
  return {
    amounts: given.map((one) => (one === undefined ? undefined : sign + one)),
    rest: left < 0n ? undefined : toText(left, digits),
    over: left < 0n ? toText(-left, digits) : undefined,
    isWhole: left === 0n && given.every((one) => one !== undefined)
  }
}
