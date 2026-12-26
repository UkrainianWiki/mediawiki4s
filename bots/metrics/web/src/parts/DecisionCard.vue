<script setup lang="ts">
import { CdxButton, CdxIcon, CdxLabel, CdxTextInput, CdxToggleButtonGroup } from '@wikimedia/codex'
import { cdxIconCheck } from '@wikimedia/codex-icons'
import { computed, nextTick, onBeforeUnmount, onDeactivated, ref, useId, useTemplateRef } from 'vue'

import { verdicts, type CardView, type Verdict } from '../api/types'
import { msg, type MessageKey } from '../i18n/messages'
import { isUndecided, keyOfCard, useDecisions } from '../state/useDecisions'
import {
  countsNow,
  evidenceOf,
  saidText,
  takeOffText,
  verdictText,
  whyAsked
} from './decisionTexts'
import GroupToggle from './GroupToggle.vue'
import { contributionsOf } from './links'
import { ruleText, valueText } from './reportTexts'
import WithReason from './WithReason.vue'

const notSaved: Record<'changed' | 'locked' | 'no-answer', MessageKey> = {
  changed: 'not-saved-changed',
  locked: 'not-saved-yet',
  'no-answer': 'not-saved-no-answer'
}

/** One account on which a person decides for one rule of an activity, or whose list is to be mended. */
const props = defineProps<{
  card: CardView
  /** Whether the activity is told too, where the card does not stand under its name. */
  named?: boolean
}>()

const { unsaved, saved, saidOn, type, leave, decide, drop, locked } = useDecisions()

const id = useId()
const root = useTemplateRef('root')
const isTyping = ref(false)
const showsMore = ref(false)

const key = computed(() => keyOfCard(props.card))
const said = computed(() => saidOn(props.card))
const draft = computed(() => unsaved.value.get(key.value))
const isSaved = computed(() => saved.value?.key === key.value && !draft.value)
const says = computed(() => said.value.verdict !== null || said.value.reason !== '')
const links = computed(() => contributionsOf(props.card.account, props.card.wikis))
const choices = computed(() =>
  verdicts.map((value) => ({ value, label: verdictText(props.card.rule, value) }))
)

const problem = computed(() => draft.value?.problem)

/** The two values of the rule as `rules.tsv` has them. */
const inRules = computed(() => {
  const { rule, compared } = props.card
  return [...new Set([rule, ...compared.flatMap(({ value, compare }) => [value, compare])])].join(' ')
})

function choose(verdict: string | number | (string | number)[] | null): void {
  void decide(props.card, verdict as Verdict, said.value.reason)
}

function left(): void {
  isTyping.value = false
  leave(props.card)
}

async function clear(): Promise<void> {
  void decide(props.card, null, '')
  // The button goes with what it cleared.
  await nextTick()
  focusFirst()
}

async function dropMine(): Promise<void> {
  drop(key.value)
  await nextTick()
  focusFirst()
}

async function saveAgain(): Promise<void> {
  void decide(props.card, said.value.verdict, said.value.reason)
  // The button goes with what it saves.
  await nextTick()
  focusFirst()
}

function focusFirst(): void {
  root.value?.querySelector<HTMLElement>('.decision__say button, .decision__say input')?.focus()
}

/** The field goes without being left, as when its group is closed or another tab is opened. */
function gone(): void {
  if (isTyping.value) left()
}

onBeforeUnmount(gone)
onDeactivated(gone)
</script>

