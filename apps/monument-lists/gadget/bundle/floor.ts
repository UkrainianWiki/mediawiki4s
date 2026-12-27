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
  'anchorName positionAnchor fieldSizing Highlight highlights EditContext Sanitizer documentPictureInPicture ' +
  // Of what these are asked of, one name is new and its like is not: they are told by both.
  'AbortSignal.any Promise.try RegExp.escape URL.parse Response.json Symbol.dispose Atomics.pause ' +
  'canParse transferToFixedLength resizable maxByteLength SuppressedError asyncDispose isRawJSON ' +
  'setFromBase64 setFromHex getFloat16 setFloat16 getSetCookie captureStackTrace selectRange ' +
  'exitFullscreen requestFullscreen fullscreenElement attachInternals ClipboardItem wakeLock ' +
  'userActivation getComposedRanges registerProperty computedStyleMap attributeStyleMap ' +
  'popoverTargetElement popoverTargetAction commandForElement customElementRegistry ariaNotify ' +
  'currentCSSZoom activeViewTransition ariaActiveDescendantElement ariaControlsElements ' +
  'ariaDescribedByElements ariaLabelledByElements'
).split(' ')

/** Those between the loader's floor (Chrome 73, Firefox 78, Safari 12.1) and the editor's. */
const afterLoader = (
  'at findLast findLastIndex toSorted toSpliced toReversed with hasOwn replaceAll matchAll ' +
  'allSettled any AggregateError WeakRef FinalizationRegistry structuredClone randomUUID ' +
  'replaceChildren ResizeObserver BroadcastChannel locks inert showModal adoptedStyleSheets ' +
  'replaceSync timeout ListFormat DisplayNames PluralRules RelativeTimeFormat'
).split(' ')

export const newer = { editor: afterEditor, loader: [...afterEditor, ...afterLoader] }

/** Events, by the text that they are listened to with. */
const events = new Set(
  'scrollend beforetoggle beforematch contentvisibilityautostatechange pagereveal pageswap'.split(' ')
)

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
    if (typeof value === 'string' && events.has(value)) found.add(value)
    if (node.type === 'MemberExpression') {
      const [of, name] = [node.object, node.property] as Node[]
      const asked = String(name!.name ?? name!.value)
      for (const one of [asked, `${of!.name}.${asked}`]) if (listed.has(one)) found.add(one)
    }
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
const inStyles = new RegExp(
  [
    ':(?:has|dir|state|active-view-transition-type)\\(|:(?:popover-open|user-valid|user-invalid|open)\\b',
    '@(?:starting-style|scope|property|position-try|view-transition|function)',
    // The words before a bracket, but for the end of a longer one.
    '(?<![\\w-])(?:light-dark|color-mix|(?:ok)?l(?:ab|ch)|color|image-set|anchor|anchor-size|' +
      'linear|shape|round|mod|rem|abs|sign|a?sin|a?cos|a?tan|atan2|pow|sqrt|hypot|log|exp|calc-size|if)\\(',
    '(?<![\\w-])(?:field-sizing|text-wrap(?:-\\w+)?|white-space-collapse|content-visibility|' +
      'contain-intrinsic-[\\w-]+|scrollbar-gutter|interpolate-size|transition-behavior|overlay|' +
      'text-box(?:-\\w+)?|(?:position-)?anchor(?:-\\w+)?|position-(?:area|try[\\w-]*)|' +
      '(?:animation|scroll|view)-timeline[\\w-]*|animation-range[\\w-]*|view-transition-\\w+|zoom)(?=\\s*:)',
    '\\((?:[a-z-]+|[\\d.]+[a-z]*)\\s*[<>]=?',
    '(?<![\\w#-])[\\d.]+(?:r?lh|cap|rcap|rch|rex|ric)\\b',
    '&'
  ].join('|'),
  'g'
)

/** With a prefix alone in the oldest browsers: Chrome 110 for a mask, Safari 16 for the other. */
const prefixed = /(?<![\w-])(?:mask(?:-\w+)?|backdrop-filter)(?=\s*:)/g

/** What stands within the rules: a rule in another, and what needs its prefixed twin beside it. */
function withinRules(style: string): string[] {
  const found: string[] = []
  /** The blocks that are open: whether each is a rule, whose text holds declarations. */
  const open: { rule: boolean; text: string }[] = []
  for (const [, before, sign] of style.matchAll(/([^{}]*)([{}])/g)) {
    const text = before!
    const inner = open.at(-1)
    if (inner) inner.text += text
    if (sign === '{') {
      const rule = !text.slice(text.lastIndexOf(';') + 1).trim().startsWith('@')
      if (rule && inner?.rule) found.push('nesting')
      open.push({ rule, text: '' })
      continue
    }
    const { rule, text: held } = open.pop() ?? { rule: false, text: '' }
    if (!rule) continue
    for (const [name] of held.matchAll(prefixed)) {
      if (!held.includes(`-webkit-${name}`)) found.push(name)
    }
  }
  return found
}

/** What a style uses that came after the editor's floor. */
export function beyondInStyle(style: string): string[] {
  const bare = style.replace(/\/\*[^]*?\*\/|"[^"]*"|url\([^)"]*\)/g, '')
  return [...new Set([...(bare.match(inStyles) ?? []), ...withinRules(bare)])]
}
