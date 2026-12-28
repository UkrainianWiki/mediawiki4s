<script setup lang="ts">
import { CdxButton, CdxInfoChip, CdxMessage } from '@wikimedia/codex'
import { computed, nextTick, ref, shallowRef, useTemplateRef, watch } from 'vue'

import type { BudgetReadRequest, ProjectView } from '../api/types'
import { msg } from '../i18n/messages'
import AllSpent from '../parts/AllSpent.vue'
import BudgetFund from '../parts/BudgetFund.vue'
import BudgetLost from '../parts/BudgetLost.vue'
import BudgetPreview from '../parts/BudgetPreview.vue'
import BudgetReadForm from '../parts/BudgetReadForm.vue'
import ConfirmDialog from '../parts/ConfirmDialog.vue'
import PaymentList from '../parts/PaymentList.vue'
import { lineAtText } from '../parts/paymentTexts'
import ProblemTable from '../parts/ProblemTable.vue'
import SpendingPart from '../parts/SpendingPart.vue'
import WithReason from '../parts/WithReason.vue'
import YearCategories from '../parts/YearCategories.vue'
import YearSelect from '../parts/YearSelect.vue'
import { useAddress } from '../state/address'
import { isTypedIn, type Which } from '../state/payments'
import { newDraft, useBudget, type WantedLine } from '../state/useBudget'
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
const { view, refused, asking, reading, isWaiting: hasWaiting, isNews } = budget
const { isLooking, wanted, payments } = budget
const { view: report, missing: noReport, again: readReport } = useReport(year)
const { parts } = useAddress()
const tree = useTree()

const heading = useTemplateRef('heading')
const form = useTemplateRef('form')
const preview = useTemplateRef('preview')
const funds = useTemplateRef('funds')
const spending = useTemplateRef('spending')
const opener = useTemplateRef<{ $el: HTMLElement }>('opener')

/** The open list of the year's payments, which stands in the place of the budget. */
const list = computed(() => (year.value === undefined ? undefined : payments.lists.get(year.value)))
/** From where it was opened, to come back to. */
let cameFrom: HTMLElement | undefined

/** What a person wants to read in place of what waits, and was not asked about yet. */
const instead = ref<BudgetReadRequest>()

/** Whether the form was opened in the year that is shown. */
const formAsked = computed({
  get: () => year.value !== undefined && budget.draftOf(year.value).isAsked,
  set: (now) => {
    if (year.value !== undefined) budget.draftOf(year.value).isAsked = now
  }
})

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
/** What is to be looked at in another year than the one shown. */
const elsewhere = computed(() => {
  const { asked, answer, notKept } = reading.value ?? {}
  if (!asked || now.value || (!answer && notKept === undefined)) return undefined
  if (hasWaiting.value) return { year: asked.year, message: 'budget-waits-elsewhere' } as const
  const message = answer ? 'budget-news-read' : 'budget-news-not-kept'
  return { year: asked.year, message } as const
})
/** Why nothing was read, with the year that a person asked in when another is shown. */
const failed = computed(() => {
  const { failed, from } = asking.value ?? {}
  return failed && { why: failed, elsewhere: from === year.value ? undefined : from }
})
/** What waits to be kept has the place of the form, which is needed where it cannot be. */
const isWaiting = computed(() => typeof answer.value?.read === 'string')
const showsForm = computed(() => !isWaiting.value && (formAsked.value || !hasLines.value))
/** What a screen reader is told of the reading, and everybody sees. */
const told = computed(() => {
  if (asking.value?.isOn) return msg('budget-reading')
  if (now.value?.end && !formAsked.value) return msg(now.value.end === 'kept' ? 'budget-kept' : 'budget-dropped')
  return ''
})
/** Why what was read is not there any more, though nobody said that it is not to be kept. */
const lost = computed(() => {
  const { notKept, answer } = now.value ?? {}
  if (answer || notKept === undefined) return undefined
  return msg(notKept === 'changed' ? 'budget-keep-changed' : 'budget-keep-unknown')
})

