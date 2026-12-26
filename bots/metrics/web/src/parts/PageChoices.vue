<script setup lang="ts">
import { CdxIcon, CdxMenuButton, CdxToggleButtonGroup } from '@wikimedia/codex'
import {
  cdxIconBright,
  cdxIconHalfBright,
  cdxIconLanguage,
  cdxIconMoon,
  type Icon
} from '@wikimedia/codex-icons'
import { computed, ref } from 'vue'

import { language, languages, msg, setLanguage } from '../i18n/messages'
import { setTheme, theme, themes, type Theme } from '../theme'

/** The choices of the page itself, as icons: its language and its theme. */

const icons: Record<Theme, Icon> = {
  light: cdxIconBright,
  dark: cdxIconMoon,
  system: cdxIconHalfBright
}

// Each name is marked as in its own language, for a screen reader to read it so.
const languageItems = languages.map((item) => ({ ...item, language: { label: item.value } }))

const languageName = computed(() =>
  msg('page-language', languages.find(({ value }) => value === language.value)!.label)
)

// Without a label Codex would show the value beside the icon.
const themeButtons = computed(() =>
  themes.map((value) => ({
    value,
    label: null,
    icon: icons[value],
    ariaLabel: msg(`theme-${value}`)
  }))
)
/** The name of the button that the keyboard is at: a tooltip comes up only for a pointer. */
const named = ref<string>()

function nameFocused({ target }: FocusEvent): void {
  const button = target as HTMLElement
  named.value = button.matches(':focus-visible')
    ? (button.getAttribute('aria-label') ?? undefined)
    : undefined
}

/** Any key but Tab uses the button, or puts the name away. */
function keyDown({ key }: KeyboardEvent): void {
  if (key !== 'Tab') named.value = undefined
}
</script>

<template>
  <div
    class="page-choices"
    @focusin="nameFocused"
    @focusout="named = undefined"
    @keydown.capture="keyDown"
  >
    <cdx-menu-button
      :selected="language"
      :menu-items="languageItems"
      :aria-label="languageName"
      :title="languageName"
      @update:selected="setLanguage"
    >
      <cdx-icon :icon="cdxIconLanguage" />
    </cdx-menu-button>
    <cdx-toggle-button-group
      :model-value="theme"
      :buttons="themeButtons"
      role="group"
      :aria-label="msg('page-theme')"
      @update:model-value="setTheme"
    >
      <template #default="{ button }">
        <cdx-icon :icon="button.icon!" :title="button.ariaLabel" class="page-choices__theme" />
      </template>
    </cdx-toggle-button-group>
    <!-- A screen reader has it from the button. -->
    <span v-if="named" class="page-choices__name" aria-hidden="true">{{ named }}</span>
  </div>
</template>

<style scoped>
.page-choices {
  position: relative;
  display: flex;
  flex: none;
  align-items: flex-start;
  gap: 0.5rem;
}

/* With these it fills its button of 32 pixels, so that the tooltip comes up nearly all over it. */
.page-choices__theme {
  padding: 4px 5px;
}

/* As Codex's own tooltip; it takes no room, so that nothing moves. */
.page-choices__name {
  position: absolute;
  inset-block-start: calc(100% + 0.25rem);
  inset-inline-end: 0;
  z-index: var(--z-index-tooltip);
  padding: 0.25rem 0.5rem;
  border-radius: var(--border-radius-base);
  color: var(--color-inverted);
  background-color: var(--background-color-inverted);
  font-size: var(--font-size-small);
  white-space: nowrap;
}
</style>
