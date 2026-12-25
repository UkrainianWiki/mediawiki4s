<script setup lang="ts">
import { CdxInfoChip } from '@wikimedia/codex'

import type { ActivityState, RunActivity } from '../api/types'
import { msg, type MessageKey } from '../i18n/messages'
import FailureReason from './FailureReason.vue'

/** Activities of a count, each with how far it is. */
defineProps<{ activities: RunActivity[]; labelledby: string }>()

const texts: Record<ActivityState, MessageKey> = {
  waiting: 'activity-waiting',
  listed: 'activity-listed',
  counted: 'activity-counted',
  failed: 'activity-failed'
}

const chips = {
  waiting: 'notice',
  listed: 'notice',
  counted: 'success',
  failed: 'error'
} as const satisfies Record<ActivityState, string>
</script>

<template>
  <ul class="activities" :aria-labelledby="labelledby">
    <li v-for="activity in activities" :key="activity.id" class="activities__one">
      <span>{{ activity.name }}</span>{{ ' ' }}
      <cdx-info-chip :status="chips[activity.state]">{{ msg(texts[activity.state]) }}</cdx-info-chip>
      {{ ' ' }}
      <failure-reason v-if="activity.why" :why="activity.why" :failure="activity.failure" />
    </li>
  </ul>
</template>

<style scoped>
.activities {
  margin: 0;
  padding: 0;
  list-style: none;
}

.activities__one {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.25rem 0.5rem;
  padding: 0.25rem 0;
  overflow-wrap: anywhere;
}
</style>
