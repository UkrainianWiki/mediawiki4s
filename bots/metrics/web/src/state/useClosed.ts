import { ref } from 'vue'

/** Which groups a person has closed, by their keys; all are open at first. */
export function useClosed() {
  const closed = ref(new Set<string>())

  function toggle(key: string): void {
    if (!closed.value.delete(key)) closed.value.add(key)
  }

  return { isOpen: (key: string) => !closed.value.has(key), toggle }
}
