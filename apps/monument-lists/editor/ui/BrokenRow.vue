<script setup lang="ts">
/**
 * A row whose markup is broken: what is wrong, the lines around each wrong piece with the piece
 * marked, and the rest behind a button. It takes no input but a fix, or the person's own wikitext
 * of the row.
 */
import { CdxButton, CdxIcon } from '@wikimedia/codex'
import { cdxIconAlert } from '@wikimedia/codex-icons'
import { computed, inject, nextTick, shallowRef, useTemplateRef } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Fix, Sign } from '../signs.ts'
import type { Span } from '../wikitext/page.ts'
import type { Action } from './actions.ts'
import { areaHeight, boxHeight, brokenLines, signText } from './broken.ts'
import { outdated, type Draft } from './drafts.ts'
import BrokenLines from './BrokenLines.vue'
import QuickFix from './QuickFix.vue'
import { rowsKey } from './rowMenu.ts'

const props = defineProps<{
  wikitext: string
  offset: number
  signs: Sign[]
  /** The ways to mend a sign. */
  ask: (sign: Sign) => Action[]
  /** The name of the box of wikitext. */
  label?: string
  /** What tells the row from others: its id and name. */
  known?: string
  whole?: boolean
  most?: number
  /** Whether its button and its fixes are reached by Tab. */
  tabbable?: boolean
  /** The language of the wiki's text, and that of the interface's words within it. */
  lang?: string
  uiLang?: string
  /** Whether the wikitext is written elsewhere, as in the form of a row. */
  outside?: boolean
  /** The lines each sign's message is given, so that it takes no more than its row has. */
  lines?: number[]
}>()
const emit = defineEmits<{
  showAll: []
  /** The person turns to the wikitext, at a piece of the page where one is known. */
  mend: [span?: Span]
  rewrite: [text: string]
}>()

/**
 * The wikitext as the person is writing it, kept by the editor, since a row scrolled away is drawn
 * anew and its form shows the same.
 */
const draft = defineModel<Draft | undefined>('draft')

const msg = useMessages()
const rows = inject(rowsKey, undefined)
const moved = computed(() => rows?.moved?.() ?? false)

const preview = shallowRef<Fix>()
const shown = computed(() => ({
  wikitext: props.wikitext,
  offset: props.offset,
  signs: props.signs,
  whole: props.whole,
  most: props.most,
  preview: preview.value
}))
const pieces = computed(() => brokenLines(shown.value))
// The height is that of the text as it is, so that looking at a fix moves nothing.
const height = computed(() => boxHeight({ ...shown.value, preview: undefined }))

const area = useTemplateRef<HTMLTextAreaElement>('area')

async function byHand(sign: Sign): Promise<void> {
  const span = sign.at[0]
  emit('mend', span)
  if (props.outside || moved.value) return
  draft.value = { text: props.wikitext, sign: props.signs.indexOf(sign), from: props.wikitext }
  await nextTick()
  const box = area.value
  if (!box) return
  box.focus({ preventScroll: true })
  const at = span && { start: span.start - props.offset, end: span.end - props.offset }
  const known = at && at.start >= 0 && at.end <= props.wikitext.length
  const start = known ? at.start : 0
  box.setSelectionRange(start, known ? at.end : 0)
  // A browser does not scroll to a selection that is set; the line before it is shown too.
  const above = props.wikitext.slice(0, start).split('\n').length - 2
  box.scrollTop = Math.max(0, above * (parseFloat(getComputedStyle(box).lineHeight) || 16))
}

const root = useTemplateRef<HTMLElement>('root')

/**
 * Escape goes back to the grid. What was written stays, to be given up by «Cancel» alone; a text in
 * which nothing was written is closed.
 */
function back(): void {
  const { text, from } = draft.value!
  if (text === from) void leave()
  else cellOf(root.value?.closest('[data-key]'))?.focus()
}
const cellOf = (line?: Element | null): HTMLElement | null | undefined =>
  line?.querySelector<HTMLElement>('[data-col="1"]')

/** Closes the text area, and gives the focus it had to the row's cell. */
async function leave(): Promise<void> {
  const line = root.value?.closest('[data-key]')
  draft.value = undefined
  // A row mended meanwhile has its cells back once the text is closed, and this one goes with it.
  await nextTick()
  cellOf(line)?.focus()
}

// The draft stays until the text is taken: a refused one is not to be written again.
const take = (): void => emit('rewrite', draft.value!.text)

const stale = computed(() => outdated(draft.value, props.wikitext))
/** The sign the buttons stand at; the row may have fewer signs than it had, or none. */
const buttonsAt = computed(() =>
  Math.min(draft.value?.sign ?? 0, Math.max(0, props.signs.length - 1))
)

/** A sign's marked lines, short enough for its menu. */
const marked = (sign: Sign) =>
  brokenLines({ ...shown.value, signs: [sign], whole: false, most: 32 })
    .filter(line => line.some(piece => piece.as))
    .slice(0, 2)
</script>

