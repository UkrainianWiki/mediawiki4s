// A Codex menu keeps its highlight through typing, and Enter would take that entry over what is
// typed. Codex 2.9.0 gives its ComboBox no way to drop it but its menu's own
// `handleMenuItemChange`, which is not part of its public interface: see to it at each upgrade.
import { onBeforeUnmount, onMounted, useTemplateRef } from 'vue'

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

const button = '[aria-haspopup="menu"]'
/** The keys by which some version of Codex opens a menu. */
const openers = new Set(['Enter', ' ', 'ArrowDown', 'ArrowUp'])

/**
 * Tells that the menu of the button within an element is being opened, before the button hears of
 * it, so that its entries are there in time, and that it was closed. Codex sends an event of both
 * only since 2.8.0, and MediaWiki 1.47 has 2.7.0: what is told here is read off the element, which
 * is the same in each. The listener is for `click.capture` and `keydown.capture` on the element.
 */
export function useOpening(
  root: Readonly<{ value: HTMLElement | null }>,
  told: (open: boolean) => void
): (event: Event) => void {
  let open = false
  const shown = (): boolean =>
    root.value?.querySelector(`${button}[aria-expanded="true"]`) != null
  const look = (): void => {
    if (open === shown()) return
    open = !open
    told(open)
  }
  const observer = new MutationObserver(look)
  onMounted(() =>
    observer.observe(root.value!, {
      subtree: true,
      childList: true,
      attributeFilter: ['aria-expanded']
    })
  )
  onBeforeUnmount(() => observer.disconnect())
  return event => {
    if (open || !(event.target as Element).closest(button)) return
    if (event instanceof KeyboardEvent && !openers.has(event.key)) return
    open = true
    told(true)
    // Not every such key opens the menu in every version; then the click that follows does.
    setTimeout(look)
  }
}
