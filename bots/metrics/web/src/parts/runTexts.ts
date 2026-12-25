import type { RunEnd, RunView } from '../api/types'
import { msg, type MessageKey } from '../i18n/messages'

/** How a count ended, for its year. */
export const endTexts: Record<RunEnd, MessageKey> = {
  done: 'run-done',
  incomplete: 'run-incomplete',
  refused: 'run-refused',
  'no-history': 'run-no-history',
  stopped: 'run-stopped',
  failed: 'run-failed'
}

/** The state of a count in a line; empty when there was none. */
export function runText({ state, year, ended }: RunView): string {
  const of = year ?? ''
  switch (state) {
    case 'idle':
      return ''
    case 'counting':
      return msg('run-counting', of)
    case 'stopping':
      return msg('run-stopping', of)
    case 'writing':
      return msg('run-writing', of)
    case 'ended':
      return ended === null ? msg('run-ended', of) : msg(endTexts[ended], of)
  }
}
