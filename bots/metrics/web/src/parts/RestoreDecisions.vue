<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { ref, watch } from 'vue'

import { msg } from '../i18n/messages'
import { useDecisions } from '../state/useDecisions'
import WithReason from './WithReason.vue'

/** The offer to put back the table of `year` that a count kept aside. */
const props = defineProps<{
  year: number
  /**
   * Called with its year once it is back. No event, as this offer may have gone by then, and another
   * year may be shown.
   */
  restored: (year: number) => void
}>()

const { restore, locked } = useDecisions()

const problem = ref<string>()
let restoring = false

async function putBack(): Promise<void> {
  if (restoring) return
  restoring = true
  const { year } = props
  const { done, why } = await restore(year)
  restoring = false
  if (year === props.year) problem.value = why
  if (done) props.restored(year)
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
