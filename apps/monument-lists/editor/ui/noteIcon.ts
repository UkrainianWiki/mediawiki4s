// The sign that stands before a note: what stops the save, what warns, and what only tells.
import { cdxIconAlert, cdxIconError, cdxIconInfo } from '@wikimedia/codex-icons'

export const noteIcon = (notes: readonly { stops: boolean; calm?: true }[]) =>
  notes.some(note => note.stops)
    ? cdxIconError
    : notes.length > 0 && notes.every(note => note.calm)
      ? cdxIconInfo
      : cdxIconAlert
