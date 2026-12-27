// What became of the page while it was edited, in words, for the note and to be said aloud.
import type { MessageKey, Msg } from '../i18n/messages.ts'
import type { Away, useList } from '../state/useList.ts'

/** What became of the changes; without a page they are told as text beside the note. */
function ofKept({ kept, outside }: Away & { kind: 'moved' }, read: boolean): MessageKey[] {
  const copy = outside ? 'moved-copy' : kept === 'not' ? 'moved-not' : undefined
  if (kept === 'none') return []
  return copy ? (read ? [copy] : []) : ['moved-kept']
}

/** The sentences to tell; none where the page is as it was. */
export function pageNote(msg: Msg, list: ReturnType<typeof useList>): string[] {
  const away = list.away.value
  if (away?.kind === 'moved') {
    return [
      msg('away-moved', away.title),
      ...(away.outside ? [msg('moved-outside')] : []),
      ...ofKept(away, list.revision.value !== undefined).map(key => msg(key))
    ]
  }
  const texts = list.drafts.value?.length ?? 0
  const has =
    list.count.value + list.conflicts.value.length + list.unapplied.value.length + texts > 0
  const kept = has && !list.storageFailed.value ? [msg('away-kept')] : []
  if (away) return [msg(`away-${away.kind}`), ...kept]
  return list.locked.value ? [msg('page-locked'), ...kept] : []
}
