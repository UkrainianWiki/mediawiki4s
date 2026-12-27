// What a built file uses that the oldest browsers it is for do not have: Chrome 110, Firefox 115
// and Safari 16 for the editor, and for the loader those that MediaWiki 1.47 gives scripts to.
// The versions are of MDN's data, https://github.com/mdn/browser-compat-data (8.1.14).
import { parse } from 'acorn'

/** Names of the language and of the page that came after the editor's floor. */
const afterEditor = (
  // A method of an iterator (`map.values().map(…)`) has an array's name: the types' `lib` refuses it.
  'Iterator Segmenter DurationFormat Temporal Float16Array DisposableStack AsyncDisposableStack ' +
  'groupBy fromAsync withResolvers isWellFormed toWellFormed getOrInsert getOrInsertComputed ' +
  'union intersection difference symmetricDifference isSubsetOf isSupersetOf isDisjointFrom ' +
  'waitAsync isError rawJSON sumPrecise f16round fromBase64 toBase64 fromHex toHex ' +
  'getTextInfo getWeekInfo getCalendars getCollations getHourCycles getNumberingSystems getTimeZones ' +
  'requestIdleCallback cancelIdleCallback URLPattern CloseWatcher navigation scheduler cookieStore ' +
  'showPopover hidePopover togglePopover requestClose closedBy popover checkVisibility moveBefore ' +
  'startViewTransition setHTMLUnsafe getHTML parseHTMLUnsafe caretPositionFromPoint onscrollend ' +
  'anchorName positionAnchor fieldSizing Highlight highlights EditContext Sanitizer documentPictureInPicture'
).split(' ')

/** Those between the loader's floor (Chrome 73, Firefox 78, Safari 12.1) and the editor's. */
const afterLoader = (
  'at findLast findLastIndex toSorted toSpliced toReversed with hasOwn replaceAll matchAll ' +
  'allSettled any AggregateError WeakRef FinalizationRegistry structuredClone randomUUID ' +
  'replaceChildren ResizeObserver BroadcastChannel locks inert showModal adoptedStyleSheets ' +
  'replaceSync timeout ListFormat DisplayNames PluralRules RelativeTimeFormat'
).split(' ')

export const newer = { editor: afterEditor, loader: [...afterEditor, ...afterLoader] }

interface Node {
  type: string
  computed?: boolean
  name?: string
  value?: unknown
  regex?: { pattern: string; flags: string }
  [key: string]: unknown
}
const isNode = (value: unknown): value is Node =>
  typeof value === 'object' && value !== null && 'type' in value

/** Safari has it since 16.4; of a text, which may become an expression, it is told too. */
const lookbehind = /\(\?<[=!]/

/** Those of `names` that the code speaks of, and the forms of expressions beyond the floor. */
export function beyond(code: string, names: string[]): string[] {
  const listed = new Set(names)
  const found = new Set<string>()
  const walk = (node: Node): void => {
    if (node.type === 'Identifier' && listed.has(node.name!)) found.add(node.name!)
    const { regex, value } = node
    const text = regex ? regex.pattern : value
    const raw = (value as { raw?: unknown } | null | undefined)?.raw ?? text
    if (typeof raw === 'string' && lookbehind.test(raw)) found.add('lookbehind')
    if (regex?.flags.includes('v')) found.add('the flag v')
    for (const part of Object.values(node).flat()) if (isNode(part)) walk(part)
  }
  walk(parse(code, { ecmaVersion: 'latest', sourceType: 'script' }) as unknown as Node)
  return [...found].sort()
}

/** What a style may lose without a loss to the reader is not here: a scroll bar's width. */
const inStyles =
  /:has\(|@starting-style|@scope|@property|@position-try|(?:light-dark|color-mix|anchor|linear|round)\(|(?:field-sizing|text-wrap|content-visibility|scrollbar-gutter|interpolate-size|position-anchor)(?=\s*:)|&/g

/** What a style uses that came after the editor's floor. */
export const beyondInStyle = (style: string): string[] => [
  ...new Set(style.replace(/\/\*[^]*?\*\/|"[^"]*"/g, '').match(inStyles) ?? [])
]
