<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, useId, useTemplateRef } from 'vue'

import type { ReadAsk } from '../api/types'
import { listText, numberText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import type { Reading } from '../state/usePublished'
import { numberOf, type PublishedWords, reasonText, whoseText } from './findingTexts'
import { metricText } from './reportTexts'
import TableBox from './TableBox.vue'
import WithReason from './WithReason.vue'

/** What a reading of the published report came to, and whether to keep it when the bot asks. */
const props = defineProps<{
  reading: Reading
  words: PublishedWords
  /** Whether there are figures of an earlier reading. */
  hasBefore: boolean
}>()
const emit = defineEmits<{ keep: []; drop: [] }>()

const asksFor: Record<ReadAsk, MessageKey> = {
  edited: 'reading-asks-edited',
  fewer: 'reading-asks-fewer',
  names: 'reading-asks-names'
}

const id = useId()
const heading = useTemplateRef('heading')

const answer = computed(() => props.reading.answer)
const isAsking = computed(() => answer.value?.state === 'asks')
const changes = computed(() => answer.value?.changes ?? null)
const dropped = computed(() => {
  const { programmes = [], directions = [] } = answer.value?.dropped ?? {}
  return [...programmes.map(({ name }) => name), ...directions.map(props.words.direction)]
})
/** The other years whose published report had one of these pairs. */
const otherYears = computed(() => answer.value?.dropped.otherYears ?? [])
const type = computed(() => {
  const { failed, notKept } = props.reading
  if (failed !== undefined || answer.value?.state === 'failed') return 'error'
  return notKept !== undefined || isAsking.value ? 'warning' : 'success'
})

defineExpose({ focus: () => heading.value?.focus() })
</script>

<template>
  <cdx-message :type="type" class="reading-answer">
    <p v-if="reading.isDropped">{{ msg('reading-dropped-now') }}</p>
    <template v-else-if="reading.failed !== undefined">
      <p v-if="reading.failed === 'no-answer'">{{ msg('published-no-answer') }}</p>
      <p v-else><with-reason message="published-refused" :why="reading.failed.why" /></p>
    </template>
    <p v-else-if="reading.notKept === 'gone'">{{ msg('reading-gone') }}</p>
    <p v-else-if="reading.notKept === 'unknown' && !answer">{{ msg('reading-unknown-now') }}</p>
    <template v-else-if="answer?.problem">
      <p>
        {{
          msg(
            answer.problem.of === 'workbook' ? 'published-file-not-had' : 'published-not-had',
            reasonText(answer.problem)
          )
        }}
      </p>
      <p v-if="hasBefore">{{ msg('published-kept-as-is') }}</p>
    </template>
    <template v-else-if="answer">
      <template v-if="isAsking">
        <h3 ref="heading" class="reading-answer__ask" tabindex="-1">{{ msg('reading-ask') }}</h3>
        <p v-for="why in answer.asks" :key="why">{{ msg(asksFor[why]) }}</p>
        <p v-if="changes && !changes.length">{{ msg('reading-no-changes') }}</p>
      </template>
      <p v-else>
        {{ msg('reading-saved') }}
        <template v-if="changes && !changes.length">{{ msg('reading-no-changes') }}</template>
      </p>
      <template v-if="changes?.length">
        <p :id="`${id}-changes`">
          {{ msg('reading-changes', changes.length, numberText(changes.length)) }}
        </p>
        <table-box low :labelledby="`${id}-changes`">
          <thead>
            <tr>
              <th scope="col">{{ msg('column-whose') }}</th>
              <th scope="col">{{ msg('column-figure') }}</th>
              <th scope="col" class="reading-answer__number">{{ msg('column-before') }}</th>
              <th scope="col" class="reading-answer__number">{{ msg('column-now') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="one in changes" :key="one.id">
              <th scope="row">{{ whoseText(one, words) }}</th>
              <td>
                {{
                  one.part === 'target'
                    ? msg('figure-is-target', metricText(one.metric))
                    : metricText(one.metric)
                }}
              </td>
              <td class="reading-answer__number">{{ numberOf(one.before) }}</td>
              <td class="reading-answer__number">{{ numberOf(one.now) }}</td>
            </tr>
          </tbody>
        </table-box>
      </template>
      <p v-if="answer.others">
        {{ msg('reading-others', answer.others, numberText(answer.others)) }}
      </p>
      <p v-if="dropped.length">
        {{ msg(isAsking ? 'reading-would-drop' : 'reading-dropped', listText(dropped)) }}
        <template v-if="otherYears.length">{{
          msg('reading-dropped-years', otherYears.length, listText(otherYears.map(String)))
        }}</template>
      </p>
      <template v-if="isAsking">
        <p v-if="reading.notKept === 'no-answer'" role="alert">{{ msg('not-saved-no-answer') }}</p>
        <p v-else-if="reading.notKept === 'unknown'" role="alert">{{ msg('reading-unknown') }}</p>
        <p v-else-if="reading.notKept" role="alert">
          <with-reason message="reading-not-kept" :why="reading.notKept.why" />
        </p>
        <p class="reading-answer__buttons">
          <!-- They keep the focus while the bot saves; a press then does nothing. -->
          <cdx-button :aria-disabled="reading.isKeeping || undefined" @click="emit('keep')">
            {{ msg('reading-keep') }}
          </cdx-button>
          <cdx-button :aria-disabled="reading.isKeeping || undefined" @click="emit('drop')">
            {{ msg('reading-drop') }}
          </cdx-button>
        </p>
        <p v-if="reading.isKeeping" role="status">{{ msg('being-saved') }}</p>
      </template>
    </template>
  </cdx-message>
</template>

<style scoped>
.reading-answer {
  margin: 0.75rem 0;
}

.reading-answer :deep(.cdx-message__content) {
  min-width: 0;
}

.reading-answer__ask {
  margin: 0 0 0.25rem;
  font-size: var(--font-size-medium);
}

.reading-answer__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.reading-answer .reading-answer__number {
  text-align: end;
}
</style>
