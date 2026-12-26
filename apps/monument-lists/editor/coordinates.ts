// A point as people paste it: two numbers, degrees with minutes and seconds, or the address of a
// map. What cannot be read in one way only is not read at all, since a guess here puts a monument
// somewhere else without anybody seeing it.

export interface Coordinates {
  lat: string
  lon: string
}

/** The digits after the point that a list's coordinates are given at most. */
const mostDecimals = 6

const decimals = (number: string): number => number.split('.')[1]?.length ?? 0

/** The number as a list writes it: its own digits, or rounded where it has too many. */
function written(number: string): string {
  return decimals(number) > mostDecimals ? Number(number).toFixed(mostDecimals) : number
}

function pair(lat: string, lon: string): Coordinates | null {
  if (Math.abs(Number(lat)) > 90 || Math.abs(Number(lon)) > 180) return null
  return { lat: written(lat), lon: written(lon) }
}

const number = String.raw`-?\d+(?:\.\d+)?`
/** Where an address of a map holds the point, the surest first: a place before the view of it. */
const inAddress = [
  new RegExp(`!3d(${number})!4d(${number})`),
  new RegExp(`[?&]mlat=(${number})&(?:[^#]*&)?mlon=(${number})`),
  new RegExp(`[?&](?:q|query|ll)=(${number}),(${number})`),
  new RegExp(`[@](${number}),(${number})`),
  new RegExp(`#map=\\d+(?:\\.\\d+)?/(${number})/(${number})`)
]

function fromAddress(address: string): Coordinates | null {
  let read = address
  try {
    read = decodeURIComponent(address)
  } catch {
    // A stray % leaves the address as it is.
  }
  for (const form of inAddress) {
    const found = form.exec(read)
    if (found) return pair(found[1]!, found[2]!)
  }
  return null
}

// A comma between digits is a decimal one only where something else parts the two numbers.
function plainPair(text: string): Coordinates | null {
  const forms = [
    /^(-?\d+(?:\.\d+)?)(?:\s*[;,]\s+|\s*;\s*|\s+)(-?\d+(?:\.\d+)?)$/,
    /^(-?\d+\.\d+),(-?\d+\.\d+)$/,
    /^(-?\d+(?:,\d+)?)(?:\s*;\s*|,?\s+)(-?\d+(?:,\d+)?)$/
  ]
  for (const form of forms) {
    const found = form.exec(text)
    if (found) return pair(found[1]!.replace(',', '.'), found[2]!.replace(',', '.'))
  }
  return null
}

/** The letters of the four sides, in both alphabets, each with whether it names a latitude. */
const sides: Record<string, { lat: boolean; sign: 1 | -1 }> = {
  N: { lat: true, sign: 1 },
  S: { lat: true, sign: -1 },
  E: { lat: false, sign: 1 },
  W: { lat: false, sign: -1 },
  пн: { lat: true, sign: 1 },
  пд: { lat: true, sign: -1 },
  сх: { lat: false, sign: 1 },
  зх: { lat: false, sign: -1 }
}

// "пн. ш." and "сх. д." as one letter each.
const side = String.raw`(?:[NSEW]|(?:пн|пд|сх|зх)\.?(?:\s*[шд]\.?)?)`
const part = String.raw`\d+(?:[.,]\d+)?`
const angle = new RegExp(
  `(${side})?\\s*(-)?(${part})\\s*°\\s*(?:(${part})\\s*['′’]\\s*)?` +
    `(?:(${part})\\s*(?:"|″|”|''|′′)\\s*)?(${side})?`,
  'giu'
)

interface Angle {
  lat?: boolean
  value: string
}

function angleOf(found: RegExpExecArray): Angle | null {
  const [, before, minus, degrees, minutes, seconds, after] = found
  const [d, m, s] = [degrees, minutes, seconds].map(text => text?.replace(',', '.'))
  if (Number(m ?? 0) >= 60 || Number(s ?? 0) >= 60) return null
  const letter = (before ?? after)?.match(/^\p{L}+/u)?.[0]
  const named = letter === undefined ? undefined : sides[letter.length === 1 ? letter.toUpperCase() : letter.toLowerCase()]
  const value = Number(d) + Number(m ?? 0) / 60 + Number(s ?? 0) / 3600
  // As many decimals as say the finest unit written: two for minutes, four for seconds.
  const fine =
    s !== undefined ? 4 + decimals(s) : m !== undefined ? 2 + decimals(m) : decimals(d!)
  const sign = (minus ? -1 : 1) * (named?.sign ?? 1)
  return { lat: named?.lat, value: (sign * value).toFixed(Math.min(mostDecimals, fine)) }
}

function fromDegrees(text: string): Coordinates | null {
  const found = [...text.matchAll(angle)]
  if (found.length !== 2) return null
  // Nothing but the two angles and what parts them.
  if (text.replace(angle, '').replace(/[\s,;]/g, '') !== '') return null
  let [one, other] = found.map(angleOf)
  if (!one || !other) return null
  if (one.lat === false || other.lat === true) [one, other] = [other, one]
  if (one.lat === false || other.lat === true) return null
  return pair(one.value, other.value)
}

export function parseCoordinates(text: string): Coordinates | null {
  const read = text.trim().replace(/−/g, '-')
  if (/^(?:https?:)?\/\//i.test(read)) return fromAddress(read)
  if (read.includes('°')) return fromDegrees(read)
  return plainPair(read)
}
