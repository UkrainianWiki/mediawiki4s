// What a person types stays with its input until they are done with it, since taking it into the
// page costs much more than a keystroke should. The cells and the fields of the form share this.
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

import type { Field } from '../../config/lists.ts'
import type { Msg } from '../i18n/messages.ts'
import { cleanPhoto, type CleanedPhoto } from '../photo.ts'
import { closed } from './several.ts'

/** What was taken off a photo's name, in one line. */
export function cleanedText(msg: Msg, { taken, address }: CleanedPhoto): string {
  if (address) return msg('photo-from-address')
  const pieces = taken.filter(piece => piece !== '_').map(piece => msg('quoted', piece))
  return [
    ...(pieces.length ? [msg('photo-taken-off', pieces.join(', '))] : []),
    ...(taken.includes('_') ? [msg('photo-underscores')] : [])
  ].join('; ')
}

/**
 * What a draft that the person changed is to be written as, and what to tell of it. A separator
 * that nothing was added after is no part of a value, nor is what a pasted link puts around a
 * photo's name.
 */
export function settled(
  msg: Msg,
  field: Field,
  draft: string,
  files: readonly string[] = []
): { value: string; told?: string } {
  if (field.several !== undefined) return { value: closed(draft, field.several) }
  if (field.kind !== 'photo') return { value: draft }
  const cleaned = cleanPhoto(draft, files)
  if (!cleaned.address && cleaned.taken.length === 0) return { value: draft }
  return { value: cleaned.name, told: cleanedText(msg, cleaned) }
}

/** What is still typed is taken when the page is left, which tells no input of it. */
export function useLeaving(commit: () => void): void {
  onMounted(() => window.addEventListener('pagehide', commit))
  onBeforeUnmount(() => window.removeEventListener('pagehide', commit))
}

/** The draft of one value, which follows the value when it changes from elsewhere. */
export function useDraft(value: () => string) {
  const draft = ref(value())
  const initial = ref(value())
  const restore = (to = value()): void => void (draft.value = initial.value = to)
  watch(value, to => restore(to))
  return { draft, initial, restore }
}

/**
 * Whether a key is for the menu of an input to take: an entry is marked, and the menu shows it.
 * The root is what holds the input and its menu.
 */
export function chooses(event: KeyboardEvent, root: HTMLElement): boolean {
  const input = event.target as HTMLElement
  const marked = input.getAttribute('aria-activedescendant')
  return (
    event.key !== 'Escape' &&
    input.getAttribute('aria-expanded') === 'true' &&
    !!marked &&
    !!root.querySelector(`[id="${marked}"]`)
  )
}
