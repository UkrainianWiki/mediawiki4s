<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, nextTick, ref, shallowRef, useId, useTemplateRef } from 'vue'

import { getLivePeople, getPeople } from '../api/client'
import type { ActivityData, PeopleView, ReportData } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import { botKey, provided } from '../state/bot'
import { useProject } from '../state/useProject'
import NoteText from './NoteText.vue'
import { metricText } from './reportTexts'
import TableBox from './TableBox.vue'
import WithReason from './WithReason.vue'

/** More about an activity. Whom it counted is held here alone, so that it goes when this is closed. */
const props = defineProps<{
  activity: ActivityData
  report: ReportData
  /** Why its people are nowhere to be read now, when they are not. */
  noPeople?: MessageKey
  /** Whether the report is that of the count that runs, which then has its people. */
  live?: boolean
}>()

const notFound = 404

const { ask } = provided(botKey)
const { year } = useProject()
const id = useId()
const peopleBox = useTemplateRef('peopleBox')

const people = shallowRef<PeopleView['people']>()
const problem = ref<{ status?: number; why: string }>()
let asking = false

/** Whether the activity stands under its programme already. */
const isPlaced = computed(() =>
  props.report.whole?.programmes.some(({ id }) => id === props.activity.programme)
)

const whole = computed(() => {
  const { within } = props.activity
  const { activities, notCounted, elsewhere } = props.report
  return [...activities, ...notCounted, ...elsewhere].find((one) => one.id === within)?.name ?? within
})

/** What was typed, in the order of the figures. */
const typed = computed(() =>
  props.activity.figures.flatMap(({ metric }) => {
    const { typed } = props.activity
    const value = Object.hasOwn(typed, metric) ? typed[metric] : undefined
    return value === undefined ? [] : [{ metric, value }]
  })
)

async function showPeople(): Promise<void> {
  const of = year.value
  if (asking || of === undefined) return
  asking = true
  problem.value = undefined
  const { live, activity } = props
  const { answer, why, status } = await ask(() =>
    live ? getLivePeople(activity.id) : getPeople(of, activity.id)
  )
  asking = false
  people.value = answer?.people
  if (why !== undefined) problem.value = { status, why }
  if (!answer) return
  await nextTick()
  peopleBox.value?.focus()
}
</script>

<template>
  <div class="details">
    <p v-if="whole !== null">{{ msg('part-of', whole) }}</p>
    <p v-if="!isPlaced">{{ msg('programme-is', activity.programme) }}</p>
    <template v-if="typed.length">
      <h4 :id="`${id}-typed`" class="details__heading">{{ msg('typed-in') }}</h4>
      <ul class="details__list" :aria-labelledby="`${id}-typed`">
        <li v-for="{ metric, value } in typed" :key="metric">
          {{ msg('metric-number', metricText(metric), numberText(value)) }}
        </li>
      </ul>
    </template>
    <template v-if="activity.notes.length">
      <h4 :id="`${id}-notes`" class="details__heading">{{ msg('activity-notes') }}</h4>
      <ul class="details__list" lang="en" :aria-labelledby="`${id}-notes`">
        <li v-for="(note, index) in activity.notes" :key="index"><note-text :note="note" /></li>
      </ul>
    </template>
    <p v-if="noPeople">{{ msg(noPeople) }}</p>
    <div v-else-if="people" ref="peopleBox" class="details__people" tabindex="-1">
      <template v-if="people.length">
        <p>{{ msg('people-about') }}</p>
        <table-box :label="msg('people-of', activity.name)" low>
          <thead>
            <tr>
              <th scope="col">{{ msg('column-account') }}</th>
              <th scope="col">{{ msg('column-group') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(person, index) in people" :key="index">
              <th scope="row">{{ person.account }}</th>
              <td>{{ metricText(person.countsAs) }}</td>
            </tr>
          </tbody>
        </table-box>
      </template>
      <p v-else>{{ msg('people-nobody') }}</p>
    </div>
    <cdx-button v-else @click="showPeople">{{ msg('show-people') }}</cdx-button>
    <cdx-message v-if="problem" type="error" class="details__problem">
      <template v-if="problem.status === notFound && !live">{{ msg('people-not-there') }}</template>
      <with-reason v-else message="people-not-opened" :why="problem.why" />
    </cdx-message>
  </div>
</template>

<style scoped>
.details {
  overflow-wrap: anywhere;
}

.details p {
  margin: 0 0 0.25rem;
}

.details__heading {
  margin: 0.5rem 0 0;
  font-size: var(--font-size-medium);
}

.details__list {
  margin: 0 0 0.5rem;
  padding-inline-start: 1.25rem;
}

.details__people,
.details__problem {
  margin-top: 0.5rem;
}
</style>
