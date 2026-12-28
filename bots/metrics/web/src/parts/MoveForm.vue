<script setup lang="ts">
import { CdxButton, CdxField, CdxMessage, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, onMounted, onUnmounted, shallowRef, useTemplateRef, watch } from 'vue'

import type { BudgetFundView, BudgetLineView, LineAfterView, MoveTriedView } from '../api/types'
import { moneyText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { whenLetGo } from '../state/pressing'
import type { MoveSaid } from '../state/spending'
import { type BudgetNotSaved, useBudget } from '../state/useBudget'
import { amountText, lineText } from './budgetTexts'
import LineChoice from './LineChoice.vue'
import NotSavedText from './NotSavedText.vue'

/**
 * Money that is moved from a line to another. What both have after it is reckoned by the bot while a
 * person types, and a line that has too little then is a warning alone.
 */
const props = defineProps<{
  fund: BudgetFundView
  from: BudgetLineView
  /** The lines that it may go to. */
  targets: BudgetLineView[]
  isSaving: boolean
  problem?: BudgetNotSaved
}>()
const said = defineModel<MoveSaid>({ required: true })
const emit = defineEmits<{ save: []; close: [] }>()

const { spending } = useBudget()
const root = useTemplateRef('root')

/** How long a person has stopped typing before the bot is asked, in milliseconds. */
const pause = 250
const after = shallowRef<MoveTriedView>()
const isUnfit = shallowRef(false)
/** Whether the day that is typed cannot be one of a move. */
const isDayUnfit = shallowRef(false)
/** What is typed for the line and is none. */
const loose = shallowRef('')
let timer: ReturnType<typeof setTimeout> | undefined
let latest = 0

const target = computed(() => props.targets.find(({ key }) => key === said.value.to))
const isGiven = computed(() => {
  const { amount, date, reason } = said.value
  const isNamed = target.value !== undefined || loose.value !== ''
  return isNamed && Boolean(amount.trim() && date && reason.trim())
})
const sides = computed(() => {
  if (!after.value || !target.value) return []
  return [
    { line: props.from, after: after.value.from },
    { line: target.value, after: after.value.to }
  ].map(({ line, after }) => ({
    key: line.key,
    text: msg('move-after', lineText(line), amountText(after.granted), leftText(after)),
    over: after.over ? msg('move-after-over', lineText(line)) : undefined
  }))
})

function leftText({ left }: LineAfterView): string {
  if (left === null) return msg('mark-not-known')
  return left.atMost ? msg('budget-at-most', moneyText(left.amount)) : moneyText(left.amount)
}

function put(change: Partial<MoveSaid>): void {
  said.value = { ...said.value, ...change }
}

async function look(): Promise<void> {
  const mine = ++latest
  // The day does not change what is left, but the bot wants one.
  const now = { ...said.value, date: said.value.date || props.fund.first }
  const { answer, why } = await spending.tryMove(props.fund.id!, props.from.key, now)
  whenLetGo(() => {
    if (mine !== latest) return
    after.value = answer
    isUnfit.value = why?.startsWith('amount:') ?? false
    isDayUnfit.value = Boolean(said.value.date) && (why?.startsWith('date:') ?? false)
  })
}

watch(
  () => [said.value.to, said.value.amount, said.value.date, props.from.left, props.from.granted],
  () => {
    clearTimeout(timer)
    latest += 1
    after.value = undefined
    isUnfit.value = false
    isDayUnfit.value = false
    if (target.value && said.value.amount.trim()) timer = setTimeout(() => void look(), pause)
  },
  { immediate: true }
)
onUnmounted(() => {
  clearTimeout(timer)
  latest += 1
})

async function submit(): Promise<void> {
  // A number typed in full is taken for its line as the field is left, a moment before.
  await nextTick()
  if (props.isSaving || !isGiven.value || isUnfit.value || isDayUnfit.value) return
  if (target.value) emit('save')
  else focus()
}

function focus(): void {
  root.value?.querySelector<HTMLElement>('input')?.focus()
}

/** Escape closes the form, but not from a day or a list, where it closes that. */
function escape({ target }: KeyboardEvent): void {
  const from = target as HTMLInputElement
  if (from.type !== 'date' && from.getAttribute('aria-expanded') !== 'true') emit('close')
}

onMounted(focus)
</script>

<template>
  <form ref="root" class="move" @submit.prevent="submit" @keydown.esc="escape">
    <line-choice
      v-model:loose="loose"
      :label="msg('move-which')"
      :lines="targets"
      :model-value="said.to"
      :disabled="isSaving"
      @update:model-value="put({ to: $event })"
    />
    <cdx-field
      :disabled="isSaving"
      :status="isUnfit ? 'error' : 'default'"
      :messages="{ error: msg('move-amount-unfit') }"
    >
      <template #label>{{ msg('move-amount', fund.currency) }}</template>
      <cdx-text-input
        :model-value="said.amount"
        inputmode="decimal"
        autocomplete="off"
        @update:model-value="put({ amount: String($event) })"
      />
    </cdx-field>
    <cdx-field
      :disabled="isSaving"
      :status="isDayUnfit ? 'error' : 'default'"
      :messages="{ error: msg('move-date-unfit') }"
    >
      <template #label>{{ msg('move-date') }}</template>
      <cdx-text-input
        input-type="date"
        :model-value="said.date"
        @update:model-value="put({ date: String($event) })"
      />
    </cdx-field>
    <cdx-field :disabled="isSaving">
      <template #label>{{ msg('move-reason') }}</template>
      <cdx-text-input
        :model-value="said.reason"
        autocomplete="off"
        @update:model-value="put({ reason: String($event) })"
      />
    </cdx-field>
    <div role="status">
      <template v-for="side in sides" :key="side.key">
        <p>{{ side.text }}</p>
        <cdx-message v-if="side.over !== undefined" type="warning">{{ side.over }}</cdx-message>
      </template>
    </div>
    <p class="move__buttons">
      <cdx-button
        type="submit"
        action="progressive"
        weight="primary"
        :disabled="isSaving || !isGiven || isUnfit || isDayUnfit"
      >
        {{ msg('move-save') }}
      </cdx-button>
      <cdx-button type="button" :disabled="isSaving" @click="emit('close')">
        {{ msg('cancel') }}
      </cdx-button>
    </p>
    <p v-if="isSaving" role="status">{{ msg('being-saved') }}</p>
    <p v-if="problem !== undefined" class="move__problem" role="alert">
      <not-saved-text of="line" :problem="problem" />
    </p>
  </form>
</template>

<style scoped>
.move {
  max-width: 36rem;
  margin: 0.75rem 0;
}

.move p {
  margin: 0.5rem 0;
}

.move__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.move__problem {
  color: var(--color-error);
}
</style>
