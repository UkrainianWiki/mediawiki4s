/** The elements that have a role by themselves, as far as the page uses them. */
const native: Record<string, string> = {
  button: 'button',
  checkbox: 'input[type=checkbox]',
  group: 'fieldset',
  heading: 'h1, h2, h3, h4, h5',
  link: 'a[href]',
  list: 'ul, ol',
  listitem: 'li',
  main: 'main',
  radio: 'input[type=radio]',
  row: 'tr',
  searchbox: 'input[type=search]',
  table: 'table',
  textbox: 'input[type=text], textarea'
}

/** What is shown and has the role `role`, its name being or holding `name`, as assistive tools see it. */
export function allByRole(role: string, name?: string | RegExp): HTMLElement[] {
  const selector = [`[role=${role}]`, native[role]].filter(Boolean).join(', ')
  return [...document.querySelectorAll<HTMLElement>(selector)].filter((element) => {
    if (element.closest('[aria-hidden=true], [hidden]')) return false
    if (name === undefined) return true
    const own = nameOf(element)
    return typeof name === 'string' ? own === name : name.test(own)
  })
}

/** The one such element; it fails when there is none or more. */
export function byRole(role: string, name?: string | RegExp): HTMLElement {
  const found = allByRole(role, name)
  if (found.length !== 1) {
    const names = allByRole(role).map(nameOf).join(' | ')
    throw new Error(`${found.length} of role ${role} named ${String(name)}, among: ${names}`)
  }
  return found[0]!
}

/** The text of what `element` says that it is described by. */
export function describedBy(element: Element): string {
  return textOf(element.getAttribute('aria-describedby'))
}

export function text(element: Element): string {
  return (element.textContent ?? '').replace(/\s+/g, ' ').trim()
}

function nameOf(element: HTMLElement): string {
  const label = element.getAttribute('aria-label')
  if (label) return label
  const labelledBy = element.getAttribute('aria-labelledby')
  if (labelledBy) return textOf(labelledBy)
  if (element instanceof HTMLInputElement) return [...(element.labels ?? [])].map(text).join(' ')
  return text(element)
}

function textOf(ids: string | null): string {
  return (ids ?? '')
    .split(' ')
    .map((id) => document.getElementById(id))
    .filter((element) => element !== null)
    .map(text)
    .join(' ')
}
