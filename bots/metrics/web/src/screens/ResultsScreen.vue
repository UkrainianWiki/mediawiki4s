<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  shallowRef,
  useTemplateRef,
  watch
} from 'vue'

import type { HeldReportView, ProjectView, Role, RunView } from '../api/types'
import { instantText, knownZone, listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import BotMessages from '../parts/BotMessages.vue'
import DropHeldDialog from '../parts/DropHeldDialog.vue'
import HeldReport from '../parts/HeldReport.vue'
import LiveReport from '../parts/LiveReport.vue'
import ProjectLinks from '../parts/ProjectLinks.vue'
import { inputTexts, partialMeans, partialText } from '../parts/reportTexts'
import ResultsTabs from '../parts/ResultsTabs.vue'
import RunProgress from '../parts/RunProgress.vue'
import { endOf, pendingText, runText } from '../parts/runTexts'
import type { PendingActivity, SoFar } from '../parts/targetRows'
import WithReason from '../parts/WithReason.vue'
import YearSelect from '../parts/YearSelect.vue'
import { useCheck } from '../state/useCheck'
import { useHeld } from '../state/useHeld'
import { useLive } from '../state/useLive'
import { useProject } from '../state/useProject'
import { useReport } from '../state/useReport'
import { isGoing, useRun } from '../state/useRun'
import { useTree } from '../state/useTree'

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

const { year, pick } = useProject()
const { run, start, stop, saveHeld, gone } = useRun()
const { checked, refused: checkRefused, again: checkFiles } = useCheck()
const { view: saved, missing, refused, again } = useReport(year)
const { view: heldNow, refused: heldRefused } = useHeld(year)
const live = useLive(year)
/** The held report once it is saved, until the year's report is read again. */
const justSaved = shallowRef<HeldReportView>()
const held = computed(() => heldNow.value ?? justSaved.value)

const progress = useTemplateRef('progress')
const heading = useTemplateRef('heading')

const notStarted = ref<string>()
/** When the last count that was started here began. */
const startedHere = ref<string | null>()
let starting = false
/** What is open in the tree, also while another report takes the place of the one shown. */
const tree = useTree()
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
/** Whether the first report of a count of this year is still to come, and not known to fail. */
const comesSoon = computed(() => {
  const { value } = run
  const isCounted = value?.state === 'counting' && value.year === year.value
  return isCounted && !live.value && !value.liveFailed
})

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
    return { id, name, programme: activity?.programme ?? null, far }
  })
})

/** What there is beside the figures of a report that lacks activities. */
const soFar = computed<SoFar | undefined>(() =>
  showsLive.value || isPartial.value
    ? {
        certain: view.value?.certain ?? [],
        pending: pending.value,
        order: showsLive.value ? (run.value?.activities.map(({ id }) => id) ?? []) : []
      }
    : undefined
)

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
const noPeople = computed(() => (showsHeld.value ? 'people-once-saved' : undefined))

/** What the report lacks since a person left it out. */
const lacks = computed(() => view.value?.lacks ?? undefined)
const isPartial = computed(() => lacks.value?.partial === true)
/** Whether something failed, so that the report may lack more than what a person skipped. */
const hasFailed = computed(() => !isPartial.value || lacks.value?.failed === true)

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
  if (isPartial.value && lacks.value && !showsHeld.value) {
    add('partial', 'warning', `${partialText(lacks.value)}. ${partialMeans(lacks.value)}`)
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

/** One file, or two. */
function filesText(found: ProjectView['files']): string {
  const [one, other] = found.map(({ file }) => file)
  return other === undefined ? (one ?? '') : msg('two-files', one ?? '', other)
}

/** The first screen is to be of this year too when a link here leads there. */
function keepYear(): void {
  pick(year.value)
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
  saving = false
  if (!done) {
    justSaved.value = undefined
    // Another window may have saved it, or the bot holds it no more.
    if (!run.value?.held) await again()
    await nextTick()
    notSaved.value = why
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
watch(
  () => run.value?.held == null,
  (isNone) => {
    // It may have been saved in another window, or by a request whose answer was lost.
    if (isNone && !saving && !going.value) void again()
  },
  { flush: 'sync' }
)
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
      <run-progress v-if="shownRun" ref="progress" :run="shownRun" short @stop="stopCount" @told="told = $event" />
      <h2 ref="heading" class="results__year" tabindex="-1">{{ msg('results-of', year) }}</h2>
      <project-links />

      <held-report
        v-if="held && !gone"
        :key="run?.startedAt ?? ''"
        :held="held"
        :has-saved="!missing"
        :shows-saved="showsSaved"
        :is-saved="heldNow === undefined"
        @toggle="showsSaved = !showsSaved"
        @missing="recountAsked(true)"
        @save="save"
      />
      <cdx-message v-if="heldRefused !== undefined && !gone" type="error" class="results__notice">
        <with-reason message="held-not-read" :why="heldRefused" />
      </cdx-message>
      <cdx-message v-if="notSaved !== undefined" type="error" class="results__notice">
        <with-reason message="held-not-saved" :why="notSaved" />
      </cdx-message>

      <live-report
        v-if="live && !gone"
        :part="live.report.lacks!.part"
        :failed="run?.liveFailed === true"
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
          <template v-if="whole">
            <li v-if="targetsOf !== undefined">
              {{ msg('heading-targets-of', targetsOf, report.year) }}
            </li>
            <li v-if="!whole.targets.length">{{ msg('no-targets', report.year) }}</li>
            <li v-else-if="whole.day !== null">{{ msg('targets-day', whole.day, whole.days) }}</li>
          </template>
        </ul>
      </template>
      <results-tabs
        :year="year!"
        :report="report"
        :report-key="reportKey"
        :estimated="view.estimated"
        :files="view.files"
        :tree="tree"
        :so-far="soFar"
        :of="targetsOf"
        :no-people="noPeople"
        :live="showsLive"
        :zone="zone"
      />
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

.results__about {
  margin: 0.5rem 0;
  padding: 0;
  color: var(--color-subtle);
  list-style: none;
}

.results__notice {
  margin: 0.75rem 0;
}
</style>
