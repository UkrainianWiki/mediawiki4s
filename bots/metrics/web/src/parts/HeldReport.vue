<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, ref } from 'vue'

import type { HeldReportView } from '../api/types'
import { msg } from '../i18n/messages'
import ConfirmDialog from './ConfirmDialog.vue'
import { partialText } from './reportTexts'
import WithReason from './WithReason.vue'

/** What to do with a partial report that the bot holds in memory. */
const props = defineProps<{
  held: HeldReportView
  /** Whether the year has a report in its folder. */
  hasSaved: boolean
  /** Whether that one is shown now, and not the partial one. */
  showsSaved: boolean
  /** Why it could not be saved, when a person tried to. */
  problem?: string
}>()
const emit = defineEmits<{ toggle: []; missing: []; save: [] }>()

const asks = ref(false)

const report = computed(() => props.held.report.report!)
const year = computed(() => report.value.year)

/** Which of the two has more activities. */
const compared = computed(() => {
  const { existing } = props.held
  if (!existing) return msg('save-unknown')
  const here = report.value.activities.length
  const key =
    existing.counted > here ? 'save-more' : existing.counted < here ? 'save-fewer' : 'save-as-many'
  const all = here + report.value.notCounted.filter(({ why }) => why !== null).length
  return msg(key, existing.counted, existing.of, here, all)
})

function ask(): void {
  if (props.hasSaved) asks.value = true
  else emit('save')
}

function replace(): void {
  asks.value = false
  emit('save')
}
</script>

<template>
  <cdx-message type="warning" class="held">
    <p>
      <strong>{{ partialText(report) }}</strong>
    </p>
    <p>{{ msg('partial-held', year) }}</p>
    <p class="held__actions">
      <cdx-button action="progressive" @click="ask">{{ msg('save-report') }}</cdx-button>
      <cdx-button @click="emit('missing')">{{ msg('count-missing') }}</cdx-button>
      <cdx-button v-if="hasSaved" @click="emit('toggle')">
        {{ msg(showsSaved ? 'show-partial' : 'show-saved') }}
      </cdx-button>
    </p>
  </cdx-message>
  <cdx-message v-if="problem !== undefined" type="error" class="held">
    <with-reason message="held-not-saved" :why="problem" />
  </cdx-message>
  <confirm-dialog
    v-if="asks"
    :title="msg('save-title', year)"
    :action="msg('save-replace')"
    destructive
    @confirm="replace"
    @close="asks = false"
  >
    {{ compared }} {{ msg('save-means') }}
  </confirm-dialog>
</template>

<style scoped>
.held {
  margin: 0.75rem 0;
}

.held__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}
</style>
