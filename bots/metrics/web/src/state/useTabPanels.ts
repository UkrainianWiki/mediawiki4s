import { useResizeObserver } from '@wikimedia/codex'
import { computed, nextTick, onMounted, useId, watch, type ShallowRef, type WatchSource } from 'vue'

type TabList = Readonly<ShallowRef<{ $el: unknown } | null>>

/**
 * Joins the tabs of Codex's component `tabs` with their panels again whenever they change. Codex
 * gives the tabs new ids, or none, whenever something of them changes, and leaves the panels with
 * the old. So they have ids of their own here, by which each names the other, made of the `names`
 * of the tabs in their order. `source` is what changes them.
 */
export function useTabPanels(
  tabs: TabList,
  names: () => readonly string[],
  source: WatchSource<unknown>
): { toPanel(event: KeyboardEvent): void } {
  const id = useId()

  function joinPanels(): void {
    const root = tabs.value?.$el as HTMLElement | undefined
    // Not those of other tabs in a panel.
    const own = (role: string): Element[] =>
      [...(root?.querySelectorAll(`[role=${role}]`) ?? [])].filter(
        (element) => element.closest('.cdx-tabs') === root
      )
    const panels = own('tabpanel')
    own('tab').forEach((button, index) => {
      const name = `${id}-${names()[index]}`
      button.id = `${name}-tab`
      button.setAttribute('aria-controls', name)
      panels[index]?.setAttribute('id', name)
      panels[index]?.setAttribute('aria-labelledby', button.id)
    })
  }

  /** Codex looks for the panel by an id of its own, which it has no more once the tabs changed. */
  function toPanel(event: KeyboardEvent): void {
    const tab = event.target as Element
    const panel = tab.getAttribute('aria-controls')
    // What opens in a panel names what it controls too, and leaves the key to the page.
    if (tab.getAttribute('role') !== 'tab' || panel === null) return
    event.preventDefault()
    event.stopPropagation()
    document.getElementById(panel)?.focus()
  }

  watch(
    source,
    async () => {
      await nextTick()
      joinPanels()
    },
    { flush: 'post' }
  )

  return { toPanel }
}

/**
 * Keeps the chosen one of `tabs` in sight. Codex scrolls to it only when it is chosen, and by an id
 * that it may have no more. In the middle it is clear of the arrows, which lie over both ends of the
 * tabs. `source` changes with the chosen tab and with the labels. The tabs have `data-overflows`
 * while they do not fit, without which `App.vue` hides the arrows.
 */
export function useShownTab(tabs: TabList, source: () => string): void {
  const root = computed(() => tabs.value?.$el as HTMLElement | undefined)
  const listed = computed(() => root.value?.querySelector<HTMLElement>('[role=tablist]') ?? undefined)
  const size = useResizeObserver(listed)

  function measure(): void {
    const list = listed.value
    if (list) root.value?.toggleAttribute('data-overflows', list.scrollWidth > list.clientWidth)
  }

  function show(): void {
    measure()
    const list = listed.value
    const chosen = list?.querySelector('[role=tab][aria-selected=true]')
    if (!list || !chosen) return
    const around = list.getBoundingClientRect()
    const own = chosen.getBoundingClientRect()
    list.scrollLeft += own.left - around.left - (around.width - own.width) / 2
  }

  onMounted(show)
  watch(size, measure, { flush: 'post' })
  watch(
    source,
    async () => {
      await nextTick()
      show()
    },
    { flush: 'post' }
  )
}
