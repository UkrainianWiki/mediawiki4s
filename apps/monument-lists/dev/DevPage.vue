<script setup lang="ts">
import { computed, ref } from 'vue'

import { configFor } from '../config/lists.ts'
import { memoryWiki } from '../editor/testing/memory.ts'
import ListEditor from '../editor/ui/ListEditor.vue'
import { clash } from './clashes.ts'
import { holdings, ordersPage, herePhoto, photoPages } from './holdings.ts'
import { answering, mistaken, outcomes, type Outcome } from './outcomes.ts'
import { pages } from './pages.ts'

const props = defineProps<{ page: string; language: string; theme: string; save: Outcome }>()

// The tool has no page and the wiki no tag yet; made up here to see them.
const config = {
  ...configFor('uk.wikipedia.org', ['ВЛП-рядок'])!,
  summaryLink: '([[Вікіпедія:Редактор списків пам\u2019яток]])',
  changeTag: 'monument-lists-editor'
}
const shown = pages[props.page] ?? pages.small!
const wiki = memoryWiki(
  Object.fromEntries([...Object.values(pages), ordersPage]
      .map(p => [p.title, p.text])
      .concat([[herePhoto, photoPages['File:Будинок 8.jpg']!]])
  ),
  holdings
)
/** Commons has pages of its own; the files that the lists name are there and here. */
const commons = memoryWiki(photoPages, holdings)
const answers = answering(wiki, props.save, shown.title)
if (props.page === 'clashes' || props.page === 'lost' || props.page === 'beside') {
  clash(wiki, props.page)
}
// One item that Wikidata never answers about, to see that.
const wikidata = {
  ...wiki,
  get: (params: Parameters<typeof wiki.get>[0]) =>
    params.ids === 'Q99999909' ? Promise.reject(new Error('offline')) : wiki.get(params)
}
const address = (page: string, params: Record<string, string> = {}): string =>
  `https://${config.wiki}/w/index.php?${new URLSearchParams({ title: page, ...params })}`
const apis = { list: answers, commons, wikidata, signed: commons }
/** What the editor told as it was closed. */
const told = ref<string>()

/** The editor is made anew when it is opened again. */
const opening = ref(0)
const closed = ref(false)

function otherEdits(): void {
  wiki.change(shown.title, text =>
    text.replace('Зимова церква', 'Літня церква').replace('Соборна площа, 3', 'Соборна площа, 5')
  )
  opening.value += 1
}

const choices = computed(() => [
  { name: 'page', value: props.page, values: Object.keys(pages) },
  { name: 'lang', value: props.language, values: ['uk', 'en'] },
  { name: 'theme', value: props.theme, values: ['light', 'dark'] },
  { name: 'save', value: props.save, values: outcomes }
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
      :address="address"
      :text-maker="save === 'guard refuses' ? mistaken : undefined"
      @close="(note?: string) => ((closed = true), (told = note))"
    />
    <p v-else-if="told">{{ told }}</p>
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
