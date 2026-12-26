<script setup lang="ts">
import { CdxButton, CdxMessage, CdxProgressBar } from '@wikimedia/codex'
import { computed, onBeforeUpdate, onUpdated, ref, useId, useTemplateRef } from 'vue'

import type { ProgressView, RunView, StepView } from '../api/types'
import { percentText } from '../i18n/formats'
import { language, msg } from '../i18n/messages'
import { isGoing } from '../state/useRun'
import BotMessages from './BotMessages.vue'
import GroupToggle from './GroupToggle.vue'
import RunActivities from './RunActivities.vue'
import RunGroups from './RunGroups.vue'
import { endOf, leftText, runText, stageText } from './runTexts'

/** A count that goes on or has ended. */
const props = defineProps<{ run: RunView }>()
const emit = defineEmits<{ stop: [] }>()

const aMinute = 60_000
const aMegabyte = 1_000_000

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

/** How long it has been running, and about how long is left. */
const times = computed(() => {
  const { secondsLeft: left = null, atLeast } = props.run.progress ?? {}
  return [
    ...(minutes.value > 0 ? [msg('run-minutes', minutes.value)] : []),
    ...(left === null ? [] : [leftText(left, atLeast)])
  ].join(', ')
})

const stage = computed(() => (props.run.progress ? stageLine(props.run.progress) : undefined))

/** The files and sizes, for who wants them. */
const details = computed(() => (props.run.step ? stepText(props.run.step) : undefined))
const detailsOpen = ref(false)

/** The names of the activities by their ids, for those that wait for one. */
const activityNames = computed(
  () => new Map(props.run.activities.map((one) => [one.id, one.name]))
)

const failed = computed(() => props.run.activities.filter((one) => one.state === 'failed'))
/** Those whose figures are nowhere but here, as the count ended without a report. */
const notSaved = computed(() =>
  going.value || props.run.written
    ? []
    : props.run.activities.filter((one) => one.state === 'counted')
)

const end = computed(() => endOf(props.run))

/** The step with how much of it is done; none of the last one, which takes moments. */
function stageLine(progress: ProgressView): string {
  const { stage, done, of, unit } = progress
  if (stage === 'writing') return stageText(progress)
  return stageText(progress, (name) =>
    unit === 'activities'
      ? msg('run-step-activities', name, done, of)
      : msg('run-step-percent', name, percentText(done))
  )
}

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
      <span v-if="going && times">{{ times }}</span>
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
      <cdx-progress-bar
        :aria-label="runText(run)"
        :value="run.progress?.percent ?? null"
        :max="100"
      />
      <p v-if="run.progress" class="run__step">
        {{ stage }}
        <span class="run__percent">{{ msg('run-percent', percentText(run.progress.percent)) }}</span>
      </p>
      <p v-if="run.state === 'writing'" :id="`${id}-writing`">{{ msg('stop-off-writing') }}</p>
      <div v-else-if="details">
        <group-toggle
          :name="msg('details')"
          :open="detailsOpen"
          :controls="`${id}-details`"
          @toggle="detailsOpen = !detailsOpen"
        />
        <p v-if="detailsOpen" :id="`${id}-details`" class="run__details">{{ details }}</p>
      </div>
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
    <template v-if="going && run.activities.length">
      <h3 :id="`${id}-activities`">{{ msg('activities') }}</h3>
      <run-groups
        :activities="run.activities"
        :places="run.programmes"
        going
        :names="activityNames"
        :labelledby="`${id}-activities`"
      />
    </template>
    <template v-if="!going && failed.length">
      <h3 :id="`${id}-failed`">{{ msg('activities-failed') }}</h3>
      <run-activities :activities="failed" :labelledby="`${id}-failed`" />
    </template>
    <template v-if="notSaved.length">
      <h3 :id="`${id}-not-saved`">{{ msg('counted-not-saved') }}</h3>
      <p>{{ msg('counted-not-saved-means') }}</p>
      <run-groups
        :activities="notSaved"
        :places="run.programmes"
        :going="false"
        :labelledby="`${id}-not-saved`"
      />
    </template>
    <bot-messages v-if="run.messages.length" :messages="run.messages" />
  </section>
</template>

<style scoped>
.run {
  margin-top: 1.5rem;
  padding-top: 1rem;
  border-top: 1px solid var(--border-color-subtle);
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
  font-size: var(--font-size-large);
}

.run__stop {
  margin-inline-start: auto;
}

.run__step {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 0 1rem;
  margin: 0.5rem 0;
  font-variant-numeric: tabular-nums;
}

.run__percent {
  color: var(--color-subtle);
}

.run__details {
  margin: 0.25rem 0 0;
  padding-inline-start: 1.125rem;
  color: var(--color-subtle);
  overflow-wrap: anywhere;
}

.run :deep(h3) {
  margin: 1rem 0 0.5rem;
  font-size: var(--font-size-medium);
}
</style>
