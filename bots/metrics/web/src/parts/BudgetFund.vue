<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed, nextTick, useTemplateRef } from 'vue'

import type { BudgetAnswer, BudgetFundView, FundInYearView, ReportView } from '../api/types'
import { daysText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { afterRefusal, type FundSaid, fundSaid, isSame, useBudget, withChanges } from '../state/useBudget'
import type { Tree } from '../state/useTree'
import BudgetChanged from './BudgetChanged.vue'
import BudgetChecks from './BudgetChecks.vue'
import BudgetFundFields from './BudgetFundFields.vue'
import BudgetTree from './BudgetTree.vue'
import { fundSaidText } from './budgetTexts'
import NotSavedText from './NotSavedText.vue'

/** A fund in the year: what it is, its lines, and what does not add up in it. */
const props = defineProps<{
  view: BudgetAnswer
  fund: BudgetFundView
  shown: FundInYearView
  report?: ReportView
  noReport: boolean
  tree: Tree
}>()
/** To where it is told why payments are not counted. */
const emit = defineEmits<{ why: []; put: [] }>()

const { funds, setFund } = useBudget()
const root = useTemplateRef('root')
const lines = useTemplateRef('lines')

const key = computed(() => props.fund.id!)
const change = computed(() => funds.get(key.value))
const isGiven = computed(() => {
  const { name = '', currency, first, last } = change.value?.said ?? {}
  return Boolean(name.trim() && currency && first && last)
})

async function open(): Promise<void> {
  const said = fundSaid(props.fund)
  funds.set(key.value, { said, basis: said, title: said.name, isSaving: false })
  await nextTick()
  root.value?.querySelector<HTMLElement>('form input')?.focus()
}

/** What the fund is now, in words, when that is not what the form began from. */
const changed = computed(() => {
  const now = fundSaid(props.fund)
  const own = change.value
  return !own || own.isSaving || isSame(now, own.basis) ? undefined : fundSaidText(now)
})

/** Goes on from what the fund is now, which is taken where the person changed nothing. */
function take(): void {
  const now = fundSaid(props.fund)
  const own = change.value!
  funds.set(key.value, { ...own, said: withChanges(own.said, own.basis, now), basis: now })
}

/** Goes on from what the fund is now, with the form as it is. */
function leave(): void {
  funds.set(key.value, { ...change.value!, basis: fundSaid(props.fund) })
}

function put(said: FundSaid): void {
  if (change.value) change.value.said = said
}

async function close(): Promise<void> {
  if (change.value?.isSaving) return
  funds.delete(key.value)
  await nextTick()
  root.value?.querySelector<HTMLElement>('[data-fund-change]')?.focus()
}

/** Escape closes the form, but not from a day, where it closes the calendar. */
async function escape({ target }: KeyboardEvent): Promise<void> {
  if ((target as HTMLInputElement).type !== 'date') await close()
}

async function save(): Promise<void> {
  const now = change.value
  if (!now || now.isSaving || !isGiven.value || changed.value !== undefined) return
  const said = { ...now.said, name: now.said.name.trim() }
  const { basis, title } = now
  const mine = key.value
  funds.set(mine, { said, basis, title, isSaving: true })
  const problem = await setFund(mine, said, basis)
  if (problem === undefined) funds.delete(mine)
  else funds.set(mine, { said, basis, title, isSaving: false, problem })
  await nextTick()
  if (document.activeElement !== document.body) return
  root.value
    ?.querySelector<HTMLElement>(problem === undefined ? '[data-fund-change]' : afterRefusal)
    ?.focus()
}

defineExpose({
  isOf: (fund: string) => props.fund.id === fund,
  show: async (line: string) => (await lines.value?.show(line)) ?? false
})
</script>

<template>
  <section ref="root" class="fund">
    <h3 class="fund__name">{{ msg('budget-fund-of', fund.name, fund.currency) }}</h3>
    <p class="fund__about">
      {{ daysText(fund.first, fund.last) }}
      <cdx-button
        v-if="!change"
        weight="quiet"
        data-fund-change
        :aria-label="msg('finding-act', fund.name, msg('budget-fund-change'))"
        @click="open"
      >
        {{ msg('budget-fund-change') }}
      </cdx-button>
    </p>
    <form v-if="change" class="fund__form" @submit.prevent="save" @keydown.esc="escape">
      <budget-fund-fields
        :model-value="change.said"
        :disabled="change.isSaving"
        :is-held="shown.lines.length > 0"
        @update:model-value="put"
      />
      <budget-changed
        v-if="changed !== undefined"
        :now="changed"
        :taking="msg('budget-changed-take')"
        @take="take"
        @leave="leave"
      />
      <p class="fund__buttons">
        <cdx-button
          type="submit"
          action="progressive"
          weight="primary"
          :disabled="change.isSaving || !isGiven || changed !== undefined"
        >
          {{ msg('save') }}
        </cdx-button>
        <cdx-button type="button" :disabled="change.isSaving" @click="close">
          {{ msg('cancel') }}
        </cdx-button>
      </p>
      <p v-if="change.isSaving" role="status">{{ msg('being-saved') }}</p>
      <p
        v-if="change.problem !== undefined && !(changed !== undefined && change.problem === 'changed')"
        class="fund__problem" role="alert">
        <not-saved-text of="line" :problem="change.problem" />
      </p>
    </form>
    <p v-if="!shown.lines.length">{{ msg('budget-no-lines', view.year) }}</p>
    <template v-else>
      <budget-tree
        ref="lines"
        :view="view"
        :fund="fund"
        :shown="shown"
        :report="report"
        :no-report="noReport"
        :tree="tree"
        @why="emit('why')"
        @put="emit('put')"
      />
      <budget-checks :view="view" :shown="shown" :tree="tree" />
    </template>
  </section>
</template>

<style scoped>
.fund {
  margin-top: 1.5rem;
}

.fund__name {
  margin: 0;
  font-size: var(--font-size-large);
  overflow-wrap: anywhere;
}

.fund__about {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0 0.5rem;
  margin: 0;
  color: var(--color-subtle);
}

.fund__form {
  margin: 0.5rem 0 1rem;
}

.fund__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.fund__problem {
  color: var(--color-error);
}
</style>
