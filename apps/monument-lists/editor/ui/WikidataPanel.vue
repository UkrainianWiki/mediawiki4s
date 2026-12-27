<script setup lang="ts">
/**
 * A row held against its Wikidata item, asked for as the panel opens. A value of the item can be
 * copied into the list's field; nothing is ever sent to Wikidata, and neither side is said to be
 * right.
 */
import { CdxButton, CdxDialog, CdxMessage, CdxProgressBar } from '@wikimedia/codex'
import { computed, nextTick, onBeforeUnmount, shallowRef, useTemplateRef, watch } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import { namesOf } from '../state/review.ts'
import type { useList } from '../state/useList.ts'
import { compared, type Line, type Offered } from '../state/wikidata.ts'
import { wikidataItem, type WikidataItem } from '../wiki/lookups.ts'
import { labelIn } from '../fields.ts'
import { useEditor } from './context.ts'
import Thumb from './Thumb.vue'

const props = defineProps<{
  /** The row shown; none while the panel is closed. */
  row?: number
  list: ReturnType<typeof useList>
  language: string
  readonly: boolean
}>()
const emit = defineEmits<{ close: [] }>()
const msg = useMessages()
const { apis, config, files } = useEditor()

const view = computed(() =>
  props.row === undefined ? undefined : props.list.rows.value.find(row => row.key === props.row)
)
const field = config.fields.find(one => one.kind === 'wikidata')?.name
const written = computed(() =>
  (view.value?.values.get(field ?? '') ?? '').replace(/<!--[\s\S]*?(?:-->|$)/g, '').trim()
)
/** The item that the row names, where what it names is an item's id. */
const item = computed(() =>
  /^q[1-9]\d{0,8}$/i.test(written.value) ? written.value.toUpperCase() : undefined
)

type Read = { state: 'loading' | 'failed' | 'missing' } | { state: 'found'; item: WikidataItem }
const read = shallowRef<Read>({ state: 'loading' })
/** Why the last copy was not made. */
const refused = shallowRef(false)
let asked = 0

async function ask(): Promise<void> {
  const own = ++asked
  const id = item.value
  refused.value = false
  if (id === undefined) return
  read.value = { state: 'loading' }
  try {
    const found = await wikidataItem(apis, id, config.lang)
    if (own !== asked) return
    read.value = found ? { state: 'found', item: found } : { state: 'missing' }
  } catch {
    if (own === asked) read.value = { state: 'failed' }
  }
}
watch([() => props.row, item], ask, { immediate: true })

const answered = computed(() => (read.value.state === 'found' ? read.value.item : undefined))
const made = computed(() =>
  view.value && answered.value ? compared(view.value.values, config, answered.value) : undefined
)
const sections = computed(() => {
  const lines = made.value?.lines ?? []
  return [
    { key: 'differs', title: msg('wikidata-differs'), lines: lines.filter(l => l.state === 'differs') },
    { key: 'same', title: msg('wikidata-same'), lines: lines.filter(l => l.state === 'same') },
    {
      key: 'none',
      title: msg('wikidata-none'),
      lines: lines.filter(l => l.state === 'none' && l.row !== '')
    }
  ].filter(section => section.lines.length > 0)
})

const labelOf = (name: string): string =>
  labelIn(config.fields.find(one => one.name === name)?.label ?? {}, props.language, name)
const title = (line: Line): string => line.fields.map(labelOf).join(', ')
const heading = computed(() => {
  if (!view.value) return ''
  const { id, name } = namesOf(view.value.values, config)
  return [id, name].filter(Boolean).join(' · ') || msg('review-unnamed')
})

const pictures = computed(() => {
  const image = made.value?.lines.find(line => line.key === 'image')
  if (!image) return []
  return [image.row, ...image.values.map(value => value.value)].filter(name => name !== '')
})
watch(pictures, names => files.want('wikidata', names))
onBeforeUnmount(() => files.want('wikidata', []))

const head = useTemplateRef<HTMLElement>('head')
async function use(value: Offered): Promise<void> {
  const values = view.value!.values
  const writes = value.writes.map(([name, to]) => ({
    key: props.row!,
    field: name,
    from: values.get(name) ?? '',
    to
  }))
  refused.value = props.list.setEach(writes, { kind: 'data', name: 'Wikidata' }) !== 'done'
  await nextTick()
  head.value?.focus()
}
</script>

