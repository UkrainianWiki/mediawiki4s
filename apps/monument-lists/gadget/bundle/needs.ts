// What the editor's templates ask of Codex, read as it is built, so that nobody keeps a list.
import { parse } from 'vue/compiler-sfc'

/** The kinds of a template's parts, as Vue's compiler numbers them. */
const attribute = 6
const directive = 7

interface Part {
  type: number
  tag?: string
  name?: string
  arg?: { content: string }
  exp?: { content: string }
  props?: Part[]
  children?: Part[]
}

const camel = (name: string): string => name.replace(/-(\w)/g, (_, letter) => letter.toUpperCase())

/** The names that an attribute or a directive of a component gives a value to. */
function named({ type, name, arg, exp }: Part): string[] {
  if (type === attribute) return [camel(name!)]
  if (type !== directive) return []
  if (name === 'model') return [arg ? camel(arg.content) : 'modelValue']
  if (name !== 'bind') return []
  if (arg) return [camel(arg.content)]
  // An object: the keys that are written in it.
  return [...exp!.content.matchAll(/[{,]\s*(\w+)\s*:/g)].map(([, key]) => key!)
}

/**
 * The properties that single-file components give to each component of `codex`. What is no property
 * of it, a `class` or an `aria-label`, goes to its element and needs nothing of Codex.
 */
export function propsUsed(files: string[], codex: object): Record<string, string[]> {
  const components = codex as Record<string, { props?: object } | undefined>
  const used = new Map<string, Set<string>>()
  const walk = (part: Part): void => {
    if (part.tag?.startsWith('Cdx')) {
      const component = components[part.tag]
      if (!component) throw new Error(`Codex has no component ${part.tag}`)
      const all = used.get(part.tag) ?? new Set()
      used.set(part.tag, all)
      for (const name of (part.props ?? []).flatMap(named)) {
        if (name in (component.props ?? {})) all.add(name)
      }
    }
    part.children?.forEach(walk)
  }
  for (const file of files) {
    const { template } = parse(file).descriptor
    if (template?.ast) walk(template.ast as unknown as Part)
  }
  return Object.fromEntries([...used].sort().map(([name, props]) => [name, [...props].sort()]))
}
