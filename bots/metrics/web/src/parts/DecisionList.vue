<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed, nextTick, ref, useTemplateRef, watch } from 'vue'

import type { CardView } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { keyOfCard } from '../state/useDecisions'
import DecisionCard from './DecisionCard.vue'

/** Cards one below another, so many at a time that a list of a thousand opens at once. */
const props = defineProps<{
  cards: CardView[]
  /** Whether each tells its activity. */
  named?: boolean
  label?: string
  labelledby?: string
  /** A card that is to be in sight, by `keyOfCard`. */
  wanted?: string
}>()

const atOnce = 50

const list = useTemplateRef('list')
const most = ref(atOnce)
const shown = computed(() => props.cards.slice(0, most.value))
const more = computed(() => Math.min(props.cards.length - shown.value.length, atOnce))

watch(
  () => props.wanted,
  (key) => {
    const at = props.cards.findIndex((card) => keyOfCard(card) === key)
    while (at >= most.value) most.value += atOnce
  },
  { immediate: true }
)

async function showMore(): Promise<void> {
  const first = shown.value.length
  most.value += atOnce
  await nextTick()
  // The button may have gone, and the next to decide on is the first of the new ones.
  list.value?.children[first]?.querySelector<HTMLElement>('a, button, input')?.focus()
}
</script>

<template>
  <ul ref="list" class="decisions-list" :aria-label="label" :aria-labelledby="labelledby">
    <decision-card v-for="card in shown" :key="keyOfCard(card)" :card="card" :named="named" />
  </ul>
  <cdx-button v-if="more > 0" class="decisions-more" @click="showMore">
    {{ msg('show-more', numberText(more)) }}
  </cdx-button>
</template>

<style scoped>
.decisions-list {
  display: grid;
  gap: 0.75rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}

.decisions-more {
  margin-bottom: 0.75rem;
}
</style>
