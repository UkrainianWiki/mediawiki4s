<script setup lang="ts">
import { CdxMessage, CdxSelect, CdxTab, CdxTabs } from '@wikimedia/codex'
import {
  nextTick,
  onBeforeUnmount,
  onMounted,
  provide,
  ref,
  useTemplateRef,
  watch,
  watchEffect
} from 'vue'

import { language, languages, msg, setLanguage } from './i18n/messages'
import WithReason from './parts/WithReason.vue'
import CheckScreen from './screens/CheckScreen.vue'
import ResultsScreen from './screens/ResultsScreen.vue'
import { botKey, newBot } from './state/bot'
import { checkKey, newCheck } from './state/useCheck'
import { newProject, projectKey } from './state/useProject'
import { newRun, runKey } from './state/useRun'

const tabs = ['check', 'results'] as const
type Tab = (typeof tabs)[number]

const bot = newBot()
const projectState = newProject(bot)
const runState = newRun(bot)
provide(botKey, bot)
provide(projectKey, projectState)
provide(runKey, runState)
provide(checkKey, newCheck(bot, projectState.year))

const { gone } = bot
const { project, problem } = projectState
const tab = ref(tabOfAddress())
const tabList = useTemplateRef('tabList')

// Each name is marked as in its own language, for a screen reader to read it so.
const languageItems = languages.map((item) => ({ ...item, language: { label: item.value } }))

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
  document.title = project.value?.name ?? msg('page-title')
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
      <cdx-select
        :selected="language"
        :menu-items="languageItems"
        :aria-label="msg('page-language')"
        @update:selected="setLanguage"
      />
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
/* Layout only, by Codex's tokens, each with its value as Codex's own styles have them. */
body {
  margin: 0;
  color: var(--color-base, #202122);
  background-color: var(--background-color-base, #fff);
  font-family: sans-serif;
  font-size: var(--font-size-medium, 1rem);
  line-height: var(--line-height-medium, 1.625rem);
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

.page__name {
  margin: 0;
  font-size: var(--font-size-x-large, 1.25rem);
  line-height: var(--line-height-x-large, 1.875rem);
  overflow-wrap: anywhere;
}

.page__failure {
  margin-bottom: 1rem;
}

.page__footer {
  margin-top: 3rem;
  font-size: var(--font-size-small, 0.875rem);
}

.page__link {
  color: var(--color-progressive, #36c);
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
