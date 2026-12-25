<script setup lang="ts">
import { CdxMessage, CdxSelect, CdxTab, CdxTabs } from '@wikimedia/codex'
import { computed, onBeforeUnmount, onMounted, ref, watchEffect } from 'vue'

import { ApiFailure, getProject } from './api/client'
import type { ProjectView } from './api/types'
import { language, languages, msg, setLanguage } from './i18n/messages'

const tabs = ['check', 'results'] as const
type Tab = (typeof tabs)[number]

const project = ref<ProjectView>()
const failure = ref<ApiFailure>()
const tab = ref(tabOfAddress())

const failureText = computed(() => {
  if (!failure.value) return undefined
  return failure.value.kind === 'gone'
    ? msg('bot-gone')
    : msg('project-not-opened', failure.value.message)
})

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

async function load(): Promise<void> {
  try {
    project.value = await getProject()
  } catch (error) {
    if (!(error instanceof ApiFailure)) throw error
    failure.value = error
  }
}

watchEffect(() => {
  document.title = project.value?.name ?? msg('page-title')
})

onMounted(() => {
  window.addEventListener('hashchange', followAddress)
  void load()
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
    <cdx-message v-if="failureText" type="error">{{ failureText }}</cdx-message>
    <main>
      <cdx-tabs :active="tab" @update:active="open">
        <cdx-tab name="check" :label="msg('tab-check')" />
        <cdx-tab name="results" :label="msg('tab-results')">
          <p>{{ msg('results-not-shown') }}</p>
        </cdx-tab>
      </cdx-tabs>
    </main>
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
</style>