function openList(which?: Which): void {
  const now = document.activeElement
  cameFrom = now instanceof HTMLElement ? now : undefined
  const isWaiting = view.value?.unused.some(
    ({ needsLine, paid }) => needsLine && paid.rows > 0
  )
  payments.open(year.value!, which ?? (isWaiting ? 'no-line' : 'all'))
}

/** Closes it, and goes on to the line that waited, or to the `columns` of a table. */
async function closeList(columns?: string): Promise<void> {
  payments.close(year.value!)
  const line = held.value?.year === year.value ? held.value : undefined
  if (line) held.value = undefined
  if (columns !== undefined) {
    cameFrom = undefined
    await nextTick()
    await spending.value?.changeColumns(columns)
    return
  }
  if (line) {
    wanted.value = line.line
    return
  }
  await nextTick()
  const button = document.querySelector<HTMLElement>('[data-payments]')
  ;(cameFrom?.isConnected ? cameFrom : (button ?? heading.value))?.focus()
  cameFrom = undefined
}

async function openForm(): Promise<void> {
  formAsked.value = true
  await nextTick()
  form.value?.focus()
}

async function closeForm(): Promise<void> {
  formAsked.value = false
  await toStart()
}

/** Reads, but asks first when what waits would go. */
async function read(asked: BudgetReadRequest): Promise<void> {
  if (hasWaiting.value) instead.value = asked
  else await readNow(asked)
}

async function readInstead(): Promise<void> {
  const asked = instead.value
  instead.value = undefined
  if (asked) await readNow(asked)
}

/** Reads, and shows the year that it is of to a person who waited for it here. */
async function readNow(asked: BudgetReadRequest): Promise<void> {
  const from = year.value
  formAsked.value = true
  await budget.read(asked)
  if (asking.value || !reading.value?.answer || !isHere() || year.value !== from) return
  if (from !== undefined && asked.year !== from) carryDraft(from, asked.year)
  pick(asked.year)
}

/** Takes the form along to the year that was read, unless a person has begun one there. */
function carryDraft(from: number, to: number): void {
  const there = budget.draftOf(to)
  if (JSON.stringify({ ...there, isAsked: false }) === JSON.stringify(newDraft())) {
    Object.assign(there, budget.draftOf(from))
  }
}

function isHere(): boolean {
  return parts.value[0] === 'budget'
}

/** Goes to a year in which something waits. The button goes, and the preview takes the focus. */
async function goTo(to: number): Promise<void> {
  pick(to)
  await nextTick()
  if (document.activeElement === document.body) heading.value?.focus()
}

