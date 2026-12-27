<script setup lang="ts">
import { CdxButton, CdxInfoChip, CdxMessage } from '@wikimedia/codex'
import { computed, nextTick, ref, useTemplateRef, watch } from 'vue'

import type { BudgetReadRequest, ProjectView } from '../api/types'
import { msg } from '../i18n/messages'
import BudgetFund from '../parts/BudgetFund.vue'
import BudgetPreview from '../parts/BudgetPreview.vue'
import BudgetReadForm from '../parts/BudgetReadForm.vue'
import ProblemTable from '../parts/ProblemTable.vue'
import WithReason from '../parts/WithReason.vue'
import YearSelect from '../parts/YearSelect.vue'
import { useAddress } from '../state/address'
import { type FundSaid, useBudget } from '../state/useBudget'
import { usePageSeen } from '../state/usePageSeen'
import { useProject } from '../state/useProject'
import { useReport } from '../state/useReport'
import { useTree } from '../state/useTree'

/**
 * What the affiliate asked for, was granted and spent, for itself alone. It is kept while another
 * tab is open, with what is opened and typed in it.
 */
defineProps<{ project: ProjectView }>()

const { reportYear: year, pick } = useProject()
const budget = useBudget()
const { view, refused, reading, wantedFund } = budget
const { view: report, missing: noReport, again: readReport } = useReport(year)
const { parts } = useAddress()
const tree = useTree()

const heading = useTemplateRef('heading')
const form = useTemplateRef('form')
const preview = useTemplateRef('preview')
const funds = useTemplateRef('funds')
const opener = useTemplateRef<{ $el: HTMLElement }>('opener')

const formAsked = ref(false)

const hasLines = computed(() => view.value?.shown.some(({ lines }) => lines.length) ?? false)
/** The funds of the year, each with what it is. */
const shown = computed(() =>
  (view.value?.shown ?? []).flatMap((one) => {
    const fund = view.value!.funds.find(({ id }) => id === one.fund)
    return fund ? [{ fund, shown: one }] : []
  })
)
/** The reading, where it is of the year that is shown. */
const now = computed(() => (reading.value?.asked.year === year.value ? reading.value : undefined))
const answer = computed(() => now.value?.answer)
/** What waits to be kept has the place of the form, which is needed where it cannot be. */
const isWaiting = computed(() => typeof answer.value?.read === 'string')
const showsForm = computed(() => !isWaiting.value && (formAsked.value || !hasLines.value))
/** What a screen reader is told of the reading, and everybody sees. */
const told = computed(() => {
  if (reading.value?.isOn) return msg('budget-reading')
  if (now.value?.end && !formAsked.value) return msg(now.value.end === 'kept' ? 'budget-kept' : 'budget-dropped')
  return ''
})
/** Why what was read is not there any more, though nobody said that it is not to be kept. */
const lost = computed(() => {
  const { notKept, answer } = now.value ?? {}
  if (answer || notKept === undefined) return undefined
  return msg(notKept === 'changed' ? 'budget-keep-changed' : 'budget-keep-unknown')
})

async function openForm(): Promise<void> {
  formAsked.value = true
  await nextTick()
  form.value?.focus()
}

async function closeForm(): Promise<void> {
  formAsked.value = false
  await toStart()
}

/** Reads, and shows the year that it is of. */
async function read(asked: BudgetReadRequest): Promise<void> {
  formAsked.value = true
  await budget.read(asked)
  if (reading.value?.answer) pick(asked.year)
}

async function keep(fund: FundSaid | null): Promise<void> {
  await budget.keep(fund)
  await nextTick()
  if (reading.value?.end === 'kept') {
    formAsked.value = false
    heading.value?.focus()
  } else if (document.activeElement === document.body) {
    const button = document.querySelector<HTMLElement>('[data-keep]')
    if (button) button.focus()
    else form.value?.focus()
  }
}

async function drop(): Promise<void> {
  budget.drop()
  formAsked.value = false
  await toStart()
}

/** To what a spreadsheet is read with. */
async function toStart(): Promise<void> {
  await nextTick()
  if (opener.value) opener.value.$el.focus()
  else form.value?.focus()
}

// It may take a while to be there, and is what a person waits for.
watch(preview, (there) => there?.focus(), { flush: 'post' })

