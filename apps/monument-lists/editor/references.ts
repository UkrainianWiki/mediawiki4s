// The orders that a reference names, as the templates of a field's value.
import { partsFrom } from './parts.ts'
import { templateNames, type Templates } from './wikitext/page.ts'

const comment = /<!--[\s\S]*?(?:-->|$)/g
// The start of a call of a template: its name, up to its bar or its end.
const call = /\{\{([^|{}]*)(?=\||\}\}|$)/g

/** Whether the value names the order already, by this template, outside comments. */
export function namesOrder(
  value: string,
  template: string,
  key: string,
  prefixes: Templates['prefixes']
): boolean {
  const templateOf = templateNames({ row: [template], header: [], prefixes })
  const read = value.replace(comment, '')
  return [...read.matchAll(call)].some(found => {
    if (templateOf(found[1]!) === undefined) return false
    const [, ...parameters] = partsFrom(read, found.index + found[0].length)
    return parameters.some(({ text, equals }, at) => {
      if (equals === undefined) return at === 0 && text.trim() === key
      return text.slice(0, equals).trim() === '1' && text.slice(equals + 1).trim() === key
    })
  })
}

/** The value with the order's template after what it holds; as it was where it has it already. */
export function withOrder(
  value: string,
  template: string,
  key: string,
  prefixes: Templates['prefixes']
): string {
  return namesOrder(value, template, key, prefixes) ? value : `${value}{{${template}|${key}}}`
}