async function keep(): Promise<void> {
  const of = reading.value?.asked.year
  await budget.keep()
  await nextTick()
  if (reading.value?.end === 'kept' && of !== undefined) budget.draftOf(of).isAsked = false
  if (!isHere() || document.activeElement !== document.body) return
  if (reading.value?.end === 'kept') heading.value?.focus()
  else {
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

// It may take a while to be there, and is what a person waits for, unless they do something else.
watch(
  preview,
  (there) => {
    const now = document.activeElement
    const isFree = now === document.body || now === heading.value || form.value?.has(now)
    if (there && isFree) there.focus()
  },
  { flush: 'post' }
)

/** What came of a reading is no news once it is drawn here. */
watch(
  [isNews, parts, now, failed, elsewhere],
  () => {
    if (isHere() && (now.value || failed.value || elsewhere.value)) isNews.value = false
  },
  { immediate: true, flush: 'post' }
)

/** The line whose link was followed while the list of a `year` had something that is not saved. */
const held = shallowRef<{ year: number; line: WantedLine }>()
const heldText = computed(() => {
  if (!view.value || held.value?.year !== view.value.year) return undefined
  const { fund, key } = held.value.line
  return msg(
    'payments-link-waits',
    lineAtText({ fund, year: view.value.year, key }, view.value),
    msg('payments-back')
  )
})

/** Shows the line whose link was followed, once: later a person is at something else. */
watch(
  [wanted, parts, view, list],
  async () => {
    const line = wanted.value
    if (!line || !isHere() || !view.value) return
    // What is not saved in the list of payments is not dropped for it.
    if (list.value && isTypedIn(list.value)) {
      held.value = { year: view.value.year, line }
      wanted.value = undefined
      return
    }
    if (list.value) payments.close(view.value.year)
    wanted.value = undefined
    await nextTick()
    await funds.value?.find((one) => one?.isOf(line.fund))?.show(line.key)
  },
  { immediate: true, flush: 'post' }
)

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
      <cdx-message v-if="list && heldText !== undefined" type="notice" role="alert" class="budget__notice">
        {{ heldText }}
      </cdx-message>
      <payment-list
        v-if="view?.canSave && list"
        :key="view.year"
        :view="view"
        :list="list"
        @close="closeList"
      />
      <div v-if="view?.canSave" :hidden="list !== undefined">
        <cdx-message v-if="elsewhere" type="notice" class="budget__notice">
          <p>{{ msg(elsewhere.message, elsewhere.year) }}</p>
          <cdx-button @click="goTo(elsewhere.year)">
            {{ msg('budget-go-to', elsewhere.year) }}
          </cdx-button>
        </cdx-message>
        <budget-lost :view="view" :tree="tree" @dismissed="heading?.focus()" />
        <p v-if="!hasLines && !isWaiting">{{ msg('budget-none', year) }}</p>
        <p role="status" :class="{ page__unseen: !told }">{{ told }}</p>
        <cdx-message v-if="lost !== undefined" type="error" class="budget__notice">
          <p>{{ lost }}</p>
          <p v-if="isLooking">{{ msg('budget-read-waits') }}</p>
          <cdx-button :disabled="asking?.isOn || isLooking" @click="read(now!.asked)">
            {{ msg('budget-read-again') }}
          </cdx-button>
        </cdx-message>
        <cdx-message v-if="failed" type="error" class="budget__notice">
          <template v-if="failed.why === 'no-answer'">{{ msg('budget-no-answer') }}</template>
          <with-reason v-else message="budget-not-read" :why="failed.why.why" />
          <p v-if="failed.elsewhere !== undefined">
            <cdx-button @click="goTo(failed.elsewhere)">
              {{ msg('budget-go-to', failed.elsewhere) }}
            </cdx-button>
          </p>
        </cdx-message>
        <budget-preview
          v-if="now && answer"
          ref="preview"
          :key="answer.read ?? JSON.stringify(now.asked)"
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
          :key="year"
          :view="view"
          :project="project"
          :year="year"
          @read="read"
        >
          <cdx-button v-if="hasLines" type="button" :disabled="asking?.isOn" @click="closeForm">
            {{ msg('cancel') }}
          </cdx-button>
        </budget-read-form>
        <template v-if="hasLines || view.funds.length">
          <spending-part
            ref="spending"
            :key="year"
            :view="view"
            :tree="tree"
            @put="openList()"
            @received="openList('received')"
          />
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
            @why="spending?.showWhy()"
            @put="openList()"
          />
          <all-spent
            v-if="view.allSpent"
            :spent="view.allSpent"
            :year="view.year"
            :funds="view.funds"
            @add="spending?.addTable($event)"
          />
          <year-categories :view="view" />
        </template>
      </div>
      <confirm-dialog
        v-if="instead"
        :title="msg('budget-instead-title')"
        :action="msg('budget-instead')"
        destructive
        @confirm="readInstead"
        @close="instead = undefined"
      >
        {{ msg('budget-instead-means', reading!.asked.year) }}
      </confirm-dialog>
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

.budget__notice p {
  margin: 0 0 0.5rem;
}
</style>
