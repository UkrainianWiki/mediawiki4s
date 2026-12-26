<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import {
  computed,
  nextTick,
  onActivated,
  onDeactivated,
  ref,
  useId,
  useTemplateRef,
  watch
} from 'vue'

import type { CardView, ProjectView } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import ComparedValues from '../parts/ComparedValues.vue'
import DecisionFilters from '../parts/DecisionFilters.vue'
import DecisionGroups from '../parts/DecisionGroups.vue'
import DecisionList from '../parts/DecisionList.vue'
import { activityText, saidText } from '../parts/decisionTexts'
import DropHeldDialog from '../parts/DropHeldDialog.vue'
import { focusSay } from '../parts/focusSay'
import { placesOf } from '../parts/groups'
import GroupToggle from '../parts/GroupToggle.vue'
import ProblemTable from '../parts/ProblemTable.vue'
import RestoreDecisions from '../parts/RestoreDecisions.vue'
import RunProgress from '../parts/RunProgress.vue'
import { endOf, runText } from '../parts/runTexts'
import WithReason from '../parts/WithReason.vue'
import YearSelect from '../parts/YearSelect.vue'
import { isRefused, isUndecided, keyOfCard, useDecisions, type Outcome } from '../state/useDecisions'
import { useProject } from '../state/useProject'
import { useRecount } from '../state/useRecount'
import { useReport } from '../state/useReport'
import { isGoing, isUnseen, useRun } from '../state/useRun'

/**
 * The accounts of a year's saved report on which a person decides. It is kept while another tab is
 * open, with what is chosen and opened in it.
 */
const props = defineProps<{ project: ProjectView }>()

const { reportYear: year, pick } = useProject()
const { run, stop, gone } = useRun()
const { view, missing, refused, undecided, unsaved, saving, saved, refusal, locked, drop } =
  useDecisions()
const { view: report, missing: noReport, again: readReport } = useReport(year)

const id = useId()
const root = useTemplateRef('root')
const heading = useTemplateRef('heading')
const progress = useTemplateRef('progress')

const { recountAsked, asksToDrop, dropAndCount, keepHeld, notStarted } = useRecount(
  year,
  computed(() => report.value?.report ?? undefined),
  async () => {
    await nextTick()
    progress.value?.focus()
  }
)

const activity = ref<string | null>(null)
const rule = ref<string | null>(null)
const onlyUndecided = ref(true)
/** Those decided since the choice above was made, which stay in sight. */
const justDecided = ref(new Set<string>())
const namedOpen = ref(false)
const goneOpen = ref(false)
/** What a screen reader is told of a change. */
const told = ref('')
/** What came of copying the line of the rules, which stands beside the button too. */
const copied = ref('')
/** What had the focus last. */
let focused: Element | undefined
/** The card in which that was, by `keyOfCard`. */
let focusedCard: string | undefined
/** The card below that is to be in sight, by `keyOfCard`, whatever is closed around it. */
const wanted = ref<string>()

const cards = computed(() => view.value?.cards ?? [])
const questions = computed(() => cards.value.filter((card) => card.compared.length && card.canDecide))
/** Those refused, which stand above all others whatever is chosen, and not below again. */
const kept = computed(() =>
  cards.value.filter((card) => isRefused(unsaved.value.get(keyOfCard(card))))
)
const above = computed(() => new Set(kept.value.map(keyOfCard)))
const chosen = computed(() =>
  cards.value.filter(
    (card) =>
      (activity.value === null || card.activity === activity.value) &&
      (rule.value === null || card.rule === rule.value)
  )
)
const chosenQuestions = computed(() =>
  chosen.value.filter((card) => card.compared.length && card.canDecide)
)
/** Those too that stand above, so that the groups stay as they are. */
const shown = computed(() =>
  chosenQuestions.value.filter(
    (card) =>
      (!onlyUndecided.value ||
        isUndecided(card) ||
        justDecided.value.has(keyOfCard(card)) ||
        unsaved.value.has(keyOfCard(card)))
  )
)
/** Editors named without an edit, on whom nobody decides here. */
const toLookAt = computed(() =>
  chosen.value.filter(
    (card) => card.compared.length && !card.canDecide && !above.value.has(keyOfCard(card))
  )
)
const notNeeded = computed(() =>
  chosen.value.filter((card) => !card.compared.length && !above.value.has(keyOfCard(card)))
)
const chosenKey = computed(() =>
  JSON.stringify([year.value, activity.value, rule.value, onlyUndecided.value])
)
const places = computed(() => placesOf(report.value?.report?.whole ?? null))

