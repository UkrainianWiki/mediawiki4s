<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, nextTick, useTemplateRef, watch } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { msg } from '../i18n/messages'
import {
  type BudgetNotSaved,
  type Change,
  detailsId,
  explainedId,
  isSame,
  lineId,
  reasonId,
  takenBack,
  totalKey,
  useBudget
} from '../state/useBudget'
import type { Tree } from '../state/useTree'
import { fundSaidText, lineSaidText } from './budgetTexts'
import NotSavedText from './NotSavedText.vue'

/**
 * What a person typed for a line, a finding or a fund that the budget does not have any more, and
 * what was not saved of one that is closed. It is there until the person takes it away.
 */
const props = defineProps<{ view: BudgetAnswer; tree: Tree }>()
const emit = defineEmits<{ dismissed: [] }>()

const { lines, reasons, funds } = useBudget()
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
  ...lostOf(funds, 'line', fundSaidText)
])

function lostOf<Said>(
  changes: Map<string, Change<Said>>,
  of: Lost['of'],
  textOf: (said: Said) => string
): Lost[] {
  return [...changes].flatMap(([key, { said, title, isSaving, problem, basis }]) => {
    if (isSaving || forms.value.open.has(key) || !isOfYear(key)) return []
    const isClosed = forms.value.closed.has(key)
    // One that is only closed is there when it is opened again, and needs no word before.
    if (problem === undefined && (isClosed || isUntouched(said, basis))) return []
    // Of what is not there any more nothing new is to be seen.
    const why = problem === undefined || (problem === 'changed' && !isClosed) ? 'gone' : problem
    return [{ key, title, of, problem: why, typed: textOf(said), drop: () => changes.delete(key) }]
  })
}

/** Whether nothing was typed; the basis of a reason has the first one within it. */
function isUntouched<Said>(said: Said, basis: Said): boolean {
  if (typeof said !== 'string') return isSame(said, basis)
  const [, , reason] = JSON.parse(String(basis)) as [string, string, string | null]
  return said === (reason ?? '')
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
