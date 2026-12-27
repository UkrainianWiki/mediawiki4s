<script setup lang="ts">
import { CdxButton, CdxField, CdxMessage, CdxRadio, CdxSelect, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, toRef, useId, useTemplateRef, watch } from 'vue'

import type {
  BudgetAnswer,
  BudgetReadRequest,
  OfferedSheetView,
  ProjectView
} from '../api/types'
import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { type ReadDraft, useBudget } from '../state/useBudget'
import { allColumns, fillsBy, problemReason, yearBy } from './budgetTexts'
import { notReadText, reasonText } from './findingTexts'
import { linksOf } from './links'
import WithReason from './WithReason.vue'

/**
 * Where a budget is to be read from, and what it is of. What the names of a spreadsheet tell is
 * proposed, and nothing is read before the button is pressed.
 */
const props = defineProps<{ view: BudgetAnswer; project: ProjectView; year: number }>()

const ways: ReadDraft['way'][] = ['offered', 'address', 'file']

/** In the choices: that the bot finds the sheet, and that the fund is new. */
const anySheet = ''
const newFund = ''

const emit = defineEmits<{ read: [asked: BudgetReadRequest] }>()

const { offers, asking, reading, look, draftOf } = useBudget()
const id = useId()
const root = useTemplateRef('root')

/** What a person chose is kept for its year; the form is made anew for another. */
const draft = draftOf(props.year)
const way = toRef(draft, 'way')
const offered = toRef(draft, 'offered')
const address = toRef(draft, 'address')
const file = toRef(draft, 'file')
const sheet = toRef(draft, 'sheet')
const fillsChosen = toRef(draft, 'fills')
const yearChosen = toRef(draft, 'year')
const fundChosen = toRef(draft, 'fund')

const offer = computed(() => offers.get(props.year))
/** The bot opens the pages of one year at a time. */
const isLooking = computed(() => [...offers.values()].some(({ isOn }) => isOn))
const pages = computed(() => linksOf(props.project.settings, props.year))
const isBusy = computed(() => asking.value?.isOn === true || reading.value?.isKeeping === true)
const chosen = computed(() =>
  way.value === 'offered'
    ? offer.value?.answer?.sheets.find((one) => one.address === offered.value)
    : undefined
)
const sheets = computed(() => [
  { value: anySheet, label: msg('budget-sheet-any') },
  ...(chosen.value?.tabs ?? []).map((value) => ({ value, label: value }))
])

/** The names that may tell what the spreadsheet is, the most exact one first. */
const names = computed(() => {
  const own = sheet.value === anySheet ? [] : [String(sheet.value)]
  if (way.value === 'file') return file.value === null ? [] : [file.value]
  if (!chosen.value) return []
  const { title, names, tabs } = chosen.value
  return [...own, ...(title === null ? names : [title]), ...(tabs.length === 1 ? tabs : [])]
})
const fillsProposed = computed(() => fillsBy(names.value))
const yearProposed = computed(() => yearBy(names.value, props.project.years))
const fills = computed({
  get: () => fillsChosen.value ?? fillsProposed.value?.fills,
  set: (now) => (fillsChosen.value = now)
})
const ofYear = computed(() => yearChosen.value ?? yearProposed.value?.year ?? props.year)
const years = computed(() =>
  props.project.years.toReversed().map((value) => ({ value, label: String(value) }))
)

/** All of the project's: one without a day in the year is refused with the reason. */
const funds = computed(() => [
  ...props.view.funds.map(({ id, name, currency }) => ({
    value: id!,
    label: msg('budget-fund-of', name, currency)
  })),
  { value: newFund, label: msg('budget-fund-new') }
])
const fund = computed(() => {
  const known = props.view.funds.map((one) => one.id!)
  if (fundChosen.value !== undefined && [newFund, ...known].includes(fundChosen.value)) {
    return fundChosen.value
  }
  if (!known.length) return newFund
  return known.length === 1 ? known[0]! : null
})

