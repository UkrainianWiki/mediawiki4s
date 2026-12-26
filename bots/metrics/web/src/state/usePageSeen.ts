import { getCurrentInstance, onActivated, onDeactivated, onScopeDispose } from 'vue'

/**
 * Calls `look` each time a person comes back to the page, as something may have changed meanwhile.
 * A screen that is kept while another is shown does not look then, but once when it is shown again.
 */
export function usePageSeen(look: () => void): void {
  function changed(): void {
    if (document.visibilityState === 'visible') look()
  }
  function listen(): void {
    document.addEventListener('visibilitychange', changed)
  }
  function leave(): void {
    document.removeEventListener('visibilitychange', changed)
  }

  listen()
  onScopeDispose(leave)
  if (!getCurrentInstance()) return
  let wasLeft = false
  onDeactivated(() => {
    wasLeft = true
    leave()
  })
  onActivated(() => {
    listen()
    if (wasLeft) changed()
  })
}
