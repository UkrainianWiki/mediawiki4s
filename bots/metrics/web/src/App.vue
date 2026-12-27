<script setup lang="ts">
import { CdxButton, CdxMessage, CdxTab, CdxTabs } from '@wikimedia/codex'
import { computed, nextTick, onMounted, provide, useTemplateRef, watchEffect } from 'vue'

import { numberText, percentText } from './i18n/formats'
import { language, msg } from './i18n/messages'
import PageChoices from './parts/PageChoices.vue'
import WithReason from './parts/WithReason.vue'
import BudgetScreen from './screens/BudgetScreen.vue'
import CheckScreen from './screens/CheckScreen.vue'
import DecisionsScreen from './screens/DecisionsScreen.vue'
import ResultsScreen from './screens/ResultsScreen.vue'
import { useAddress } from './state/address'
import { botKey, newBot } from './state/bot'
import { budgetKey, newBudget } from './state/useBudget'
import { checkKey, newCheck } from './state/useCheck'
import { decisionsKey, newDecisions } from './state/useDecisions'
import { newProject, projectKey } from './state/useProject'
import { newPublished, publishedKey } from './state/usePublished'
import { isGoing, newRun, runKey } from './state/useRun'
import { focusTab, useTabFocus } from './state/useTabFocus'
import { useShownTab, useTabPanels } from './state/useTabPanels'

const tabs = ['check', 'results', 'budget', 'decisions'] as const
type Tab = (typeof tabs)[number]

const bot = newBot()
const { parts, go } = useAddress()
/** The tab that the address names, else the first. */
const tab = computed<Tab>(() => tabs.find((name) => name === parts.value[0]) ?? tabs[0])
const runState = newRun(bot)
const projectState = newProject(bot, {
  isResults: computed(() => tab.value !== 'check'),
  run: runState.run
})
provide(botKey, bot)
provide(projectKey, projectState)
provide(runKey, runState)
provide(checkKey, newCheck(bot, projectState.year))
provide(publishedKey, newPublished(bot, projectState.reportYear))
const budget = newBudget(bot, {
  year: projectState.reportYear,
  run: runState.run,
  refresh: runState.refresh,
  // The results link to its lines.
  isOpen: computed(() => tab.value === 'budget' || tab.value === 'results')
})
provide(budgetKey, budget)
const decisions = newDecisions(bot, {
  year: projectState.reportYear,
  run: runState.run,
  refresh: runState.refresh,
  isOpen: computed(() => tab.value === 'decisions')
})
provide(decisionsKey, decisions)

const { gone } = bot
const { project, problem, pick } = projectState
const { unsavedYears, dropYear } = decisions
const tabList = useTemplateRef('tabList')
const decisionsScreen = useTemplateRef('decisionsScreen')
/** With how many accounts wait for a decision, once that is known. */
const decisionsLabel = computed(() => {
  const { value } = decisions.undecided
  return value ? msg('tab-decisions-number', numberText(value)) : msg('tab-decisions')
})

/** The one that is open keeps the rest of its address. */
function open(name: string): void {
  if (name !== tab.value) go(name)
}

/** Leads to the decisions of `year`. The link goes, and only a change of the tab takes its focus. */
async function toDecisions(year: number): Promise<void> {
  pick(year)
  await nextTick()
  if (tab.value === 'decisions') decisionsScreen.value?.focusYear()
}

/** What came of a spreadsheet while another tab was open, with the year to look at. */
const budgetNews = computed(() => {
  if (tab.value === 'budget' || !budget.isNews.value) return undefined
  const { failed, from } = budget.asking.value ?? {}
  if (failed) return { message: 'budget-news-not-read', of: budget.asking.value!.asked.year, to: from! } as const
  const of = budget.reading.value?.asked.year
  if (of === undefined) return undefined
  const isKept = budget.reading.value?.notKept === undefined
  return { message: isKept ? 'budget-news-read' : 'budget-news-not-kept', of, to: of } as const
})

/** Whether the register still has `year`, so that its decisions can be opened. */
function hasYear(year: number): boolean {
  return project.value?.years.includes(year) ?? false
}

/** Gives up what was said for a year that can be opened no more. The button goes with it. */
async function drop(year: number): Promise<void> {
  dropYear(year)
  await nextTick()
  focusTab(tabList)
}

// A link in one tab may lead to the other, and goes with its own.
useTabFocus(tab, tabList)
const { toPanel } = useTabPanels(tabList, () => tabs, () => [decisionsLabel.value, language.value])
useShownTab(tabList, () => [tab.value, decisionsLabel.value].join('\n'))

