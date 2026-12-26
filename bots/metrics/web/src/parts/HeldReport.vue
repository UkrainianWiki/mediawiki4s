<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, ref } from 'vue'

import type { HeldReportView } from '../api/types'
import { msg } from '../i18n/messages'
import ConfirmDialog from './ConfirmDialog.vue'
import { partialText } from './reportTexts'

/** What to do with a partial report that the bot holds in memory. */
const props = defineProps<{
  held: HeldReportView
  /** Whether the year has a report in its folder. */
  hasSaved: boolean
  /** Whether that one is shown now, and not the partial one. */
  showsSaved: boolean
  /** Whether it is saved already, and shown only until the saved one is read. */
  isSaved: boolean
}>()
const emit = defineEmits<{ toggle: []; missing: []; save: [] }>()

const asks = ref(false)

const year = computed(() => props.held.report.report!.year)
const lacks = computed(() => props.held.report.lacks!)

/** What a person should know before the one takes the place of the other. */
const compared = computed(() =>
  [howMany(), ...(lacks.value.laterEdits ? [msg('save-lacks-later')] : []), msg('save-means')].join(' ')
)

/** Which of the two has more activities. */
function howMany(): string {
  const { existing } = props.held
  if (!existing) return msg('save-unknown')
  const { counted, of } = lacks.value.part
  const key =
    existing.counted > counted
      ? 'save-more'
      : existing.counted < counted
        ? 'save-fewer'
        : 'save-as-many'
  return msg(key, existing.counted, existing.of, counted, of)
}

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
      <strong>{{ partialText(lacks) }}</strong>
    </p>
    <p v-if="lacks.laterEdits">{{ msg('partial-later') }}</p>
    <p>{{ msg('partial-held', year) }}</p>
    <p class="held__actions">
      <cdx-button action="progressive" :disabled="isSaved" @click="ask">
        {{ msg('save-report') }}
      </cdx-button>
      <cdx-button :disabled="isSaved" @click="emit('missing')">
        {{ msg('count-missing') }}
      </cdx-button>
      <cdx-button v-if="hasSaved" :disabled="isSaved" @click="emit('toggle')">
        {{ msg(showsSaved ? 'show-partial' : 'show-saved') }}
      </cdx-button>
    </p>
  </cdx-message>
  <confirm-dialog
    v-if="asks"
    :title="msg('save-title', year)"
    :action="msg('save-replace')"
    destructive
    @confirm="replace"
    @close="asks = false"
  >
    {{ compared }}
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