/** What was typed on cards that are there no more. */
const lost = computed(() => {
  if (!view.value && !missing.value && refused.value === undefined) return []
  const there = new Set(cards.value.map(keyOfCard))
  return [...unsaved.value].filter(([key]) => !there.has(key)).map(([key, draft]) => ({ key, draft }))
})

const hasRefused = computed(() =>
  [...unsaved.value.values()].some(({ problem }) => problem !== undefined)
)
const problems = computed(() => view.value?.problems ?? [])
const isUnread = computed(() => problems.value.length > 0 || refused.value !== undefined)
/** What is said when there is no question, once the report tells whether it was looked for any. */
const nothing = computed(() => {
  const { value } = report
  if (!view.value?.compares || questions.value.length || view.value.keptAside || !value) return
  if (view.value.version === '' || !value.report || value.changed.includes('rules')) return 'count'
  return value.report.comparisons.length ? 'agree' : 'nothing-compared'
})
const going = computed(() => isGoing(run.value))
/** The count that goes on, or that ended with nothing to show for it. */
const shownRun = computed(() =>
  run.value && !gone.value && (going.value || isUnseen(run.value)) ? run.value : undefined
)
const folder = computed(() => `report-${year.value}/local`)
const hasRules = computed(() =>
  props.project.files.some(({ role, there }) => role === 'rules' && there)
)

async function stopCount(): Promise<void> {
  await stop()
  await keepFocus()
}

/** Whether what had the focus went with it, and nothing else has it since. */
function isFocusLost(): boolean {
  return focused?.isConnected === false && document.activeElement === document.body
}

function cardsIn(place: string): HTMLElement[] {
  return [...(root.value?.querySelectorAll<HTMLElement>(`${place} [data-card]`) ?? [])]
}

function isOwn(card: HTMLElement): boolean {
  return card.dataset.card === focusedCard
}

/**
 * Leads the focus of what went to where it is wanted next, and leaves that of a person who left it.
 * Who types goes on in the same field, as the next key would press a button of another card. From a
 * button it goes to the next refused card, or to the same card below. Else to the heading.
 */
async function keepFocus(): Promise<void> {
  await nextTick()
  if (!isFocusLost()) return
  if (focused instanceof HTMLInputElement) return keepTyping(focused)
  const refusedOnes = cardsIn('.decisions__refused')
  const next = refusedOnes.find(isOwn) ?? refusedOnes[0] ?? cardsIn('').find(isOwn)
  if (next) focusSay(next)
  else focusYear()
}

async function keepTyping(before: HTMLInputElement): Promise<void> {
  if (!cardsIn('').some(isOwn)) {
    openListOf(focusedCard)
    await nextTick()
    wanted.value = undefined
    if (!isFocusLost()) return
  }
  const field = cardsIn('').find(isOwn)?.querySelector<HTMLInputElement>('.decision__say input')
  if (!field) return focusYear()
  field.focus()
  field.setSelectionRange(before.selectionStart, before.selectionEnd)
}

function openListOf(key: string | undefined): void {
  const isIn = (list: CardView[]): boolean => list.some((card) => keyOfCard(card) === key)
  wanted.value = key
  if (isIn(toLookAt.value)) namedOpen.value = true
  if (isIn(notNeeded.value)) goneOpen.value = true
}

function noteFocus({ target }: FocusEvent): void {
  focused = target as Element
  focusedCard = focused.closest<HTMLElement>('[data-card]')?.dataset.card
}

/** A press elsewhere leaves the field, though the button that is pressed may not get the focus. */
function notePress({ target }: Event): void {
  const card = (target as Element).closest<HTMLElement>('[data-card]')
  if (!card || !isOwn(card)) focused = undefined
}

function focusYear(): void {
  heading.value?.focus()
}

defineExpose({ focusYear })

/** Tells it, also when the same was told before. */
function tell(text: string, { number }: Outcome): void {
  told.value = text + (number % 2 ? '' : '\u00A0')
}

/** A person may come back from changing the rules. */
function lookWhenSeen(): void {
  if (document.visibilityState === 'visible' && !going.value) void readReport()
}

async function dropLost(key: string): Promise<void> {
  drop(key)
  await keepFocus()
}

