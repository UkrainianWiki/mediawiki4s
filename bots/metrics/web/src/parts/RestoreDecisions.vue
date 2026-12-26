<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { ref, watch } from 'vue'

import { msg } from '../i18n/messages'
import { useDecisions } from '../state/useDecisions'
import WithReason from './WithReason.vue'

/** The offer to put back the table of `year` that a count kept aside. */
const props = defineProps<{
  year: number
  /** Called once it is back. No event, as this offer may have gone by then. */
  restored: () => void
}>()

const { restore, locked } = useDecisions()

const problem = ref<string>()
let restoring = false

async function putBack(): Promise<void> {
  if (restoring) return
  restoring = true
  const { done, why } = await restore(props.year)
  restoring = false
  problem.value = why
  if (done) props.restored()
}

watch(
  () => props.year,
  () => (problem.value = undefined)
)
</script>

<template>
  <cdx-message type="warning" class="restore">
    <p>{{ msg('kept-aside', `report-${year}/local`) }}</p>
    <p>
      <cdx-button :disabled="locked" @click="putBack">{{ msg('restore-decisions') }}</cdx-button>
    </p>
    <p v-if="problem !== undefined" role="alert">
      <with-reason message="decisions-not-restored" :why="problem" />
    </p>
  </cdx-message>
</template>

<style scoped>
.restore {
  margin: 1rem 0;
}
</style>