watchEffect(() => {
  const name = project.value?.name ?? msg('page-title')
  const run = runState.run.value
  // So that a count can be followed from another tab of the browser.
  const progress = isGoing(run) && !gone.value ? run?.progress : undefined
  document.title = progress ? `${percentText(progress.percent)} · ${name}` : name
})

onMounted(() => {
  void projectState.reload()
  void runState.refresh()
})
</script>

<template>
  <div class="page">
    <header class="page__header">
      <h1 class="page__name">{{ project?.name ?? msg('page-title') }}</h1>
      <page-choices />
    </header>
    <cdx-message v-if="gone" type="error" class="page__failure">{{ msg('bot-gone') }}</cdx-message>
    <cdx-message v-else-if="problem !== undefined" type="error" class="page__failure">
      <with-reason message="project-not-opened" :why="problem" />
    </cdx-message>
    <cdx-message
      v-for="year in unsavedYears"
      :key="year"
      type="error"
      class="page__failure page__unsaved"
    >
      <template v-if="hasYear(year)">
        {{ msg('unsaved-year', year) }}{{ ' ' }}
        <a class="page__link" href="#decisions" @click="toDecisions(year)">{{ msg('to-decisions') }}</a>
      </template>
      <template v-else>
        <p>{{ msg('unsaved-year-gone', year) }}</p>
        <p><cdx-button @click="drop(year)">{{ msg('drop-mine') }}</cdx-button></p>
      </template>
    </cdx-message>
    <!-- It names nothing of the budget, since the results are shown to others. -->
    <cdx-message v-if="budgetNews" type="notice" class="page__failure">
      {{ msg(budgetNews.message, budgetNews.of) }}{{ ' ' }}
      <a class="page__link" href="#budget" @click="pick(budgetNews.to)">{{ msg('to-budget') }}</a>
    </cdx-message>
    <main>
      <cdx-tabs
        ref="tabList"
        :active="tab"
        @update:active="open"
        @keydown.down.capture="toPanel"
      >
        <cdx-tab name="check" :label="msg('tab-check')">
          <check-screen v-if="project" :project="project" />
        </cdx-tab>
        <cdx-tab name="results" :label="msg('tab-results')">
          <results-screen v-if="project && tab === 'results'" :project="project" />
        </cdx-tab>
        <cdx-tab name="budget" :label="msg('tab-budget')">
          <!-- It keeps what a person chose, opened and typed in it. -->
          <keep-alive>
            <budget-screen v-if="project && tab === 'budget'" :project="project" />
          </keep-alive>
        </cdx-tab>
        <cdx-tab name="decisions" :label="decisionsLabel">
          <!-- It keeps what a person chose, opened and typed in it. -->
          <keep-alive>
            <decisions-screen
              v-if="project && tab === 'decisions'"
              ref="decisionsScreen"
              :project="project"
            />
          </keep-alive>
        </cdx-tab>
      </cdx-tabs>
    </main>
    <footer class="page__footer">
      <a class="page__link" href="licences.txt" target="_blank" rel="noreferrer noopener">{{
        msg('licences')
      }}</a>
    </footer>
  </div>
</template>

<style>
/* Layout only, by Codex's tokens. Dark is in Codex's own sheet, see bundle/darkMode.ts. */
:root {
  color-scheme: light;
}

body {
  margin: 0;
  color: var(--color-base);
  background-color: var(--background-color-base);
  font-family: sans-serif;
  font-size: var(--font-size-medium);
  line-height: var(--line-height-medium);
}

.page {
  max-width: 75rem;
  margin: 0 auto;
  padding: 1rem;
}

.page__header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 1rem;
  margin-bottom: 1rem;
}

.page__name {
  margin: 0;
  font-size: var(--font-size-x-large);
  line-height: var(--line-height-x-large);
  /* A long name wraps in what the icons beside it leave. */
  overflow-wrap: anywhere;
}

.page__failure {
  margin-bottom: 1rem;
}

.page__footer {
  margin-top: 3rem;
  font-size: var(--font-size-small);
}

.page__link {
  color: var(--color-progressive);
}

/*
 * Codex takes a tab for hidden when the page is scrolled past it, and lays its arrows over the
 * tabs, so there are none while all tabs fit; see useShownTab.
 */
.cdx-tabs:not([data-overflows]) > .cdx-tabs__header > :is(
  .cdx-tabs__prev-scroller,
  .cdx-tabs__next-scroller
) {
  display: none;
}

/* For a screen reader only. */
.page__unseen {
  position: absolute;
  width: 1px;
  height: 1px;
  margin: -1px;
  overflow: hidden;
  clip-path: inset(50%);
  white-space: nowrap;
}
</style>
