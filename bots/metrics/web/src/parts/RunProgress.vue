<script setup lang="ts">
import { CdxButton, CdxMessage, CdxProgressBar } from '@wikimedia/codex'
import {
  computed,
  nextTick,
  onBeforeUpdate,
  onUpdated,
  provide,
  ref,
  useId,
  useTemplateRef,
  watch
} from 'vue'

import type { ActivityWord } from '../api/client'
import type { ProgressView, RunActivity, RunView, StepView } from '../api/types'
import { percentText } from '../i18n/formats'
import { language, msg } from '../i18n/messages'
import { isGoing, useRun } from '../state/useRun'
import BotMessages from './BotMessages.vue'
import ConfirmDialog from './ConfirmDialog.vue'
import GroupToggle from './GroupToggle.vue'
import RunActivities from './RunActivities.vue'
import RunGroups from './RunGroups.vue'
import { controlKey } from './runControl'
import { activityTexts, endOf, isOpen, leftText, runText, stageText } from './runTexts'

/** A count that goes on or has ended. */
const props = defineProps<{
  run: RunView
  /**
   * Whether it is told in short while it goes on, with a link to where its activities are: for the
   * screen that has something else to show.
   */
  short?: boolean
}>()
const emit = defineEmits<{
  stop: []
  /** Something changed that a screen reader is to be told. */
  told: [text: string]
}>()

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

/** Those that failed or were skipped. */
const notCounted = computed(() =>
  props.run.activities.filter(({ state }) => state === 'failed' || state === 'skipped')
)
/** Those whose figures are nowhere but here, as the count ended without a report. */
const notSaved = computed(() =>
  going.value || props.run.written || props.run.held
    ? []
    : props.run.activities.filter((one) => one.state === 'counted')
)

const { run: latest, tell: tellOf, finish } = useRun()

/** What a person is asked about before it is done: an activity, or the whole count without one. */
const asked = ref<{ word: ActivityWord; activity: RunActivity } | 'finish'>()

provide(controlKey, {
  isOn: computed(() => props.run.state === 'counting'),
  tell(word, activity) {
    // Of one that is not read yet nothing is lost.
    if (activity.state === 'counting') asked.value = { word, activity }
    else void say(word, activity)
  }
})

/** Those that finishing now leaves out; none when nothing would be left to report. */
const leftOut = computed(() => {
  const { state, activities } = props.run
  const hasSome = activities.some((one) => one.state === 'counted' || one.listed !== null)
  return state === 'counting' && hasSome ? activities.filter(isOpen) : []
})

/** None any more once the count has gone past what was asked. */
const question = computed(() => {
  if (asked.value === undefined || props.run.state !== 'counting') return undefined
  if (asked.value === 'finish') {
    if (!leftOut.value.length) return undefined
    return {
      title: msg('finish-title', year.value),
      means: msg('finish-means', leftOut.value.length),
      action: msg('finish')
    }
  }
  const { word, activity } = asked.value
  if (!props.run.activities.some((one) => one.id === activity.id && isOpen(one))) return undefined
  return word === 'skip'
    ? {
        title: msg('skip-title', activity.name),
        means: `${msg('list-lost')} ${msg('skip-means')}`,
        action: msg('skip')
      }
    : {
        title: msg('later-title', activity.name),
        means: `${msg('list-lost')} ${msg('later-means')}`,
        action: msg('later')
      }
})

watch(question, async (now) => {
  if (now || asked.value === undefined) return
  asked.value = undefined
  await keepFocus()
})

/** Gives the focus to the heading when what had it is gone. */
async function keepFocus(): Promise<void> {
  await nextTick()
  if (document.activeElement === document.body) heading.value?.focus()
}

async function confirmed(): Promise<void> {
  const what = asked.value
  asked.value = undefined
  // The dialog gives the focus back to the button first.
  await nextTick()
  if (what === 'finish') await finish()
  else if (what) await say(what.word, what.activity)
  await keepFocus()
}

async function say(word: ActivityWord, { id: of }: RunActivity): Promise<void> {
  await tellOf(word, of)
  const now = latest.value?.activities.find((one) => one.id === of)
  if (now) emit('told', `${now.name}: ${msg(activityTexts[now.state])}`)
}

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
    case 'user-pages':
      return msg('step-user-pages')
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
      <cdx-button v-if="leftOut.length && !short" class="run__finish" @click="asked = 'finish'">
        {{ msg('finish') }}
      </cdx-button>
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
      <!-- Before the count has its steps, this is what it waits for. -->
      <p v-else-if="details && run.state === 'counting'" class="run__step">{{ details }}</p>
      <!-- The screen tells it in a live region of its own. -->
      <cdx-message v-if="run.waits" type="warning" class="run__waits" aria-live="off">
        {{ msg('run-waits') }}
      </cdx-message>
      <p v-if="run.state === 'writing'" :id="`${id}-writing`">{{ msg('stop-off-writing') }}</p>
      <div v-else-if="details && run.progress && !short">
        <group-toggle
          :name="msg('details')"
          :open="detailsOpen"
          :controls="`${id}-details`"
          @toggle="detailsOpen = !detailsOpen"
        />
        <p v-if="detailsOpen" :id="`${id}-details`" class="run__details">{{ details }}</p>
      </div>
      <p v-if="short" class="run__more">
        <a class="page__link" href="#check">{{ msg('run-more') }}</a>
      </p>
    </template>
    <!-- The screen tells an end that is no error in a live region of its own. -->
    <cdx-message
      v-else-if="end"
      :type="end.type"
      :aria-live="end.type === 'error' ? undefined : 'off'"
    >
      <p>{{ msg(end.key, year) }}</p>
      <p v-if="run.written || run.held"><a class="page__link" href="#results">{{ msg('see-results') }}</a></p>
    </cdx-message>
    <template v-if="going && !short && run.activities.length">
      <h3 :id="`${id}-activities`">{{ msg('activities') }}</h3>
      <run-groups
        :activities="run.activities"
        :places="run.programmes"
        going
        :names="activityNames"
        :labelledby="`${id}-activities`"
      />
    </template>
    <template v-if="!going && notCounted.length">
      <h3 :id="`${id}-failed`">{{ msg('activities-failed') }}</h3>
      <run-activities :activities="notCounted" :labelledby="`${id}-failed`" />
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
    <confirm-dialog
      v-if="question"
      :title="question.title"
      :action="question.action"
      destructive
      @confirm="confirmed"
      @close="asked = undefined"
    >
      {{ question.means }}
    </confirm-dialog>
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

.run__finish,
.run__stop:not(.run__finish + *) {
  margin-inline-start: auto;
}

.run__waits {
  margin: 0.5rem 0;
}

.run__step {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 0 1rem;
  margin: 0.5rem 0;
  font-variant-numeric: tabular-nums;
}

.run__more {
  margin: 0.5rem 0;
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
