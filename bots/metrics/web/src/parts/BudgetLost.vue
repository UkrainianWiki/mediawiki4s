<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, nextTick, useTemplateRef, watch } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import {
  allWaysId,
  paymentsId,
  ratesId,
  shownWays,
  wayId,
  waysId
} from '../state/spending'
import {
  allLines,
  type BudgetNotSaved,
  type Change,
  detailsId,
  explainedId,
  isReasonTyped,
  isSame,
  lineId,
  reasonId,
  takenBack,
  totalKey,
  useBudget
} from '../state/useBudget'
import type { Tree } from '../state/useTree'
import { fundSaidText, lineSaidText, lineText } from './budgetTexts'
import { moveSaidText, rateIsText } from './expenseTexts'
import NotSavedText from './NotSavedText.vue'

/**
 * What a person typed for a line, a finding or a fund that the budget does not have any more, and
 * what was not saved of one that is closed. It is there until the person takes it away.
 */
const props = defineProps<{ view: BudgetAnswer; tree: Tree }>()
const emit = defineEmits<{ dismissed: [] }>()

const { lines, reasons, funds, spending } = useBudget()
const root = useTemplateRef('root')

interface Lost {
  key: string
  title: string
  of: 'line' | 'explain'
  problem: BudgetNotSaved
  /** What was typed, in words; empty when nothing was. */
  typed: string
  drop: () => void
}

/** Those for moves are in the details of the lines, where these show what payments make. */
const moveForms = computed(() => {
  const { open, closed } = forms.value
  const { year, shown } = props.view
  const hidden = shown
    .filter(({ fund, lines, total, spentNotCompared }) => {
      const isReported = [...allLines(lines), total].some(({ reported }) => reported !== null)
      return (
        isReported &&
        spentNotCompared !== 'year-not-over' &&
        !props.tree.isOpen(paymentsId(year, fund))
      )
    })
    .flatMap(({ fund, lines }) => allLines(lines).map(({ key }) => lineId(year, fund, key)))
  return {
    open: new Set([...open].filter((key) => !hidden.includes(key))),
    closed: new Set([...closed, ...hidden])
  }
})

/** Those for what tables write in place of lines, of which the first are shown. */
const wayForms = computed(() => {
  const { ways, year } = props.view
  const isOpen = props.tree.isOpen(waysId(year))
  const shown = props.tree.isOpen(allWaysId(year)) ? ways.length : shownWays
  const keys = ways.map(({ fund, written }) => wayId(year, fund, written))
  return {
    open: new Set(isOpen ? keys.slice(0, shown) : []),
    closed: new Set(isOpen ? keys.slice(shown) : keys)
  }
})

/** Those for rates, which a person closes only with what is typed. */
const rateForms = computed(() => {
  const { rates, ratesNeeded, year } = props.view
  const known = rates.filter(({ period }) => period.startsWith(String(year)))
  return {
    open: new Set([...known, ...ratesNeeded].map((one) => ratesId(year, one))),
    closed: new Set<string>()
  }
})

/** The forms that are drawn, and those of what is there but closed. */
const forms = computed(() => {
  const { year, shown, funds } = props.view
  const open = new Set<string>()
  const closed = new Set<string>()
  function put(key: string, isOpen: boolean): void {
    ;(isOpen ? open : closed).add(key)
  }
  for (const { fund, lines, findings, explained } of shown) {
    const idOf = (key: string): string => lineId(year, fund, key)
    function putAll(of: typeof lines, isOpen: boolean): void {
      for (const { key, under } of of) {
        put(idOf(key), isOpen && props.tree.isOpen(detailsId(idOf(key))))
        putAll(under, isOpen && props.tree.isOpen(idOf(key)))
      }
    }
    putAll(lines, true)
    // Without a line nothing but the fund's own form is drawn.
    const hasLines = lines.length > 0
    put(idOf(totalKey), hasLines && props.tree.isOpen(detailsId(idOf(totalKey))))
    for (const { key } of findings) put(reasonId(year, undefined, key), hasLines)
    const isExplainedOpen = hasLines && props.tree.isOpen(explainedId(year, fund))
    for (const { finding, reason } of explained) {
      put(reasonId(year, reason, finding.key), isExplainedOpen)
    }
    put(fund, true)
  }
  for (const { id } of funds) if (!open.has(id!)) put(id!, false)
  return { open, closed }
})

