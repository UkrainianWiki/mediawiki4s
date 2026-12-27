<script setup lang="ts">
import { CdxButton, CdxField, CdxMessage, CdxSelect } from '@wikimedia/codex'
import { computed, nextTick, useTemplateRef, watch } from 'vue'

import type { PublishedSourceView, PublishedView } from '../api/types'
import { instantText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import { useProject } from '../state/useProject'
import { usePublished } from '../state/usePublished'
import type { PublishedWords } from './findingTexts'
import { isAddress } from './links'
import ReadingAnswer from './ReadingAnswer.vue'
import WithReason from './WithReason.vue'

/** Where the published figures were read, and the button that reads them. */
const props = defineProps<{ view: PublishedView; words: PublishedWords; zone: string }>()
const emit = defineEmits<{ told: [text: string] }>()

const cannot = {
  'no-address': 'published-no-address',
  'not-wikimedia': 'published-not-wikimedia',
  'no-contact': 'published-no-contact'
} as const satisfies Record<NonNullable<PublishedView['cannotRead']>, MessageKey>

/** The choice of no file. */
const web = ''

const { readings, choosing, read, keep, dropRead, takeFrom } = usePublished()
const { pick } = useProject()

const button = useTemplateRef('button')
const answer = useTemplateRef('answer')

const reading = computed(() => readings.get(props.view.year))
const isOn = computed(() => reading.value?.isOn === true)
/** The choice of a file that is being saved, or was not. */
const choice = computed(() => choosing.get(props.view.year))
/** Whether the button does nothing now. */
const isBusy = computed(
  () => isOn.value || reading.value?.isKeeping === true || choice.value?.isSaving === true
)
const hasFigures = computed(() => props.view.figures.length > 0)
/** Whether nothing was read yet. */
const isNew = computed(() => !hasFigures.value && props.view.reading === null)
const link = computed(() => {
  const { address } = props.view
  return address !== null && isAddress(address) ? address : undefined
})
const isFileGone = computed(() => {
  const { workbook, workbooks } = props.view
  return workbook !== null && !workbooks.includes(workbook)
})
const files = computed(() => {
  const { workbook, workbooks } = props.view
  const all = isFileGone.value ? [workbook!, ...workbooks] : workbooks
  return [
    { value: web, label: msg('published-from-web') },
    ...all.map((value) => ({ value, label: value }))
  ]
})

function sourceText({ kind, name, savedAt }: PublishedSourceView): string {
  if (kind !== 'page') return msg('published-sheet', name)
  return savedAt === null
    ? msg('published-page', name)
    : msg('published-page-saved', name, instantText(savedAt, props.zone))
}

function focusButton(): void {
  ;(button.value?.$el as HTMLElement | undefined)?.focus()
}

async function choose(file: string | number | null): Promise<void> {
  await takeFrom(file === web || file === null ? null : String(file))
}

async function keepIt(): Promise<void> {
  await keep()
  await nextTick()
  // The button that had the focus is gone; a person may be elsewhere by now.
  if (document.activeElement === document.body) focusButton()
}

async function dropIt(): Promise<void> {
  if (reading.value?.isKeeping) return
  dropRead()
  await nextTick()
  focusButton()
}

/** What a screen reader is told of a reading: that it began, and in one sentence how it ended. */
const said = computed(() => {
  const now = reading.value
  if (!now) return ''
  if (now.isOn) return msg('published-reading')
  if (now.isDropped) return msg('reading-dropped-now')
  if (now.notKept === 'gone') return msg('reading-gone')
  if (now.notKept === 'unknown' && !now.answer) return msg('reading-unknown-now')
  if (now.failed === 'no-answer') return msg('published-no-answer')
  if (now.failed) return msg('published-refused', now.failed.why)
  if (now.answer?.state === 'saved') return msg('reading-saved')
  return now.answer?.state === 'asks' ? msg('reading-ask') : ''
})
watch(said, (text) => emit('told', text))
watch(
  () => reading.value?.answer?.state,
  async (state) => {
    if (state !== 'asks') return
    // Only when nobody went on to something else meanwhile.
    const at = document.activeElement
    if (at !== document.body && at !== button.value?.$el) return
    await nextTick()
    answer.value?.focus()
  }
)
</script>

<template>
  <div class="source">
    <template v-if="!isNew">
      <p v-if="!view.reading">{{ msg('published-read-unknown') }}</p>
      <template v-else>
        <p>{{ msg('published-read-on', instantText(view.reading.readAt, zone), zone) }}</p>
        <ul class="source__list">
          <li v-for="one in view.reading.sources" :key="`${one.kind} ${one.name}`">
            <a
              v-if="one.address !== null && isAddress(one.address)"
              class="page__link"
              :href="one.address"
              target="_blank"
              rel="noopener noreferrer"
            >{{ sourceText(one) }}</a>
            <template v-else>{{ sourceText(one) }}</template>
          </li>
        </ul>
        <p v-if="view.reading.workbook !== null">
          {{ msg('published-from-file', view.reading.workbook) }}
        </p>
      </template>
      <cdx-message v-if="view.edited && hasFigures" class="source__notice">
        {{ msg(view.reading ? 'published-edited' : 'published-typed') }}
      </cdx-message>
    </template>
    <p v-else-if="view.cannotRead !== 'no-address'">{{ msg('published-none') }}</p>

    <template v-if="view.cannotRead !== null">
      <p>{{ msg(cannot[view.cannotRead], view.year) }}</p>
      <p>
        <a class="page__link" href="#check" @click="pick(view.year)">{{ msg('published-to-check') }}</a>
      </p>
    </template>
    <template v-else>
      <template v-if="isNew">
        <p v-if="link">
          <a class="page__link" :href="link" target="_blank" rel="noopener noreferrer">{{ link }}</a>
        </p>
        <p>
          {{
            view.workbook === null
              ? msg('published-will-read')
              : msg('published-will-read-file', view.workbook)
          }}
        </p>
      </template>
      <cdx-field v-if="view.workbooks.length || view.workbook !== null" class="source__file">
        <template #label>{{ msg('published-sheets-from') }}</template>
        <cdx-select
          :selected="view.workbook ?? web"
          :menu-items="files"
          :aria-label="msg('published-sheets-from')"
          @update:selected="choose"
        />
        <template #help-text>{{ msg('published-sheets-next') }}</template>
      </cdx-field>
      <cdx-message v-if="isFileGone" type="warning" class="source__notice">
        {{ msg('published-file-gone', view.workbook!) }}
      </cdx-message>
      <p v-if="choice?.isSaving" role="status">{{ msg('being-saved') }}</p>
      <cdx-message v-if="choice?.problem !== undefined" type="error" class="source__notice">
        <template v-if="choice.problem === 'no-answer'">{{ msg('not-saved-no-answer') }}</template>
        <template v-else-if="choice.problem === 'unknown'">
          {{ msg('published-file-unknown') }}
        </template>
        <with-reason v-else message="not-saved-why" :why="choice.problem.why" />
      </cdx-message>
      <!-- It stays a button that has the focus while the bot reads; a press then does nothing. -->
      <p>
        <cdx-button
          ref="button"
          :action="isNew ? 'progressive' : 'default'"
          :weight="isNew ? 'primary' : 'normal'"
          :aria-disabled="isBusy || undefined"
          @click="read"
        >
          {{ msg(isNew ? 'published-read' : 'published-read-again') }}
        </cdx-button>
      </p>
    </template>
    <p v-if="isOn">{{ msg('published-reading') }}</p>
    <reading-answer
      v-else-if="reading"
      ref="answer"
      :reading="reading"
      :words="words"
      :has-before="hasFigures"
      @keep="keepIt"
      @drop="dropIt"
    />
  </div>
</template>

<style scoped>
.source {
  margin-top: 0.75rem;
}

.source p {
  margin: 0 0 0.5rem;
}

.source__list {
  margin: 0 0 0.5rem;
  padding-inline-start: 1.5rem;
}

.source__notice {
  margin: 0.75rem 0;
}

.source__file {
  max-width: 32rem;
  margin: 0.75rem 0;
}
</style>
