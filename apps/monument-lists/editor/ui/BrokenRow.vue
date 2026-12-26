<script setup lang="ts">
/**
 * A row whose markup is broken: what is wrong, the lines around each wrong piece with the piece
 * marked, and the rest behind a button. It takes no input; a fix is only told.
 */
import { CdxButton, CdxIcon } from '@wikimedia/codex'
import { cdxIconAlert } from '@wikimedia/codex-icons'
import { computed, shallowRef } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import { boxHeight, brokenLines, signText } from './broken.ts'
import QuickFix from './QuickFix.vue'
import type { Fix, Sign } from './standin.ts'

const props = defineProps<{
  wikitext: string
  offset: number
  signs: Sign[]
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
}>()
const emit = defineEmits<{
  showAll: []
  fix: [sign: Sign, fix?: Fix]
}>()

const msg = useMessages()

const preview = shallowRef<Fix>()
const shown = computed(() => ({
  wikitext: props.wikitext,
  offset: props.offset,
  signs: props.signs,
  whole: props.whole,
  most: props.most,
  preview: preview.value
}))
const lines = computed(() => brokenLines(shown.value))
// The height is that of the text as it is, so that looking at a fix moves nothing.
const height = computed(() => boxHeight({ ...shown.value, preview: undefined }))

const tags = { mark: 'mark', del: 'del', ins: 'ins' } as const
const told = { mark: 'mark-start', del: 'mark-was', ins: 'mark-new' } as const
</script>

<template>
  <div class="ml-broken__inner">
    <div class="ml-broken__head">
      <span :lang="lang">{{ known }}</span>
      <CdxButton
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
        <span>{{ signText(msg, sign) }}</span>
      </p>
      <QuickFix
        v-if="sign.fixes?.length"
        :fixes="sign.fixes"
        :tabbable="tabbable !== false"
        @fix="emit('fix', sign, $event)"
        @preview="preview = $event"
      />
    </div>
    <pre
      :class="{ 'ml-broken__all': whole }"
      :style="{ height: `${height}rem` }"
      :aria-label="label"
      role="group"
      :lang="lang"
      tabindex="-1"
    ><template v-for="(line, at) in lines" :key="at">{{ at ? '\n' : '' }}<template v-for="(piece, i) in line" :key="i"><component :is="tags[piece.as]" v-if="piece.as"><span class="ml-hidden" :lang="uiLang">{{ msg(told[piece.as]) }}</span>{{ piece.text }}</component><template v-else>{{ piece.text }}</template></template></template></pre>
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

.ml-broken__inner pre .ml-hidden {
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
</style>
