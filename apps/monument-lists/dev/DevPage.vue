<script setup lang="ts">
import { computed, ref } from 'vue'

import { configFor } from '../config/lists.ts'
import { memoryWiki } from '../editor/testing/memory.ts'
import ListEditor from '../editor/ui/ListEditor.vue'
import { holdings, ordersPage } from './holdings.ts'
import { brokenSigns, pages } from './pages.ts'

const props = defineProps<{ page: string; language: string; theme: string }>()

const config = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!
const shown = pages[props.page] ?? pages.small!
const wiki = memoryWiki(
  Object.fromEntries([...Object.values(pages), ordersPage].map(p => [p.title, p.text])),
  holdings
)
const apis = { list: wiki, commons: wiki, wikidata: wiki }

/** The editor is made anew when it is opened again. */
const opening = ref(0)
const closed = ref(false)

/** Where a broken row would be mended by hand: nothing takes it yet. */
const mend = (key: number, wikitext: string): void => console.log('mend', key, wikitext)

function otherEdits(): void {
  wiki.change(shown.title, text =>
    text.replace('Зимова церква', 'Літня церква').replace('Соборна площа, 3', 'Соборна площа, 5')
  )
  opening.value += 1
}

const choices = computed(() => [
  { name: 'page', value: props.page, values: Object.keys(pages) },
  { name: 'lang', value: props.language, values: ['uk', 'en'] },
  { name: 'theme', value: props.theme, values: ['light', 'dark'] }
])

function choose(name: string, event: Event): void {
  const asked = new URLSearchParams(location.search)
  asked.set(name, (event.target as HTMLSelectElement).value)
  location.search = asked.toString()
}
</script>

<template>
  <nav class="dev">
    <label v-for="choice in choices" :key="choice.name">
      {{ choice.name }}
      <select :value="choice.value" @change="choose(choice.name, $event)">
        <option v-for="value in choice.values" :key="value">{{ value }}</option>
      </select>
    </label>
    <button v-if="page === 'changed'" type="button" @click="otherEdits">
      Somebody else edits, and the editor is opened again
    </button>
    <button v-if="closed" type="button" @click="closed = false">Open the editor</button>
  </nav>
  <main class="dev-main">
    <ListEditor
      v-if="!closed"
      :key="opening"
      :apis="apis"
      :config="config"
      :title="shown.title"
      :language="language"
      :signs-of="page === 'broken' ? brokenSigns : undefined"
      :mend="page === 'broken' ? mend : undefined"
      @close="closed = true"
    />
  </main>
</template>

<style>
body {
  margin: 0;
  color: var(--color-base);
  background-color: var(--background-color-base);
  font-family: sans-serif;
}

.dev {
  display: flex;
  flex-wrap: wrap;
  gap: 0.75rem;
  padding: 0.25rem 0.75rem;
  border-bottom: 1px dashed var(--border-color-base);
  font-size: 0.75rem;
}

.dev-main {
  padding: 0.75rem;
}
</style>
