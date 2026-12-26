// A photo's name out of what a person pasted: a link as it stands in an article, or the address of
// the file's page. The most frequent break in the lists' history is such a paste left as it was.

export interface CleanedPhoto {
  name: string
  /** The pieces taken off, as they stood, for the person to be told. */
  taken: string[]
  /** Whether the name was read from an address. */
  address: boolean
}

/** The hosts whose addresses name a file of the wikis. */
const wikis = /^(?:[\w-]+\.)*(?:wikimedia|wikipedia)\.org$/i

const escaped = (text: string): string => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

const namespaceOf = (prefixes: readonly string[]): RegExp =>
  new RegExp(`^(?:${['File', 'Image', ...prefixes].map(escaped).join('|')})[ _]*:[ _]*`, 'iu')

function decoded(text: string): string {
  try {
    return decodeURIComponent(text)
  } catch {
    return text
  }
}

/** Where the link that the text opens with ends, links within it and all. */
function linkEnd(text: string): number | undefined {
  let depth = 0
  for (const found of text.matchAll(/\[\[|\]\]/g)) {
    depth += found[0] === '[[' ? 1 : -1
    if (depth === 0) return found.index + 2
  }
  return undefined
}

/** An address of a wiki, with its scheme or without one. */
const wikiAddress = /^(?:(?:https?:)?\/\/\S+|(?:[\w-]+\.)*(?:wikimedia|wikipedia)\.org\/\S+)$/i

/** The file's name in the address of its page or of the file itself; none for another address. */
function fromAddress(text: string, namespace: RegExp): string | undefined {
  let url: URL
  try {
    url = new URL(text)
  } catch {
    return undefined
  }
  if (!wikis.test(url.hostname)) return undefined
  if (url.hostname.toLowerCase() === 'upload.wikimedia.org') {
    const parts = url.pathname.split('/')
    const name = parts.includes('thumb') ? parts.at(-2) : parts.at(-1)
    return name ? decoded(name) : undefined
  }
  const media = /^#\/media\/(.+)$/.exec(url.hash)?.[1]
  const titled = url.searchParams.get('title')
  // A question mark of a name, where nobody encoded it, begins what only looks like a query.
  const rest = url.search && !url.search.includes('=') ? url.search : ''
  const path = /^\/wiki\/(.+)$/.exec(url.pathname + rest)?.[1]
  const title = media !== undefined ? decoded(media) : (titled ?? (path && decoded(path)))
  if (!title || !namespace.test(title)) return undefined
  return title.replace(namespace, '')
}

export function cleanPhoto(text: string, prefixes: readonly string[] = []): CleanedPhoto {
  const namespace = namespaceOf(prefixes)
  let written = text.trim()
  const left = { name: text, taken: [], address: false }
  // A comment is the writer's own note: what is in it cannot be told from the name.
  if (written.includes('<!--')) return left
  if (wikiAddress.test(written)) {
    const full = /^https?:/i.test(written) ? written : `https://${written.replace(/^\/\//, '')}`
    const found = fromAddress(full, namespace)
    return found === undefined
      ? left
      : { name: found.replace(/_/g, ' ').trim(), taken: [], address: true }
  }
  // Of several files put as links, the first is taken and the others are told of.
  let others = ''
  const end = written.startsWith('[[') ? linkEnd(written) : undefined
  if (end !== undefined) {
    const link = written.slice(2, end).replace(/^\s*:?\s*/, '')
    const after = written.slice(end).trim()
    if (namespace.test(link) && after.includes('[[')) {
      others = after
      written = written.slice(0, end)
    }
  }
  const taken: string[] = []
  let name = written
  const take = (form: RegExp): string => {
    const found = form.exec(name)?.[0]
    if (found === undefined) return ''
    name = name.replace(form, '').trim()
    return found.trim()
  }
  const opening = take(/^\[\[\s*:?/)
  const prefix = take(namespace)
  const closing = take(/\]\]$/)
  const bar = take(/\|[\s\S]*$/)
  for (const piece of [opening, prefix, bar, closing, others]) if (piece) taken.push(piece)
  if (name.includes('_')) {
    name = name.replace(/_+/g, ' ').trim()
    taken.push('_')
  }
  return { name: taken.length ? name : text, taken, address: false }
}
