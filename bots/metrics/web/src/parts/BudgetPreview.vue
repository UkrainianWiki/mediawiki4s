<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, ref, useId, useTemplateRef } from 'vue'

import type {
  BudgetAnswer,
  BudgetPreviewAnswer,
  BudgetReadRequest,
  PreviewLineView
} from '../api/types'
import { isSameAmount, listText, moneyText, numberText, rateText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { allLines, type BudgetReading, type FundSaid, useBudget } from '../state/useBudget'
import BudgetFundFields from './BudgetFundFields.vue'
import {
  allColumns,
  allPaysText,
  amountText,
  columnText,
  lineText,
  previewLineText,
  problemText
} from './budgetTexts'
import { notReadText } from './findingTexts'
import GroupToggle from './GroupToggle.vue'
import NoteText from './NoteText.vue'
import NotSavedText from './NotSavedText.vue'
import TableBox from './TableBox.vue'

/** What a workbook would change in the budget, for a person to look at before it is kept. */
const props = defineProps<{ reading: BudgetReading; answer: BudgetPreviewAnswer; view: BudgetAnswer }>()
const emit = defineEmits<{ keep: []; drop: []; read: [asked: BudgetReadRequest] }>()

/** So many rows are seen at a glance; more are behind their heading. */
const few = 12

const { offers, isLooking, asking, sayFund } = useBudget()
const id = useId()
const heading = useTemplateRef('heading')

/** The parts that are not as they were at first. */
const turned = ref(new Set<string>())
const showsAll = ref(false)
/** The new fund, which is kept with the reading while another year or another tab is open. */
const fund = computed({
  get: () => props.reading.fund,
  set: (said: FundSaid | undefined) => said && sayFund(said)
})
/** Nothing can be done with it as it is being kept, or as another is read in its place. */
const isBusy = computed(() => props.reading.isKeeping === true || asking.value?.isOn === true)

const isFundGiven = computed(() => {
  if (!fund.value) return true
  const { name, currency, first, last } = fund.value
  return Boolean(name.trim() && currency && first && last)
})

/** The name of the spreadsheet, by its title where it was offered. */
const book = computed(() => {
  const { asked } = props.reading
  if ('file' in asked) return asked.file
  const sheets = [...offers.values()].flatMap(({ answer }) => answer?.sheets ?? [])
  return sheets.find((one) => one.address === asked.address)?.title ?? asked.address
})

/** The workbook's own totals, each with the one that the budget has when that is another. */
const totals = computed(() => {
  const words = { requested: 'budget-sum-requested', granted: 'budget-sum-granted', reported: 'budget-sum-reported' } as const
  const { totals, changed } = props.answer
  const before = changed.find(({ now }) => now.total)?.before
  return totals.map(({ of, sum }) => {
    const text = msg(words[of], moneyText(sum))
    const kept = before?.[of] ?? null
    return kept === null || isSameAmount(kept, sum) ? text : msg('budget-until-now', text, moneyText(kept))
  })
})

/** The lines of which something changes: a sum that is only written otherwise does not. */
const changed = computed(() =>
  props.answer.changed.filter(({ before, now }) => {
    const bare = { requested: null, granted: null, reported: null }
    return (
      allColumns.some((column) => !isSameAmount(before[column], now[column])) ||
      JSON.stringify({ ...before, ...bare }) !== JSON.stringify({ ...now, ...bare })
    )
  })
)

/** The names of the lines by their keys, those of the budget and those of the workbook. */
const namesNow = computed(() => {
  const { added, changed } = props.answer
  return new Map([
    ...namesBefore.value,
    ...[...added, ...changed.map(({ now }) => now)].map((line) => [line.key, previewLineText(line)] as const)
  ])
})
const namesBefore = computed(() => {
  const { changed, gone, fund } = props.answer
  const own = props.view.shown.find((one) => one.fund === fund?.id)?.lines ?? []
  return new Map([
    ...allLines(own).map((line) => [line.key, lineText(line)] as const),
    ...[...gone, ...changed.map(({ before }) => before)].map(
      (line) => [line.key, previewLineText(line)] as const
    )
  ])
})

/** Where a line stands. */
function placeText(under: string | null, names: Map<string, string>): string {
  return under === null ? msg('budget-place-top') : msg('budget-place-under', names.get(under) ?? under)
}

/** Each sum that is another than it was, those that were not known apart. */
const sums = computed(() =>
  changed.value.flatMap(({ before, now }) =>
    allColumns
      .filter((column) => !isSameAmount(before[column], now[column]))
      .map((column) => ({
        key: `${now.key} ${column}`,
        line: previewLineText(now),
        column: columnText(column),
        before: before[column],
        now: now[column]
      }))
  )
)
const tables = computed(() => {
  const others = changed.value.flatMap(({ before, now }) => {
    const line = previewLineText(before)
    const place = msg(
      'budget-moved',
      placeText(now.under, namesNow.value),
      placeText(before.under, namesBefore.value)
    )
    return [
      ...(previewLineText(now) === line ? [] : [{ key: 'text', now: previewLineText(now) }]),
      ...(before.under === now.under ? [] : [{ key: 'place', now: place }]),
      ...(before.note === now.note
        ? []
        : [{ key: 'note', now: msg('budget-gone-note', now.note ?? '–') }])
    ].map((one) => ({ line, now: one.now, key: `${now.key} ${one.key}` }))
  })
  return [
    {
      name: 'budget-changed' as const,
      columns: [msg('budget-line'), msg('budget-which-sum'), msg('column-before'), msg('column-now')],
      rows: sums.value
        .filter(({ before }) => before !== null)
        .map(({ key, line, column, before, now }) => ({
          key,
          cells: [line, column, amountText(before), amountText(now)]
        }))
    },
    {
      name: 'budget-filled' as const,
      columns: [msg('budget-line'), msg('budget-which-sum'), msg('column-now')],
      rows: sums.value
        .filter(({ before }) => before === null)
        .map(({ key, line, column, now }) => ({ key, cells: [line, column, amountText(now)] }))
    },
    {
      name: 'budget-renamed' as const,
      columns: [msg('budget-in-yours'), msg('column-now')],
      rows: others.map(({ key, line, now }) => ({ key, cells: [line, now] }))
    }
  ].filter(({ rows }) => rows.length)
})

const added = computed(() => props.answer.added.filter(({ total }) => !total))
const newTotal = computed(() => props.answer.added.filter(({ total }) => total))
/** Those of the new lines that stand under no other new one. */
const top = computed(() => {
  const keys = new Set(added.value.map(({ key }) => key))
  return added.value.filter(({ under }) => under === null || !keys.has(under))
})
const addedShown = computed(() => [
  ...(showsAll.value ? added.value : top.value),
  ...newTotal.value
])
const addedColumns = computed(() =>
  allColumns.filter((column) => props.answer.added.some((line) => line[column] !== null))
)

/** How many lines of the fund in the year nothing happens to, once these are known. */
const same = computed(() => {
  const { answer, view, reading } = props
  const own = view.shown.find((one) => one.fund === answer.fund?.id)
  if (view.year !== reading.asked.year || !own) return 0
  const count = (lines: typeof own.lines): number =>
    lines.reduce((sum, line) => sum + 1 + count(line.under), 0)
  const { gone, sourcesOnly } = answer
  const others = [...changed.value.map(({ now }) => now), ...gone]
  // The total is counted among those of which only the source changes, and is no line.
  const isTotalSame =
    own.total.own && !others.some(({ total }) => total)
  const all = count(own.lines) + (isTotalSame && sourcesOnly ? 1 : 0)
  return Math.max(0, all - others.filter(({ total }) => !total).length - sourcesOnly)
})
const counts = computed(() => [
  ...(
    [
      ['added', added.value.length],
      ['changed', changed.value.filter(({ now }) => !now.total).length],
      ['gone', props.answer.gone.filter(({ total }) => !total).length],
      ['same', same.value]
    ] as const
  )
    .filter(([, count]) => count)
    .map(([name, count]) => msg(`budget-count-${name}`, count)),
  ...(newTotal.value.length ? [msg('budget-total-new')] : [])
])
const isNothing = computed(() => {
  const { added, gone, sourcesOnly } = props.answer
  return !added.length && !changed.value.length && !gone.length && !sourcesOnly
})
const isLeftOut = computed(() => {
  const { leavesGranted, revenues, otherFunds } = props.answer
  return leavesGranted || revenues > 0 || otherFunds.length > 0
})

function isOpen(name: string, rows: unknown[]): boolean {
  return rows.length <= few !== turned.value.has(name)
}

function toggle(name: string): void {
  if (!turned.value.delete(name)) turned.value.add(name)
}

/** Whether a person can say which sheet or fund is meant. */
const hasChoice = computed(() =>
  ['several-sheets', 'no-such-sheet', 'no-such-fund'].includes(props.answer.problem?.reason ?? '')
)

function goneText({ pays, activity }: PreviewLineView): string {
  const text = allPaysText({ pays, activity }, props.view)
  return text === undefined ? '' : msg('budget-gone-pays', text)
}

/** Why a line that the spreadsheet lacks is kept: what a person did with it names it. */
function staysText(key: string): string | undefined {
  const line = props.answer.staying.find((one) => one.key === key)
  if (!line) return undefined
  const reasons = [
    ...(line.payments ? [msg('budget-stays-payments', line.payments)] : []),
    ...(line.moves ? [msg('budget-stays-moves', line.moves)] : []),
    ...(line.pairs ? [msg('budget-stays-pairs', line.pairs)] : [])
  ]
  return msg('budget-gone-stays', listText(reasons))
}

function keep(): void {
  if (!isBusy.value && isFundGiven.value) emit('keep')
}

defineExpose({ focus: () => heading.value?.focus() })
</script>

<template>
  <section class="preview" :aria-labelledby="`${id}-heading`">
    <h3 :id="`${id}-heading`" ref="heading" class="preview__heading" tabindex="-1">
      {{ msg('budget-preview') }}
    </h3>
    <p v-if="answer.sheet !== null">
      {{
        msg('budget-read-as', book, answer.sheet, msg(`budget-is-${reading.asked.fills}`), reading.asked.year)
      }}
      <template v-if="answer.fund && !answer.newFund">
        {{ msg('budget-read-fund', answer.fund.name) }}
      </template>
    </p>
    <p v-if="totals.length">{{ msg('budget-totals', listText(totals)) }}</p>
    <p v-if="answer.local !== null && answer.rate !== null">
      {{ msg('budget-rate', answer.currency ?? '', rateText(answer.rate), answer.local) }}
    </p>

    <cdx-message v-if="answer.problem" type="warning" class="preview__notice">
      <p>{{ problemText(answer.problem) }}</p>
      <p v-if="hasChoice && isLooking">{{ msg('budget-read-waits') }}</p>
      <p v-if="hasChoice" class="preview__buttons">
        <cdx-button
          v-for="value in answer.problem.values"
          :key="value"
          :disabled="isBusy || isLooking"
          @click="
            emit(
              'read',
              answer.problem.reason === 'no-such-fund'
                ? { ...reading.asked, fundInSheet: value }
                : { ...reading.asked, sheet: value }
            )
          "
        >
          {{ msg('budget-read-this', value) }}
        </cdx-button>
      </p>
    </cdx-message>
    <p v-if="answer.read !== null && !isNothing" class="preview__strong">
      {{ msg('budget-nothing-saved') }}
    </p>

    <template v-if="answer.notRead.length">
      <h4 :id="`${id}-not-read`">
        <group-toggle
          :name="msg('not-read-heading', numberText(answer.notRead.length))"
          :open="isOpen('not-read', answer.notRead)"
          @toggle="toggle('not-read')"
        />
      </h4>
      <ul v-if="isOpen('not-read', answer.notRead)" :aria-labelledby="`${id}-not-read`">
        <li v-for="(one, at) in answer.notRead" :key="at">{{ notReadText(one) }}</li>
      </ul>
    </template>
    <template v-if="answer.notes.length">
      <h4 :id="`${id}-notes`">{{ msg('budget-notes') }}</h4>
      <ul lang="en" :aria-labelledby="`${id}-notes`">
        <li v-for="note in answer.notes" :key="note"><note-text :note="note" /></li>
      </ul>
    </template>

    <template v-if="answer.read !== null">
      <template v-if="fund">
        <h4>{{ msg('budget-fund-new') }}</h4>
        <p>{{ msg('budget-fund-means') }}</p>
        <budget-fund-fields v-model="fund" :disabled="isBusy" />
      </template>

      <p v-if="isNothing">{{ msg('budget-nothing-new') }}</p>
      <ul v-if="!isNothing && counts.length" class="preview__counts">
        <li v-for="count in counts" :key="count">{{ count }}</li>
      </ul>
      <p v-if="answer.sourcesOnly">{{ msg('budget-sources-only', answer.sourcesOnly) }}</p>

      <template v-if="answer.reworded.length">
        <h4>{{ msg('budget-reworded') }}</h4>
        <p>{{ msg('budget-reworded-means') }}</p>
        <table-box :label="msg('budget-reworded')">
          <thead>
            <tr>
              <th scope="col">{{ msg('budget-in-yours') }}</th>
              <th scope="col">{{ msg('budget-in-this') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="{ line, name } in answer.reworded" :key="line.key">
              <th scope="row">{{ previewLineText(line) }}</th>
              <td>{{ name }}</td>
            </tr>
          </tbody>
        </table-box>
      </template>

      <template v-if="answer.gone.length">
        <h4 :id="`${id}-gone`">{{ msg('budget-gone') }}</h4>
        <p>{{ msg('budget-gone-means') }}</p>
        <ul :aria-labelledby="`${id}-gone`">
          <li v-for="line in answer.gone" :key="line.key">
            {{ previewLineText(line) }}<template v-if="goneText(line) || line.note !== null">.</template>
            {{ goneText(line) }}
            <template v-if="line.note !== null">{{ msg('budget-gone-note', line.note) }}</template>
            <p v-if="staysText(line.key) !== undefined">{{ staysText(line.key) }}</p>
          </li>
        </ul>
      </template>

      <template v-for="{ name, columns, rows } in tables" :key="name">
        <h4>
          <group-toggle
            v-if="rows.length > few"
            :name="msg(name)"
            :open="isOpen(name, rows)"
            @toggle="toggle(name)"
          >
            <span class="preview__count">{{ numberText(rows.length) }}</span>
          </group-toggle>
          <template v-else>{{ msg(name) }}</template>
        </h4>
        <table-box v-if="isOpen(name, rows)" :label="msg(name)" low>
          <thead>
            <tr>
              <th
                v-for="(column, at) in columns"
                :key="at"
                scope="col"
                :class="{ preview__number: name !== 'budget-renamed' && at > 1 }"
              >
                {{ column }}
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="{ key, cells } in rows" :key="key">
              <th scope="row">{{ cells[0] }}</th>
              <td
                v-for="(cell, at) in cells.slice(1)"
                :key="at"
                :class="{ preview__number: name !== 'budget-renamed' && at > 0 }"
              >
                {{ cell }}
              </td>
            </tr>
          </tbody>
        </table-box>
      </template>

      <template v-if="addedShown.length">
        <h4>{{ msg('budget-added') }}</h4>
        <table-box :label="msg('budget-added')" low>
          <thead>
            <tr>
              <th scope="col">{{ msg('budget-line') }}</th>
              <th v-for="column in addedColumns" :key="column" scope="col" class="preview__number">
                {{ columnText(column) }}
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="line in addedShown" :key="line.key">
              <th scope="row" :class="{ preview__strong: line.total || (showsAll && top.includes(line)) }">
                {{ previewLineText(line) }}
              </th>
              <td v-for="column in addedColumns" :key="column" class="preview__number">
                {{ amountText(line[column]) }}
              </td>
            </tr>
          </tbody>
        </table-box>
        <cdx-button v-if="added.length > top.length" weight="quiet" @click="showsAll = !showsAll">
          {{ showsAll ? msg('budget-added-top') : msg('budget-added-all', numberText(added.length)) }}
        </cdx-button>
      </template>

      <template v-if="isLeftOut">
        <h4>{{ msg('budget-left-out') }}</h4>
        <p v-if="answer.leavesGranted">{{ msg('budget-leaves-granted') }}</p>
        <table-box
          v-if="answer.grantedDiffers.length"
          :label="msg('budget-granted-differs')"
          low
        >
          <thead>
            <tr>
              <th scope="col">{{ msg('budget-granted-differs') }}</th>
              <th scope="col" class="preview__number">{{ msg('budget-in-yours') }}</th>
              <th scope="col" class="preview__number">{{ msg('budget-in-report') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="{ line, budgeted } in answer.grantedDiffers" :key="line.key">
              <th scope="row">{{ previewLineText(line) }}</th>
              <td class="preview__number">{{ amountText(line.granted) }}</td>
              <td class="preview__number">{{ amountText(budgeted) }}</td>
            </tr>
          </tbody>
        </table-box>
        <p v-if="answer.revenues">{{ msg('budget-revenues', answer.revenues) }}</p>
        <template v-if="answer.otherFunds.length">
          <p>{{ msg('budget-other-funds') }}</p>
          <p v-if="isLooking">{{ msg('budget-read-waits') }}</p>
          <p class="preview__buttons">
            <cdx-button
              v-for="value in answer.otherFunds"
              :key="value"
              :disabled="isBusy || isLooking"
              @click="emit('read', { ...reading.asked, fundInSheet: value })"
            >
              {{ msg('budget-read-this', value) }}
            </cdx-button>
          </p>
        </template>
      </template>

      <cdx-message v-if="reading.notKept !== undefined" type="error" class="preview__notice">
        <template v-if="reading.notKept === 'counting'">{{ msg('budget-keep-counting') }}</template>
        <template v-else-if="reading.notKept === 'gone'">{{ msg('budget-keep-gone') }}</template>
        <not-saved-text v-else of="line" :problem="reading.notKept" />
      </cdx-message>
      <p v-if="reading.isKeeping" role="status">{{ msg('being-saved') }}</p>
      <p class="preview__buttons">
        <cdx-button v-if="isNothing" @click="emit('drop')">{{ msg('close') }}</cdx-button>
        <template v-else>
          <cdx-button
            action="progressive"
            weight="primary"
            data-keep
            :disabled="isBusy || !isFundGiven"
            @click="keep"
          >
            {{ msg('budget-keep') }}
          </cdx-button>
          <cdx-button :disabled="isBusy" @click="emit('drop')">
            {{ msg('budget-drop') }}
          </cdx-button>
        </template>
      </p>
    </template>
  </section>
</template>

<style scoped>
.preview {
  margin: 1rem 0;
  padding: 0.75rem;
  border: 1px solid var(--border-color-subtle);
  border-radius: var(--border-radius-base);
  overflow-wrap: anywhere;
}

.preview p {
  margin: 0.25rem 0;
}

.preview__heading {
  margin: 0 0 0.5rem;
  font-size: var(--font-size-large);
}

.preview h4 {
  margin: 1.25rem 0 0.25rem;
  font-size: var(--font-size-medium);
}

.preview ul {
  margin: 0.25rem 0;
  padding-inline-start: 1.25rem;
}

.preview .preview__counts {
  margin-top: 0.75rem;
}

.preview__count {
  color: var(--color-subtle);
  font-weight: var(--font-weight-normal);
}

.preview .preview__strong {
  font-weight: var(--font-weight-bold);
}

.preview .preview__number {
  text-align: end;
}

.preview__notice {
  margin: 0.75rem 0;
}

.preview__buttons > button {
  max-width: 100%;
  height: auto;
  white-space: normal;
  overflow-wrap: anywhere;
}

.preview .preview__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin-top: 0.75rem;
}
</style>
