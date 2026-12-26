<script setup lang="ts">
import { computed } from 'vue'

import { numberText, percentText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import MarkWords from './MarkWords.vue'
import MeasureInfo from './MeasureInfo.vue'
import { basisTexts, isBound, markTexts } from './reportTexts'
import { isUnsure, type TargetCell } from './targetRows'

/** What was reached of a target and its share, or a figure alone, with what is to be known of it. */
const props = defineProps<{
  cell: TargetCell
  /** Whose figure it is. */
  whose: string
  /** The year of the targets, when it is another than that of the figures. */
  of?: number
  /** What to say in place of a figure that there is not, since nothing was there to count. */
  nothing?: string
}>()

/** Whether there is more to say of a figure without a target than of its measure. */
const hasMore = computed(() => {
  const { figure, basis, exact, beside, underOthers } = props.cell
  const isCounted = figure.value !== null && basis in basisTexts
  return isCounted || Boolean(exact ?? beside ?? underOthers)
})
const marks = computed(() => props.cell.figure.marks.filter((mark) => !isBound(mark)))
const bound = computed(() => props.cell.figure.marks.find(isBound))

/** The share as the bot gives it; that of a bound is one too. */
const share = computed(() => {
  if (props.cell.percent === null) return undefined
  const percent = percentText(props.cell.percent)
  const share = bound.value ? `${msg(markTexts[bound.value].word)} ${percent}` : percent
  return props.cell.isSoFar ? msg('share-so-far', share) : share
})
</script>

<template>
  <span class="target">
    <template v-if="cell.figure.value === null">
      <template v-if="nothing !== undefined">{{ nothing }}</template>
      <mark-words v-else :marks="['not-known', ...marks]" />
    </template>
    <template v-else>
      <template v-if="bound"><mark-words :marks="[bound]" />{{ ' ' }}</template>
      <!-- The button stays in the line of the last number. -->
      <span class="target__number" :class="{ target__reached: cell.target !== null }">
        {{ numberText(cell.figure.value) }}
        <measure-info
          v-if="cell.target === null && hasMore"
          :metric="cell.figure.metric"
          :cell="{ ...cell, whose, of }"
        />
      </span>
      {{ ' ' }}
      <span v-if="cell.target !== null" class="target__number">
        / {{ numberText(cell.target) }}
        <measure-info :metric="cell.figure.metric" :cell="{ ...cell, whose, of }" />
      </span>
    </template>
    <measure-info
      v-if="cell.figure.value === null && (cell.target !== null || hasMore)"
      :metric="cell.figure.metric"
      :cell="{ ...cell, whose, of }"
    />
  </span>
  {{ ' ' }}
  <template v-if="cell.figure.value === null">
    <span v-if="cell.target !== null" class="target__more">
      {{ msg('target', numberText(cell.target)) }}
    </span>
  </template>
  <template v-else>
    <span v-if="share !== undefined" class="target__more">{{ share }}</span>
    {{ ' ' }}
    <span v-if="cell.isReached" class="target__more target__done">{{ msg('target-reached') }}</span>
    {{ ' ' }}
    <span v-if="isUnsure(cell)" class="target__more">{{ msg('target-unsure') }}</span>
    {{ ' ' }}
    <span v-if="marks.length" class="target__more"><mark-words :marks="marks" /></span>
  </template>
</template>

<style scoped>
.target__number {
  white-space: nowrap;
}

.target__reached {
  font-weight: var(--font-weight-bold);
}

.target__more {
  display: block;
}

.target__done {
  color: var(--color-success);
}
</style>
