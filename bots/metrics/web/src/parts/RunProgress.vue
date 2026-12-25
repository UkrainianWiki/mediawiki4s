<script setup lang="ts">
import { CdxButton, CdxInfoChip, CdxMessage, CdxProgressBar } from '@wikimedia/codex'
import { computed, onBeforeUpdate, onUpdated, useId, useTemplateRef } from 'vue'

import type { ActivityState, RunView, StepView } from '../api/types'
import { language, msg, type MessageKey } from '../i18n/messages'
import { isGoing } from '../state/useRun'
import { endOf, runText } from './runTexts'

/** A count that goes on or has ended. */
const props = defineProps<{ run: RunView }>()
const emit = defineEmits<{ stop: [] }>()

const aMinute = 60_000
const aMegabyte = 1_000_000

const activityTexts: Record<ActivityState, MessageKey> = {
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

const id = useId()
const heading = useTemplateRef('heading')
const stopButton = useTemplateRef('stopButton')

const going = computed(() => isGoing(props.run))
const year = computed(() => props.run.year ?? '')

/** The whole minutes since the count was started; it is worked out anew with each answer. */
const minutes = computed(() => {
  const { startedAt } = props.run
  return startedAt === null ? 0 : Math.floor((Date.now() - Date.parse(startedAt)) / aMinute)
})

const step = computed(() => (props.run.step ? stepText(props.run.step) : undefined))

/** Each activity while the count goes on, then those that failed, as only they have more to say. */
const activities = computed(() =>
  going.value ? props.run.activities : props.run.activities.filter((one) => one.state === 'failed')
)

const end = computed(() => endOf(props.run))

function stepText({ kind, file, size }: StepView): string {
  switch (kind) {
    case 'lists':
      return msg('step-lists')
    case 'download':
      return size === null
        ? msg('step-download', file ?? '')
        : msg('step-download-size', file ?? '', megabytes(Number(size)))
    case 'read':
      return msg('step-read', file ?? '')
    case 'count':
      return msg('step-count')
    case 'later-edits':
      return msg('step-later-edits')
  }
}

/** Rounded up, as the bot does on the command line, so that no file is of 0 MB. */
function megabytes(bytes: number): string {
  return new Intl.NumberFormat(language.value, { style: 'unit', unit: 'megabyte' }).format(
    Math.ceil(bytes / aMegabyte)
  )
}

/** Whether the button to stop had the focus before the last change, which may have turned it off. */
let stopHadFocus = false
onBeforeUpdate(() => {
  const button = stopButton.value?.$el
  stopHadFocus = button !== undefined && button === document.activeElement
})
onUpdated(() => {
  if (stopHadFocus && props.run.state !== 'counting') heading.value?.focus()
})

defineExpose({ focus: () => heading.value?.focus() })
</script>

<template>
  <section class="run" :aria-labelledby="`${id}-heading`">
    <div class="run__top">
      <h2 :id="`${id}-heading`" ref="heading" class="run__heading" tabindex="-1">
        {{ going ? runText(run) : msg('run-ended', year) }}
      </h2>
      <span v-if="going && minutes > 0">{{ msg('run-minutes', minutes) }}</span>
      <cdx-button
        v-if="going"
        ref="stopButton"
        class="run__stop"
        action="destructive"
        :disabled="run.state !== 'counting'"
        :aria-describedby="run.state === 'writing' ? `${id}-writing` : undefined"
        @click="emit('stop')"
      >
        {{ msg('stop') }}
      </cdx-button>
    </div>
    <template v-if="going">
      <cdx-progress-bar :aria-label="runText(run)" />
      <p v-if="run.state === 'writing'" :id="`${id}-writing`">{{ msg('stop-off-writing') }}</p>
      <p v-else-if="step" class="run__step">{{ step }}</p>
    </template>
    <!-- The screen tells an end that is no error in a live region of its own. -->
    <cdx-message
      v-else-if="end"
      :type="end.type"
      :aria-live="end.type === 'error' ? undefined : 'off'"
    >
      <p>{{ msg(end.key, year) }}</p>
      <p v-if="run.written"><a class="page__link" href="#results">{{ msg('see-results') }}</a></p>
    </cdx-message>
    <template v-if="activities.length">
      <h3 :id="`${id}-activities`">{{ msg(going ? 'activities' : 'activities-failed') }}</h3>
      <ul class="run__activities" :aria-labelledby="`${id}-activities`">
        <li v-for="activity in activities" :key="activity.id" class="run__activity">
          <span>{{ activity.name }}</span>{{ ' ' }}
          <cdx-info-chip :status="chips[activity.state]">
            {{ msg(activityTexts[activity.state]) }}
          </cdx-info-chip>{{ ' ' }}
          <span v-if="activity.why" lang="en">{{ activity.why }}</span>
        </li>
      </ul>
    </template>
    <template v-if="run.messages.length">
      <h3 :id="`${id}-messages`">{{ msg('bot-messages') }}</h3>
      <ul class="run__messages" lang="en" :aria-labelledby="`${id}-messages`">
        <li v-for="(message, index) in run.messages" :key="index">{{ message }}</li>
      </ul>
    </template>
  </section>
</template>

<style scoped>
.run {
  margin-top: 1.5rem;
  padding-top: 1rem;
  border-top: 1px solid var(--border-color-subtle, #c8ccd1);
}

.run__top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem 1rem;
  margin-bottom: 0.75rem;
}

.run__heading {
  margin: 0;
  font-size: var(--font-size-large, 1.125rem);
}

.run__stop {
  margin-inline-start: auto;
}

.run__step {
  overflow-wrap: anywhere;
}

.run h3 {
  margin: 1rem 0 0.5rem;
  font-size: var(--font-size-medium, 1rem);
}

.run__activities {
  margin: 0;
  padding: 0;
  list-style: none;
}

.run__activity {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.25rem 0.5rem;
  padding: 0.25rem 0;
  overflow-wrap: anywhere;
}

.run__messages {
  margin: 0;
  padding-inline-start: 1.25rem;
  overflow-wrap: anywhere;
}
</style>
