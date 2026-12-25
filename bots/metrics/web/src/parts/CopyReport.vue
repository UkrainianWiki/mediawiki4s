<script setup lang="ts">
import { CdxButton, CdxMessage, CdxTextArea } from '@wikimedia/codex'
import { nextTick, ref, useTemplateRef } from 'vue'

import { getReportFile } from '../api/client'
import { msg } from '../i18n/messages'
import { botKey, provided } from '../state/bot'
import WithReason from './WithReason.vue'

/** Puts the wikitext of the report on the clipboard, or shows it to be copied by hand. */
const props = defineProps<{ year: number; incomplete: boolean }>()

const { ask } = provided(botKey)
const field = useTemplateRef('field')
const copied = ref(false)
const byHand = ref<string>()
const problem = ref<string>()

async function copy(): Promise<void> {
  copied.value = false
  byHand.value = undefined
  const { answer, why } = await ask(() => getReportFile(props.year, 'report.wiki'))
  problem.value = why
  if (answer === undefined) return
  try {
    // A browser without a clipboard for the page fails here as one that refuses it does.
    await navigator.clipboard.writeText(answer)
    copied.value = true
  } catch {
    byHand.value = answer
    await nextTick()
    const area = (field.value?.$el as HTMLElement | undefined)?.querySelector('textarea')
    area?.focus()
    area?.select()
  }
}
</script>

<template>
  <div class="copy">
    <div class="copy__line">
      <cdx-button @click="copy">{{ msg('copy-wikitext') }}</cdx-button>
      <cdx-message v-if="incomplete" type="warning" inline aria-live="off">
        {{ msg('copy-incomplete') }}
      </cdx-message>
      <span role="status">{{ copied ? msg('copied') : '' }}</span>
    </div>
    <cdx-message v-if="problem !== undefined" type="error">
      <with-reason message="report-not-read" :why="problem" />
    </cdx-message>
    <template v-if="byHand !== undefined">
      <p>{{ msg('copy-by-hand') }}</p>
      <cdx-text-area
        ref="field"
        :model-value="byHand"
        readonly
        rows="10"
        :aria-label="msg('wikitext')"
      />
    </template>
  </div>
</template>

<style scoped>
.copy {
  margin: 0.5rem 0;
}

.copy__line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem 1rem;
}
</style>