const from = computed(() => {
  const typed = address.value.trim()
  if (way.value === 'offered') return chosen.value && { address: chosen.value.address }
  if (way.value === 'address') return typed ? { address: typed } : undefined
  return file.value !== null && props.view.files.includes(file.value) ? { file: file.value } : undefined
})
const isReady = computed(
  () => from.value !== undefined && fills.value !== undefined && fund.value !== null
)

// Another spreadsheet is of something else.
watch([way, offered, file], () => {
  sheet.value = anySheet
  fillsChosen.value = undefined
  yearChosen.value = undefined
})

function originText({ from }: OfferedSheetView): string {
  const { year } = props
  if (from.length > 1) return msg('budget-from-both', year)
  return from[0] === 'grant' ? msg('budget-from-grant') : msg('budget-from-report', year)
}

/** The title, else what a link to it says, else its address. */
function nameOf({ title, names, address }: OfferedSheetView): string {
  return title ?? names[0] ?? address
}

function aboutText(one: OfferedSheetView): string {
  return [
    originText(one),
    ...(one.tabs.length ? [msg('budget-sheets', listText(one.tabs))] : []),
    ...(one.problem ? [msg('budget-unreadable', problemReason(one.problem))] : [])
  ].join('; ')
}

async function lookNow(): Promise<void> {
  await look()
  await nextTick()
  // The first of what was found, when nobody went on to something else.
  if (document.activeElement !== document.body) return
  root.value?.querySelector<HTMLElement>('[data-offered] input:not(:disabled), [data-look]')?.focus()
}

function submit(): void {
  if (isBusy.value || !from.value || !fills.value || fund.value === null) return
  emit('read', {
    ...from.value,
    sheet: sheet.value === anySheet ? null : String(sheet.value),
    year: ofYear.value,
    fund: fund.value === newFund ? null : fund.value,
    fills: fills.value
  })
}

function focus(): void {
  root.value?.querySelector<HTMLElement>('input')?.focus()
}
defineExpose({ focus, has: (one: Element | null) => root.value?.contains(one) ?? false })
</script>