<template>
  <div ref="root" class="ml-broken__inner">
    <div class="ml-broken__head">
      <span :lang="lang">{{ known }}</span>
      <!-- Written elsewhere, the whole text stands there already. -->
      <CdxButton
        v-if="!outside"
        class="ml-broken__all-button"
        weight="quiet"
        :tabindex="tabbable === false ? -1 : 0"
        :aria-expanded="whole ? 'true' : 'false'"
        @click="emit('showAll')"
      >
        {{ msg(whole ? 'show-less' : 'show-all') }}
      </CdxButton>
    </div>
    <div v-for="(sign, at) in signs" :key="at" class="ml-sign">
      <p class="ml-sign__text">
        <CdxIcon :icon="cdxIconAlert" size="x-small" />
        <span class="ml-sign__words" :style="{ '--ml-lines': lines?.[at] }">{{
          signText(msg, sign)
        }}</span>
      </p>
      <QuickFix
        v-if="draft === undefined"
        :ask="() => ask(sign)"
        :of="sign"
        eager
        :manual="() => byHand(sign)"
        :tabbable="tabbable !== false"
        @preview="preview = $event"
      >
        <template v-if="sign.at.length" #line>
          <span class="ml-broken__line" :lang="lang"
            ><BrokenLines :lines="marked(sign)" :ui-lang="uiLang"
          /></span>
        </template>
      </QuickFix>
      <span v-else-if="!outside && buttonsAt === at" class="ml-mend__buttons">
        <CdxButton action="progressive" weight="primary" :disabled="moved" @click="take">
          {{ msg('mend-apply') }}
        </CdxButton>
        <CdxButton @click="leave">{{ msg('cancel') }}</CdxButton>
      </span>
    </div>
    <span v-if="!outside && draft !== undefined && signs.length === 0" class="ml-mend__buttons">
      <CdxButton action="progressive" weight="primary" :disabled="moved" @click="take">
        {{ msg('mend-apply') }}
      </CdxButton>
      <CdxButton @click="leave">{{ msg('cancel') }}</CdxButton>
    </span>
    <p v-if="!outside && stale" class="ml-mend__stale" role="status">{{ msg('draft-changed') }}</p>
    <textarea
      v-if="!outside && draft !== undefined"
      ref="area"
      :value="draft.text"
      :readonly="moved"
      class="ml-mend__text"
      :style="{ height: `${areaHeight(wikitext)}rem` }"
      :aria-label="label"
      :lang="lang"
      wrap="off"
      spellcheck="false"
      @input="draft = { ...draft, text: ($event.target as HTMLTextAreaElement).value }"
      @keydown.escape.stop.prevent="back"
    />
    <pre
      v-else-if="outside || draft === undefined"
      :class="{ 'ml-broken__all': whole }"
      :style="{ height: `${height}rem` }"
      :aria-label="label"
      role="group"
      :lang="lang"
      tabindex="-1"
    ><BrokenLines :lines="pieces" :ui-lang="uiLang" /></pre>
  </div>
</template>

<style>
.ml-broken__inner {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.ml-broken__head .cdx-button {
  flex: none;
}

.ml-broken__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  height: 2rem;
}

.ml-broken__head > span {
  display: -webkit-box;
  min-width: 0;
  overflow: hidden;
  font-weight: 700;
  line-height: 1rem;
  overflow-wrap: anywhere;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.ml-sign {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

.ml-sign__words {
  display: -webkit-box;
  min-width: 0;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: var(--ml-lines, 6);
}

.ml-sign__text {
  display: flex;
  gap: 0.25rem;
  margin: 0;
  min-width: 0;
  font-size: 0.75rem;
  line-height: 1rem;
  overflow-wrap: anywhere;
}

.ml-sign__text .cdx-icon {
  color: var(--color-warning, #886425);
}

.ml-broken__inner pre {
  box-sizing: border-box;
  margin: 0.25rem 0 0;
  padding: 0.25rem 0.5rem;
  overflow: auto;
  border: 1px solid var(--border-color-subtle, #c8ccd1);
  color: var(--color-base, #202122);
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
  font-size: 0.75rem;
  line-height: 1rem;
  white-space: pre;
}

.ml-broken__inner pre.ml-broken__all {
  white-space: pre-wrap;
}

.ml-broken__line {
  display: block;
  font-family: monospace;
  font-size: 0.75rem;
  line-height: 1rem;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.ml-broken__inner pre .ml-hidden,
.ml-broken__line .ml-hidden {
  user-select: none;
}

.ml-broken__inner mark {
  color: inherit;
  background-color: var(--background-color-error-subtle, #ffe9e5);
  font-weight: 700;
  text-decoration: underline wavy var(--color-error, #bf3c2c);
}

.ml-broken__inner del {
  color: var(--color-subtle, #54595d);
  background-color: var(--background-color-error-subtle, #ffe9e5);
}

.ml-broken__inner ins {
  background-color: var(--background-color-success-subtle, #dff2eb);
  text-decoration: underline;
}
.ml-mend__text {
  box-sizing: border-box;
  width: 100%;
  margin-top: 0.25rem;
  padding: 0.25rem 0.5rem;
  resize: none;
  border: 1px solid var(--border-color-interactive, #72777d);
  color: var(--color-base, #202122);
  background-color: var(--background-color-base, #fff);
  font-family: monospace;
  font-size: 0.75rem;
  line-height: 1rem;
}

.ml-mend__stale {
  margin: 0.25rem 0 0;
  font-size: 0.75rem;
  line-height: 1rem;
  color: var(--color-warning, #886425);
}

.ml-mend__buttons {
  display: flex;
  flex-wrap: wrap;
  flex: none;
  gap: 0.25rem;
}
</style>
