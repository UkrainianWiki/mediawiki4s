<script setup lang="ts">
import { CdxMessage, CdxSelect, CdxTab, CdxTabs } from '@wikimedia/codex'
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  provide,
  ref,
  useTemplateRef,
  watch,
  watchEffect
} from 'vue'

import { percentText } from './i18n/formats'
import { language, languages, msg, setLanguage } from './i18n/messages'
import WithReason from './parts/WithReason.vue'
import CheckScreen from './screens/CheckScreen.vue'
import ResultsScreen from './screens/ResultsScreen.vue'
import { botKey, newBot } from './state/bot'
import { checkKey, newCheck } from './state/useCheck'
import { newProject, projectKey } from './state/useProject'
import { isGoing, newRun, runKey } from './state/useRun'
import { setTheme, theme, themes } from './theme'

const tabs = ['check', 'results'] as const
type Tab = (typeof tabs)[number]

const bot = newBot()
const tab = ref(tabOfAddress())
const runState = newRun(bot)
const projectState = newProject(bot, {
  isResults: computed(() => tab.value === 'results'),
  run: runState.run
})
provide(botKey, bot)
provide(projectKey, projectState)
provide(runKey, runState)
provide(checkKey, newCheck(bot, projectState.year))

const { gone } = bot
const { project, problem } = projectState
const tabList = useTemplateRef('tabList')

// Each name is marked as in its own language, for a screen reader to read it so.
const languageItems = languages.map((item) => ({ ...item, language: { label: item.value } }))

const themeItems = computed(() =>
  themes.map((value) => ({ value, label: msg(`theme-${value}`) }))
)

/** The tab that the address's hash names, else the first. */
function tabOfAddress(): Tab {
  const named = location.hash.slice(1)
  return tabs.find((name) => name === named) ?? tabs[0]
}

function followAddress(): void {
  tab.value = tabOfAddress()
}

function open(name: string): void {
  location.hash = name
  followAddress()
}

// A link in one tab may lead to the other, and goes with its own.
watch(
  tab,
  async () => {
    await nextTick()
    const left = document.activeElement?.closest('[aria-hidden=true]')
    if (!left && document.activeElement !== document.body) return
    const list = tabList.value?.$el as HTMLElement | undefined
    list?.querySelector<HTMLElement>('[role=tab][aria-selected=true]')?.focus()
  },
  { flush: 'post' }
)

watchEffect(() => {
  const name = project.value?.name ?? msg('page-title')
  const run = runState.run.value
  // So that a count can be followed from another tab of the browser.
  const progress = isGoing(run) && !gone.value ? run?.progress : undefined
  document.title = progress ? `${percentText(progress.percent)} · ${name}` : name
})

onMounted(() => {
  window.addEventListener('hashchange', followAddress)
  void projectState.reload()
  void runState.refresh()
})
onBeforeUnmount(() => window.removeEventListener('hashchange', followAddress))
</script>

<template>
  <div class="page">
    <header class="page__header">
      <h1 class="page__name">{{ project?.name ?? msg('page-title') }}</h1>
      <div class="page__choices">
        <cdx-select
          :selected="language"
          :menu-items="languageItems"
          :aria-label="msg('page-language')"
          @update:selected="setLanguage"
        />
        <cdx-select
          :selected="theme"
          :menu-items="themeItems"
          :aria-label="msg('page-theme')"
          @update:selected="setTheme"
        />
      </div>
    </header>
    <cdx-message v-if="gone" type="error" class="page__failure">{{ msg('bot-gone') }}</cdx-message>
    <cdx-message v-else-if="problem !== undefined" type="error" class="page__failure">
      <with-reason message="project-not-opened" :why="problem" />
    </cdx-message>
    <main>
      <cdx-tabs ref="tabList" :active="tab" @update:active="open">
        <cdx-tab name="check" :label="msg('tab-check')">
          <check-screen v-if="project" :project="project" />
        </cdx-tab>
        <cdx-tab name="results" :label="msg('tab-results')">
          <results-screen v-if="project && tab === 'results'" :project="project" />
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
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem 1rem;
  margin-bottom: 1rem;
}

.page__choices {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.page__name {
  margin: 0;
  font-size: var(--font-size-x-large);
  line-height: var(--line-height-x-large);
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
