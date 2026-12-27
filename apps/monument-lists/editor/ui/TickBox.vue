<script setup lang="ts">
/**
 * The tick box of a row, a section or all rows. It tells whether Shift was held, and keeps its
 * click from what lies under it, which would open the row.
 */
import { CdxCheckbox } from '@wikimedia/codex'
import { nextTick, onMounted, onUpdated, useTemplateRef } from 'vue'

const props = defineProps<{
  checked: boolean
  label: string
  /** Where some and not all of those it stands for are ticked. */
  some?: boolean
  /** No Tab stop: the keys of the table tick it. */
  skipped?: boolean
}>()
const emit = defineEmits<{ tick: [shift: boolean] }>()

let shift = false
const held = (event: MouseEvent): void => void (shift = event.shiftKey)

// The library gives its input no attribute of the caller's, and a label of its own would stand in
// the cell's text.
const root = useTemplateRef<HTMLElement>('root')
// A range from an unticked row leaves this box as it was, though the browser has turned it over.
async function ticked(): Promise<void> {
  emit('tick', shift)
  await nextTick()
  const input = root.value?.querySelector('input')
  if (input) input.checked = props.checked
}
function attribute(): void {
  const input = root.value?.querySelector('input')
  if (!input) return
  input.setAttribute('aria-label', props.label)
  input.title = props.label
  if (props.skipped) input.tabIndex = -1
}
onMounted(attribute)
onUpdated(attribute)
</script>

<template>
  <span ref="root" class="ml-tick" @click.capture="held" @click.stop>
    <CdxCheckbox
      :model-value="checked"
      :indeterminate="some && !checked"
      inline
      :aria-label="label"
      @update:model-value="ticked"
    />
  </span>
</template>

<style>
.ml-tick {
  display: inline-flex;
  flex: none;
  cursor: pointer;
  user-select: none;
}

/* The box alone: the library gives a checkbox room for its label and below it. */
.ml-tick .cdx-checkbox,
.ml-tick .cdx-checkbox__wrapper {
  margin: 0;
  min-height: 0;
}

/* Without a label the library's wrapper has no size, and the box would hang below its line. */
.ml-tick .cdx-checkbox__wrapper {
  min-width: 1.25rem;
  min-height: 1.25rem;
}

.ml-tick .cdx-checkbox__input,
.ml-tick .cdx-checkbox__icon {
  margin-top: 0;
}
</style>
