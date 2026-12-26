import type { RunEnd, RunView } from '../api/types'
import { msg, type MessageKey } from '../i18n/messages'

/** How the end of a count is told: in which words, and as what kind of message. */
interface EndText {
  key: MessageKey
  type: 'success' | 'warning' | 'error' | 'notice'
}

const ends: Record<RunEnd, EndText> = {
  done: { key: 'run-done', type: 'success' },
  incomplete: { key: 'run-incomplete', type: 'warning' },
  refused: { key: 'run-refused', type: 'error' },
  'no-history': { key: 'run-no-history', type: 'error' },
  'no-replicas': { key: 'run-no-replicas', type: 'error' },
  stopped: { key: 'run-stopped', type: 'notice' },
  failed: { key: 'run-failed', type: 'error' }
}

/** How the count ended; none while it has not. */
export function endOf({ ended, written }: RunView): EndText | undefined {
  if (ended === 'incomplete' && !written) return { key: 'run-not-written', type: 'error' }
  return ended === null ? undefined : ends[ended]
}

/** The state of a count in a line; empty when there was none. */
export function runText(run: RunView): string {
  const of = run.year ?? ''
  switch (run.state) {
    case 'idle':
      return ''
    case 'counting':
      return msg('run-counting', of)
    case 'stopping':
      return msg('run-stopping', of)
    case 'writing':
      return msg('run-writing', of)
    case 'ended':
      return msg(endOf(run)?.key ?? 'run-ended', of)
  }
}
