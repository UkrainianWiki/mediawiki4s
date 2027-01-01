<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed, nextTick, reactive, ref, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer, BudgetLineView, WrittenWayView } from '../api/types'
import { daysText, numberText, orText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { allWaysId, pairedWaysId, shownWays, wayId, waysId } from '../state/spending'
import { allLines, type BudgetNotSaved, useBudget } from '../state/useBudget'
import type { Tree } from '../state/useTree'
import { lineText } from './budgetTexts'
import { tallyText } from './expenseTexts'
import GroupToggle from './GroupToggle.vue'
import LineChoice from './LineChoice.vue'
import NotSavedText from './NotSavedText.vue'

/**
 * What stands beside payments in place of a line that the budget has: a person says once which one is
 * meant. The likely ones are offered, and none is taken by itself.
 */
const props = defineProps<{ view: BudgetAnswer; tree: Tree }>()
/** Nothing is left of it, so the focus goes to what is around. */
const emit = defineEmits<{ done: [] }>()

const { spending } = useBudget()
const { ways: chosen } = spending
const id = useId()
const root = useTemplateRef('root')

const listKey = computed(() => waysId(props.view.year))
const pairsKey = computed(() => pairedWaysId(props.view.year))
const allKey = computed(() => allWaysId(props.view.year))
const isOpen = computed(() => props.tree.isOpen(listKey.value))
const isPairedOpen = computed(() => props.tree.isOpen(pairsKey.value))
const ways = computed(() =>
  props.tree.isOpen(allKey.value) ? props.view.ways : props.view.ways.slice(0, shownWays)
)
const lines = computed(
  () => new Map(props.view.shown.map(({ fund, lines }) => [fund, allLines(lines)]))
)
const ready = computed(() =>
  ways.value.filter((way) => {
    const now = chosen.get(idOf(way))
    return now && now.said !== null && !now.isSaving
  })
)

/** What is typed for a way and is no line. */
const loose = reactive(new Map<string, string>())
const saving = ref<string>()
const problem = ref<{ written: string; why: BudgetNotSaved }>()

function idOf({ fund, written }: Pick<WrittenWayView, 'fund' | 'written'>): string {
  return wayId(props.view.year, fund, written)
}

function linesOf(fund: string): BudgetLineView[] {
  return lines.value.get(fund) ?? []
}

function nameOf(fund: string, key: string): string {
  const line = linesOf(fund).find((one) => one.key === key)
  return line ? lineText(line) : key
}

function aboutText({ fund, rows, first, last }: WrittenWayView): string {
  const text = msg('ways-about', tallyText(rows), daysText(first, last))
  const name = props.view.funds.length > 1 && props.view.funds.find(({ id }) => id === fund)?.name
  return name ? msg('finding-act', name, text) : text
}

function choose(way: WrittenWayView, key: string | null): void {
  const own = idOf(way)
  if (key === null) chosen.delete(own)
  else chosen.set(own, { said: key, basis: null, title: way.written, isSaving: false })
}

/** Saves these, by fund. What could not be saved stays chosen. */
async function save(of: WrittenWayView[]): Promise<void> {
  for (const fund of new Set(of.map((way) => way.fund))) {
    const own = of.filter((way) => way.fund === fund)
    const pairs = own.map((way) => ({ written: way.written, key: chosen.get(idOf(way))!.said }))
    for (const way of own) {
      const now = chosen.get(idOf(way))!
      chosen.set(idOf(way), { ...now, isSaving: true, problem: undefined })
    }
    const problem = await spending.pair(fund, pairs)
    for (const way of own) {
      const now = chosen.get(idOf(way))
      if (problem === undefined) chosen.delete(idOf(way))
      else if (now) chosen.set(idOf(way), { ...now, isSaving: false, problem })
    }
  }
  await focus()
}

async function takeBack(fund: string, written: string): Promise<void> {
  if (saving.value !== undefined) return
  saving.value = written
  problem.value = undefined
  const why = await spending.pair(fund, [{ written, key: null }])
  saving.value = undefined
  if (why !== undefined) problem.value = { written, why }
  await focus()
}

/** The button is gone, or could not be used for a while: the focus goes to the heading. */
async function focus(): Promise<void> {
  await nextTick()
  if (document.activeElement !== document.body) return
  const heading = root.value?.querySelector<HTMLElement>('h4 button')
  if (heading) heading.focus()
  else emit('done')
}
</script>

<template>
  <div v-if="view.ways.length || view.pairs.length" ref="root" class="ways">
    <template v-if="view.ways.length">
      <h4 :id="`${id}-open`" class="ways__heading">
        <group-toggle
          :name="msg('ways-title', numberText(view.ways.length))"
          :open="isOpen"
          :controls="`${id}-list`"
          @toggle="tree.toggle(listKey)"
        />
      </h4>
      <div v-if="isOpen" :id="`${id}-list`">
        <p>{{ msg('ways-means') }}</p>
        <ul class="ways__list" :aria-labelledby="`${id}-open`">
          <li v-for="way in ways" :key="idOf(way)" class="ways__way">
            <template v-if="way.changed">
              <strong>{{ way.written }}</strong>
              <p>{{ aboutText(way) }}</p>
              <p>
                {{
                  way.changed.kind === 'lost-zero'
                    ? msg('ways-lost-zero', orText(way.changed.numbers))
                    : msg('ways-date')
                }}
              </p>
            </template>
            <template v-else>
              <line-choice
                :label="msg('ways-which', way.written)"
                :lines="linesOf(way.fund)"
                :likely="way.likely ?? []"
                :model-value="chosen.get(idOf(way))?.said ?? null"
                :loose="loose.get(idOf(way)) ?? ''"
                :disabled="chosen.get(idOf(way))?.isSaving"
                @update:model-value="choose(way, $event)"
                @update:loose="loose.set(idOf(way), $event)"
              />
              <p class="ways__about">{{ aboutText(way) }}</p>
              <cdx-button
                v-if="chosen.has(idOf(way))"
                :disabled="chosen.get(idOf(way))!.isSaving"
                :aria-label="msg('finding-act', way.written, msg('save'))"
                @click="save([way])"
              >
                {{ msg('save') }}
              </cdx-button>
              <p v-if="chosen.get(idOf(way))?.problem !== undefined" class="ways__problem" role="alert">
                <not-saved-text of="line" :problem="chosen.get(idOf(way))!.problem!" />
              </p>
            </template>
          </li>
        </ul>
        <p class="ways__buttons">
          <cdx-button
            v-if="ready.length > 1"
            action="progressive"
            weight="primary"
            @click="save(ready)"
          >
            {{ msg('ways-save-all', numberText(ready.length)) }}
          </cdx-button>
          <cdx-button v-if="ways.length < view.ways.length" weight="quiet" @click="tree.toggle(allKey)">
            {{ msg('budget-added-all', numberText(view.ways.length)) }}
          </cdx-button>
        </p>
      </div>
    </template>
    <template v-if="view.pairs.length">
      <h4 :id="`${id}-paired`" class="ways__heading">
        <group-toggle
          :name="msg('ways-paired', numberText(view.pairs.length))"
          :open="isPairedOpen"
          :controls="`${id}-pairs`"
          @toggle="tree.toggle(pairsKey)"
        />
      </h4>
      <ul v-if="isPairedOpen" :id="`${id}-pairs`" class="ways__list" :aria-labelledby="`${id}-paired`">
        <li v-for="{ fund, written, key, gone } in view.pairs" :key="JSON.stringify([fund, written])">
          {{ gone ? msg('ways-pair-gone', written) : msg('ways-pair', written, nameOf(fund, key)) }}
          <cdx-button
            weight="quiet"
            :disabled="saving !== undefined"
            :aria-label="msg('finding-act', written, msg('take-back'))"
            @click="takeBack(fund, written)"
          >
            {{ msg('take-back') }}
          </cdx-button>
          <p v-if="problem?.written === written" class="ways__problem" role="alert">
            <not-saved-text of="line" :problem="problem.why" />
          </p>
        </li>
      </ul>
    </template>
  </div>
</template>

<style scoped>
.ways {
  overflow-wrap: anywhere;
}

.ways__heading {
  margin: 0.75rem 0 0.25rem;
  font-size: var(--font-size-medium);
}

.ways p {
  margin: 0.25rem 0;
}

.ways .ways__list {
  display: grid;
  gap: 1rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}

.ways__way {
  max-width: 36rem;
}

.ways__about {
  color: var(--color-subtle);
}

.ways__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.ways__problem {
  color: var(--color-error);
}
</style>
