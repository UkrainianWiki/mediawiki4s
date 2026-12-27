// Which lines of a long table are near the window. The table has no scrolling box of its own: the
// page is scrolled, so the lines are placed by where the table stands in the window. Every line's
// height is known beforehand, so nothing has to be drawn to be measured.
import { computed, onBeforeUnmount, onMounted, onUpdated, shallowRef, type Ref } from 'vue'

import { framed } from './measure.ts'

/** Pixels drawn beyond the window, so that a scroll shows lines and not blanks. */
const beyond = 600

/** The first index at which `test` holds, when it holds for every one after. */
function firstWhere(length: number, test: (index: number) => boolean): number {
  let low = 0
  let high = length
  while (low < high) {
    const middle = (low + high) >> 1
    if (test(middle)) high = middle
    else low = middle + 1
  }
  return low
}

export function useInView(body: Ref<HTMLElement | null>, heights: () => number[]) {
  /** Where each line begins, and after them where the last ends. */
  const offsets = computed(() => {
    const all = [0]
    for (const height of heights()) all.push(all.at(-1)! + height)
    return all
  })
  const start = shallowRef(0)
  const end = shallowRef(0)

  function measure(): void {
    if (!body.value) return
    const above = -body.value.getBoundingClientRect().top
    const at = offsets.value
    const length = at.length - 1
    start.value = firstWhere(length, i => at[i + 1]! > above - beyond)
    end.value = firstWhere(length, i => at[i]! >= above + window.innerHeight + beyond)
  }

  const later = framed(measure)

  // Captured, since a wiki's skin may scroll a box of its own around the page.
  const options = { capture: true, passive: true }
  onMounted(() => {
    measure()
    document.addEventListener('scroll', measure, options)
    window.addEventListener('resize', later.ask)
  })
  onUpdated(later.ask)
  onBeforeUnmount(() => {
    document.removeEventListener('scroll', measure, options)
    window.removeEventListener('resize', later.ask)
    later.cancel()
  })

  return { offsets, start, end }
}