function restored(): void {
  told.value = msg('decisions-restored')
  void keepFocus()
}

watch(year, () => {
  activity.value = null
  rule.value = null
  onlyUndecided.value = true
})
watch(chosenKey, () => justDecided.value.clear())
watch(
  cards,
  (now) => {
    // Its last card may have been cleared.
    if (!now.some((card) => card.activity === activity.value)) activity.value = null
    if (!now.some((card) => card.rule === rule.value)) rule.value = null
  }
)
watch(
  saved,
  (now) => {
    if (!now) return
    justDecided.value.add(now.key)
    tell(msg('said-saved-of', now.account), now)
    void keepFocus()
  },
  { flush: 'sync' }
)
watch(
  () => kept.value.map(keyOfCard).join('\n'),
  () => void keepFocus(),
  { flush: 'post' }
)
watch(
  refusal,
  (now) => {
    if (now) tell(msg('not-saved-of', now.account), now)
  },
  { flush: 'sync' }
)
watch(
  () => run.value && `${run.value.state} ${run.value.startedAt} ${run.value.held === null}`,
  (_, before) => {
    if (before === undefined || !run.value) return
    // An end that is an error is told by its own message.
    told.value = endOf(run.value)?.type === 'error' ? '' : runText(run.value)
    if (going.value) return
    void readReport()
    void keepFocus()
  }
)

let wasLeft = false
onActivated(() => {
  document.addEventListener('visibilitychange', lookWhenSeen)
  // It did not hear what was changed while another tab was open.
  if (wasLeft) lookWhenSeen()
})
onDeactivated(() => {
  wasLeft = true
  document.removeEventListener('visibilitychange', lookWhenSeen)
})
</script>

