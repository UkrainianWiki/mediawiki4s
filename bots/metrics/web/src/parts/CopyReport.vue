<script setup lang="ts">
import { CdxButton, CdxMessage, CdxTextArea } from '@wikimedia/codex'
import { nextTick, onBeforeUnmount, ref, useTemplateRef } from 'vue'

import { getReportFile } from '../api/client'
import type { Completeness } from '../api/types'
import { msg } from '../i18n/messages'
import { botKey, provided } from '../state/bot'
import WithReason from './WithReason.vue'

/** Puts the wikitext of the report on the clipboard, or shows it to be copied by hand. */
const props = defineProps<{ year: number; completeness: Completeness }>()

const { ask } = provided(botKey)
const field = useTemplateRef('field')
const copied = ref(false)
const byHand = ref<string>()
const problem = ref<string>()

let copying = false
/** Whether another year or report took the place of this one: its text is wanted no more. */
let left = false
onBeforeUnmount(() => (left = true))

async function copy(): Promise<void> {
  if (copying) return
  copying = true
  try {
    await copyReport()
  } finally {
    copying = false
  }
}

async function copyReport(): Promise<void> {
  copied.value = false
  byHand.value = undefined
  const asked = ask(() => getReportFile(props.year, 'report.wiki'))
  const waited = await copyWhenThere(asked.then(({ answer }) => answer))
  const { answer, why } = await asked
  if (left) return
  problem.value = why
  if (answer === undefined) return
  try {
    // A browser without a clipboard for the page fails here as one that refuses it does.
    if (!waited) await navigator.clipboard.writeText(answer)
    copied.value = true
  } catch {
    byHand.value = answer
    await nextTick()
    const area = (field.value?.$el as HTMLElement | undefined)?.querySelector('textarea')
    area?.focus()
    area?.select()
  }
}

/**
 * Gives the browser the text as a promise while it still counts the click, which Safari does not
 * once the text was waited for. Whether it took it: not every browser can, and none a text that
 * could not be had.
 */
async function copyWhenThere(answer: Promise<string | undefined>): Promise<boolean> {
  if (typeof ClipboardItem === 'undefined') return false
  const text = answer.then((found) => {
    if (found === undefined || left) throw new Error('there is no text')
    return new Blob([found], { type: 'text/plain' })
  })
  // It may fail with nobody left who waits for it.
  text.catch(() => undefined)
  try {
    await navigator.clipboard.write([new ClipboardItem({ 'text/plain': text })])
    return true
  } catch {
    return false
  }
}
</script>

<template>
  <div class="copy">
    <div class="copy__line">
      <cdx-button @click="copy">{{ msg('copy-wikitext') }}</cdx-button>
      <cdx-message v-if="completeness === 'count-again'" type="warning" inline aria-live="off">
        {{ msg('copy-incomplete') }}
      </cdx-message>
      <cdx-message v-else-if="completeness === 'gaps'" type="notice" inline aria-live="off">
        {{ msg('copy-gaps') }}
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
