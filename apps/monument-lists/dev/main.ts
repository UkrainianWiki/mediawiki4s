// The editor over made-up pages in memory, for `npm run dev`. Nothing here asks a wiki.
//
// A wiki's page brings Codex's design tokens with its skin, so the editor imports none; this page
// has no skin, and takes them from the package.
import '@wikimedia/codex-design-tokens/theme-wikimedia-ui.css'
import dark from '@wikimedia/codex-design-tokens/theme-wikimedia-ui-mode-dark.css?inline'
import '@wikimedia/codex/dist/codex.style.css'
import { createApp } from 'vue'

import DevPage from './DevPage.vue'
import type { Outcome } from './outcomes.ts'

const asked = new URLSearchParams(location.search)

if (asked.get('theme') === 'dark') {
  const style = document.createElement('style')
  style.textContent = dark
  document.head.append(style)
}

createApp(DevPage, {
  page: asked.get('page') ?? 'small',
  language: asked.get('lang') ?? 'uk',
  theme: asked.get('theme') ?? 'light',
  save: (asked.get('save') ?? 'saved') as Outcome
}).mount('#app')
