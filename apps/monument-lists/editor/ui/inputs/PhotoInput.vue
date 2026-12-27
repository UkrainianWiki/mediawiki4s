<script setup lang="ts">
/**
 * The name of a photo. A pasted link or address is taken as the name in it, and what was taken off
 * is told. In the form it also shows the picture. There and in a cell it finds the files that have
 * the monument's id.
 */
import { CdxButton, CdxTextArea, CdxTextInput } from '@wikimedia/codex'
import { computed, onMounted, ref, watch } from 'vue'

import { useMessages } from '../../i18n/messages.ts'
import { cleanPhoto } from '../../photo.ts'
import { photosFor } from '../../wiki/lookups.ts'
import { useEditor } from '../context.ts'
import { cleanedText } from '../drafting.ts'

const props = defineProps<{
  modelValue: string
  label: string
  /** The language of the wiki's text. */
  lang: string
  multiline?: boolean
  /** With the picture and the search, as the form has it. */
  full?: boolean
  /** With the search alone, as a cell of the table has it. */
  finds?: boolean
  /** Whether it searches at once, the person having asked for that to come here. */
  seek?: boolean
  /** The name as last taken: what the picture is of, and what the wiki is asked about. */
  committed?: string
  /** The id of the monument of the row, for the search. */
  id?: string
  disabled?: boolean
}>()
const emit = defineEmits<{
  'update:modelValue': [value: string]
  /** A file was picked: the value is complete. */
  chosen: []
  told: [text: string]
  /** Whether files are listed under it, which take more room. */
  found: [any: boolean]
}>()

const msg = useMessages()
const { apis, config, files } = useEditor()

if (props.full) {
  watch(
    () => props.committed ?? '',
    name => files.want('form', [name]),
    { immediate: true }
  )
}

const set = (value: string | number): void => emit('update:modelValue', String(value))

function paste(event: ClipboardEvent): void {
  const input = event.target as HTMLInputElement
  const pasted = event.clipboardData?.getData('text/plain') ?? ''
  // An address is a whole name, wherever in the old one it was put.
  const alone = cleanPhoto(pasted, config.filePrefixes)
  const made =
    input.value.slice(0, input.selectionStart ?? 0) +
    pasted +
    input.value.slice(input.selectionEnd ?? input.value.length)
  const cleaned = alone.address ? alone : cleanPhoto(made, config.filePrefixes)
  if (!cleaned.address && cleaned.taken.length === 0) return
  event.preventDefault()
  set(cleaned.name)
  emit('told', cleanedText(msg, cleaned))
}

type Found = Awaited<ReturnType<typeof photosFor>>
const found = ref<Found | 'searching' | 'failed'>()
const listed = computed(() =>
  Array.isArray(found.value) && !props.disabled ? found.value : []
)
watch(() => listed.value.length > 0, any => emit('found', any))
const said = computed(() => {
  if (found.value === 'searching') return msg('photo-searching')
  if (found.value === 'failed') return msg('photo-search-failed')
  return found.value?.length === 0 ? msg('photo-none', props.id!) : ''
})

// Which search is awaited: the files of an id the row had before are no photos of its monument.
let asked = 0
watch(
  () => props.id,
  () => {
    asked += 1
    found.value = undefined
  }
)

async function search(): Promise<void> {
  const turn = ++asked
  found.value = 'searching'
  let answer: Found | 'failed'
  try {
    answer = await photosFor(apis, props.id!)
  } catch {
    answer = 'failed'
  }
  if (turn === asked) found.value = answer
}
onMounted(() => {
  if (props.seek && props.id) void search()
})

// In a cell the focus stays in the input: a browser that gives a clicked button none would end the
// editing before the click came.
const keepFocus = (event: Event): void => void (props.finds && event.preventDefault())

function pick(file: string): void {
  set(file)
  found.value = undefined
  emit('chosen')
}
</script>

<template>
  <div class="ml-photo" @paste="paste">
    <img
      v-if="full && files.picture(committed ?? '')"
      :key="files.picture(committed ?? '')"
      class="ml-photo__picture"
      :src="files.picture(committed ?? '')"
      alt=""
      @error="($event.target as HTMLImageElement).hidden = true"
    />
    <component
      :is="multiline ? CdxTextArea : CdxTextInput"
      :model-value="modelValue"
      :aria-label="label"
      :lang="lang"
      :disabled="disabled"
      v-bind="multiline ? { autosize: true } : {}"
      @update:model-value="set"
    />
    <template v-if="full || finds">
      <CdxButton
        class="ml-photo__search"
        :disabled="!id || disabled"
        @mousedown="keepFocus"
        @click="search"
      >
        {{ msg(id ? 'photo-search' : 'photo-no-id') }}
      </CdxButton>
      <p class="ml-photo__said" role="status">{{ said }}</p>
      <ul v-if="listed.length" class="ml-found">
        <li v-for="one in listed" :key="one.file">
          <button type="button" @mousedown="keepFocus" @click="pick(one.file)">
            <span class="ml-found__picture">
              <img v-if="one.thumb" :src="one.thumb" alt="" loading="lazy" />
            </span>
            <span :lang="lang">{{ one.file }}</span>
          </button>
        </li>
      </ul>
    </template>
  </div>
</template>

<style>
.ml-photo {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.25rem;
}

.ml-photo > .cdx-text-input,
.ml-photo > .cdx-text-area {
  align-self: stretch;
  min-width: 0;
}

/* Large text makes the words wider than a phone. */
.ml-photo > .ml-photo__search {
  max-width: 100%;
  height: auto;
  white-space: normal;
}

.ml-photo__picture {
  max-width: 100%;
  max-height: 10rem;
}

.ml-photo__said {
  margin: 0;
  color: var(--color-subtle, #54595d);
}

.ml-photo__said:empty {
  display: none;
}

.ml-found {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(7rem, 1fr));
  align-self: stretch;
  gap: 0.5rem;
  max-height: 18rem;
  margin: 0;
  padding: 2px;
  overflow: auto;
  list-style: none;
}

.ml-found li {
  margin: 0;
}

.ml-found button {
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
  width: 100%;
  height: 100%;
  padding: 0.25rem;
  border: 1px solid var(--border-color-subtle, #c8ccd1);
  color: var(--color-base, #202122);
  background-color: var(--background-color-base, #fff);
  font: inherit;
  font-size: 0.75rem;
  overflow-wrap: anywhere;
  text-align: start;
  cursor: pointer;
}

.ml-found button:hover,
.ml-found button:focus-visible {
  border-color: var(--color-progressive, #36c);
  outline: 1px solid var(--color-progressive, #36c);
}

.ml-found__picture {
  display: block;
  height: 5rem;
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
}

.ml-found__picture img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
}
</style>
