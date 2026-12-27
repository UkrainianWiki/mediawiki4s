// A point as people paste it: two numbers, degrees with minutes and seconds, or the address of a
// map. What cannot be read in one way only is not read at all, since a guess here puts a monument
// somewhere else without anybody seeing it.

export interface Coordinates {
  lat: string
  lon: string
  /** Read from the middle of a map's view, for want of a marked point. */
  centre?: true
}

/** The digits after the point that a list's coordinates are given at most. */
const mostDecimals = 6

const decimals = (number: string): number => number.split('.')[1]?.length ?? 0

/** The number as a list writes it: its own digits, or rounded where it has too many. */
export function written(number: string): string {
  return decimals(number) > mostDecimals ? Number(number).toFixed(mostDecimals) : number
}

function pair(lat: string, lon: string): Coordinates | null {
  if (Math.abs(Number(lat)) > 90 || Math.abs(Number(lon)) > 180) return null
  return { lat: written(lat), lon: written(lon) }
}

/** OpenStreetMap and Google Maps, whose addresses write the latitude first. Others may not. */
const openStreetMap = /^(?:www\.)?(?:openstreetmap|osm)\.org$/i
const google = /^(?:www\.|maps\.)?google(?:\.[a-z]{2,3}){1,2}$/i

const number = String.raw`-?\d+(?:\.\d+)?`
const numbers = new RegExp(`^(${number}),\\s*(${number})$`)

function fromNumbers(text: string | undefined): Coordinates | null {
  const found = numbers.exec(text?.trim() ?? '')
  return found ? pair(found[1]!, found[2]!) : null
}

/** The point that an address names, as against what its map happens to show. */
function namedPoint(url: URL, path: string): Coordinates | null {
  const data = new RegExp(`!3d(${number})!4d(${number})`).exec(path)
  if (data) return pair(data[1]!, data[2]!)
  for (const name of ['q', 'query']) {
    // Google writes `loc:` before a point, and may give it a name in brackets after it.
    const asked = url.searchParams.get(name)?.replace(/^loc:/, '').replace(/\s*\(.*\)$/, '')
    const found = fromNumbers(asked)
    if (found) return found
  }
  // A plus stands for a space in a path too, as the maps write it.
  const sought = /\/(?:search|place)\/([^/]+)/.exec(path)?.[1]?.replace(/\+/g, ' ')
  if (sought !== undefined) {
    const found = sought.includes('°') ? fromDegrees(sought) : fromNumbers(sought)
    if (found) return found
  }
  // OpenStreetMap's marker, and its search for what stands at a point.
  const searched = openStreetMap.test(url.hostname) && /^\/search\/?$/.test(path)
  for (const names of [['mlat', 'mlon'], ...(searched ? [['lat', 'lon']] : [])]) {
    const [lat, lon] = names.map(name => url.searchParams.get(name))
    if (lat && lon) return fromNumbers(`${lat},${lon}`)
  }
  return null
}

function centre(url: URL, path: string): Coordinates | null {
  const viewed =
    new RegExp(`@(${number}),(${number})`).exec(path) ??
    new RegExp(`^#map=\\d+(?:\\.\\d+)?/(${number})/(${number})`).exec(url.hash)
  const found = viewed
    ? pair(viewed[1]!, viewed[2]!)
    : fromNumbers(url.searchParams.get('ll') ?? undefined)
  return found && { ...found, centre: true }
}

function fromAddress(address: string): Coordinates | null {
  let url: URL
  let path: string
  try {
    url = new URL(address.startsWith('//') ? `https:${address}` : address)
    path = decodeURIComponent(url.pathname)
  } catch {
    return null
  }
  const maps =
    openStreetMap.test(url.hostname) ||
    (google.test(url.hostname) &&
      (url.hostname.startsWith('maps.') || /^\/maps(?:\/|$)/.test(path)))
  // Directions name two points or more, and which is meant cannot be told.
  if (!maps || /\/(?:dir|directions)(?:\/|$)/.test(path)) return null
  return namedPoint(url, path) ?? centre(url, path)
}

// A comma between digits is a decimal one only where something else parts the two numbers. Both
// numbers have decimals, and one of them three at least, as a point of a map does: without that
// they may be a house and a flat, or two sizes.
function plainPair(text: string): Coordinates | null {
  const forms = [
    /^(-?\d+\.\d+)(?:\s*[;,]\s*|\s+)(-?\d+\.\d+)$/,
    /^(-?\d+,\d+)(?:\s*;\s*|,?\s+)(-?\d+,\d+)$/
  ]
  for (const form of forms) {
    const found = form.exec(text)
    if (!found) continue
    const [lat, lon] = [found[1]!.replace(',', '.'), found[2]!.replace(',', '.')]
    return Math.max(decimals(lat), decimals(lon)) < 3 ? null : pair(lat, lon)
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
  // A fraction of a unit beside the finer one says two things.
  if ((decimals(d!) && m !== undefined) || (decimals(m ?? '') && s !== undefined)) return null
  // As do a minus and a side.
  if (minus && (before ?? after) !== undefined) return null
  // Whole degrees alone, with no side told, are as likely to be no place.
  if (!decimals(d!) && m === undefined && s === undefined && (before ?? after) === undefined) {
    return null
  }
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

// Decimal degrees told by the letters of the sides alone, without the sign of degrees.
const lettered = new RegExp(
  `^(?:${side}\\s*)?\\d+[.,]\\d+(?:\\s*${side})?[\\s,;]+(?:${side}\\s*)?\\d+[.,]\\d+(?:\\s*${side})?$`,
  'iu'
)
const hasSide = new RegExp(side, 'giu')

export function parseCoordinates(text: string): Coordinates | null {
  // A minus is typed as a dash or as the sign of minus too.
  const read = text.trim().replace(/[−–]/g, '-')
  if (/^(?:https?:)?\/\//i.test(read)) return fromAddress(read)
  if (read.includes('°')) return fromDegrees(read)
  if (lettered.test(read) && read.match(hasSide)?.length === 2) {
    return fromDegrees(read.replace(/\d+[.,]\d+/g, '$&°'))
  }
  return plainPair(read)
}
