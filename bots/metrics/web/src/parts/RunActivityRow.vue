<script setup lang="ts">
import { CdxInfoChip } from '@wikimedia/codex'
import { computed, ref, useId } from 'vue'

import type { ActivityState, RunActivity } from '../api/types'
import { msg, type MessageKey } from '../i18n/messages'
import FailureReason from './FailureReason.vue'
import FigureText from './Figure.vue'
import GroupToggle from './GroupToggle.vue'
import MarkWords from './MarkWords.vue'
import { metricsOf, metricText } from './reportTexts'
import { listedLine, listedTexts, mainFigures } from './runTexts'

/**
 * An activity of a count, how far it is and, in one line below that is there from the first, what
 * its lists have, then its figures in the same place. All of it is shown when it is opened.
 */
const props = defineProps<{ activity: RunActivity }>()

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

const id = useId()
const open = ref(false)

const figures = computed(() => {
  const own = props.activity.figures ?? []
  return metricsOf([own]).flatMap((id) => own.find(({ metric }) => metric === id) ?? [])
})
const listed = computed(() =>
  props.activity.state === 'listed' && props.activity.listed ? props.activity.listed : undefined
)
const listedParts = computed(() => (listed.value ? listedTexts(listed.value) : []))
const hasMore = computed(() => figures.value.length > 0 || listedParts.value.length > 0)

const line = computed(() =>
  listed.value ? listedLine(listed.value) : mainFigures(figures.value)
)
</script>

<template>
  <li class="activity">
    <div class="activity__top">
      <group-toggle
        v-if="hasMore"
        :id="`${id}-name`"
        :name="activity.name"
        :open="open"
        :controls="`${id}-all`"
        @toggle="open = !open"
      />
      <span v-else class="activity__plain">{{ activity.name }}</span>{{ ' ' }}
      <cdx-info-chip :status="chips[activity.state]">{{ msg(texts[activity.state]) }}</cdx-info-chip>
      {{ ' ' }}<mark-words v-if="activity.notFinal" :marks="['so-far']" />
    </div>
    {{ ' ' }}
    <p v-if="activity.why" class="activity__why">
      <failure-reason :why="activity.why" :failure="activity.failure" />
    </p>
    <p v-else class="activity__line">{{ line }}</p>
    <ul
      v-if="open && hasMore"
      :id="`${id}-all`"
      class="activity__all"
      :aria-labelledby="`${id}-name`"
    >
      <template v-if="listed">
        <li v-for="part in listedParts" :key="part">{{ part }}</li>
      </template>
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

.activity__top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0 0.5rem;
  overflow-wrap: anywhere;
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
  height: 1lh;
  overflow: hidden;
  color: var(--color-subtle, #54595d);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.activity__why {
  overflow-wrap: anywhere;
}

.activity__all {
  margin: 0.25rem 0 0.5rem;
  padding-inline-start: 2.25rem;
}
</style>
