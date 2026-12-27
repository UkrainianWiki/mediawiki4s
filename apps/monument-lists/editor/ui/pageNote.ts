// What became of the page while it was edited, in words, for the note and to be said aloud.
import type { MessageKey, Msg } from '../i18n/messages.ts'
import type { Away, useList } from '../state/useList.ts'

const ofKept: Record<(Away & { kind: 'moved' })['kept'], MessageKey | undefined> = {
  none: undefined,
  copied: 'moved-copied',
  beside: 'moved-beside',
  not: 'moved-not'
}

/** The sentences to tell; none where the page is as it was. */
export function pageNote(msg: Msg, list: ReturnType<typeof useList>): string[] {
  const away = list.away.value
  if (away?.kind === 'moved') {
    const kept = ofKept[away.kept]
    return [msg('away-moved', away.title), ...(kept ? [msg(kept)] : [])]
  }
  const has = list.count.value + list.conflicts.value.length > 0
  const kept = has && !list.storageFailed.value ? [msg('away-kept')] : []
  if (away) return [msg(`away-${away.kind}`), ...kept]
  return list.locked.value ? [msg('page-locked'), ...kept] : []
}