<template>
  <li ref="root" class="decision" :class="{ 'decision--open': isUndecided(card) }">
    <p class="decision__who">
      <bdi class="decision__account">{{ card.account }}</bdi>
      <span class="decision__rule">
        <template v-if="named">{{ card.activityName }} · </template>{{ ruleText(card.rule) }}
      </span>
      <span v-for="link in links" :key="link.name">
        <a
          class="page__link"
          :href="link.address"
          target="_blank"
          rel="noreferrer noopener"
        >{{ links.length > 1 ? msg('contributions-on', link.name) : msg('contributions') }}</a>
      </span>
    </p>
    <template v-if="card.compared.length">
      <p v-for="reason in whyAsked(card)" :key="reason">{{ reason }}</p>
      <template v-if="card.canDecide">
        <p v-for="detail in evidenceOf(card)" :key="detail" class="decision__found">
          <with-reason v-if="card.rule === 'new'" message="evidence-found" :why="detail" />
          <template v-else-if="card.rule === 'photo-person'">{{
            msg('evidence-photo-person', detail)
          }}</template>
          <template v-else>{{ msg('evidence-improved', detail) }}</template>
        </p>
        <p v-if="isUndecided(card)" class="decision__found">{{ countsNow(card) }}</p>
      </template>
      <p v-else>{{ takeOffText(card.lists) }}</p>
    </template>

    <div class="decision__say">
      <cdx-toggle-button-group
        v-if="card.canDecide"
        :buttons="choices"
        :model-value="said.verdict"
        :disabled="locked"
        role="group"
        :aria-label="msg('decide-on', card.account)"
        @update:model-value="choose"
      />
      <div class="decision__reason">
        <cdx-label :input-id="`${id}-reason`">{{ msg('reason') }}</cdx-label>
        <cdx-text-input
          :id="`${id}-reason`"
          :model-value="said.reason"
          :readonly="locked"
          :aria-label="msg('reason-on', card.account)"
          @update:model-value="type(card, String($event))"
          @focus="isTyping = true"
          @blur="left"
          @keydown.enter="leave(card)"
        />
      </div>
      <cdx-button
        v-if="says"
        weight="quiet"
        :disabled="locked"
        :aria-label="msg('clear-of', card.account)"
        @click="clear"
      >
        {{ msg('clear') }}
      </cdx-button>
      <span v-if="isSaved" class="decision__saved" aria-hidden="true">
        <cdx-icon :icon="cdxIconCheck" size="small" />{{ msg('said-saved') }}
      </span>
    </div>

    <div v-if="problem !== undefined" class="decision__unsaved">
      <p>
        <with-reason v-if="typeof problem === 'object'" message="not-saved-why" :why="problem.why" />
        <template v-else>{{ msg(notSaved[problem]) }}</template>
      </p>
      <p v-if="problem === 'changed'">
        {{ msg('there-now', saidText(card.rule, card) || msg('there-nothing')) }}
      </p>
      <p class="decision__buttons">
        <cdx-button :disabled="locked" @click="saveAgain">{{ msg('save-again') }}</cdx-button>
        <cdx-button weight="quiet" @click="dropMine">{{ msg('drop-mine') }}</cdx-button>
      </p>
    </div>

    <group-toggle
      v-if="card.compared.length"
      class="decision__more"
      :name="msg('details')"
      :open="showsMore"
      :controls="`${id}-more`"
      :aria-label="msg('details-of', card.account)"
      @toggle="showsMore = !showsMore"
    />
    <div v-if="showsMore" :id="`${id}-more`" class="decision__details">
      <template v-if="card.canDecide">
        <p>{{ msg('details-rule', valueText(card.rule, card.compared[0]?.value ?? '')) }}</p>
        <p v-for="one in card.compared" :key="one.compare">
          {{ msg('details-compared', valueText(card.rule, one.compare)) }}
        </p>
        <p>{{ msg('details-in-rules', inRules) }}</p>
        <p v-if="card.rule !== 'new'">{{ msg('details-still-editor') }}</p>
      </template>
      <p v-for="detail in card.canDecide ? [] : evidenceOf(card)" :key="detail">
        <with-reason message="evidence-found" :why="detail" />
      </p>
    </div>
  </li>
</template>

<style scoped>
.decision {
  padding: 0.75rem;
  border: 1px solid var(--border-color-subtle);
  border-radius: var(--border-radius-base);
  overflow-wrap: anywhere;
}

.decision--open {
  border-color: var(--border-color-progressive);
}

.decision p {
  margin: 0 0 0.25rem;
}

.decision__who {
  display: flex;
  flex-wrap: wrap;
  gap: 0 0.75rem;
}

.decision__account {
  font-weight: var(--font-weight-bold);
}

.decision__rule,
.decision__found,
.decision__details {
  color: var(--color-subtle);
}

.decision__say {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem 1rem;
  margin: 0.5rem 0;
}

.decision__reason {
  display: flex;
  flex: 1 1 16rem;
  align-items: center;
  gap: 0.5rem;
}

.decision__reason :deep(.cdx-text-input) {
  flex: 1;
  min-width: 0;
}

.decision__reason :deep(.cdx-label) {
  padding: 0;
}

.decision__saved {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  color: var(--color-success);
}

.decision__saved :deep(.cdx-icon) {
  color: inherit;
}

.decision__unsaved {
  margin-bottom: 0.5rem;
  color: var(--color-error);
}

.decision__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.decision__details {
  margin-top: 0.25rem;
}
</style>