<template>
  <div ref="root" class="decisions" @focusin="noteFocus" @pointerdown="notePress">
    <p class="page__unseen" role="status">{{ told }}</p>

    <template v-if="year === undefined">
      <p>{{ msg('nothing-to-show') }}</p>
      <p><a class="page__link" href="#check">{{ msg('to-check') }}</a></p>
    </template>
    <template v-else>
      <year-select />
      <run-progress
        v-if="shownRun"
        ref="progress"
        :run="shownRun"
        short
        @stop="stopCount"
        @told="told = $event"
      />
      <h2 ref="heading" class="decisions__year" tabindex="-1">{{ msg('decisions-of', year) }}</h2>

      <cdx-message v-if="locked" class="decisions__notice">{{ msg('decisions-locked') }}</cdx-message>
      <cdx-message v-else-if="run?.held && run.year === year" type="warning" class="decisions__notice">
        <p>{{ msg('decisions-held') }}</p>
        <p><a class="page__link" href="#results">{{ msg('to-results') }}</a></p>
      </cdx-message>
      <cdx-message v-if="notStarted !== undefined" type="error" class="decisions__notice">
        <with-reason message="count-not-started" :why="notStarted" />
      </cdx-message>

      <cdx-message v-for="{ key, draft } in lost" :key="key" type="warning" class="decisions__notice">
        <p>
          {{
            msg(
              isUnread ? 'unsaved-unread' : 'unsaved-gone',
              draft.card.account,
              activityText(draft.card),
              saidText(draft.card.rule, draft)
            )
          }}
        </p>
        <p><cdx-button @click="dropLost(key)">{{ msg('drop-mine') }}</cdx-button></p>
      </cdx-message>

      <restore-decisions v-if="view?.keptAside" :year="year" :restored="restored" />

      <template v-if="noReport && !cards.length && !problems.length">
        <p>{{ msg('no-report', year) }}</p>
        <p>
          <a class="page__link" href="#check" @click="pick(year)">{{ msg('to-check') }}</a>
        </p>
      </template>
      <cdx-message v-else-if="refused !== undefined" type="error">
        <with-reason message="decisions-not-read" :why="refused" />
      </cdx-message>
      <template v-else-if="problems.length">
        <problem-table
          :file="problems[0]!.file"
          :problems="problems"
          :folder="problems[0]!.folder ?? undefined"
        />
        <p>{{ msg('decisions-mend') }}</p>
      </template>
      <p v-else-if="!view && !gone">{{ msg('decisions-loading') }}</p>

      <template v-else-if="view">
        <!--
          Codex's component is an alert, which would read the cards out as a person types in them.
          The one status tells it, so this is the message by its styles alone.
        -->
        <div
          v-if="kept.length"
          role="group"
          :aria-labelledby="`${id}-refused`"
          class="cdx-message cdx-message--block cdx-message--error decisions__notice decisions__refused"
        >
          <span class="cdx-message__icon" />
          <div class="cdx-message__content">
            <p :id="`${id}-refused`"><strong>{{ msg('unsaved-here') }}</strong></p>
            <decision-list :cards="kept" named :labelledby="`${id}-refused`" />
          </div>
        </div>
        <template v-if="questions.length">
          <p>{{ msg('decisions-means') }}</p>
          <p class="decisions__left">
            <strong>{{
              undecided
                ? msg('decisions-waiting', undecided, numberText(undecided))
                : msg('decisions-all-done')
            }}</strong>
          </p>
        </template>
        <cdx-message v-if="view.notInFigures && !locked" type="warning" class="decisions__notice">
          <p>{{ msg('decisions-not-in-figures', year) }}</p>
          <p>
            <cdx-button :disabled="saving || hasRefused" @click="recountAsked(true)">{{ msg('recount') }}</cdx-button>
          </p>
          <p v-if="hasRefused">{{ msg('recount-unsaved') }}</p>
        </cdx-message>
        <cdx-message v-if="view.hasMore" type="warning" class="decisions__notice">
          {{ msg('decisions-drops-more', folder) }}
        </cdx-message>

        <p v-if="nothing === 'agree'">{{ msg('decisions-none') }}</p>
        <p v-else-if="nothing === 'nothing-compared'">{{ msg('decisions-nothing-compared') }}</p>
        <template v-else-if="nothing === 'count' && !locked">
          <p>{{ msg('decisions-count-first', year) }}</p>
          <p v-if="!view.notInFigures">
            <cdx-button :disabled="saving || hasRefused" @click="recountAsked(true)">{{
              msg('recount')
            }}</cdx-button>
          </p>
        </template>

        <decision-filters
          v-if="questions.length"
          v-model:activity="activity"
          v-model:rule="rule"
          v-model:only-undecided="onlyUndecided"
          :cards="cards"
        />
        <decision-groups
          v-if="shown.length"
          :key="year"
          :cards="shown"
          :all="chosenQuestions"
          :places="places"
          :chosen="chosenKey"
          :above="above"
          :wanted="wanted"
        />
        <p v-else-if="questions.length && undecided">{{ msg('filter-nothing') }}</p>

        <section v-if="toLookAt.length">
          <h3 :id="`${id}-named`" class="decisions__others">
            <group-toggle
              :name="msg('named-heading', numberText(toLookAt.length))"
              :open="namedOpen"
              @toggle="namedOpen = !namedOpen"
            />
          </h3>
          <decision-list v-if="namedOpen" :cards="toLookAt" named :wanted="wanted" :labelledby="`${id}-named`" />
        </section>
        <section v-if="notNeeded.length">
          <h3 :id="`${id}-gone`" class="decisions__others">
            <group-toggle
              :name="msg('gone-heading', numberText(notNeeded.length))"
              :open="goneOpen"
              @toggle="goneOpen = !goneOpen"
            />
          </h3>
          <template v-if="goneOpen">
            <p>{{ msg('gone-means') }}</p>
            <decision-list :cards="notNeeded" named :wanted="wanted" :labelledby="`${id}-gone`" />
          </template>
        </section>
        <compared-values
          v-if="!view.compares"
          :rules="report?.report?.rules ?? []"
          :has-file="hasRules"
          :told="copied"
          @told="told = copied = $event"
        />
      </template>
    </template>
    <drop-held-dialog
      v-if="asksToDrop"
      :year="run?.year ?? ''"
      @confirm="dropAndCount"
      @close="keepHeld"
    />
  </div>
</template>

<style scoped>
.decisions {
  padding-top: 1rem;
  overflow-wrap: anywhere;
}

.decisions__year {
  margin: 1.5rem 0 0.5rem;
  font-size: var(--font-size-x-large);
}

.decisions__notice {
  margin: 0.75rem 0;
}

.decisions__refused .cdx-message__content {
  min-width: 0;
}

.decisions__refused :deep(.decision) {
  color: var(--color-base);
  background-color: var(--background-color-base);
}

.decisions__others {
  margin: 1.25rem 0 0.25rem;
  font-size: var(--font-size-medium);
}
</style>
