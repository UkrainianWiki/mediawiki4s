/*
 * The answers of the bot's API, field for field as `Api.scala` of `bots/metrics/ui` writes them. A
 * field that may be `null` always is there. `samples.test.ts` compares them with what Scala wrote.
 */

/** A whole number that may be too large for JavaScript: beyond 2^53 it comes as its digits. */
export type Long = number | string

/** The files a project may have, in the order of the bot. */
export const roles = [
  'register',
  'programmes',
  'directions',
  'targets',
  'rules',
  'not-people'
] as const
export type Role = (typeof roles)[number]

/** What a problem may be about: a file of the project, one of the report's folder, a list of
 * accounts that the register names, or another file. */
export const problemRoles = [...roles, 'report', 'names', 'other'] as const
export type ProblemRole = (typeof problemRoles)[number]

export const runStates = ['idle', 'counting', 'stopping', 'writing', 'ended'] as const
export type RunState = (typeof runStates)[number]

/** How a count ended. */
export const runEnds = [
  'done',
  'incomplete',
  'refused',
  'no-history',
  'stopped',
  'failed'
] as const
export type RunEnd = (typeof runEnds)[number]

export const activityStates = ['waiting', 'listed', 'counted', 'failed'] as const
export type ActivityState = (typeof activityStates)[number]

/** What a count is doing. */
export const stepKinds = ['lists', 'download', 'read', 'count', 'later-edits'] as const
export type StepKind = (typeof stepKinds)[number]

/** Why a request was not done. */
export interface Refusal {
  why: string
}

export interface Settings {
  /** The time zone of the register's days, such as `Europe/Paris`. */
  zone: string
  /** The language of the report, not of the page. */
  language: string
}

export interface FileView {
  role: Role
  file: string
  there: boolean
}

export interface ProjectView {
  name: string
  settings: Settings
  /** The languages a report can be in. */
  languages: string[]
  files: FileView[]
  /** The years that can be counted. */
  years: number[]
  /** The years that have a report. */
  reports: number[]
  /** Why no count can be started, when none can. */
  cannotCount: string | null
  /** Why the project's file of settings holds none, when it does not. */
  settingsProblem: string | null
}

export interface TableRow {
  /** Its line in the file, from 1. */
  line: Long
  /** A cell for each column of the table. */
  cells: string[]
}

export interface DocumentView {
  role: Role
  file: string
  columns: string[]
  rows: TableRow[]
}

/** A list of names: the one answer that holds accounts. */
export interface NamesView {
  file: string
  text: string
}

export interface ProblemView {
  role: ProblemRole
  /** The file's name; of a list of accounts the name by which `getNames` takes it. */
  file: string
  /** Where a file of a report lies in the project's folder; `null` for any other file. */
  folder: string | null
  /** `null` for a problem of the whole file. */
  line: Long | null
  column: string | null
  message: string
}

/** Files that a count does not use until those of `missing` are there too. */
export interface NotUsedView {
  files: string[]
  missing: string[]
}

export interface CheckView {
  problems: ProblemView[]
  /** Whether a table of an earlier count was kept aside and none is in its place. */
  keptAside: boolean
  /** `null` when every file that is there is used. */
  notUsed: NotUsedView | null
}

export interface StepView {
  kind: StepKind
  file: string | null
  /** The bytes of a download, when the site tells them. */
  size: Long | null
}

export interface RunActivity {
  id: string
  name: string
  state: ActivityState
  why: string | null
}

export interface RunView {
  state: RunState
  year: number | null
  /** An instant, such as `2025-06-01T12:00:00Z`. */
  startedAt: string | null
  step: StepView | null
  activities: RunActivity[]
  ended: RunEnd | null
  /** Whether it wrote the whole report. */
  written: boolean
  /** What went otherwise than asked. */
  messages: string[]
}
