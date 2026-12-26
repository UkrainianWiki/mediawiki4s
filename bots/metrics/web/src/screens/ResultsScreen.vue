<script setup lang="ts">
import { CdxAccordion, CdxButton, CdxMessage } from '@wikimedia/codex'
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  provide,
  ref,
  shallowRef,
  useId,
  useTemplateRef,
  watch
} from 'vue'

import type { HeldReportView, NotCountedData, ProjectView, Role, RunView } from '../api/types'
import { instantText, knownZone, listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import ActivityTable from '../parts/ActivityTable.vue'
import BotMessages from '../parts/BotMessages.vue'
import ComparisonTable from '../parts/ComparisonTable.vue'
import CopyReport from '../parts/CopyReport.vue'
import DirectionTable from '../parts/DirectionTable.vue'
import DropHeldDialog from '../parts/DropHeldDialog.vue'
import FailureReason from '../parts/FailureReason.vue'
import { placesOf } from '../parts/groups'
import HeldReport from '../parts/HeldReport.vue'
import LiveReport from '../parts/LiveReport.vue'
import NoteText from '../parts/NoteText.vue'
import PeopleTable from '../parts/PeopleTable.vue'
import ProgrammeTable from '../parts/ProgrammeTable.vue'
import ProjectLinks from '../parts/ProjectLinks.vue'
import { fileTexts, inputTexts, partialMeans, partialText } from '../parts/reportTexts'
import RulesTable from '../parts/RulesTable.vue'
import RunProgress from '../parts/RunProgress.vue'
import { endOf, pendingText, runText } from '../parts/runTexts'
import { targetRowsOf, type PendingActivity } from '../parts/targetRows'
import TargetTree from '../parts/TargetTree.vue'
import TotalsTable from '../parts/TotalsTable.vue'
import { waitsKey } from '../parts/waitsKey'
import WithReason from '../parts/WithReason.vue'
import YearSelect from '../parts/YearSelect.vue'
import { useCheck } from '../state/useCheck'
import { useHeld } from '../state/useHeld'
import { useLive } from '../state/useLive'
import { useProject } from '../state/useProject'
import { useReport } from '../state/useReport'
import { isGoing, useRun } from '../state/useRun'

/**
 * The report of the year, and that of a count that runs. It is there only while its tab is open.
 */
const props = defineProps<{ project: ProjectView }>()

/** Something to say above the figures. */
interface Notice {
  name:
    | 'partial'
    | 'incomplete'
    | 'gaps'
    | 'changed'
    | 'newer'
    | 'kept'
    | 'lacks'
    | 'activities-only'
    | 'old'
    | 'old-targets'
  type: 'warning' | 'notice'
  text: string
}

/** The notices that a new count would settle, the one to have the button first. */
const settledByCount: Notice['name'][] = [
  'changed',
  'old',
  'activities-only',
  'incomplete',
  'old-targets',
  'kept'
]

/** The files without which there are no figures of a year. */
const ofAYear: Role[] = ['programmes', 'directions']

const { year } = useProject()
const { run, start, stop, saveHeld, gone } = useRun()
const { checked, refused: checkRefused, again: checkFiles } = useCheck()
const { view: saved, missing, refused, again } = useReport(year)
const heldNow = useHeld(year)
const live = useLive(year)
/** The held report once it is saved, until the year's report is read again. */
const justSaved = shallowRef<HeldReportView>()
const held = computed(() => heldNow.value ?? justSaved.value)

const id = useId()
const progress = useTemplateRef('progress')
const heading = useTemplateRef('heading')

const notStarted = ref<string>()
/** When the last count that was started here began. */
const startedHere = ref<string | null>()
let starting = false
/** What a screen reader is told of a change; nothing of what was so when the tab was opened. */
const told = ref('')

/** Whether a person looks at the saved report beside the one that is held, or the live one. */
const showsSaved = ref(false)
const showsLive = computed(() => live.value !== undefined && !showsSaved.value)
const showsHeld = computed(() => held.value !== undefined && !showsSaved.value && !showsLive.value)
const view = computed(() => {
  if (showsLive.value) return live.value?.report
  return showsHeld.value ? held.value?.report : saved.value
})

const report = computed(() => view.value?.report ?? undefined)
const whole = computed(() => report.value?.whole ?? undefined)
const zone = computed(() => knownZone(props.project.settings.zone))
const going = computed(() => isGoing(run.value))
/** Whether the count that runs is of the year shown, so that the bot has its people and no others. */
const isCounted = computed(() => going.value && run.value?.year === year.value)
/** Whether the first report of that count is still to come. */
const comesSoon = computed(() => isCounted.value && run.value?.state === 'counting' && !live.value)

/** The count that goes on, or that ended without a report, as it is not seen here otherwise. */
const shownRun = computed(() => {
  if (!run.value || gone.value) return undefined
  return going.value || isUnseen(run.value) ? run.value : undefined
})

/** Whether a count ended with nothing to show for it here. A held report tells its own. */
function isUnseen({ state, written, held }: RunView): boolean {
  return state === 'ended' && !written && !held
}

/** What the bot said in a count that was started here and wrote its report, or whose is held. */
const saidHere = computed(() => {
  const { value } = run
  const isHere = value?.written ? value.startedAt === startedHere.value : showsHeld.value
  const isShown = value && value.year === year.value && isHere
  return isShown && !going.value ? value.messages : []
})

/** The other year whose targets the report is compared with. */
const targetsOf = computed(() => {
  const of = whole.value?.targets[0]?.year ?? undefined
  return of === report.value?.year ? undefined : of
})

/** What the live report does not have yet, each with how far it is now. */
const pending = computed<PendingActivity[]>(() => {
  if (!showsLive.value) return []
  const known = new Map(run.value?.activities.map((activity) => [activity.id, activity]))
  return (report.value?.notCounted ?? []).flatMap(({ id, name, failure }) => {
    const activity = known.get(id)
    if (failure !== 'waiting') return []
    const far = activity ? pendingText(activity) : msg('activity-waiting')
    return { id, name, programme: activity?.programme ?? '', far }
  })
})
const waits = computed(() => pending.value.length > 0)
provide(waitsKey, waits)

/** What was not counted and is no more to come. */
const notCounted = computed(() =>
  (report.value?.notCounted ?? []).filter(({ failure }) => failure !== 'waiting')
)

const targetRows = computed(() => {
  if (!report.value) return undefined
  const lacksSome = showsLive.value || isPartial.value
  const certain = view.value?.certain ?? []
  return targetRowsOf(report.value, lacksSome ? { certain, pending: pending.value } : undefined)
})

/** Whether there is anything but targets to show of the whole year. */
const hasTotals = computed(() => !showsLive.value || report.value?.activities.length !== 0)

/** Whether the report is of the time when a programme's target was compared with less. */
const hasOldTargets = computed(() => {
  const older = new Set(whole.value?.programmes.filter((one) => !one.inAll).map(({ id }) => id))
  return whole.value?.targets.some(({ programme }) => programme !== null && older.has(programme))
})

/** Tells one report from another, for the parts that keep something of the one they show. */
const reportKey = computed(() =>
  // One and the same however often it is made again, so that what a person opened stays.
  showsLive.value
    ? `${year.value} live ${run.value?.startedAt}`
    : `${year.value} ${report.value?.countedOn}`
)

/** Why the people of the report shown are nowhere to be read. */
const noPeople = computed(() => {
  if (showsHeld.value) return 'people-once-saved'
  return isCounted.value && !showsLive.value ? 'people-after-count' : undefined
})

/** What of the report was not counted or followed though it had begun. */
const lacking = computed(() =>
  [...(report.value?.notCounted ?? []), ...(report.value?.notFollowed ?? [])].filter(
    ({ why }) => why !== null
  )
)
const isPartial = computed(() => lacking.value.some(({ failure }) => failure === 'skipped'))
/** Whether something failed, so that the report may lack more than what a person skipped. */
const hasFailed = computed(
  () => !isPartial.value || lacking.value.some(({ failure }) => failure !== 'skipped')
)

const notices = computed<Notice[]>(() => {
  if (!view.value) return []
  const { state, changed, newer } = view.value
  const found: Notice[] = []
  const add = (name: Notice['name'], type: Notice['type'], text: string): void => {
    found.push({ name, type, text })
  }
  const lacksFiles = (): void => {
    const files = props.project.files.filter(({ role }) => ofAYear.includes(role))
    const lacking = files.filter(({ there }) => !there)
    if (lacking.length) add('lacks', 'notice', msg('activities-only-lacks', filesText(lacking)))
    else if (!showsLive.value) add('activities-only', 'notice', msg('activities-only', filesText(files)))
  }
  // What a running count lacks it may still get, and its files are those of now.
  if (showsLive.value) {
    if (!whole.value) lacksFiles()
    return found
  }
  const completeness = report.value?.completeness
  if (isPartial.value && report.value && !showsHeld.value) {
    add('partial', 'warning', `${partialText(report.value)}. ${partialMeans(report.value)}`)
  }
  if (completeness === 'count-again' && hasFailed.value) add('incomplete', 'warning', msg('report-incomplete'))
  if (completeness === 'gaps') {
    const without = report.value?.historyAllowed ? [] : [msg('report-gaps-no-history')]
    add('gaps', 'notice', [msg('report-gaps'), ...without].join(' '))
  }
  if (state === 'old') add('old', 'notice', msg('report-old'))
  if (changed.length) {
    const names = changed.map((input) => msg(inputTexts[input]))
    add('changed', 'warning', msg('report-changed', listText(names)))
  }
  if (newer.length) {
    const names = newer.map((file) => (file === 'people.tsv' ? msg('people-file') : file))
    add('newer', 'notice', msg('report-newer', listText(names)))
  }
  if (report.value && !whole.value) lacksFiles()
  if (hasOldTargets.value) add('old-targets', 'notice', msg('report-old-targets'))
  if (report.value?.oldAnswers) add('kept', 'notice', msg('kept-old'))
  return found
})

/** The notice that has the button to count again. */
const recountAt = computed(() =>
  settledByCount.find((name) => notices.value.some((notice) => notice.name === name))
)

const files = computed(() =>
  (view.value?.files ?? []).map((name) => ({
    name,
    // Relative to the page's address, which holds the token.
    address: `api/reports/${year.value}/files/${name}`,
    about: msg(fileTexts[name])
  }))
)

/** One file, or two. */
function filesText(found: ProjectView['files']): string {
  const [one, other] = found.map(({ file }) => file)
  return other === undefined ? (one ?? '') : msg('two-files', one ?? '', other)
}

/** The first screen is to be of this year too when a link here leads there. */
function keepYear(): void {
  year.value = year.value
}

/** Leads to the first screen, which shows why nothing can be counted. */
function leadToCheck(): void {
  keepYear()
  location.hash = '#check'
}

/** The other year whose targets a new count is compared with: the report's, while it has some. */
function targetsAgain(): number | undefined {
  return checked.value?.targetYears.find((year) => year === targetsOf.value)
}

/** Whether to count with the saved answers, while a person is asked if the held report may go. */
const asksToDrop = ref<{ keep: boolean }>()

/**
 * Counts the year again as before, when the first screen would let it: without kept answers, or with
 * them for what is missing, so that only that is asked of the wikis.
 */
function recountAsked(keep: boolean): void {
  if (run.value?.held) asksToDrop.value = { keep }
  else void recount(keep)
}

async function dropAndCount(): Promise<void> {
  const { keep } = asksToDrop.value ?? { keep: false }
  asksToDrop.value = undefined
  await recount(keep)
}

const notSaved = ref<string>()
let saving = false

async function save(): Promise<void> {
  if (saving) return
  saving = true
  justSaved.value = heldNow.value
  const { done, why } = await saveHeld()
  notSaved.value = why
  saving = false
  if (!done) {
    justSaved.value = undefined
    return
  }
  await again()
}

/** The year's report was read once the held one was saved, and takes its place. */
async function replaced(): Promise<void> {
  justSaved.value = undefined
  told.value = msg('held-saved')
  await nextTick()
  heading.value?.focus()
}

async function recount(keep: boolean): Promise<void> {
  if (starting) return
  starting = true
  notStarted.value = undefined
  try {
    await checkAndCount(keep)
  } finally {
    starting = false
  }
}

async function checkAndCount(keep: boolean): Promise<void> {
  const of = year.value
  if (of === undefined) return
  if (props.project.cannotCount !== null) return leadToCheck()
  // Once more when a newer check took the place of this one.
  while (!(await checkFiles())) {
    if (gone.value || year.value !== of) return
  }
  if (year.value !== of) return
  if (checkRefused.value !== undefined || checked.value?.problems.length) return leadToCheck()
  // With the history files, as the first screen offers, when the report cannot tell.
  const history = report.value?.historyAllowed ?? true
  const why = await start(of, keep, history, targetsAgain())
  // Without an answer the count known here is still an earlier one.
  if (why === undefined && !gone.value) startedHere.value = run.value?.startedAt
  // When one runs already, it is shown instead.
  if (!going.value && year.value === of) notStarted.value = why
  await nextTick()
  // The button went.
  if (going.value) progress.value?.focus()
}

async function stopCount(): Promise<void> {
  await stop()
  await nextTick()
  if (document.activeElement === document.body) heading.value?.focus()
}

function lookWhenSeen(): void {
  // The first screen, which is always there, reads the project and the count again.
  if (document.visibilityState === 'visible') void again()
}

watch(year, () => {
  notStarted.value = undefined
  justSaved.value = undefined
})
watch(
  [saved, refused],
  () => {
    if (!saving && justSaved.value) void replaced()
  },
  { flush: 'sync' }
)
watch(gone, (isGone) => {
  if (!isGone && justSaved.value) void again()
})
watch([year, held, () => live.value === undefined], () => {
  showsSaved.value = false
  notSaved.value = undefined
})
watch(
  () => run.value?.waits,
  (waits) => {
    if (waits) told.value = msg('run-waits')
  }
)
watch(
  [() => run.value?.state, () => run.value?.startedAt],
  async ([state], [before]) => {
    if (!run.value || before === undefined) return
    // An end that is an error is told by its own message.
    told.value = endOf(run.value)?.type === 'error' ? '' : runText(run.value)
    if (state !== 'ended') return
    await again()
    await nextTick()
    // The progress went, and perhaps the focus with it.
    if (document.activeElement === document.body) heading.value?.focus()
  }
)

onMounted(() => document.addEventListener('visibilitychange', lookWhenSeen))
onBeforeUnmount(() => document.removeEventListener('visibilitychange', lookWhenSeen))

/** The reason in the bot's words, or that it had not begun. */
function notBegun({ why }: NotCountedData): string | undefined {
  return why === null ? msg('activity-not-begun') : undefined
}
</script>

<template>
  <div class="results">
    <p class="page__unseen" role="status">{{ told }}</p>

    <template v-if="year === undefined">
      <p>{{ msg('nothing-to-show') }}</p>
      <p><a class="page__link" href="#check">{{ msg('to-check') }}</a></p>
    </template>
    <template v-else>
      <year-select />
      <run-progress v-if="shownRun" ref="progress" :run="shownRun" @stop="stopCount" @told="told = $event" />
      <h2 ref="heading" class="results__year" tabindex="-1">{{ msg('results-of', year) }}</h2>
      <project-links />

      <held-report
        v-if="held && !gone"
        :key="run?.startedAt ?? ''"
        :held="held"
        :has-saved="!missing"
        :shows-saved="showsSaved"
        :is-saved="heldNow === undefined"
        :problem="notSaved"
        @toggle="showsSaved = !showsSaved"
        @missing="recountAsked(true)"
        @save="save"
      />

      <live-report
        v-if="live && !gone"
        :report="live.report.report!"
        :has-saved="saved !== undefined"
        :shows-saved="showsSaved"
        @toggle="showsSaved = !showsSaved"
      />

      <p v-if="missing && comesSoon">{{ msg('report-loading') }}</p>
      <template v-else-if="missing && !showsHeld && !showsLive">
        <p>{{ msg('no-report', year) }}</p>
        <p>
          <a class="page__link" href="#check" @click="keepYear">{{ msg('to-check') }}</a>
        </p>
      </template>
      <cdx-message
        v-else-if="refused !== undefined && !showsHeld && !showsLive"
        type="error"
      >
        <with-reason message="report-not-read" :why="refused" />
      </cdx-message>
      <p v-else-if="!view && !gone">{{ msg('report-loading') }}</p>

      <cdx-message v-if="notStarted !== undefined" type="error" class="results__notice">
        <with-reason message="count-not-started" :why="notStarted" />
      </cdx-message>
    </template>

    <template v-if="view">
      <bot-messages v-if="saidHere.length" :messages="saidHere" />
      <cdx-message
        v-for="notice in notices"
        :key="notice.name"
        :type="notice.type"
        class="results__notice"
      >
        <p>{{ notice.text }}</p>
        <p v-if="notice.name === recountAt && !going && !gone">
          <cdx-button @click="recountAsked(false)">{{ msg('recount') }}</cdx-button>
        </p>
        <p v-if="notice.name === 'partial' && !going && !gone">
          <cdx-button @click="recountAsked(true)">{{ msg('count-missing') }}</cdx-button>
        </p>
      </cdx-message>

      <template v-if="report">
        <ul class="results__about">
          <li v-if="!showsLive">{{ msg('counted-on', instantText(report.countedOn, zone), zone) }}</li>
          <li v-if="report.oldestAnswer !== null && !showsLive">
            {{ msg('oldest-answer', instantText(report.oldestAnswer, zone)) }}
          </li>
          <li v-if="report.historyVersion !== null">
            {{ msg('history-version', report.historyVersion) }}
          </li>
        </ul>

        <template v-if="whole">
          <section v-if="whole.targets.length">
            <h3 :id="`${id}-targets`">
              {{
                targetsOf === undefined
                  ? msg('role-targets')
                  : msg('heading-targets-of', targetsOf, report.year)
              }}
            </h3>
            <p v-if="whole.day !== null">{{ msg('targets-day', whole.day, whole.days) }}</p>
            <!-- In that of another report nothing is open. -->
            <target-tree
              v-if="targetRows"
              :key="reportKey"
              :whole="targetRows.whole"
              :programmes="targetRows.programmes"
              :places="placesOf(whole)"
              :year="report.year"
              :of="targetsOf"
              :labelledby="`${id}-targets`"
              :live="showsLive"
            />
          </section>
          <p v-else>{{ msg('no-targets', report.year) }}</p>
          <section v-if="hasTotals && whole.people.length">
            <h3 :id="`${id}-people`">{{ msg('heading-people') }}</h3>
            <people-table :people="whole.people" :labelledby="`${id}-people`" />
            <p>{{ msg('people-means') }}</p>
          </section>
          <section v-if="hasTotals && whole.content.length">
            <h3 :id="`${id}-totals`">{{ msg('heading-totals') }}</h3>
            <totals-table :figures="whole.content" :labelledby="`${id}-totals`" />
          </section>
          <section v-if="hasTotals && whole.programmes.length">
            <h3 :id="`${id}-programmes`">{{ msg('role-programmes') }}</h3>
            <programme-table
              :programmes="whole.programmes"
              :labelledby="`${id}-programmes`"
            />
            <p>{{ msg('programmes-mean') }}</p>
          </section>
          <section v-if="hasTotals && whole.directions.length">
            <h3 :id="`${id}-directions`">{{ msg('role-directions') }}</h3>
            <direction-table
              :directions="whole.directions"
              :labelledby="`${id}-directions`"
            />
          </section>
          <section v-if="whole.notes.length">
            <h3 :id="`${id}-notes`">{{ msg('heading-notes') }}</h3>
            <!-- The bot writes these, unlike those of an activity, in the language of the report. -->
            <ul
              class="results__list"
              :lang="report.from.language ?? 'en'"
              :aria-labelledby="`${id}-notes`"
            >
              <li v-for="(note, index) in whole.notes" :key="index"><note-text :note="note" /></li>
            </ul>
          </section>
        </template>

        <section v-if="report.activities.length">
          <h3 :id="`${id}-activities`">{{ msg('activities') }}</h3>
          <!-- In that of another report nothing is open. -->
          <activity-table
            :key="reportKey"
            :report="report"
            :no-people="noPeople"
            :labelledby="`${id}-activities`"
          />
          <p>{{ msg('empty-cell') }}</p>
        </section>
        <section v-if="pending.length">
          <h3 :id="`${id}-pending`">{{ msg('live-to-count') }}</h3>
          <ul class="results__list" :aria-labelledby="`${id}-pending`">
            <li v-for="one in pending" :key="one.id">{{ one.name }}: {{ one.far }}</li>
          </ul>
        </section>
        <section v-if="notCounted.length">
          <h3 :id="`${id}-not-counted`">{{ msg('activities-failed') }}</h3>
          <ul class="results__list" :aria-labelledby="`${id}-not-counted`">
            <li v-for="one in notCounted" :key="one.id">
              {{ one.name }}:{{ ' ' }}
              <template v-if="notBegun(one)">{{ notBegun(one) }}</template>
              <failure-reason v-else :why="one.why ?? ''" :failure="one.failure" />
            </li>
          </ul>
        </section>
        <section v-if="report.elsewhere.length">
          <h3 :id="`${id}-elsewhere`">{{ msg('heading-elsewhere') }}</h3>
          <ul class="results__list" :aria-labelledby="`${id}-elsewhere`">
            <li v-for="one in report.elsewhere" :key="one.id">
              {{ msg('elsewhere', one.name, one.year) }}
            </li>
          </ul>
        </section>
        <section v-if="report.comparisons.length">
          <h3 :id="`${id}-compared`">{{ msg('heading-compared') }}</h3>
          <comparison-table :report="report" :labelledby="`${id}-compared`" />
        </section>
        <section v-if="report.notFollowed.length">
          <h3 :id="`${id}-not-followed`">{{ msg('heading-not-followed') }}</h3>
          <ul class="results__list" :aria-labelledby="`${id}-not-followed`">
            <li v-for="one in report.notFollowed" :key="one.id">
              {{ one.name }}:{{ ' ' }}
              <failure-reason :why="one.why ?? ''" :failure="one.failure" />
            </li>
          </ul>
        </section>
        <p v-if="showsLive">{{ msg('live-later') }}</p>
        <cdx-accordion v-if="report.rules.length" class="results__rules" heading-level="h3">
          <template #title>{{ msg('heading-rules') }}</template>
          <rules-table :report="report" />
        </cdx-accordion>
      </template>

      <div v-if="files.length" role="region" :aria-labelledby="`${id}-files`">
        <h3 :id="`${id}-files`">{{ msg('heading-files') }}</h3>
        <copy-report
          v-if="report && view.files.includes('report.wiki')"
          :key="reportKey"
          :year="year!"
          :completeness="report.completeness"
        />
        <ul class="results__list">
          <li v-for="file in files" :key="file.name">
            <a class="page__link" :href="file.address" :download="file.name">{{ file.name }}</a
            >: {{ file.about }}
          </li>
        </ul>
      </div>
    </template>
    <drop-held-dialog
      v-if="asksToDrop"
      :year="run?.year ?? ''"
      @confirm="dropAndCount"
      @close="asksToDrop = undefined"
    />
  </div>
</template>

<style scoped>
.results {
  padding-top: 1rem;
  overflow-wrap: anywhere;
}

.results__year {
  margin: 1.5rem 0 0.5rem;
  font-size: var(--font-size-x-large);
}

.results h3 {
  margin: 1.5rem 0 0.5rem;
  font-size: var(--font-size-large);
}

.results__list {
  margin: 0.5rem 0;
  padding-inline-start: 1.25rem;
}

.results__about {
  margin: 0.5rem 0;
  padding: 0;
  color: var(--color-subtle);
  list-style: none;
}

.results__notice {
  margin: 0.75rem 0;
}

.results__rules {
  margin-top: 1.5rem;
}
</style>
