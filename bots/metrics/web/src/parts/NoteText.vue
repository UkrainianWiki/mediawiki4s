<script setup lang="ts">
import { computed } from 'vue'

/** A sentence of the bot as plain text, with each `https` address in it as a link. */
const props = defineProps<{ note: string }>()

interface Piece {
  text: string
  isAddress: boolean
}

const address = /https:\/\/[^\s<>"“”«»]+/g
const brackets: Record<string, string> = { ')': '(', ']': '[' }

const pieces = computed(() => {
  const found: Piece[] = []
  let end = 0
  for (const match of props.note.matchAll(address)) {
    const text = withoutEnd(match[0])
    if (!URL.canParse(text)) continue
    found.push({ text: props.note.slice(end, match.index), isAddress: false })
    found.push({ text, isAddress: true })
    end = match.index + text.length
  }
  return [...found, { text: props.note.slice(end), isAddress: false }].filter((one) => one.text)
})

/** Without the marks that end a sentence, and without a bracket that was opened before it. */
function withoutEnd(text: string): string {
  const last = text.at(-1) ?? ''
  const opening = brackets[last]
  const isOver = opening
    ? text.split(last).length > text.split(opening).length
    : '.,;:!?\'’'.includes(last)
  return last && isOver ? withoutEnd(text.slice(0, -1)) : text
}
</script>

<template>
  <span class="note">
    <template v-for="(piece, index) in pieces" :key="index">
      <a
        v-if="piece.isAddress"
        class="page__link"
        :href="piece.text"
        target="_blank"
        rel="noopener noreferrer"
      >{{ piece.text }}</a>
      <template v-else>{{ piece.text }}</template>
    </template>
  </span>
</template>

<style scoped>
.note {
  overflow-wrap: anywhere;
}
</style>
