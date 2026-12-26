import { onBeforeUnmount, onMounted, readonly, ref, type Ref } from 'vue'

/**
 * The parts of the address after its `#`, which name what is shown: a tab of the page and, after a
 * `/`, one of the tabs in it. They follow the address.
 */
export function useAddress(): {
  parts: Readonly<Ref<readonly string[]>>
  go(...parts: string[]): void
} {
  const parts = ref(partsNow())

  function follow(): void {
    parts.value = partsNow()
  }

  /** Changes the address, which a person can go back from. */
  function go(...to: string[]): void {
    location.hash = to.join('/')
    follow()
  }

  onMounted(() => window.addEventListener('hashchange', follow))
  onBeforeUnmount(() => window.removeEventListener('hashchange', follow))
  return { parts: readonly(parts), go }
}

function partsNow(): string[] {
  return location.hash.slice(1).split('/')
}
