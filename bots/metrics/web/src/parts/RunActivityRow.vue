<script setup lang="ts">
import { CdxButton, CdxIcon, CdxInfoChip, CdxProgressBar } from '@wikimedia/codex'
import { cdxIconCheck } from '@wikimedia/codex-icons'
import {
  computed,
  inject,
  onBeforeUpdate,
  onUpdated,
  ref,
  useId,
  useTemplateRef,
  watch
} from 'vue'

import type { ActivityState, RunActivity } from '../api/types'
import { msg } from '../i18n/messages'
import FailureReason from './FailureReason.vue'
import FigureText from './Figure.vue'
import GroupToggle from './GroupToggle.vue'
import MarkWords from './MarkWords.vue'
import { metricsOf, metricText } from './reportTexts'
import { controlKey } from './runControl'
import {
  activityTexts,
  doingText,
  foundLine,
  isBeingDone,
  isOpen,
  listedTexts,
  mainFigures
} from './runTexts'

/**
 * An activity of a count, how far it is and, in one line below that is there from the first, what
 * is done for it, what was found, then its figures in the same place. All of it is shown when it is
 * opened. One of many pages, which takes long, opens by itself.
 */
const props = defineProps<{
  activity: RunActivity
  /** The names of all by their ids, while the count goes on: the row then keeps its height. */
  names?: ReadonlyMap<string, string>
}>()

/** An activity with more pages opens by itself while it is counted. */
const manyPages = 5000

const chips = {
  waiting: 'notice',
  reading: 'notice',
  counting: 'notice',
  listed: 'notice',
  counted: 'success',
  failed: 'error',
  'put-off': 'warning',
  skipped: 'warning'
} as const satisfies Record<ActivityState, string>

const id = useId()

const figures = computed(() => {
  const own = props.activity.figures ?? []
  return metricsOf([own]).flatMap((id) => own.find(({ metric }) => metric === id) ?? [])
})
const steps = computed(() => (isBeingDone(props.activity) ? props.activity.steps : []))
const doing = computed(() => steps.value.find(({ state }) => state === 'doing'))
const listed = computed(() =>
  props.activity.state === 'listed' && props.activity.listed ? props.activity.listed : undefined
)
const listedParts = computed(() => (listed.value ? listedTexts(listed.value) : []))
/** In a count that goes on a reason has one line too, and is whole when the row is opened. */
const reasonBelow = computed(() => props.names !== undefined && props.activity.why !== null)
const lines = computed(
  () =>
    steps.value.length ||
    listedParts.value.length ||
    figures.value.length ||
    (reasonBelow.value ? 1 : 0)
)

const isLarge = computed(() =>
  steps.value.some(({ done, of }) => Math.max(done, of ?? 0) > manyPages)
)
/** What a person chose, if anything; one that opened by itself stays open. */
const chosen = ref<boolean>()
const opened = ref(false)
watch(isLarge, (large) => (opened.value ||= large), { immediate: true })
const open = computed(() => chosen.value ?? opened.value)

/** The most lines it had while it was open, so that the rows below stay where they are. */
const mostLines = ref(0)
watch(
  [open, lines],
  () => (mostLines.value = open.value ? Math.max(mostLines.value, lines.value) : 0),
  { immediate: true }
)

const waitsFor = computed(() => {
  const { state, waitsFor } = props.activity
  return (state === 'waiting' || state === 'listed') && waitsFor !== null
    ? props.names?.get(waitsFor) : undefined
})

/** Says that the activity is to be skipped, put off or taken up again; none when nobody can. */
const control = inject(controlKey, undefined)
const row = useTemplateRef('row')
const canSkip = computed(() => control?.isOn.value === true && isOpen(props.activity))

/** Keeps the focus here when the button that had it goes. */
let hadFocus = false
onBeforeUpdate(() => (hadFocus = row.value?.contains(document.activeElement) ?? false))
onUpdated(() => {
  if (hadFocus && document.activeElement === document.body) row.value?.focus()
})

const line = computed(() => {
  if (props.activity.state === 'put-off') return msg('activity-put-off-means')
  if (props.activity.state === 'waiting' && waitsFor.value !== undefined)
    return msg('activity-waits-for', waitsFor.value)
  if (doing.value) return doingText(doing.value)
  return listed.value ? foundLine(props.activity, waitsFor.value) : mainFigures(figures.value)
})
</script>

