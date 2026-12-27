import { onScopeDispose, watch, type Ref } from 'vue'

/** Lets the browser ask before the page is closed or loaded anew, while something would be lost by it. */
export function askBeforeLeaving(hasUnsaved: Readonly<Ref<boolean>>): void {
  function askFirst(event: BeforeUnloadEvent): void {
    event.preventDefault()
  }

  watch(
    hasUnsaved,
    (has) => {
      if (has) window.addEventListener('beforeunload', askFirst)
      else window.removeEventListener('beforeunload', askFirst)
    },
    { immediate: true, flush: 'sync' }
  )
  onScopeDispose(() => window.removeEventListener('beforeunload', askFirst))
}
