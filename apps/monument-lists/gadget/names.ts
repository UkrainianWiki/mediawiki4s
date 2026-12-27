// What a component of Codex has, by name: for what the editor asks of it as it is built, and for
// what a wiki's version of it lacks.

export interface Component {
  props?: object
  emits?: string[] | object
}

export const camel = (name: string): string =>
  name.replace(/-(\w)/g, (_, letter: string) => letter.toUpperCase())

/** An event is told from a property by this before its name. */
export const event = '@'

/** The names of a component's properties, and of its events with their mark. */
export function namesOf({ props = {}, emits = [] }: Component): Set<string> {
  const events = Array.isArray(emits) ? (emits as string[]) : Object.keys(emits)
  return new Set([...Object.keys(props), ...events.map(name => event + camel(name))])
}