<template>
  <form ref="root" class="read" @submit.prevent="submit">
    <cdx-field is-fieldset :disabled="isBusy">
      <template #label>{{ msg('budget-where') }}</template>
      <template v-for="one in ways" :key="one">
        <cdx-radio v-model="way" :name="`${id}-way`" :input-value="one">
          {{ msg(`budget-way-${one}`) }}
        </cdx-radio>
        <div v-if="way === one" class="read__way">
          <template v-if="one === 'offered'">
            <p v-if="!pages.length">
              {{ msg('budget-no-pages', year) }}{{ ' ' }}
              <a class="page__link" href="#check">{{ msg('to-check') }}</a>
            </p>
            <cdx-button v-else type="button" data-look :disabled="isLooking" @click="lookNow">
              {{ msg(offer && !offer.isOn ? 'budget-look-again' : 'budget-look') }}
            </cdx-button>
            <p v-if="isLooking" role="status">{{ msg('budget-looking') }}</p>
            <cdx-message v-if="offer?.failed" type="error" class="read__notice">
              <template v-if="offer.failed === 'no-answer'">{{ msg('budget-no-answer') }}</template>
              <with-reason v-else message="budget-look-failed" :why="offer.failed.why" />
            </cdx-message>
            <template v-if="offer?.answer">
              <p v-if="!offer.answer.sheets.length">{{ msg('budget-look-none') }}</p>
              <div v-else role="group" :aria-labelledby="`${id}-found`" data-offered>
                <p :id="`${id}-found`">{{ msg('budget-found-of', year) }}</p>
                <cdx-radio
                  v-for="found in offer.answer.sheets"
                  :key="found.address"
                  v-model="offered"
                  :name="`${id}-offered`"
                  :input-value="found.address"
                  :disabled="found.problem !== null"
                >
                  {{ nameOf(found) }}
                  <template #description>{{ aboutText(found) }}</template>
                </cdx-radio>
              </div>
              <ul v-if="offer.answer.notRead.length" class="read__list">
                <li v-for="(lost, at) in offer.answer.notRead" :key="at">
                  {{
                    lost.place === 'grant' || lost.place === 'report'
                      ? msg(
                          'not-read-line',
                          lost.place === 'grant' ? msg('link-grant') : msg('link-report', year),
                          reasonText(lost)
                        )
                      : notReadText(lost)
                  }}
                </li>
              </ul>
            </template>
          </template>
          <cdx-field v-else-if="one === 'address'">
            <template #label>{{ msg('budget-address') }}</template>
            <template #help-text>{{ msg('budget-address-means') }}</template>
            <cdx-text-input v-model="address" autocomplete="off" />
          </cdx-field>
          <p v-else-if="!view.files.length">{{ msg('budget-file-none') }}</p>
          <cdx-field v-else>
            <template #label>{{ msg('budget-file') }}</template>
            <cdx-select
              v-model:selected="file"
              :menu-items="view.files.map((value) => ({ value, label: value }))"
              :aria-label="msg('budget-file')"
            />
          </cdx-field>
        </div>
      </template>
    </cdx-field>

    <cdx-field v-if="sheets.length > 1" :disabled="isBusy">
      <template #label>{{ msg('budget-sheet') }}</template>
      <cdx-select v-model:selected="sheet" :menu-items="sheets" :aria-label="msg('budget-sheet')" />
    </cdx-field>

    <cdx-field is-fieldset :disabled="isBusy">
      <template #label>{{ msg('budget-what') }}</template>
      <cdx-radio
        v-for="one in allColumns"
        :key="one"
        v-model="fills"
        :name="`${id}-fills`"
        :input-value="one"
      >
        {{ msg(`budget-is-${one}`) }}
      </cdx-radio>
      <template v-if="fillsChosen === undefined && fillsProposed" #help-text>
        {{ msg('budget-proposed', fillsProposed.name) }}
      </template>
    </cdx-field>

    <div class="read__beside">
      <cdx-field :disabled="isBusy">
        <template #label>{{ msg('budget-for-year') }}</template>
        <cdx-select
          :selected="ofYear"
          :menu-items="years"
          :aria-label="msg('budget-for-year')"
          @update:selected="yearChosen = Number($event)"
        />
        <template
          v-if="yearChosen === undefined && yearProposed && yearProposed.year !== year"
          #help-text
        >
          {{ msg('budget-proposed', yearProposed.name) }}
        </template>
      </cdx-field>
      <cdx-field v-if="view.funds.length" :disabled="isBusy">
        <template #label>{{ msg('budget-fund') }}</template>
        <cdx-select
          :selected="fund"
          :menu-items="funds"
          :aria-label="msg('budget-fund')"
          @update:selected="fundChosen = String($event)"
        />
      </cdx-field>
    </div>

    <p class="read__buttons">
      <cdx-button
        type="submit"
        action="progressive"
        weight="primary"
        :disabled="isBusy || !isReady"
      >
        {{ msg('budget-read') }}
      </cdx-button>
      <slot />
    </p>
  </form>
</template>

<style scoped>
.read {
  max-width: 40rem;
  overflow-wrap: anywhere;
}

.read__way {
  margin: 0 0 0.75rem 1.75rem;
}

.read__way p {
  margin: 0.5rem 0;
}

/* That of one that cannot be chosen tells why, so it is to be read. */
.read__way :deep(.cdx-label--disabled .cdx-label__description) {
  color: var(--color-subtle);
}

.read__list {
  margin: 0.5rem 0;
  padding-inline-start: 1.25rem;
}

.read__beside {
  display: flex;
  flex-wrap: wrap;
  gap: 1rem;
  margin-top: 1rem;
}

.read__beside > * {
  margin-top: 0;
}

.read__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.read__notice {
  margin: 0.5rem 0;
}
</style>
