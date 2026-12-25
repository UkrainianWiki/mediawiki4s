<script setup lang="ts">
import { CdxPopover } from '@wikimedia/codex'
import { computed, nextTick, ref, useId, useTemplateRef } from 'vue'

import { msg } from '../i18n/messages'
import { markTexts } from './reportTexts'

/** A word that says how a number is to be read, which opens what it means. */
const props = defineProps<{ mark: keyof typeof markTexts }>()

const id = useId()
const button = useTemplateRef('button')
const meaning = useTemplateRef('meaning')
const open = ref(false)

const word = computed(() => msg(markTexts[props.mark].word))

async function setOpen(isOpen: boolean): Promise<void> {
  // Read before it goes: the focus is to stay where a person has moved it.
  const hadFocus = meaning.value?.closest('[role=dialog]')?.contains(document.activeElement)
  open.value = isOpen
  // The popover looks first at whether its button has the focus, and then leaves it there.
  await nextTick()
  await nextTick()
  if (isOpen) meaning.value?.focus({ preventScroll: true })
  else if (hadFocus) button.value?.focus()
}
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
      {{ msg(markTexts[mark].means) }}
    </p>
  </cdx-popover>
</template>

<style scoped>
.mark {
  padding: 0;
  border: 0;
  color: var(--color-subtle, #54595d);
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
