<script setup lang="ts">
import { CdxButton, CdxMessage, CdxProgressBar } from '@wikimedia/codex'
import { computed, onBeforeUpdate, onUpdated, useId, useTemplateRef } from 'vue'

import type { RunActivity, RunView, StepView } from '../api/types'
import { language, msg } from '../i18n/messages'
import { useClosed } from '../state/useClosed'
import { isGoing } from '../state/useRun'
import BotMessages from './BotMessages.vue'
import { groupsOf } from './groups'
import GroupToggle from './GroupToggle.vue'
import RunActivities from './RunActivities.vue'
import { endOf, runText } from './runTexts'

/** A count that goes on or has ended. */
const props = defineProps<{ run: RunView }>()
const emit = defineEmits<{ stop: [] }>()

const aMinute = 60_000
const aMegabyte = 1_000_000

const id = useId()
const heading = useTemplateRef('heading')
const stopButton = useTemplateRef('stopButton')
const { isOpen, toggle } = useClosed()

const going = computed(() => isGoing(props.run))
const year = computed(() => props.run.year ?? '')

/** The whole minutes since the count was started; it is worked out anew with each answer. */
const minutes = computed(() => {
  const { startedAt } = props.run
  return startedAt === null ? 0 : Math.floor((Date.now() - Date.parse(startedAt)) / aMinute)
})

const step = computed(() => (props.run.step ? stepText(props.run.step) : undefined))

const groups = computed(() => groupsOf(props.run.activities, props.run.programmes))
const failed = computed(() => props.run.activities.filter((one) => one.state === 'failed'))

const end = computed(() => endOf(props.run))

function countedText(items: RunActivity[]): string {
  const counted = items.filter((one) => one.state === 'counted').length
  return msg('group-counted', counted, items.length)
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
    <template v-if="going && groups.length">
      <h3 :id="`${id}-activities`">{{ msg('activities') }}</h3>
      <run-activities
        v-if="!run.programmes.length"
        :activities="run.activities"
        :labelledby="`${id}-activities`"
      />
      <template v-for="(group, at) in run.programmes.length ? groups : []" :key="group.key">
        <h4 v-if="group.name !== null" class="run__group">
          <group-toggle :name="group.name" :open="isOpen(group.key)" @toggle="toggle(group.key)">
            <span class="run__counted">
              {{ countedText(group.parts.flatMap((part) => part.items)) }}
            </span>
          </group-toggle>
        </h4>
        <div v-for="(part, of) in isOpen(group.key) ? group.parts : []" :key="part.key">
          <h5 :id="`${id}-${at}-${of}`" class="run__part">
            <group-toggle
              :name="part.name ?? msg('no-programme')"
              :open="isOpen(part.key)"
              @toggle="toggle(part.key)"
            >
              <span class="run__counted">{{ countedText(part.items) }}</span>
            </group-toggle>
          </h5>
          <run-activities
            v-if="isOpen(part.key)"
            class="run__items"
            :activities="part.items"
            :labelledby="`${id}-${at}-${of}`"
          />
        </div>
      </template>
    </template>
    <template v-if="!going && failed.length">
      <h3 :id="`${id}-failed`">{{ msg('activities-failed') }}</h3>
      <run-activities :activities="failed" :labelledby="`${id}-failed`" />
    </template>
    <bot-messages v-if="run.messages.length" :messages="run.messages" />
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

.run :deep(h3) {
  margin: 1rem 0 0.5rem;
  font-size: var(--font-size-medium, 1rem);
}

.run__group,
.run__part {
  margin: 0.5rem 0 0.25rem;
  font-size: var(--font-size-medium, 1rem);
}

.run__part {
  margin-inline-start: 1.25rem;
}

.run__items {
  margin-inline-start: 2.5rem;
}

.run__counted {
  flex: none;
  color: var(--color-subtle, #54595d);
  font-weight: var(--font-weight-normal, 400);
}
</style>
