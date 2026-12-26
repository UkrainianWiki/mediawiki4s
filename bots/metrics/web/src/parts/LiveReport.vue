<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed } from 'vue'

import type { ReportData } from '../api/types'
import { msg } from '../i18n/messages'
import { sizesOf } from './reportTexts'

/** How much is counted so far, above the report that is made of it while the count goes on. */
const props = defineProps<{
  report: ReportData
  /** Whether the year has a report in its folder. */
  hasSaved: boolean
  /** Whether that one is shown now, and not the live one. */
  showsSaved: boolean
}>()
const emit = defineEmits<{ toggle: [] }>()

const counting = computed(() => {
  const { counted, of } = sizesOf(props.report)
  return msg('live-counting', counted, of)
})
</script>

<template>
  <cdx-message type="notice" class="live">
    <p>
      <strong>{{ counting }}</strong>
    </p>
    <p>{{ msg('live-means') }}</p>
    <p v-if="hasSaved">
      <cdx-button @click="emit('toggle')">
        {{ msg(showsSaved ? 'show-live' : 'show-saved') }}
      </cdx-button>
    </p>
  </cdx-message>
</template>

<style scoped>
.live {
  margin: 0.75rem 0;
}
</style>
