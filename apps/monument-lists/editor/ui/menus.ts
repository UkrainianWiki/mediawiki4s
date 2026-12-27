// A Codex menu keeps its highlight through typing, and Enter would take that entry over what is
// typed. Codex 2.9.0 gives its ComboBox no way to drop it but its menu's own
// `handleMenuItemChange`, which is not part of its public interface: see to it at each upgrade.
import { onBeforeUnmount, useTemplateRef } from 'vue'

export function useUnhighlight(name: string): () => void {
  const combobox = useTemplateRef(name)
  return () => {
    const { menu } = combobox.value as unknown as {
      menu?: { handleMenuItemChange(change: 'highlighted', item: null): void }
    }
    menu?.handleMenuItemChange('highlighted', null)
  }
}

// Codex 2.9.0 puts the focus on the first entry of a menu that a click opened, without marking it,
// so that ArrowDown would mark the second. For a `keydown.down.capture` around the menu's button.
export function markFirst(event: KeyboardEvent): void {
  const entry = (event.target as HTMLElement).closest('.cdx-menu-item')
  const root = event.currentTarget as HTMLElement
  if (!entry || root.querySelector('.cdx-menu-item--highlighted')) return
  event.preventDefault()
  event.stopPropagation()
  entry.dispatchEvent(new MouseEvent('mousemove', { bubbles: true }))
}

/** Which menu last marked an element, for one that opens before the other has closed. */
const markedBy = new WeakMap<Element, symbol>()

/**
 * Marks with `data-ml-{kind}` what holds the element while its menu is open, so that the styles can
 * make room for it: `:has()` would do, but Firefox has it only since 121. `holders` is a selector.
 */
export function useOpenMark(
  root: Readonly<{ value: HTMLElement | null }>,
  kind: 'fix' | 'row',
  holders: string
): (open: boolean) => void {
  const name = `data-ml-${kind}`
  const own = Symbol(kind)
  let marked: Element[] = []
  const mark = (open: boolean): void => {
    for (const one of marked) if (markedBy.get(one) === own) one.removeAttribute(name)
    marked = []
    if (!open) return
    for (let at = root.value?.closest(holders); at; at = at.parentElement?.closest(holders)) {
      marked.push(at)
      markedBy.set(at, own)
      at.setAttribute(name, '')
    }
  }
  onBeforeUnmount(() => mark(false))
  return mark
}
