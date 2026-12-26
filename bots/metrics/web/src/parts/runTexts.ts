import type {
  ActivityState,
  ActivityStep,
  ActivityStepView,
  FigureData,
  ListedSizes,
  Long,
  ProgressView,
  RunActivity,
  RunEnd,
  RunView
} from '../api/types'
import { numberText, percentText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import { metricText } from './reportTexts'

/** How the end of a count is told: in which words, and as what kind of message. */
interface EndText {
  key: MessageKey
  type: 'success' | 'warning' | 'error' | 'notice'
}

const ends: Record<RunEnd, EndText> = {
  done: { key: 'run-done', type: 'success' },
  incomplete: { key: 'run-incomplete', type: 'warning' },
  refused: { key: 'run-refused', type: 'error' },
  'decisions-differ': { key: 'run-decisions-differ', type: 'error' },
  'no-history': { key: 'run-no-history', type: 'error' },
  'no-replicas': { key: 'run-no-replicas', type: 'error' },
  stopped: { key: 'run-stopped', type: 'notice' },
  failed: { key: 'run-failed', type: 'error' },
  held: { key: 'run-held', type: 'warning' },
  'nothing-counted': { key: 'run-nothing-counted', type: 'notice' }
}

/** The states of an activity in words. */
export const activityTexts: Record<ActivityState, MessageKey> = {
  waiting: 'activity-waiting',
  reading: 'activity-reading-lists',
  counting: 'activity-counting',
  listed: 'activity-listed',
  counted: 'activity-counted',
  failed: 'activity-failed',
  'put-off': 'activity-put-off',
  skipped: 'activity-skipped'
}

/**
 * Whether a person can still skip an activity: not once its lists are read, as the edit history is
 * then read for all of its wikis at once.
 */
export function isOpen(activity: RunActivity): boolean {
  const { state, listed } = activity
  return (
    state === 'waiting' || state === 'put-off' || (isBeingDone(activity) && listed === null)
  )
}

/** Whether something is done for the activity right now, which its steps tell. */
export function isBeingDone({ state }: RunActivity): boolean {
  return state === 'reading' || state === 'counting'
}

/** How the count ended; none while it has not. */
export function endOf({ ended, written, held }: RunView): EndText | undefined {
  // Every activity is counted, and only who edited later was left out.
  if (ended === 'held' && held?.counted === held?.of) return { ...ends.held, key: 'run-held-later' }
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

/** `Step 4 of 5: …`, the step's name being given as `told` tells it. */
export function stageText(
  { stage, stages }: ProgressView,
  told: (name: string) => string = (name) => name
): string {
  return msg('run-step', stages.indexOf(stage) + 1, stages.length, told(msg(`stage-${stage}`)))
}

const aMinute = 60
const fiveMinutes = 5

/**
 * About how long is left, or with `atLeast` how long at least: to the minute at first, then in steps
 * of five minutes.
 */
export function leftText(seconds: number, atLeast = false): string {
  if (seconds < aMinute) return msg('run-left-moments')
  const minutes = seconds / aMinute
  const rounded =
    minutes < 2 * fiveMinutes ? Math.round(minutes) : fiveMinutes * Math.round(minutes / fiveMinutes)
  return msg(atLeast ? 'run-left-at-least' : 'run-left', rounded)
}

/** The steps whose total is only roughly known: what a category has, redirects among it. */
const roughly: ReadonlySet<ActivityStep> = new Set(['lists', 'files'])

/** What a step is done for, one after another. */
const rowNames: Record<ActivityStep, MessageKey> = {
  lists: 'row-list',
  files: 'row-category',
  beginnings: 'row-wiki',
  edits: 'row-wiki',
  tagged: 'row-hashtag',
  accounts: 'row-wiki',
  sources: 'row-wiki'
}

/**
 * How far an activity is that a report of what is counted so far does not have yet, with what was
 * found of it.
 */
export function pendingText(activity: RunActivity): string {
  const { state, steps, listed } = activity
  const doing = isBeingDone(activity) ? steps.find((step) => step.state === 'doing') : undefined
  if (doing) return msg('activity-reading', doingText(doing))
  if (state === 'listed' && listed && !listed.nothing) {
    return msg('activity-found', msg('activity-listed'), listedLine(listed))
  }
  return msg(activityTexts[state])
}

/**
 * What one whose lists are read has, after the edit history or the activity `before` it that it
 * waits for, if any.
 */
export function foundLine({ history, listed }: RunActivity, before?: string): string {
  const found = listed ? listedLine(listed) : ''
  if (history === null && before === undefined) return found
  const wikis = history?.wikis.join(', ') ?? ''
  const waits =
    before !== undefined
      ? msg('activity-waits-for', before)
      : history?.percent == null
      ? msg('activity-waits-history', wikis)
      : msg('activity-waits-history-read', wikis, percentText(history.percent))
  return found ? msg('activity-found', waits, found) : waits
}

/** What is done for an activity, how far it is and, for a long list, how long it has left. */
export function doingText(at: ActivityStepView): string {
  const { secondsLeft } = at
  return secondsLeft === null ? farText(at) : [farText(at), leftText(secondsLeft)].join(', ')
}

function farText({ step, done, of, state, rows }: ActivityStepView): string {
  const name = msg(`doing-${step}`)
  if (state === 'done') return done > 0 ? msg('doing-done', name, numberText(done)) : name
  if (of !== null && (state === 'doing' || (done > 0 && done < of))) {
    return msg(roughly.has(step) ? 'doing-of-about' : 'doing-of', name, numberText(done), numberText(of))
  }
  if (rows !== null) {
    const row = msg(rowNames[step], rows.at, rows.of)
    return done > 0
      ? msg('doing-row-so-far', name, row, numberText(done))
      : msg('doing-row', name, row)
  }
  return done > 0 ? msg('doing-so-far', name, numberText(done)) : name
}

/** The metrics in the line of an activity that is counted, each also with its projects. */
const mainMetrics = new Set(['editors', 'new_editors', 'pages_created', 'pages_improved', 'files'])

/** The main ones of `figures` in a line, or all when none of them is. */
export function mainFigures(figures: FigureData[]): string {
  const main = figures.filter(({ metric }) => mainMetrics.has(metric.split(':')[0] ?? ''))
  return (main.length ? main : figures)
    .map(({ metric, value }) =>
      msg(
        'metric-number',
        metricText(metric),
        value === null ? msg('mark-not-known') : numberText(value)
      )
    )
    .join(' · ')
}

/** What the lists of an activity have, then what is still to be looked for. */
export function listedTexts(listed: ListedSizes): string[] {
  const toFind = toFindText(listed)
  return toFind === undefined ? sizeTexts(listed) : [...sizeTexts(listed), toFind]
}

/** The same in a line. */
export function listedLine(listed: ListedSizes): string {
  if (listed.nothing) return msg('listed-nothing')
  const sizes = sizeTexts(listed)
  const parts = [sizes.length ? msg('listed', sizes.join(', ')) : undefined, toFindText(listed)]
  return parts.filter((part) => part !== undefined).join('. ')
}

function sizeTexts({ articles, files, signedUp, named, objects }: ListedSizes): string[] {
  const sizes: [MessageKey, Long | null][] = [
    ['listed-articles', articles],
    ['listed-files', files],
    ['listed-signed-up', signedUp],
    ['listed-named', named],
    ['listed-objects', objects]
  ]
  return sizes.flatMap(([key, size]) => (size ? [msg(key, numberText(size), Number(size))] : []))
}

function toFindText({ hashtags, proofread }: ListedSizes): string | undefined {
  const all = [
    ...hashtags.map((tag) => msg('find-hashtag', tag)),
    ...proofread.map((wiki) => msg('find-proofread', wiki))
  ]
  return all.length ? msg('still-to-find', all.join(', ')) : undefined
}
