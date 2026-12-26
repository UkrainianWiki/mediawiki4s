<script setup lang="ts">
/** Lines of broken wikitext, the marked pieces told apart, also to who only hears them. */
import { useMessages } from '../i18n/messages.ts'
import type { Piece } from './broken.ts'

defineProps<{
  lines: Piece[][]
  /** The language of the interface's words within the wiki's text. */
  uiLang?: string
}>()

const msg = useMessages()
const tags = { mark: 'mark', del: 'del', ins: 'ins' } as const
const told = { mark: 'mark-start', del: 'mark-was', ins: 'mark-new' } as const
</script>

<template>
  <template v-for="(line, at) in lines" :key="at">{{ at ? '\n' : '' }}<template v-for="(piece, i) in line" :key="i"><component :is="tags[piece.as]" v-if="piece.as"><span class="ml-hidden" :lang="uiLang">{{ msg(told[piece.as]) + ' ' }}</span>{{ piece.text }}</component><template v-else>{{ piece.text }}</template></template></template>
</template>
