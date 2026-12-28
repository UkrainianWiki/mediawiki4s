<script setup lang="ts">
import { CdxButton, CdxLabel, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, useId, useTemplateRef } from 'vue'

import type { BudgetFindingView } from '../api/types'
import { msg } from '../i18n/messages'
import { findingBasis, reasonId, takenBack as back, useBudget } from '../state/useBudget'
import BudgetChanged from './BudgetChanged.vue'
import { findingText } from './budgetTexts'
import NotSavedText from './NotSavedText.vue'

/** Two sums of the budget that should be one, for a person to look at and to explain. */
const props = defineProps<{
  finding: BudgetFindingView
  year: number
  /** The name of the line that it is of; empty for the whole fund. */
  line: string
  /** There when a person explained it. */
  reason?: string
  /**
   * Called once it is saved, and when the card goes as its form is closed. No event, as the card has
   * gone to another place by then.
   */
  saved: () => void
}>()

const { reasons, explain } = useBudget()
const id = useId()
const root = useTemplateRef('root')

const title = computed(() => findingText(props.finding, props.line))
const key = computed(() => reasonId(props.year, props.reason, props.finding.key))
const change = computed(() => reasons.get(key.value))
/** A reason typed is asked for in the form; taking one back has none. */
const isOpen = computed(() => change.value !== undefined && change.value.said !== back)

/** What the reason is given for: the sums, and what was said of them before. */
const basis = computed(() => findingBasis(props.finding, props.reason))
/** What there is now, in words, when the form began from something else. */
const changed = computed(() => {
  const own = change.value
  if (!own || own.isSaving || own.basis === basis.value) return undefined
  const { reason } = props
  return reason === undefined ? title.value : `${title.value} ${msg('explained-as', reason)}`
})

function goOn(said: string): void {
  reasons.set(key.value, { ...change.value!, said, basis: basis.value })
}

async function open(): Promise<void> {
  reasons.set(key.value, {
    said: props.reason ?? '',
    basis: basis.value,
    title: title.value,
    isSaving: false
  })
  await nextTick()
  root.value?.querySelector('input')?.focus()
}

async function close(): Promise<void> {
  if (change.value?.isSaving) return
  reasons.delete(key.value)
  await nextTick()
  if (root.value) root.value.querySelector<HTMLElement>('[data-explain]')?.focus()
  else props.saved()
}

async function give(said: string): Promise<void> {
  if (change.value?.isSaving) return
  const mine = key.value
  // Who takes one back sees what is there, and has no form that began from something else.
  const from = said === back ? basis.value : (change.value?.basis ?? basis.value)
  const own = { said, basis: from, title: title.value }
  reasons.set(mine, { ...own, isSaving: true })
  const problem = await explain(props.finding, said === back ? '' : said.trim(), from)
  if (problem === undefined) {
    reasons.delete(mine)
    props.saved()
    return
  }
  reasons.set(mine, { ...own, isSaving: false, problem })
  await nextTick()
  if (document.activeElement !== document.body) return
  root.value?.querySelector<HTMLElement>('[data-changed] button, input, [data-explain]')?.focus()
}

function submit(): void {
  const said = change.value?.said
  if (said?.trim() && changed.value === undefined) void give(said)
}
</script>

<template>
  <li ref="root" class="finding">
    <p class="finding__title">{{ title }}</p>
    <p v-if="reason !== undefined">{{ msg('explained-as', reason) }}</p>
    <form v-if="isOpen" @submit.prevent="submit" @keydown.esc="close">
      <cdx-label :input-id="`${id}-reason`">{{ msg('reason') }}</cdx-label>
      <cdx-text-input
        :id="`${id}-reason`"
        :model-value="change!.said"
        :aria-label="msg('reason-on', title)"
        :aria-describedby="`${id}-means`"
        :disabled="change!.isSaving"
        @update:model-value="change!.said = String($event)"
      />
      <p :id="`${id}-means`" class="finding__means">{{ msg('explain-means') }}</p>
      <budget-changed
        v-if="changed !== undefined"
        :now="changed"
        :taking="reason === undefined ? undefined : msg('budget-changed-theirs')"
        @take="goOn(reason ?? '')"
        @leave="goOn(change!.said)"
      />
      <p class="finding__buttons">
        <cdx-button
          type="submit"
          action="progressive"
          weight="primary"
          :disabled="change!.isSaving || !change!.said.trim() || changed !== undefined"
        >
          {{ msg('save') }}
        </cdx-button>
        <cdx-button type="button" :disabled="change!.isSaving" @click="close">
          {{ msg('cancel') }}
        </cdx-button>
      </p>
    </form>
    <p v-else class="finding__buttons">
      <cdx-button
        data-explain
        :aria-label="
          reason === undefined
            ? msg('explain-one', title)
            : msg('finding-act', title, msg('explain-change'))
        "
        :disabled="change?.isSaving"
        @click="open"
      >
        {{ msg(reason === undefined ? 'explain' : 'explain-change') }}
      </cdx-button>
      <cdx-button
        v-if="reason !== undefined"
        weight="quiet"
        :aria-label="msg('finding-act', title, msg('explain-back'))"
        :disabled="change?.isSaving"
        @click="give(back)"
      >
        {{ msg('explain-back') }}
      </cdx-button>
    </p>
    <p v-if="change?.isSaving" role="status">{{ msg('being-saved') }}</p>
    <p
      v-if="change?.problem !== undefined && !(isOpen && changed !== undefined && change.problem === 'changed')"
      class="finding__problem" role="alert">
      <not-saved-text of="explain" :problem="change.problem" />
    </p>
  </li>
</template>

<style scoped>
.finding {
  padding: 0.5rem 0.75rem;
  border: 1px solid var(--border-color-subtle);
  border-radius: var(--border-radius-base);
  overflow-wrap: anywhere;
}

.finding p {
  margin: 0.25rem 0;
}

.finding__means {
  color: var(--color-subtle);
}

.finding__problem {
  color: var(--color-error);
}

.finding__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}
</style>