<template>
  <li ref="row" class="activity" tabindex="-1">
    <div class="activity__top">
      <group-toggle
        v-if="lines"
        :id="`${id}-name`"
        class="activity__name"
        :name="activity.name"
        :open="open"
        :controls="`${id}-all`"
        @toggle="chosen = !open"
      />
      <span v-else class="activity__name activity__plain">{{ activity.name }}</span>{{ ' ' }}
      <span class="activity__state">
        <cdx-info-chip :status="chips[activity.state]">{{
          msg(activityTexts[activity.state])
        }}</cdx-info-chip>
        {{ ' ' }}<mark-words :marks="activity.marks" />
      </span>
      {{ ' ' }}
      <!-- One button in one place, so that the focus stays on it. -->
      <span v-if="control && canSkip" class="activity__control">
        <cdx-button
          size="small"
          weight="quiet"
          :aria-label="
            msg(
              'action-of',
              msg(activity.state === 'put-off' ? 'continue' : 'later'),
              activity.name
            )
          "
          @click="control.tell(activity.state === 'put-off' ? 'continue' : 'later', activity)"
        >
          {{ msg(activity.state === 'put-off' ? 'continue' : 'later') }}
        </cdx-button>
        {{ ' ' }}
        <cdx-button
          size="small"
          weight="quiet"
          :aria-label="msg('action-of', msg('skip'), activity.name)"
          @click="control.tell('skip', activity)"
        >
          {{ msg('skip') }}
        </cdx-button>
      </span>
    </div>
    {{ ' ' }}
    <p
      v-if="activity.why"
      :class="reasonBelow ? 'activity__line' : 'activity__why'"
    >
      <failure-reason :why="activity.why" :failure="activity.failure" />
    </p>
    <div v-else class="activity__line">
      <span class="activity__text">{{ line }}</span>
      <!-- The text tells the same. -->
      <div v-if="doing && doing.of !== null" class="activity__bar" aria-hidden="true">
        <cdx-progress-bar inline :value="doing.done" :max="Math.max(doing.of, 1)" />
      </div>
    </div>
    {{ ' ' }}
    <ul
      v-if="open && lines"
      :id="`${id}-all`"
      class="activity__all"
      :style="{ minHeight: `${mostLines}lh` }"
      :aria-labelledby="`${id}-name`"
    >
      <template v-if="steps.length">
        <li
          v-for="step in steps"
          :key="step.step"
          class="activity__step"
          :class="{ 'activity__step--waiting': step.state === 'waiting' }"
        >
          <cdx-icon
            v-if="step.state === 'done'"
            :icon="cdxIconCheck"
            size="x-small"
            class="activity__done"
          />
          {{ doingText(step) }}{{ ' ' }}
        </li>
      </template>
      <template v-else-if="listed">
        <li v-for="part in listedParts" :key="part">{{ part }}</li>
      </template>
      <li v-else-if="reasonBelow">
        <failure-reason :why="activity.why ?? ''" :failure="activity.failure" />
      </li>
      <template v-else>
        <li v-for="figure in figures" :key="figure.metric">
          {{ metricText(figure.metric) }}: <figure-text :figure="figure" />
        </li>
      </template>
    </ul>
  </li>
</template>

<style scoped>
.activity {
  padding: 0.25rem 0;
}

/* The state has a room of its own that is as wide in each state, so that the name takes as many
 * lines in all of them. */
.activity__top {
  display: flex;
  align-items: flex-start;
  gap: 0 0.5rem;
}

.activity__name {
  max-width: calc(100% - 16rem);
  overflow-wrap: anywhere;
}

.activity__state {
  display: flex;
  flex: none;
  align-items: center;
  gap: 0 0.5rem;
  height: 1lh;
  white-space: nowrap;
}

.activity__control {
  display: flex;
  flex: none;
  align-items: center;
  height: 1lh;
  margin-inline-start: auto;
}

/* As far in as a name that opens, so that it stays in its place when it can. */
.activity__plain,
.activity .activity__line,
.activity .activity__why {
  margin: 0;
  padding-inline-start: 1.125rem;
}

/* One line, there also while it is empty, so that the rows below never move. */
.activity__line {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  height: 1lh;
  overflow: hidden;
  color: var(--color-subtle);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.activity__line > * {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* Codex's small bar shows only the part that is done. */
.activity__line > .activity__bar {
  flex: none;
  width: 6rem;
  background-color: var(--background-color-interactive);
}

.activity__why {
  overflow-wrap: anywhere;
}

.activity__all {
  margin: 0.25rem 0 0.5rem;
  padding-inline-start: 2.25rem;
  font-variant-numeric: tabular-nums;
}

.activity__step {
  position: relative;
}

.activity__step--waiting {
  color: var(--color-subtle);
}

/* In the place of the bullet. */
.activity__step:has(.activity__done) {
  list-style: none;
}

.activity__done {
  position: absolute;
  inset-inline-start: -1.125rem;
  height: 1lh;
}

@media (max-width: 40rem) {
  .activity__top {
    flex-direction: column;
    gap: 0.25rem;
  }

  .activity__name {
    max-width: 100%;
  }

  .activity__state {
    flex-wrap: wrap;
    height: auto;
    min-height: 1lh;
    padding-inline-start: 1.125rem;
  }

  /* A line is too short here for what is to be told. */
  .activity__line {
    height: auto;
    min-height: 1lh;
    white-space: normal;
  }

  /* The text needs the room. */
  .activity__line > .activity__bar {
    display: none;
  }
}
</style>
