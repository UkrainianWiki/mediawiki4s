<script setup lang="ts">
import { CdxButton, CdxCheckbox, CdxIcon, CdxMessage } from '@wikimedia/codex'
import { cdxIconCheck, cdxIconSubtract } from '@wikimedia/codex-icons'
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onBeforeUpdate,
  onMounted,
  onUpdated,
  ref,
  useId,
  useTemplateRef,
  watch
} from 'vue'

import type { ProblemView, ProjectView, Role } from '../api/types'
import { msg, type MessageKey } from '../i18n/messages'
import DropHeldDialog from '../parts/DropHeldDialog.vue'
import NamesDialog from '../parts/NamesDialog.vue'
import ProblemTable from '../parts/ProblemTable.vue'
import RestoreDecisions from '../parts/RestoreDecisions.vue'
import RunProgress from '../parts/RunProgress.vue'
import { endOf, runText, stageText } from '../parts/runTexts'
import SettingsDialog from '../parts/SettingsDialog.vue'
import TargetsChoice from '../parts/TargetsChoice.vue'
import WithReason from '../parts/WithReason.vue'
import YearSelect from '../parts/YearSelect.vue'
import { useCheck } from '../state/useCheck'
import { useDecisions } from '../state/useDecisions'
import { useProject } from '../state/useProject'
import { isGoing, useRun } from '../state/useRun'

const props = defineProps<{ project: ProjectView }>()

const registerColumns =
  'https://github.com/UkrainianWiki/mediawiki4s/blob/main/bots/metrics/README.md#the-register'

const roleTexts: Record<Role, MessageKey> = {
  register: 'role-register',
  programmes: 'role-programmes',
  directions: 'role-directions',
  targets: 'role-targets',
  rules: 'role-rules',
  'not-people': 'role-not-people'
}

const { year, reload, pick } = useProject()
const { run, start, stop, refresh, gone } = useRun()
const { checked, refused, again } = useCheck()
const { settled } = useDecisions()

const id = useId()
const problemsHeading = useTemplateRef('problemsHeading')
const progress = useTemplateRef('progress')
const checkButton = useTemplateRef('checkButton')
const countButton = useTemplateRef('countButton')

const keep = ref(false)
const history = ref(true)
/** The other years whose targets a person chose, by the year to be counted. */
const chosenTargets = ref(new Map<number, number>())
/** That of the year shown, while the file has it. */
const targetsOf = computed({
  get: () => (year.value === undefined ? undefined : chosenTargets.value.get(year.value)) ?? null,
  set: (of) => {
    if (year.value === undefined) return
    if (of === null) chosenTargets.value.delete(year.value)
    else chosenTargets.value.set(year.value, of)
  }
})
const notStarted = ref<string>()
let starting = false
const names = ref<string>()
const settingsOpen = ref(false)
/** What a screen reader is told of a change; nothing of what was so when the page was opened. */
const told = ref('')

const hasRegister = computed(() =>
  props.project.files.some((file) => file.role === 'register' && file.there)
)
const going = computed(() => isGoing(run.value))

const checkText = computed(() => {
  if (!checked.value) return ''
  const { length } = checked.value.problems
  return length ? msg('problems-found', length) : msg('no-problems')
})

/** The problems of each file, in the order in which the bot tells them. */
const byFile = computed(() => {
  const files = new Map<string, [ProblemView, ...ProblemView[]]>()
  for (const problem of checked.value?.problems ?? []) {
    const key = `${problem.role}/${problem.file}`
    const others = files.get(key)
    if (others) others.push(problem)
    else files.set(key, [problem])
  }
  return [...files].map(([key, problems]) => {
    const { role, file, folder } = problems[0]
    return {
      key,
      file,
      problems,
      table: checked.value?.tables[role],
      folder: folder ?? undefined
    }
  })
})

/** Which files are not used, and which must be there too. */
const notUsedText = computed(() => {
  const notUsed = checked.value?.notUsed
  if (!notUsed) return ''
  const { files, missing } = notUsed
  return msg('files-not-used', listed(files), files.length, listed(missing))
})

/** One name, or two. */
function listed([one, other]: string[]): string {
  return other === undefined ? (one ?? '') : msg('two-files', one ?? '', other)
}

/** Why no count can be started now. */
const countOff = computed<MessageKey | undefined>(() => {
  if (going.value) return 'count-off-running'
  if (refused.value !== undefined) return 'count-off-refused'
  if (!checked.value) return 'count-off-checking'
  return checked.value.problems.length ? 'count-off-problems' : undefined
})

const shownRun = computed(() =>
  run.value?.state === 'idle' || (going.value && gone.value) ? undefined : run.value
)

/** Checks the files; gives whether this check is the one that is shown. */
function checkFiles(): Promise<boolean> {
  notStarted.value = undefined
  return again()
}

/** Reads the project and checks its files again. */
async function look(): Promise<boolean> {
  await reload()
  return checkFiles()
}

