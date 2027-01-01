<script setup lang="ts">
/**
 * A settlement, written as a link: what other rows of the page have is offered first, then the
 * wiki's articles that begin as typed. The wikitext can always be typed instead. An entry that is
 * shown stays in its place until the text changes, so that none moves from under the finger.
 */
import { CdxCombobox } from '@wikimedia/codex'
import { computed, onBeforeUnmount, ref } from 'vue'

import { places } from '../../wiki/lookups.ts'
import { useEditor } from '../context.ts'
import { plain } from '../../links.ts'
import { useUnhighlight } from '../menus.ts'

const props = defineProps<{
  modelValue: string
  field: string
  label: string
  /** The language of the wiki's text. */
  lang: string
  disabled?: boolean
}>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const { apis, rows } = useEditor()

/** The most entries of each of the two kinds. */
const most = 6
const pause = 200

/** What the other rows hold, the most frequent first. Counted when the input opens. */
const held = (() => {
  const counts = new Map<string, number>()
  for (const row of rows.value) {
    const value = row.values.get(props.field)
    if (value) counts.set(value, (counts.get(value) ?? 0) + 1)
  }
  return [...counts].sort(([, a], [, b]) => b - a).map(([value]) => value)
})()

const typed = ref('')
/** What is typed, without the brackets of a link and what follows its bar. */
const sought = computed(() =>
  typed.value.replace(/^\s*\[\[/, '').split(/[|\]]/)[0]!.trim().toLocaleLowerCase()
)

/** An article as a list writes a settlement: its title, and its name where that is shorter. */
function linkTo(title: string): string {
  const name = title.replace(/\s*\([^)]*\)$/, '').split(',')[0]!
  return name === title ? `[[${title}]]` : `[[${title}|${name}]]`
}

const found = ref<string[]>([])
let timer: ReturnType<typeof setTimeout> | undefined
let searches = 0
onBeforeUnmount(() => clearTimeout(timer))

const unhighlight = useUnhighlight('combobox')

function input(event: Event): void {
  unhighlight()
  typed.value = (event.target as HTMLInputElement).value
  // Those that still begin as typed stay; what the wiki answers comes below them.
  found.value = found.value.filter(title => title.toLocaleLowerCase().startsWith(sought.value))
  clearTimeout(timer)
  const run = ++searches
  timer = setTimeout(async () => {
    try {
      const titles = await places(apis, sought.value)
      if (run === searches) found.value = [...new Set([...found.value, ...titles])]
    } catch {
      // The page's own settlements are still offered, and any can be typed.
    }
  }, pause)
}

const items = computed(() => {
  const own = held
    .filter(value => plain(value).toLocaleLowerCase().includes(sought.value))
    .slice(0, most)
  const others = sought.value
    ? found.value.map(linkTo).filter(link => !own.includes(link)).slice(0, most)
    : []
  return [...own, ...others].map(value => {
    const target = /^\[\[([^|\]]*)/.exec(value)?.[1]
    const name = plain(value)
    return { value, label: name, ...(target !== name && { description: target }) }
  })
})
</script>

<template>
  <CdxCombobox
    ref="combobox"
    :selected="modelValue"
    :menu-items="items"
    :aria-label="label"
    :lang="lang"
    :disabled="disabled"
    @update:selected="(value: string | number) => emit('update:modelValue', String(value))"
    @input="input"
  />
</template>