const lost = computed(() => [
  ...lostOf(lines, 'line', (said) => lineSaidText(said, props.view)),
  ...lostOf(reasons, 'explain', (said) => (said === takenBack ? '' : said)),
  ...lostOf(funds, 'line', fundSaidText),
  ...lostOf(
    spending.moves,
    'line',
    (said) => moveSaidText(said, nameOf(said.to ?? '')),
    moveForms.value
  ),
  ...lostOf(spending.ways, 'line', (key) => nameOf(key ?? ''), wayForms.value),
  ...lostOf(spending.rates, 'line', () => '', rateForms.value).map((one) => ({
    ...one,
    typed: ratesText(one.key)
  }))
])

/** A line by what it is called, or by its key when it is gone. */
function nameOf(key: string): string {
  const line = props.view.shown.flatMap(({ lines }) => allLines(lines)).find((one) => one.key === key)
  return line ? lineText(line) : key
}

function ratesText(key: string): string {
  const [, , currency, local] = JSON.parse(key) as [number, string, string, string]
  const said = Object.entries(spending.rates.get(key)?.said ?? {}).filter(([, rate]) => rate.trim())
  return listText(said.map(([period, rate]) => rateIsText({ currency, local, period, rate })))
}

function lostOf<Said>(
  changes: Map<string, Change<Said>>,
  of: Lost['of'],
  textOf: (said: Said) => string,
  { open, closed } = forms.value
): Lost[] {
  return [...changes].flatMap(([key, { said, title, isSaving, problem, basis }]) => {
    if (isSaving || open.has(key) || !isOfYear(key)) return []
    const isClosed = closed.has(key)
    // One that is only closed is there when it is opened again, and needs no word before.
    if (problem === undefined && (isClosed || isUntouched(said, basis))) return []
    // Of what is not there any more nothing new is to be seen.
    const why = problem === undefined || (problem === 'changed' && !isClosed) ? 'gone' : problem
    return [{ key, title, of, problem: why, typed: textOf(said), drop: () => changes.delete(key) }]
  })
}

function isUntouched<Said>(said: Said, basis: Said): boolean {
  // Of a line that was chosen for what a table writes there was nothing before.
  const isReason = typeof said === 'string' && basis !== null
  return isReason ? !isReasonTyped(said, String(basis)) : isSame(said, basis)
}

/** A fund is of all years; the keys of the others begin with theirs. */
function isOfYear(key: string): boolean {
  return !key.startsWith('[') || (JSON.parse(key) as unknown[])[0] === props.view.year
}

async function dismiss({ drop }: Lost): Promise<void> {
  drop()
  await nextTick()
  if (root.value) root.value.focus()
  else emit('dismissed')
}

// The focus is lost with the form that went, unless a person went elsewhere.
watch(
  () => lost.value.length,
  async (now, before) => {
    if (now <= before) return
    await nextTick()
    if (document.activeElement === document.body) root.value?.focus()
  },
  { flush: 'post' }
)
</script>

<template>
  <div v-if="lost.length" ref="root" tabindex="-1">
    <cdx-message v-for="one in lost" :key="one.key" type="warning" class="lost">
      <p><strong>{{ one.title }}</strong></p>
      <p><not-saved-text :of="one.of" :problem="one.problem" /></p>
      <p v-if="one.typed">{{ msg('explain-typed', one.typed) }}</p>
      <cdx-button :aria-label="msg('finding-act', one.title, msg('dismiss'))" @click="dismiss(one)">
        {{ msg('dismiss') }}
      </cdx-button>
    </cdx-message>
  </div>
</template>

<style scoped>
.lost {
  margin: 0.75rem 0;
  overflow-wrap: anywhere;
}

.lost p {
  margin: 0.25rem 0;
}
</style>