<template>
  <CdxDialog
    class="ml-wikidata"
    :open="view !== undefined"
    :title="msg('wikidata-title')"
    use-close-button
    :close-button-label="msg('close')"
    :lang="language"
    @update:open="emit('close')"
  >
    <h3 ref="head" class="ml-wikidata__row" tabindex="0">{{ heading }}</h3>
    <CdxMessage v-if="written === ''">{{ msg('wikidata-no-item', labelOf(field ?? '')) }}</CdxMessage>
    <CdxMessage v-else-if="!item" type="warning">{{ msg('wikidata-bad-item', written) }}</CdxMessage>
    <template v-else>
      <p>
        <a :href="`https://www.wikidata.org/wiki/${item}`" target="_blank" rel="noopener">
          {{ msg('wikidata-open', item) }}
        </a>
      </p>
      <div v-if="read.state === 'loading'" role="status">
        <CdxProgressBar :aria-label="msg('wikidata-loading')" />
      </div>
      <CdxMessage v-else-if="read.state === 'missing'" type="warning">
        {{ msg('wikidata-missing', item) }}
      </CdxMessage>
      <CdxMessage v-else-if="read.state === 'failed'" type="error">
        <p>{{ msg('wikidata-failed') }}</p>
        <CdxButton class="ml-wikidata__again" @click="ask">{{ msg('wikidata-again') }}</CdxButton>
      </CdxMessage>
      <template v-else-if="made">
        <CdxMessage v-if="answered?.redirected" type="warning">
          {{ msg('wikidata-redirect', item, answered.item) }}
        </CdxMessage>
        <CdxMessage v-if="made.unchecked">{{ msg('wikidata-unchecked') }}</CdxMessage>
        <CdxMessage v-if="made.other" type="warning">
          {{ msg('wikidata-other', made.other.join(', ')) }}
        </CdxMessage>
        <CdxMessage v-if="refused" type="error">{{ msg('wikidata-refused') }}</CdxMessage>
        <section
          v-for="section in sections"
          :key="section.key"
          :class="`ml-wikidata__${section.key}`"
        >
          <h4>{{ section.title }}</h4>
          <div v-for="line in section.lines" :key="line.key" class="ml-wikidata__line">
            <h5>{{ title(line) }}</h5>
            <dl>
              <div>
                <dt>{{ msg('wikidata-list') }}</dt>
                <dd :lang="config.lang">
                  <Thumb v-if="line.key === 'image' && line.row" :name="line.row" />
                  <span>{{ line.row || msg('review-empty') }}</span>
                </dd>
              </div>
              <div>
                <dt>{{ msg('wikidata-there') }}</dt>
                <dd v-if="line.values.length === 0">{{ msg('review-empty') }}</dd>
                <dd v-for="(value, at) in line.values" :key="at">
                  <Thumb v-if="line.key === 'image'" :name="value.value" />
                  <span :lang="value.lang ?? config.lang">{{ value.value }}</span>
                  <small v-if="value.lang">{{ msg('wikidata-language', value.lang) }}</small>
                  <small v-if="value.preferred && line.values.length > 1">
                    {{ msg('wikidata-preferred') }}
                  </small>
                  <small v-if="value.qualified">{{ msg('wikidata-qualified') }}</small>
                  <small v-if="value.distance !== undefined">
                    {{ msg('wikidata-distance', value.distance) }}
                  </small>
                  <CdxButton
                    v-if="value.writes.length"
                    class="ml-wikidata__use"
                    :data-use="line.key"
                    :disabled="readonly"
                    :aria-label="`${msg('wikidata-use')}: ${title(line)}, ${value.value}`"
                    @click="use(value)"
                  >
                    {{ msg('wikidata-use') }}
                  </CdxButton>
                </dd>
              </div>
            </dl>
            <p v-if="line.unread">
              <small>{{ msg('wikidata-unread') }}</small>
            </p>
            <p v-if="line.marked && line.values.some(value => value.writes.length)">
              <small>{{ msg('wikidata-marked') }}</small>
            </p>
          </div>
        </section>
      </template>
    </template>
  </CdxDialog>
</template>

<style>
@media (min-width: 640px) {
  .ml-wikidata.cdx-dialog {
    max-width: 44rem;
  }
}

@media (max-width: 40rem) {
  .ml-wikidata.cdx-dialog {
    width: 100vw;
    height: 100vh;
    height: 100dvh;
    max-height: none;
    border: 0;
  }
}

.ml-wikidata .cdx-dialog__body {
  overflow-wrap: anywhere;
}

.ml-wikidata h3,
.ml-wikidata h4,
.ml-wikidata h5 {
  margin: 0.75rem 0 0.25rem;
  font-size: 1rem;
}

.ml-wikidata h3 {
  margin-top: 0;
}

.ml-wikidata h5 {
  font-size: 0.875rem;
}

.ml-wikidata p {
  margin: 0 0 0.5rem;
}

.ml-wikidata .cdx-message {
  margin-bottom: 0.5rem;
}

.ml-wikidata dl {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0.5rem;
  margin: 0;
}

.ml-wikidata dt,
.ml-wikidata small {
  color: var(--color-subtle, #54595d);
}

.ml-wikidata a {
  color: var(--color-progressive, #36c);
}

.ml-wikidata dd {
  margin: 0 0 0.5rem;
  white-space: pre-wrap;
}

.ml-wikidata dd small {
  display: block;
}

.ml-wikidata dd .ml-wikidata__use {
  display: flex;
  margin-top: 0.25rem;
}

.ml-wikidata .ml-thumb {
  width: 7rem;
  height: 7rem;
}

.ml-wikidata .ml-thumb img {
  object-fit: contain;
}

/* What needs no look is told quietly. */
.ml-wikidata__same,
.ml-wikidata__none {
  color: var(--color-subtle, #54595d);
  font-size: 0.875rem;
}
</style>
