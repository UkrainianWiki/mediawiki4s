<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed } from 'vue'

import type { RuleData } from '../api/types'
import { msg } from '../i18n/messages'
import { valueText } from './reportTexts'

/** What a value to compare is, with a line of the rules that sets one. */
const props = defineProps<{
  /** The rules by which the report was counted. */
  rules: RuleData[]
  /** Whether the project has a file of rules. */
  hasFile: boolean
  /** What `told` said last. */
  told: string
}>()

/** What came of copying the line, for the one place where the screen tells of a change. */
const emit = defineEmits<{ told: [text: string] }>()

const byWiki = 'wiki:0'
const byAll = 'global:0'

/** The value in use stays, so that the figures do. */
const value = computed(
  () => props.rules.find(({ rule, scope }) => rule === 'new' && scope === '')?.value ?? byWiki
)
const compare = computed(() => (value.value.startsWith('global:') ? byWiki : byAll))
const line = computed(() => ['new', '', value.value, compare.value].join('\t'))
const text = computed(() =>
  props.hasFile ? line.value : `${['rule', 'scope', 'value', 'compare'].join('\t')}\n${line.value}`
)

async function copy(): Promise<void> {
  emit('told', '')
  try {
    await navigator.clipboard.writeText(`${text.value}\n`)
    emit('told', msg('copied'))
  } catch {
    emit('told', msg('copy-failed'))
  }
}
</script>

<template>
  <section>
    <p>{{ msg('compare-means') }}</p>
    <p>{{ msg('compare-example', valueText('new', value), valueText('new', compare)) }}</p>
    <pre class="compared__line" tabindex="0">{{ text }}</pre>
    <p>
      <cdx-button @click="copy">{{ msg('compare-copy') }}</cdx-button>{{ ' ' }}
      <span aria-hidden="true">{{ told }}</span>
    </p>
    <p v-if="hasFile">{{ msg('compare-example-file', compare) }}</p>
  </section>
</template>

<style scoped>
.compared__line {
  padding: 0.5rem 0.75rem;
  overflow-x: auto;
  background-color: var(--background-color-neutral-subtle);
}
</style>