/** The line that the address names was shown; it is again once the address changed. */
let isShown = false

watch(
  [parts, view],
  async ([[tab, line], there], [before]) => {
    if (before?.[0] !== tab || before?.[1] !== line) isShown = false
    if (tab !== 'budget' || !line || !there || isShown) return
    await nextTick()
    const own = funds.value ?? []
    const first = shown.value.findIndex(({ fund }) => fund.id === wantedFund.value)
    // The fund whose link was followed comes first, as another may have a line of that key.
    const inOrder = first < 0 ? own : [own[first], ...own.filter((_, at) => at !== first)]
    for (const fund of inOrder) {
      if (await fund?.show(decoded(line))) {
        isShown = true
        break
      }
    }
    wantedFund.value = undefined
  },
  { immediate: true, flush: 'post' }
)

/** A person may have typed the address, so that it does not decode. */
function decoded(part: string): string {
  try {
    return decodeURIComponent(part)
  } catch {
    return part
  }
}

// The files are those of a folder, where others change them too.
usePageSeen(() => {
  void budget.again()
  void readReport()
})
</script>

<template>
  <div class="budget">
    <template v-if="year === undefined">
      <p>{{ msg('nothing-to-show') }}</p>
      <p><a class="page__link" href="#check">{{ msg('to-check') }}</a></p>
    </template>
    <template v-else>
      <year-select />
      <div class="budget__title">
        <h2 ref="heading" class="budget__year" tabindex="-1">{{ msg('budget-of', year) }}</h2>
        <cdx-info-chip status="warning">{{ msg('budget-internal') }}</cdx-info-chip>
      </div>

      <cdx-message v-if="refused !== undefined" type="error" class="budget__notice">
        <with-reason message="budget-not-loaded" :why="refused" />
      </cdx-message>
      <p v-else-if="!view">{{ msg('budget-loading') }}</p>
      <template v-if="view && !view.canSave">
        <problem-table
          v-for="file in new Set(view.problems.map((one) => one.file))"
          :key="file"
          :file="file"
          :problems="view.problems.filter((one) => one.file === file)"
        />
        <p>{{ msg('decisions-mend') }}</p>
      </template>
      <template v-else-if="view">
        <p v-if="!hasLines && !isWaiting">{{ msg('budget-none', year) }}</p>
        <p role="status" :class="{ page__unseen: !told }">{{ told }}</p>
        <cdx-message v-if="lost !== undefined" type="error" class="budget__notice">
          {{ lost }}
        </cdx-message>
        <cdx-message v-if="now?.failed" type="error" class="budget__notice">
          <template v-if="now.failed === 'no-answer'">{{ msg('budget-no-answer') }}</template>
          <with-reason v-else message="budget-not-read" :why="now.failed.why" />
        </cdx-message>
        <budget-preview
          v-if="now && answer"
          ref="preview"
          :reading="now"
          :answer="answer"
          :view="view"
          @read="read"
          @keep="keep"
          @drop="drop"
        />
        <cdx-button v-if="!showsForm && !isWaiting" ref="opener" @click="openForm">
          {{ msg('budget-read-another') }}
        </cdx-button>
        <budget-read-form
          v-show="showsForm"
          ref="form"
          :view="view"
          :project="project"
          :year="year"
          @read="read"
        >
          <cdx-button v-if="hasLines" type="button" :disabled="reading?.isOn" @click="closeForm">
            {{ msg('cancel') }}
          </cdx-button>
        </budget-read-form>
        <template v-if="hasLines || view.funds.length">
          <budget-fund
            v-for="one in shown"
            :key="one.shown.fund"
            ref="funds"
            :view="view"
            :fund="one.fund"
            :shown="one.shown"
            :report="report"
            :no-report="noReport"
            :tree="tree"
          />
        </template>
      </template>
    </template>
  </div>
</template>

<style scoped>
.budget {
  margin-top: 1rem;
}

.budget__title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.25rem 0.75rem;
  margin: 1rem 0 0.5rem;
}

.budget__year {
  margin: 0;
  font-size: var(--font-size-x-large);
  line-height: var(--line-height-x-large);
}

.budget__notice {
  margin: 0.75rem 0;
}
</style>
