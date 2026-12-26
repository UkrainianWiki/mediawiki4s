import { nextTick, type ShallowRef, watch, type WatchSource } from 'vue'

/**
 * Moves the focus to the tab that is open when what had it went with the tab before, as with a link
 * that leads from one to another. `tabs` is Codex's component of them.
 */
export function useTabFocus(
  tab: WatchSource<string>,
  tabs: Readonly<ShallowRef<{ $el: unknown } | null>>
): void {
  watch(
    tab,
    async () => {
      await nextTick()
      const left = document.activeElement?.closest('[aria-hidden=true]')
      if (!left && document.activeElement !== document.body) return
      const list = tabs.value?.$el as HTMLElement | undefined
      list?.querySelector<HTMLElement>('[role=tab][aria-selected=true]')?.focus()
    },
    { flush: 'post' }
  )
}
