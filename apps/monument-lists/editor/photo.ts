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
  const path = /^\/wiki\/(.+)$/.exec(url.pathname)?.[1]
  const title = media !== undefined ? decoded(media) : (titled ?? (path && decoded(path)))
  if (!title || !namespace.test(title)) return undefined
  return title.replace(namespace, '')
}

export function cleanPhoto(text: string, prefixes: readonly string[] = []): CleanedPhoto {
  const namespace = namespaceOf(prefixes)
  const written = text.trim()
  if (/^https?:\/\/\S+$/i.test(written)) {
    const found = fromAddress(written, namespace)
    return found === undefined
      ? { name: text, taken: [], address: false }
      : { name: found.replace(/_/g, ' ').trim(), taken: [], address: true }
  }
  const taken: string[] = []
  let name = written
  const take = (form: RegExp): string => {
    const found = form.exec(name)?.[0]
    if (found === undefined) return ''
    name = name.replace(form, '').trim()
    return found.trim()
  }
  const opening = take(/^\[\[/)
  const prefix = take(namespace)
  const closing = take(/\]\]$/)
  const bar = take(/\|[\s\S]*$/)
  for (const piece of [opening, prefix, bar, closing]) if (piece) taken.push(piece)
  if (name.includes('_')) {
    name = name.replace(/_+/g, ' ').trim()
    taken.push('_')
  }
  return { name: taken.length ? name : text, taken, address: false }
}
