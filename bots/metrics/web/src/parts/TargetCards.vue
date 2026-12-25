<script setup lang="ts">
import type { TargetData, YearData } from '../api/types'
import { numberText, percentText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import FigureText from './Figure.vue'
import { isBound, markTexts, metricText } from './reportTexts'

/** What was reached of each target of the year. */
const props = defineProps<{ whole: YearData; labelledby: string }>()

/** How the figure was counted, for one that can be counted in several ways. */
const bases: Record<string, MessageKey> = { method: 'basis-method', exact: 'basis-exact' }

function ofWhom({ programme }: TargetData): string {
  if (programme === null) return msg('whole-organisation')
  return props.whole.programmes.find(({ id }) => id === programme)?.name ?? programme
}

/** The share as the bot gives it; the share of a bound is one too. */
function reached({ percent, reached }: TargetData): string {
  if (percent === null) return ''
  const bound = reached.marks.find(isBound)
  const share = percentText(percent)
  const told = bound ? `${msg(markTexts[bound].word)} ${share}` : share
  const { day, days } = props.whole
  return day === null
    ? msg('target-reached', told)
    : msg('target-reached-on-day', told, day, days)
}
</script>

<template>
  <ul class="targets" :aria-labelledby="labelledby">
    <li v-for="(target, index) in whole.targets" :key="index" class="targets__card">
      <p class="targets__name">{{ metricText(target.metric) }}</p>
      <p class="targets__whom">{{ ofWhom(target) }}</p>
      <p class="targets__figure"><figure-text :figure="target.reached" /></p>
      <p>{{ msg('target', numberText(target.target)) }}</p>
      <p v-if="target.percent !== null">{{ reached(target) }}</p>
      <p v-if="bases[target.basis]" class="targets__basis">{{ msg(bases[target.basis]!) }}</p>
      <p v-if="target.exact && target.basis !== 'exact'">
        {{ msg('exact-count') }}{{ ' ' }}<figure-text :figure="target.exact" />
      </p>
    </li>
  </ul>
</template>

<style scoped>
.targets {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(16rem, 100%), 1fr));
  gap: 1rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}

.targets__card {
  padding: 0.75rem 1rem;
  border: 1px solid var(--border-color-subtle, #c8ccd1);
  border-radius: var(--border-radius-base, 2px);
  overflow-wrap: anywhere;
}

.targets__card p {
  margin: 0;
}

.targets__card .targets__name {
  font-weight: var(--font-weight-bold, 700);
}

.targets__whom,
.targets__basis {
  color: var(--color-subtle, #54595d);
}

.targets__card .targets__figure {
  margin: 0.25rem 0;
}

.targets__figure :deep(.figure__number) {
  font-size: var(--font-size-xx-large, 1.5rem);
}
</style>
