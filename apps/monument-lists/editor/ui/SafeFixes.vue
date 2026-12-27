<script setup lang="ts">
/**
 * "Fix the safe ones": every fix that loses nothing that matters, told before they are done, as one
 * step. Which there are is found out a sign at a time, while there is nothing else to do.
 */
import { CdxButton, CdxDialog, CdxIcon } from '@wikimedia/codex'
import { cdxIconCheck } from '@wikimedia/codex-icons'
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import type { ListFinding, Offer, RowView } from '../state/useList.ts'
import { fixLabel } from './broken.ts'
import { labelIn } from '../fields.ts'
import { whenIdle } from './idle.ts'

const props = defineProps<{
  findings: ListFinding[]
  rows: RowView[]
  offers: (finding: ListFinding, safeOnly: boolean) => Offer[]
  config: ListConfig
  language: string
  disabled: boolean
}>()
const emit = defineEmits<{ apply: [offers: Offer[]] }>()

const msg = useMessages()

const safe = shallowRef<Offer[]>([])
/** While the faults are looked through, the number told is that of an older page. */
const running = ref(false)
let cancel: (() => void) | undefined
watch(
  () => props.findings,
  findings => {
    cancel?.()
    const left = findings.filter(finding => finding.sign)
    const found: Offer[] = []
    running.value = left.length > 0
    if (left.length === 0) safe.value = []
    let at = 0
    const next = (): void => {
      const offer = props.offers(left[at]!, true).find(one => one.fix.safe)
      if (offer) found.push(offer)
      at += 1
      // Told when all are asked about, so that the number is never of a part.
      if (at < left.length) cancel = whenIdle(next)
      else {
        safe.value = found
        running.value = false
      }
    }
    if (left.length > 0) cancel = whenIdle(next)
  },
  { immediate: true }
)
onBeforeUnmount(() => cancel?.())

/** What the dialog was opened with, which is what it does. */
const chosen = shallowRef<Offer[]>()

const listed = computed(() => {
  if (!chosen.value) return []
  const numbers = new Map(props.rows.map((row, i) => [row.key, i + 1]))
  const labels = new Map(
    props.config.fields.map(f => [f.name, labelIn(f.label, props.language, f.name)])
  )
  return chosen.value.map(({ key, field, sign, fix }) => {
    const number = numbers.get(key) ?? 0
    const what = fixLabel(msg, sign, fix)
    return field === undefined
      ? msg('fix-safe-row', number, what)
      : msg('fix-safe-item', number, labels.get(field) ?? field, what)
  })
})

function take(): void {
  const offers = chosen.value!
  chosen.value = undefined
  emit('apply', offers)
}
</script>

<template>
  <CdxButton
    v-if="safe.length"
    class="ml-safe"
    :disabled="disabled || running"
    :aria-label="msg('fix-safe', safe.length)"
    :title="msg('fix-safe', safe.length)"
    @click="chosen = safe"
  >
    <CdxIcon :icon="cdxIconCheck" />
    <!-- In words where the bar has room; the number alone on a narrow screen. -->
    <span class="ml-bar__word">{{ msg('fix-safe', safe.length) }}</span>
    <span class="ml-safe__count">{{ safe.length }}</span>
  </CdxButton>
  <CdxDialog
    :open="chosen !== undefined"
    :title="msg('fix-safe-title')"
    :primary-action="{ label: msg('fix-safe-apply'), actionType: 'progressive' }"
    :default-action="{ label: msg('cancel') }"
    @primary="take"
    @default="chosen = undefined"
    @update:open="chosen = undefined"
  >
    <ul>
      <li v-for="(one, at) in listed" :key="at">{{ one }}</li>
    </ul>
  </CdxDialog>
</template>
