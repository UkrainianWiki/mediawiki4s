import { nextTick, type ShallowRef, watch, type WatchSource } from 'vue'

type TabList = Readonly<ShallowRef<{ $el: unknown } | null>>

/** Gives the focus to the tab that is open. */
export function focusTab(tabs: TabList): void {
  const list = tabs.value?.$el as HTMLElement | undefined
  list?.querySelector<HTMLElement>('[role=tab][aria-selected=true]')?.focus()
}

/**
 * Moves the focus to the tab that is open when what had it went with the tab before, as with a link
 * that leads from one to another. `tabs` is Codex's component of them.
 */
export function useTabFocus(
  tab: WatchSource<string>,
  tabs: TabList
): void {
  watch(
    tab,
    async () => {
      await nextTick()
      const left = document.activeElement?.closest('[aria-hidden=true]')
      if (!left && document.activeElement !== document.body) return
      focusTab(tabs)
    },
    { flush: 'post' }
  )
}
