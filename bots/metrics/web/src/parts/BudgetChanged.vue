<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { nextTick, useTemplateRef } from 'vue'

import { msg } from '../i18n/messages'

/**
 * Tells in an open form that the budget has something else by now than when the form was opened. A
 * person chooses what becomes of that before the form can be saved.
 */
defineProps<{
  /** What the budget has now, in words. */
  now: string
  /** The button that takes it into the form; none where there is nothing to take. */
  taking?: string
}>()
const emit = defineEmits<{ take: []; leave: [] }>()

const root = useTemplateRef('root')

/** The buttons go with the choice, so the focus goes to the form. */
async function choose(how: 'take' | 'leave'): Promise<void> {
  const form = root.value?.closest('form')
  if (how === 'take') emit('take')
  else emit('leave')
  await nextTick()
  form?.querySelector<HTMLElement>('[type=submit]')?.focus()
}
</script>

<template>
  <div ref="root" data-changed>
    <cdx-message type="warning" class="changed">
      <p>{{ msg('budget-changed-since') }}</p>
      <p>{{ msg('budget-changed-now', now) }}</p>
      <p class="changed__buttons">
        <cdx-button v-if="taking !== undefined" type="button" @click="choose('take')">
          {{ taking }}
        </cdx-button>
        <cdx-button type="button" @click="choose('leave')">{{ msg('budget-changed-leave') }}</cdx-button>
      </p>
    </cdx-message>
  </div>
</template>

<style scoped>
.changed {
  margin: 0.75rem 0;
  overflow-wrap: anywhere;
}

.changed p {
  margin: 0.25rem 0;
}

.changed__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.changed__buttons > button {
  max-width: 100%;
  height: auto;
  white-space: normal;
}
</style>