/** The same when a person asks for it, who is then led to the problems. */
async function checkAgain(): Promise<void> {
  // So that the same result is told again.
  told.value = ''
  if (!(await look())) return
  told.value = checkText.value
  await nextTick()
  problemsHeading.value?.focus()
}

/** Whether a person is asked before the count, as it drops a report that is not saved. */
const asksToDrop = ref(false)

function countAsked(): void {
  if (run.value?.held) asksToDrop.value = true
  else void count()
}

async function dropAndCount(): Promise<void> {
  asksToDrop.value = false
  // The dialog gives the focus back to the button first.
  await nextTick()
  await count()
}

async function count(): Promise<void> {
  const of = year.value
  if (of === undefined || starting) return
  starting = true
  notStarted.value = undefined
  const targets = targetsOf.value ?? undefined
  // What was said on the third screen belongs to the count, or a person sees first why not.
  const isSettled = await settled(of)
  const why = isSettled ? await start(of, keep.value, history.value, targets) : undefined
  starting = false
  if (!isSettled) {
    pick(of)
    location.hash = '#decisions'
    return
  }
  // When one runs already, it is shown instead.
  if (!going.value) notStarted.value = why
  if (gone.value) await keepFocus()
}

async function stopCount(): Promise<void> {
  await stop()
  if (gone.value) await keepFocus()
}

async function closeNames(): Promise<void> {
  names.value = undefined
  // The dialog gives the focus back, but not to a button that went.
  await keepFocus()
}

/** The table that was kept aside is in its place, and may have problems of its own. */
async function restored(): Promise<void> {
  if (!(await checkFiles())) return
  await keepFocus()
  told.value = [msg('decisions-restored'), checkText.value].join(' ')
}

/** Leads the focus of a button that went, as the bot was gone, to where the next step is. */
async function keepFocus(): Promise<void> {
  await nextTick()
  if (document.activeElement === document.body) checkButton.value?.$el.focus()
}

async function settingsSaved(): Promise<void> {
  settingsOpen.value = false
  await checkFiles()
}

function lookWhenSeen(): void {
  if (document.visibilityState !== 'visible') return
  void look()
  void refresh()
}

watch(year, () => void checkFiles(), { immediate: true })
watch(checked, (found) => {
  const chosen = targetsOf.value
  if (found && chosen !== null && !found.targetYears.includes(chosen)) targetsOf.value = null
})
watch(gone, (isGone) => {
  // The year may have been changed while no bot was there to check it.
  if (!isGone && !checked.value && refused.value === undefined) void checkFiles()
})
watch(going, (isNow) => {
  if (isNow) notStarted.value = undefined
})
watch(checkText, (text) => {
  if (text) told.value = text
})
watch(
  () => run.value?.waits,
  (waits) => {
    if (waits) told.value = msg('run-waits')
  }
)
watch(
  // One count may end, and another begin and end, between two answers.
  [() => run.value?.state, () => run.value?.startedAt, () => run.value?.progress?.stage],
  ([state, startedAt], [before, startedBefore]) => {
    if (!run.value || before === undefined) return
    if (state === before && startedAt === startedBefore) {
      // Only another step; how far it is would be told each second.
      if (run.value.progress) told.value = stageText(run.value.progress)
      return
    }
    // An end that is an error is told by its own message.
    told.value = endOf(run.value)?.type === 'error' ? '' : runText(run.value)
    // There may be a report now, or problems for which the count was refused.
    if (state === 'ended') void look()
  }
)

/** Whether the button to count had the focus before the last change, which may have turned it off. */
let countHadFocus = false
onBeforeUpdate(() => {
  const button = countButton.value?.$el
  countHadFocus = button !== undefined && button === document.activeElement
})
onUpdated(() => {
  if (countHadFocus && going.value) progress.value?.focus()
})

onMounted(() => document.addEventListener('visibilitychange', lookWhenSeen))
onBeforeUnmount(() => document.removeEventListener('visibilitychange', lookWhenSeen))
</script>

