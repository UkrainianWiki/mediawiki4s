<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'

import type { CardView, ProgrammePlace } from '../api/types'
import { msg } from '../i18n/messages'
import { useClosed } from '../state/useClosed'
import { isUndecided, keyOfCard } from '../state/useDecisions'
import DecisionList from './DecisionList.vue'
import { activityText, toDecideText } from './decisionTexts'
import { groupsOf, type Group, type Part } from './groups'
import GroupToggle from './GroupToggle.vue'

/** Cards under their activities, and these under the directions and the parts of the report. */
const props = defineProps<{
  /** Those that are shown, here or above. */
  cards: CardView[]
  /** Those too that are not shown as they were decided, by which each group tells how many wait. */
  all: CardView[]
  places: ProgrammePlace[]
  /** Changes when a person chooses to see others. */
  chosen: string
  /** Those that stand above the groups and not in them, by `keyOfCard`. */
  above: Set<string>
  /** A card whose groups are to be open, by `keyOfCard`. */
  wanted?: string
}>()

/** An activity with its cards. */
interface Item {
  id: string
  name: string
  programme: string
  cards: CardView[]
}

/** With more cards than these a person first sees the activities alone. */
const few = 20

const id = useId()
const { isOpen, toggle } = useClosed()
const opened = ref(new Set<string>())

const items = computed(() => {
  const found = new Map<string, Item>()
  for (const card of props.cards) {
    const item = found.get(card.activity)
    if (item) item.cards.push(card)
    else {
      const { activity, programme } = card
      found.set(activity, { id: activity, name: activityText(card), programme, cards: [card] })
    }
  }
  return [...found.values()]
})
const groups = computed(() => groupsOf(items.value, props.places))

/** How many each activity has and how many of them wait. */
const sizes = computed(() => {
  const found = new Map<string, { waiting: number; all: number }>()
  for (const card of props.all) {
    const size = found.get(card.activity) ?? { waiting: 0, all: 0 }
    found.set(card.activity, {
      waiting: size.waiting + (isUndecided(card) ? 1 : 0),
      all: size.all + 1
    })
  }
  return found
})

function sizeText(of: Item[]): string {
  const found = of.map((item) => sizes.value.get(item.id) ?? { waiting: 0, all: 0 })
  return toDecideText(
    found.reduce((sum, { waiting }) => sum + waiting, 0),
    found.reduce((sum, { all }) => sum + all, 0)
  )
}

function itemsOf(parts: Part<Item>[]): Item[] {
  return parts.flatMap((part) => part.items)
}

/** The heading of a part, one below what is above it: the year's, or a direction's. */
function partHeading({ name }: Group<Item>): string {
  return name === null ? 'h3' : 'h4'
}

/** That of an activity, which stands below a part only when the report has any. */
function activityHeading(group: Group<Item>): string {
  if (!props.places.length) return 'h3'
  return group.name === null ? 'h4' : 'h5'
}

function below({ cards }: Item): CardView[] {
  return cards.filter((card) => !props.above.has(keyOfCard(card)))
}

function toggleActivity(of: string): void {
  if (!opened.value.delete(of)) opened.value.add(of)
}

watch(
  () => props.chosen,
  () => {
    if (props.cards.length > few && items.value.length > 1) return
    for (const item of items.value) opened.value.add(item.id)
  },
  { immediate: true }
)
watch(
  () => props.wanted,
  (key) => {
    const isIn = (item: Item): boolean => item.cards.some((card) => keyOfCard(card) === key)
    for (const group of groups.value) {
      for (const part of group.parts) {
        const item = part.items.find(isIn)
        if (!item) continue
        opened.value.add(item.id)
        for (const one of [group.key, part.key]) if (!isOpen(one)) toggle(one)
      }
    }
  }
)
</script>

<template>
  <template v-for="(group, at) in groups" :key="group.key">
    <h3 v-if="group.name !== null" class="group">
      <group-toggle :name="group.name" :open="isOpen(group.key)" @toggle="toggle(group.key)">
        <span class="group__size">{{ sizeText(itemsOf(group.parts)) }}</span>
      </group-toggle>
    </h3>
    <div v-for="(part, of) in isOpen(group.key) ? group.parts : []" :key="part.key">
      <component :is="partHeading(group)" v-if="places.length" class="group group--part">
        <group-toggle
          :name="part.name ?? msg('no-programme')"
          :open="isOpen(part.key)"
          @toggle="toggle(part.key)"
        >
          <span class="group__size">{{ sizeText(part.items) }}</span>
        </group-toggle>
      </component>
      <div
        v-for="(item, index) in isOpen(part.key) ? part.items : []"
        :key="item.id"
        :class="{ group__items: places.length }"
      >
        <component
          :is="activityHeading(group)"
          :id="`${id}-${at}-${of}-${index}`"
          class="group"
        >
          <group-toggle
            :name="item.name"
            :open="opened.has(item.id)"
            @toggle="toggleActivity(item.id)"
          >
            <span class="group__size">{{ sizeText([item]) }}</span>
          </group-toggle>
        </component>
        <template v-if="opened.has(item.id)">
          <decision-list
            v-if="below(item).length"
            :key="chosen"
            :cards="below(item)"
            :labelledby="`${id}-${at}-${of}-${index}`"
            :wanted="wanted"
          />
          <p v-else>{{ msg('all-above') }}</p>
        </template>
      </div>
    </div>
  </template>
</template>

<style scoped>
.group {
  margin: 0.75rem 0 0.25rem;
  font-size: var(--font-size-medium);
}

.group--part {
  margin-inline-start: 1.25rem;
}

.group__items {
  margin-inline-start: 2.5rem;
}

@media (max-width: 40rem) {
  .group--part,
  .group__items {
    margin-inline-start: 0.5rem;
  }
}

.group__size {
  flex: none;
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}
</style>
