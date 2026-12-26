<script setup lang="ts">
import { CdxPopover } from '@wikimedia/codex'
import { computed, inject, useId, useTemplateRef } from 'vue'

import { msg } from '../i18n/messages'
import { markTexts } from './reportTexts'
import { useMeaning } from './useMeaning'
import { waitsKey } from './waitsKey'

/** A word that says how a number is to be read, which opens what it means. */
const props = defineProps<{ mark: keyof typeof markTexts }>()

const id = useId()
const button = useTemplateRef('button')
const meaning = useTemplateRef('meaning')
const { open, setOpen } = useMeaning(button, meaning)

const word = computed(() => msg(markTexts[props.mark].word))

/** What is still to be counted is no failure. */
const waits = inject(waitsKey, undefined)
const means = computed(() =>
  msg(
    props.mark === 'incomplete' && waits?.value
      ? 'mark-incomplete-yet-means'
      : markTexts[props.mark].means
  )
)
</script>

<template>
  <button
    ref="button"
    type="button"
    class="mark"
    aria-haspopup="dialog"
    :aria-expanded="open"
    @click="setOpen(!open)"
  >{{ word }}</button>
  <cdx-popover
    :open="open"
    :anchor="button"
    :title="word"
    use-close-button
    :close-button-label="msg('close')"
    role="dialog"
    :aria-label="word"
    :aria-describedby="`${id}-means`"
    @update:open="setOpen"
  >
    <p :id="`${id}-means`" ref="meaning" class="mark__means" tabindex="-1">
      {{ means }}
    </p>
  </cdx-popover>
</template>

<style scoped>
.mark {
  padding: 0;
  border: 0;
  color: var(--color-subtle);
  background: none;
  font: inherit;
  text-align: inherit;
  text-decoration: underline dotted;
  cursor: pointer;
}

/* It has the focus only for a screen reader to read it; the button to close comes next. */
.mark__means {
  margin: 0;
  outline: 0;
}
</style>