<template>
  <div class="check">
    <p class="page__unseen" role="status">{{ told }}</p>

    <cdx-message v-if="project.settingsProblem" type="error" class="check__message">
      {{ msg('settings-problem') }}
    </cdx-message>

    <section :aria-labelledby="`${id}-files`">
      <div class="check__line">
        <h2 :id="`${id}-files`" class="check__heading">{{ msg('files') }}</h2>
        <cdx-button class="check__settings" @click="settingsOpen = true">
          {{ msg('settings') }}
        </cdx-button>
      </div>
      <ul class="check__files" :aria-labelledby="`${id}-files`">
        <li v-for="file in project.files" :key="file.role" class="check__file">
          <cdx-icon
            :icon="file.there ? cdxIconCheck : cdxIconSubtract"
            size="small"
            class="check__file-icon"
          />
          <span>
            {{ msg(roleTexts[file.role]) }}
            <span class="check__file-name">{{ file.file }}</span>
            <span class="page__unseen">{{ ' ' + msg(file.there ? 'there' : 'not-there') }}</span>
          </span>
        </li>
      </ul>
    </section>

    <cdx-message v-if="!project.years.length" class="check__message">
      <p>{{ hasRegister ? msg('no-activities') : msg('no-register', project.name) }}</p>
      <p>
        <a class="page__link" :href="registerColumns" target="_blank" rel="noreferrer noopener">{{
          msg('register-columns')
        }}</a>
      </p>
    </cdx-message>

    <div class="check__line check__line--year">
      <year-select v-if="project.years.length" />
      <cdx-button ref="checkButton" @click="checkAgain">{{ msg('check-again') }}</cdx-button>
    </div>

    <template v-if="project.years.length">
      <section v-if="checked && !gone" :aria-labelledby="`${id}-problems`">
        <template v-if="byFile.length">
          <h2
            :id="`${id}-problems`"
            ref="problemsHeading"
            class="check__heading"
            tabindex="-1"
          >
            {{ checkText }}
          </h2>
          <problem-table
            v-for="one in byFile"
            :key="one.key"
            :file="one.file"
            :problems="one.problems"
            :table="one.table"
            :folder="one.folder"
            @names="names = $event"
          />
        </template>
        <cdx-message v-else :id="`${id}-problems`" type="success" inline aria-live="off">
          {{ checkText }}
        </cdx-message>
        <cdx-message v-if="notUsedText" type="warning" class="check__message">
          {{ notUsedText }}
        </cdx-message>
        <restore-decisions v-if="checked.keptAside" :year="checked.year" :restored="restored" />
      </section>
      <!-- The one reason that is told above already. -->
      <cdx-message
        v-if="refused !== undefined && refused !== project.settingsProblem && !gone"
        type="error"
        class="check__message"
      >
        <with-reason message="check-refused" :why="refused" />
      </cdx-message>

      <section v-if="project.cannotCount !== null" class="check__count">
        <cdx-message>
          <p>{{ msg('no-contact') }}</p>
          <p>{{ msg('no-contact-unix') }}</p>
          <pre class="check__command">export MEDIAWIKI4S_USER_AGENT="{{
            msg('no-contact-example')
          }}"</pre>
          <p>{{ msg('no-contact-windows') }}</p>
          <pre class="check__command">$env:MEDIAWIKI4S_USER_AGENT = "{{
            msg('no-contact-example')
          }}"</pre>
        </cdx-message>
      </section>
      <section v-else-if="!gone" class="check__count">
        <cdx-checkbox v-model="keep">
          {{ msg('use-kept') }}
          <template #description>{{ msg('use-kept-help') }}</template>
        </cdx-checkbox>
        <cdx-checkbox v-model="history">
          {{ msg('use-history') }}
          <template #description>{{
            msg(project.fromFolder ? 'use-history-help-folder' : 'use-history-help')
          }}</template>
        </cdx-checkbox>
        <targets-choice
          v-if="year !== undefined && checked?.targetYears.length"
          v-model="targetsOf"
          class="check__targets"
          :year="year"
          :years="checked.targetYears"
        />
        <div class="check__line">
          <cdx-button
            ref="countButton"
            action="progressive"
            weight="primary"
            :disabled="countOff !== undefined"
            :aria-describedby="countOff && `${id}-off`"
            @click="countAsked"
          >
            {{ msg('count-year', year ?? '') }}
          </cdx-button>
          <span v-if="countOff" :id="`${id}-off`">{{ msg(countOff) }}</span>
        </div>
        <cdx-message v-if="notStarted !== undefined" type="error" class="check__message">
          <with-reason message="count-not-started" :why="notStarted" />
        </cdx-message>
      </section>
    </template>

    <run-progress v-if="shownRun" ref="progress" :run="shownRun" @stop="stopCount" @told="told = $event" />

    <settings-dialog
      v-if="settingsOpen"
      :project="project"
      @close="settingsOpen = false"
      @saved="settingsSaved"
    />
    <drop-held-dialog
      v-if="asksToDrop"
      :year="run?.year ?? ''"
      @confirm="dropAndCount"
      @close="asksToDrop = false"
    />
    <names-dialog v-if="names !== undefined" :file="names" @close="closeNames" />
  </div>
</template>

<style scoped>
.check {
  padding-top: 1rem;
}

.check__heading {
  margin: 0;
  font-size: var(--font-size-large);
}

.check__message {
  margin: 1rem 0;
}

.check__line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem 1rem;
}

.check__line--year {
  align-items: flex-end;
  margin: 1rem 0;
}

.check__settings {
  margin-inline-start: auto;
}

.check__files {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 1.5rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}

.check__file {
  display: flex;
  gap: 0.375rem;
}

.check__file-icon {
  flex: none;
  /* The height of a line, so that it stands at the first one. */
  height: 1lh;
}

.check__file-name {
  color: var(--color-subtle);
}

.check__count {
  margin-top: 1.5rem;
}

.check__targets {
  margin: 1rem 0 0;
}

.check__count .check__line {
  margin-top: 1rem;
}

.check__command {
  margin: 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
